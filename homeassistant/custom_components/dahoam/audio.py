"""One authenticated, leased audio receiver per panel profile.

Commands are never replayed after a disconnect. Status is reported by Android;
accepting a command does not manufacture playing state.
"""
import asyncio
import math
from urllib.parse import urlsplit

import probatio as vol
from homeassistant.components import websocket_api
from homeassistant.core import callback
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.dispatcher import async_dispatcher_send
from homeassistant.helpers.event import async_call_later

from .const import DOMAIN


def audio_signal(profile_id):
    return f"{DOMAIN}_audio_{profile_id}"


def audio_url(value):
    """Only network audio; credentials are never forwarded as URL userinfo."""
    try:
        parsed = urlsplit(value)
        return (len(value) <= 8192 and parsed.scheme in ("http", "https")
                and bool(parsed.hostname) and parsed.username is None
                and parsed.password is None and not parsed.fragment
                and not any(ord(c) < 32 for c in value))
    except (ValueError, TypeError):
        return False


class AudioReceiver:
    def __init__(self, hass, panel):
        self.hass, self.panel = hass, panel
        self.connection = self.subscription = self.user = None
        self.state = {}
        self.pending = {}
        self.sequence = 0
        self.expiry = None

    @property
    def available(self):
        return self.connection is not None and self.panel.permits(self.user)

    @callback
    def changed(self):
        async_dispatcher_send(self.hass, audio_signal(self.panel.entry.entry_id))

    @callback
    def disconnect(self):
        if self.expiry:
            self.expiry()
            self.expiry = None
        self.connection = self.subscription = self.user = None
        self.state = {}
        for future in self.pending.values():
            if not future.done():
                future.set_exception(HomeAssistantError("Audio receiver disconnected"))
        self.pending.clear()
        self.changed()

    @callback
    def heartbeat(self):
        if self.expiry:
            self.expiry()
        self.expiry = async_call_later(self.hass, 45, callback(lambda _: self.disconnect()))

    async def command(self, action, **data):
        if not self.available or not self.state:
            raise HomeAssistantError("Audio receiver unavailable")
        if self.state.get("test_mode"):
            raise HomeAssistantError("Audio receiver is in interaction-test mode")
        if len(self.pending) >= 8:
            raise HomeAssistantError("Audio receiver busy")
        self.sequence += 1
        command_id = self.sequence
        future = self.hass.loop.create_future()
        self.pending[command_id] = future
        try:
            self.connection.send_event(self.subscription, {
                "kind": "audio_command", "command_id": command_id,
                "action": action, **data,
            })
            async with asyncio.timeout(10):
                await future
        except TimeoutError as error:
            raise HomeAssistantError("Audio command not acknowledged; no retry") from error
        finally:
            self.pending.pop(command_id, None)


def receiver_for(hass, connection, msg):
    panel = hass.data.get(DOMAIN, {}).get(msg["profile_id"])
    if panel is None or not panel.permits(connection.user):
        connection.send_error(msg["id"], "profile_unavailable", "Audio profile unavailable")
        return None
    return panel.audio


@websocket_api.websocket_command({vol.Required("type"): "dahoam/audio/subscribe",
                                  vol.Required("profile_id"): str,
                                  vol.Required("protocol"): 1})
@callback
def audio_subscribe(hass, connection, msg):
    receiver = receiver_for(hass, connection, msg)
    if receiver is None:
        return
    if receiver.connection is not None:
        connection.send_error(msg["id"], "receiver_busy", "Profile already has an audio receiver")
        return
    receiver.connection, receiver.subscription, receiver.user = connection, msg["id"], connection.user
    receiver.heartbeat()

    @callback
    def cancel():
        if receiver.connection is connection and receiver.subscription == msg["id"]:
            receiver.disconnect()
    connection.subscriptions[msg["id"]] = cancel
    connection.send_result(msg["id"])
    # Availability requires the first validated status, not just registration.


@websocket_api.websocket_command({vol.Required("type"): "dahoam/audio/status",
    vol.Required("profile_id"): str, vol.Required("subscription"): int,
    vol.Required("state"): vol.In(["idle", "buffering", "playing", "paused"]),
    vol.Required("volume"): vol.All(vol.Coerce(float), vol.Range(min=0, max=1)),
    vol.Required("muted"): bool, vol.Required("test_mode"): bool,
    vol.Optional("command_id"): vol.All(int, vol.Range(min=1)),
    vol.Optional("error", default=False): bool})
@callback
def audio_status(hass, connection, msg):
    receiver = receiver_for(hass, connection, msg)
    if receiver is None:
        return
    if receiver.connection is not connection or receiver.subscription != msg["subscription"]:
        connection.send_error(msg["id"], "receiver_unavailable", "Receiver session changed")
        return
    if not math.isfinite(msg["volume"]):
        connection.send_error(msg["id"], "invalid_status", "Invalid volume")
        return
    receiver.state = {key: msg[key] for key in ("state", "volume", "muted", "test_mode", "error")}
    receiver.heartbeat()
    future = receiver.pending.get(msg.get("command_id"))
    if future is not None and not future.done():
        if msg["error"] or msg["test_mode"]:
            future.set_exception(HomeAssistantError("Audio command suppressed or rejected by receiver"))
        else:
            future.set_result(None)
    connection.send_result(msg["id"])
    receiver.changed()


def register_audio(hass):
    for handler in (audio_subscribe, audio_status):
        websocket_api.async_register_command(hass, handler)
