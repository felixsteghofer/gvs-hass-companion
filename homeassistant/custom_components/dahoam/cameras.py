"""Demand-only panel camera relay over the authenticated panel connection."""
import asyncio
import base64
from contextlib import asynccontextmanager
import secrets

import probatio as vol
from homeassistant.components import websocket_api
from homeassistant.core import callback
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.dispatcher import async_dispatcher_send
from homeassistant.helpers.event import async_call_later

from .const import DOMAIN

MAX_JPEG = 196608


def camera_signal(profile_id):
    return f"{DOMAIN}_camera_{profile_id}"


class CameraReceiver:
    def __init__(self, hass, panel):
        self.hass, self.panel = hass, panel
        self.connection = self.subscription = self.user = None
        self.expiry = self.renewal = None
        self.state = {}
        self.viewers = set()
        self.stream_id = ""
        self.frame = None
        self.version = 0
        self.frame_sequence = -1
        self.updated = asyncio.Event()

    @property
    def available(self):
        return (self.connection is not None and self.panel.permits(self.user)
                and self.state.get("ready", False) and not self.state.get("test_mode", True))

    @callback
    def changed(self):
        async_dispatcher_send(self.hass, camera_signal(self.panel.entry.entry_id))

    def wake(self):
        self.updated.set()
        self.updated = asyncio.Event()

    def send(self, action):
        if self.connection is not None and self.stream_id:
            self.connection.send_event(self.subscription, {
                "kind": "camera_stream", "action": action, "stream_id": self.stream_id,
                "fps": 5, "width": 640, "height": 480,
            })

    @callback
    def stop_stream(self):
        if self.renewal:
            self.renewal()
            self.renewal = None
        try:
            self.send("stop")
        except (RuntimeError, ConnectionError):
            pass
        self.stream_id = ""
        self.viewers.clear()
        self.frame = None  # Never retain room images after the last viewer.
        self.frame_sequence = -1
        self.wake()
        self.changed()

    @callback
    def disconnect(self):
        self.stop_stream()
        if self.expiry:
            self.expiry()
            self.expiry = None
        self.connection = self.subscription = self.user = None
        self.state = {}
        self.changed()

    @callback
    def heartbeat(self):
        if self.expiry:
            self.expiry()
        self.expiry = async_call_later(self.hass, 45, callback(lambda _: self.disconnect()))

    @callback
    def renew(self, _=None):
        self.renewal = None
        if not self.viewers or not self.available:
            self.stop_stream()
            return
        self.send("renew")
        self.renewal = async_call_later(self.hass, 2, self.renew)

    @asynccontextmanager
    async def viewer(self):
        if not self.available:
            raise HomeAssistantError("Panel camera unavailable or in interaction-test mode")
        viewer = object()
        first = not self.viewers
        self.viewers.add(viewer)
        try:
            if first:
                self.stream_id = secrets.token_hex(8)
                self.frame_sequence = -1
                self.send("start")
                self.renewal = async_call_later(self.hass, 2, self.renew)
            self.changed()
            yield
        finally:
            self.viewers.discard(viewer)
            if not self.viewers:
                self.stop_stream()
            else:
                self.changed()

    async def next_frame(self, version, stream_id):
        while True:
            if not self.available or not stream_id or self.stream_id != stream_id:
                raise HomeAssistantError("Panel camera stream ended")
            if self.frame is not None and self.version != version:
                return self.version, self.frame
            await self.updated.wait()

    @callback
    def accept_frame(self, stream_id, sequence, encoded):
        if (not self.available or not self.viewers or stream_id != self.stream_id
                or type(sequence) is not int or sequence <= self.frame_sequence
                or not isinstance(encoded, str) or len(encoded) > MAX_JPEG * 4 // 3 + 4):
            raise HomeAssistantError("Stale or invalid camera frame")
        try:
            frame = base64.b64decode(encoded, validate=True)
        except (ValueError, TypeError) as error:
            raise HomeAssistantError("Invalid camera frame encoding") from error
        if not 4 <= len(frame) <= MAX_JPEG or not frame.startswith(b"\xff\xd8") or not frame.endswith(b"\xff\xd9"):
            raise HomeAssistantError("Invalid camera frame")
        self.frame, self.frame_sequence = frame, sequence
        self.version += 1
        self.wake()  # No entity-state or recorder update for individual frames.


def receiver_for(hass, connection, msg):
    panel = hass.data.get(DOMAIN, {}).get(msg["profile_id"])
    if panel is None or not panel.permits(connection.user):
        connection.send_error(msg["id"], "profile_unavailable", "Camera profile unavailable")
        return None
    return panel.camera


@websocket_api.websocket_command({vol.Required("type"): "dahoam/camera/subscribe",
    vol.Required("profile_id"): str, vol.Required("protocol"): 1})
@callback
def camera_subscribe(hass, connection, msg):
    receiver = receiver_for(hass, connection, msg)
    if receiver is None:
        return
    if receiver.connection is not None:
        connection.send_error(msg["id"], "receiver_busy", "Profile already has a camera receiver")
        return
    receiver.connection, receiver.subscription, receiver.user = connection, msg["id"], connection.user
    receiver.heartbeat()

    @callback
    def cancel():
        if receiver.connection is connection and receiver.subscription == msg["id"]:
            receiver.disconnect()
    connection.subscriptions[msg["id"]] = cancel
    connection.send_result(msg["id"])


@websocket_api.websocket_command({vol.Required("type"): "dahoam/camera/status",
    vol.Required("profile_id"): str, vol.Required("subscription"): int,
    vol.Required("ready"): bool, vol.Required("test_mode"): bool,
    vol.Required("active"): bool, vol.Required("error"): bool})
@callback
def camera_status(hass, connection, msg):
    receiver = receiver_for(hass, connection, msg)
    if receiver is None:
        return
    if receiver.connection is not connection or receiver.subscription != msg["subscription"]:
        connection.send_error(msg["id"], "receiver_unavailable", "Camera session changed")
        return
    state = {key: msg[key] for key in ("ready", "test_mode", "active", "error")}
    changed = receiver.state != state
    receiver.state = state
    receiver.heartbeat()
    if not receiver.available:
        receiver.stop_stream()
    elif state["error"]:
        receiver.wake()
    if changed:
        receiver.changed()
    connection.send_result(msg["id"])


@websocket_api.websocket_command({vol.Required("type"): "dahoam/camera/frame",
    vol.Required("profile_id"): str, vol.Required("subscription"): int,
    vol.Required("stream_id"): str, vol.Required("sequence"): vol.All(int, vol.Range(min=0)),
    vol.Required("jpeg"): str})
@callback
def camera_frame(hass, connection, msg):
    receiver = receiver_for(hass, connection, msg)
    if receiver is None:
        return
    if receiver.connection is not connection or receiver.subscription != msg["subscription"]:
        connection.send_error(msg["id"], "receiver_unavailable", "Camera session changed")
        return
    if not receiver.viewers or msg["stream_id"] != receiver.stream_id:
        # Frames already in flight when the last HTTP viewer closes are normal.
        # Discard them without breaking the idle source's authenticated session.
        connection.send_result(msg["id"])
        return
    try:
        receiver.accept_frame(msg["stream_id"], msg["sequence"], msg["jpeg"])
    except HomeAssistantError:
        connection.send_error(msg["id"], "invalid_frame", "Stale or invalid camera frame")
        return
    connection.send_result(msg["id"])


def register_camera(hass):
    for command in (camera_subscribe, camera_status, camera_frame):
        websocket_api.async_register_command(hass, command)
