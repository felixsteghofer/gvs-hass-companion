"""Authenticated, leased LED output receiver; commands are never replayed."""
import asyncio
import math

import probatio as vol
from homeassistant.components import websocket_api
from homeassistant.core import callback
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.dispatcher import async_dispatcher_send
from homeassistant.helpers.event import async_call_later

from .const import DOMAIN

LIGHT_IDS = tuple(f"button_{n}" for n in range(1, 5)) + ("ambient",) + tuple(f"pixel_{n}" for n in range(1, 31))
EFFECTS = ("off", "Panel default", "Breathing", "Twinkle", "Color cycle", "Rainbow", "White gradient")


def leds_signal(profile_id):
    return f"{DOMAIN}_leds_{profile_id}"


def strict_int(value):
    if type(value) is not int:
        raise vol.Invalid("Expected an integer")
    return value


def channel(value):
    value = strict_int(value)
    if not 0 <= value <= 255:
        raise vol.Invalid("Expected 0..255")
    return value


def rgb(value):
    if not isinstance(value, (list, tuple)) or len(value) != 3:
        raise vol.Invalid("Expected three RGB channels")
    return [channel(item) for item in value]


def transition(value):
    if type(value) not in (int, float) or not math.isfinite(value) or not 0 <= value <= 300:
        raise vol.Invalid("Transition must be finite seconds between zero and 300")
    return float(value)


LIGHT_SCHEMA = vol.Schema({
    vol.Required("light_id"): vol.In(LIGHT_IDS),
    vol.Required("on"): vol.Any(bool, None),
    vol.Required("brightness"): channel,
    vol.Required("rgb"): rgb,
    vol.Required("effect"): vol.In(EFFECTS),
    vol.Required("applied"): bool,
    vol.Optional("mixed", default=False): bool,
})


def lights(value):
    if not isinstance(value, list) or len(value) != len(LIGHT_IDS):
        raise vol.Invalid("Expected all 35 LED outputs")
    rows = [LIGHT_SCHEMA(item) for item in value]
    if {row["light_id"] for row in rows} != set(LIGHT_IDS):
        raise vol.Invalid("LED outputs must occur exactly once")
    return rows


STATUS_SCHEMA = vol.Schema({
    vol.Required("profile_id"): str,
    vol.Required("subscription"): strict_int,
    vol.Required("ready"): bool,
    vol.Required("test_mode"): bool,
    vol.Required("error"): bool,
    vol.Required("lights"): lights,
    vol.Optional("command_id"): vol.All(strict_int, vol.Range(min=1)),
    vol.Optional("command_error", default=False): bool,
})


class LedReceiver:
    def __init__(self, hass, panel):
        self.hass, self.panel = hass, panel
        self.connection = self.subscription = self.user = None
        self.state = {}
        self.lights = {}
        self.pending = {}
        self.sequence = 0
        self.expiry = None

    @property
    def available(self):
        return (self.connection is not None and self.panel.permits(self.user)
                and self.state.get("ready", False) and not self.state.get("test_mode", True)
                and not self.state.get("error", True))

    @callback
    def changed(self):
        async_dispatcher_send(self.hass, leds_signal(self.panel.entry.entry_id))

    @callback
    def disconnect(self):
        if self.expiry:
            self.expiry()
            self.expiry = None
        self.connection = self.subscription = self.user = None
        self.state = {}
        self.lights = {}
        for future in self.pending.values():
            if not future.done():
                future.set_exception(HomeAssistantError("LED receiver disconnected"))
        self.pending.clear()
        self.changed()

    @callback
    def heartbeat(self):
        if self.expiry:
            self.expiry()
        self.expiry = async_call_later(self.hass, 45, callback(lambda _: self.disconnect()))

    async def command(self, light_id, action, **data):
        try:
            if light_id not in LIGHT_IDS or action not in ("turn_on", "turn_off", "restore"):
                raise vol.Invalid("Invalid LED command")
            validators = {"rgb": rgb, "brightness": channel, "transition": transition,
                          "effect": vol.In(EFFECTS)}
            data = {key: validators[key](value) for key, value in data.items()}
        except (vol.Invalid, KeyError) as error:
            raise HomeAssistantError("Invalid LED command options") from error
        if not self.available:
            raise HomeAssistantError("LED receiver unavailable or in interaction-test mode")
        # No queue: stale commands cannot be retained behind a long fade or reconnect.
        if self.pending:
            raise HomeAssistantError("LED receiver busy")
        self.sequence += 1
        command_id = self.sequence
        future = self.hass.loop.create_future()
        self.pending[command_id] = future
        try:
            self.connection.send_event(self.subscription, {
                "kind": "led_command", "command_id": command_id,
                "light_id": light_id, "action": action, **data,
            })
            async with asyncio.timeout(10):
                await future
        except TimeoutError as error:
            raise HomeAssistantError("LED command not acknowledged; no retry") from error
        finally:
            self.pending.pop(command_id, None)


def receiver_for(hass, connection, msg):
    panel = hass.data.get(DOMAIN, {}).get(msg["profile_id"])
    if panel is None or not panel.permits(connection.user):
        connection.send_error(msg["id"], "profile_unavailable", "LED profile unavailable")
        return None
    return panel.leds


@websocket_api.websocket_command({vol.Required("type"): "dahoam/leds/subscribe",
    vol.Required("profile_id"): str, vol.Required("protocol"): 1})
@callback
def leds_subscribe(hass, connection, msg):
    receiver = receiver_for(hass, connection, msg)
    if receiver is None:
        return
    if receiver.connection is not None:
        connection.send_error(msg["id"], "receiver_busy", "Profile already has an LED receiver")
        return
    receiver.connection, receiver.subscription, receiver.user = connection, msg["id"], connection.user
    receiver.heartbeat()

    @callback
    def cancel():
        if receiver.connection is connection and receiver.subscription == msg["id"]:
            receiver.disconnect()
    connection.subscriptions[msg["id"]] = cancel
    connection.send_result(msg["id"])


@websocket_api.websocket_command({vol.Required("type"): "dahoam/leds/status", **STATUS_SCHEMA.schema})
@callback
def leds_status(hass, connection, msg):
    receiver = receiver_for(hass, connection, msg)
    if receiver is None:
        return
    if receiver.connection is not connection or receiver.subscription != msg["subscription"]:
        connection.send_error(msg["id"], "receiver_unavailable", "LED receiver session changed")
        return
    try:
        status = STATUS_SCHEMA({key: value for key, value in msg.items() if key not in ("id", "type")})
    except vol.Invalid:
        connection.send_error(msg["id"], "invalid_status", "Invalid LED status")
        return
    receiver.state = {key: status[key] for key in ("ready", "test_mode", "error")}
    receiver.lights = {row["light_id"]: row for row in status["lights"]}
    receiver.heartbeat()
    future = receiver.pending.get(status.get("command_id"))
    if future is not None and not future.done():
        if not receiver.available or status["command_error"]:
            future.set_exception(HomeAssistantError("LED command suppressed or rejected by receiver"))
        else:
            future.set_result(None)
    connection.send_result(msg["id"])
    receiver.changed()


def register_leds(hass):
    for handler in (leds_subscribe, leds_status):
        websocket_api.async_register_command(hass, handler)
