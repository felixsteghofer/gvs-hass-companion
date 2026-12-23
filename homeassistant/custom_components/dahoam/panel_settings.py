"""Panel-local settings mirrored as Home Assistant configuration entities.

The panel app owns these settings. It reports them with ``dahoam/settings/sync``
(about every 30 s, right after a local change, and after applying HA's request) and
receives the changes HA wants applied. HA keeps the reported values in memory, so the
entities are unavailable while the panel is offline. Only a fixed set of keys is
accepted in either direction; values are validated here and again by the panel's own
settings validators. Sessions that never synced settings (older apps) are never sent
the ``settings`` event, which those apps would reject.
"""
import asyncio
import logging
import uuid
import time

import probatio as vol
from homeassistant.components import websocket_api
from homeassistant.core import callback
from homeassistant.helpers.dispatcher import async_dispatcher_send

from .const import DOMAIN
from .sip import sip_result

_LOGGER = logging.getLogger(__name__)
FRESH = 90  # seconds without a report before the mirrored values count as stale
MAX_MISSES = 3  # reports that still disagree before HA drops a pending change

TIMEOUTS = {0: "Never", 30: "30 seconds", 60: "1 minute", 120: "2 minutes", 300: "5 minutes",
            600: "10 minutes", 1800: "30 minutes", 3600: "1 hour"}
SENSITIVITY = {"low": "Low", "normal": "Normal", "high": "High"}
UI_SCALES = {100: "100 %", 115: "115 %", 125: "125 % (default)", 140: "140 %"}

# These booleans use the same panel sync but are edited only on the Calendar tab.
HOLIDAYS = ("christmas", "new_year_eve", "new_year", "easter")
HOLIDAY_KEYS = {f"display.holiday_{name}" for name in HOLIDAYS}

# key: (platform, name, icon, spec). spec: switch -> None; number -> (min, max, step, unit);
# select -> {value: label}.
SETTINGS = {
    "display.screensaver": ("switch", "Presence screensaver", "mdi:calendar-clock", None),
    "display.timeout_seconds": ("select", "Screen timeout", "mdi:timer-outline", TIMEOUTS),
    "display.wake_on_approach": ("switch", "Wake on approach", "mdi:motion-sensor", None),
    "display.sensitivity": ("select", "Approach sensitivity", "mdi:signal-distance-variant", SENSITIVITY),
    "appearance.dark_mode": ("switch", "Dark theme", "mdi:theme-light-dark", None),
    "appearance.ui_scale": ("select", "Control size", "mdi:magnify-plus-outline", UI_SCALES),
    "rotary.reverse": ("switch", "Reverse rotary direction", "mdi:rotate-left", None),
    "rotary.counts_per_step": ("select", "Rotary counts per step", "mdi:knob", {1: "1", 2: "2", 4: "4", 8: "8"}),
    "rotary.step_multiplier": ("select", "Rotary step size", "mdi:knob", {1: "1×", 2: "2×", 5: "5×"}),
    "lighting.indicators": ("switch", "Default button lighting", "mdi:gesture-tap-button", None),
    "lighting.ambient": ("switch", "Default ambient ring lighting", "mdi:circle-outline", None),
    "lighting.follow_state": ("switch", "Button lights show device state", "mdi:list-status", None),
    "lighting.night": ("switch", "Night dimming", "mdi:weather-night", None),
    "lighting.brightness": ("number", "LED brightness", "mdi:brightness-6", (0, 100, 1, "%")),
    "lighting.night_brightness": ("number", "LED night brightness", "mdi:brightness-4", (0, 100, 1, "%")),
    "lighting.standby_brightness": ("number", "LED standby brightness", "mdi:brightness-3", (0, 100, 1, "%")),
    "lighting.night_start": ("number", "Night dimming starts", "mdi:clock-start", (0, 23, 1, "h")),
    "lighting.night_end": ("number", "Night dimming ends", "mdi:clock-end", (0, 23, 1, "h")),
}


def settings_signal(entry_id):
    return f"dahoam_settings_{entry_id}"


def valid(key, value):
    """True if ``value`` is acceptable for ``key`` (the panel validates again)."""
    if key in HOLIDAY_KEYS:
        return isinstance(value, bool)
    if key not in SETTINGS:
        return False
    platform, _, _, spec = SETTINGS[key]
    if platform == "switch":
        return isinstance(value, bool)
    if isinstance(value, bool):
        return False
    if platform == "number":
        low, high, _, _ = spec
        return isinstance(value, (int, float)) and value == int(value) and low <= value <= high
    if key == "display.timeout_seconds":
        # The panel accepts 0 or 15–3600 s; values set on the panel itself may not be in the list.
        return isinstance(value, int) and (value == 0 or 15 <= value <= 3600)
    return value in spec


class PanelSettings:
    """Reported panel values plus changes HA asked for, for one panel profile."""

    def __init__(self, hass, panel):
        self.hass, self.panel = hass, panel
        self.reported = {}
        self.pending = {}
        self.misses = {}
        self.seen = 0.0
        self.sip_supported = False
        self.sip_pending = self.sip_editor = None
        self.preview_supported = False
        self.holiday_preview_supported = False
        self.preview_request = None
        self.session = None  # (connection, subscription id) of the app that last synced

    @property
    def available(self):
        return bool(self.reported) and time.monotonic() - self.seen < FRESH and self.panel.connected

    def value(self, key):
        return self.pending.get(key, self.reported.get(key))

    @callback
    def changed(self):
        async_dispatcher_send(self.hass, settings_signal(self.panel.entry.entry_id))

    @callback
    def report(self, connection, subscription, values, *, preview=False):
        """Store reported values; settle or retire pending changes; return what HA still wants."""
        clean = {k: v for k, v in values.items() if k in SETTINGS or k in HOLIDAY_KEYS}
        self.reported = clean
        self.seen = time.monotonic()
        if self.session != (connection, subscription):
            self.sip_editor = None
        self.session = (connection, subscription)
        self.preview_supported = preview
        for key in list(self.pending):
            if clean.get(key) == self.pending[key]:
                self.pending.pop(key)
                self.misses.pop(key, None)
            else:
                self.misses[key] = self.misses.get(key, 0) + 1
                if self.misses[key] > MAX_MISSES:
                    _LOGGER.warning("Panel %s did not apply %s; keeping its own value", self.panel.entry.title, key)
                    self.pending.pop(key)
                    self.misses.pop(key)
        self.changed()
        return dict(self.pending)

    @callback
    def request(self, key, value):
        """Queue a change from an HA entity and ask the panel to sync now."""
        if not valid(key, value):
            raise ValueError(f"Invalid value for {key}")
        if not self.available:
            raise ValueError("The panel is not connected")
        self.pending[key] = value
        self.misses.pop(key, None)
        self.changed()
        self.nudge()

    @callback
    def nudge(self):
        connection, subscription = self.session or (None, None)
        if connection is None or subscription not in getattr(connection, "subscriptions", {}):
            return
        try:
            connection.send_event(subscription, {"kind": "settings"})
        except Exception:  # A closing socket must never break the entity call.
            self.session = None

    async def preview_birthday(self, rule):
        await self._preview("birthday", name=rule["name"].split()[0], theme=rule["theme"])

    async def preview_holiday(self, holiday):
        if holiday not in HOLIDAYS:
            raise ValueError("Choose a holiday animation.")
        await self._preview("holiday", holiday=holiday)

    async def _preview(self, kind, **payload):
        """One live request. Never queue a greeting for a later connection."""
        connection, subscription = self.session or (None, None)
        if not self.available or connection is None or subscription not in connection.subscriptions:
            raise ValueError("Panel offline. Open the panel app and try again.")
        if not self.panel.permits(connection.user):
            raise ValueError("The panel account no longer has access.")
        supported = self.holiday_preview_supported if kind == "holiday" else self.preview_supported
        if not supported:
            raise ValueError(f"Update the panel app to use {kind} previews.")
        if self.preview_request:
            raise ValueError("The panel is still responding to a preview request.")
        request = uuid.uuid4().hex
        result = asyncio.get_running_loop().create_future()
        self.preview_request = (connection, subscription, request, result)
        try:
            try:
                connection.send_event(subscription, {"kind": f"{kind}_preview", "request": request,
                    "profile_id": self.panel.entry.entry_id, **payload})
            except Exception:
                raise ValueError("The panel disconnected. Try again when it reconnects.") from None
            if not await asyncio.wait_for(result, 5):
                raise ValueError("Panel busy. Return to the dashboard and try again.")
        except TimeoutError:
            raise ValueError("The panel did not confirm the preview. Check its connection.") from None
        finally:
            self.preview_request = None

    @callback
    def disconnect(self):
        self.session = self.sip_editor = None
        self.changed()


@websocket_api.websocket_command({vol.Required("type"): "dahoam/settings/sync", vol.Required("profile_id"): str,
                                  vol.Required("subscription"): int, vol.Required("values"): dict})
@callback
def settings_sync(hass, connection, msg):
    panel = hass.data.get(DOMAIN, {}).get(msg["profile_id"])
    if panel is None or not panel.permits(connection.user):
        connection.send_error(msg["id"], "profile_unavailable", "Panel profile is unavailable for this user")
        return
    if msg["subscription"] not in connection.subscriptions:
        connection.send_error(msg["id"], "invalid_subscription", "An active profile subscription is required")
        return
    values = {k: v for k, v in msg["values"].items() if valid(k, v)}
    # Older integrations ignore unrecognised values. Never mirror this capability as a setting.
    panel.settings.holiday_preview_supported = msg["values"].get("holiday_preview") is True
    panel.settings.sip_supported = msg["values"].get("sip_editor") is True
    desired = panel.settings.report(connection, msg["subscription"], values,
                                    preview=msg["values"].get("birthday_preview") is True)
    connection.send_result(msg["id"], {"desired": desired})


@websocket_api.websocket_command({vol.Required("type"): "dahoam/birthday/result", vol.Required("profile_id"): str,
                                  vol.Required("subscription"): int, vol.Required("request"): str, vol.Required("shown"): bool})
@callback
def birthday_result(hass, connection, msg):
    """Both preview types acknowledge the same request ID on the original result channel."""
    panel = hass.data.get(DOMAIN, {}).get(msg["profile_id"])
    pending = panel.settings.preview_request if panel and panel.permits(connection.user) else None
    if (pending and pending[:3] == (connection, msg["subscription"], msg["request"])
            and panel.settings.session == pending[:2] and msg["subscription"] in connection.subscriptions
            and not pending[3].done()):
        pending[3].set_result(msg["shown"])
    connection.send_result(msg["id"], {})


def register_settings(hass):
    websocket_api.async_register_command(hass, settings_sync)
    websocket_api.async_register_command(hass, birthday_result)
    websocket_api.async_register_command(hass, sip_result)
