"""Doorbell sound on/off for the panel-local KNX bell."""
from homeassistant.components.switch import SwitchEntity

from .bell_entities import BellSetting
from .settings_entities import PanelSetting, keys
from .const import DOMAIN


async def async_setup_entry(hass, entry, async_add_entities):
    panel = hass.data[DOMAIN][entry.entry_id]
    async_add_entities([BellEnabled(panel)] + [SettingSwitch(panel, key) for key in keys("switch")])


class BellEnabled(BellSetting, SwitchEntity):
    _attr_name = "Doorbell sound"
    _attr_icon = "mdi:bell-ring"

    def __init__(self, panel):
        super().__init__(panel, "enabled")

    @property
    def is_on(self):
        return bool((self.bell.desired or {}).get("enabled"))

    async def async_turn_on(self, **kwargs):
        await self._apply(enabled=True)

    async def async_turn_off(self, **kwargs):
        await self._apply(enabled=False)


class SettingSwitch(PanelSetting, SwitchEntity):
    @property
    def is_on(self):
        return self.current

    async def async_turn_on(self, **kwargs):
        self.set(True)

    async def async_turn_off(self, **kwargs):
        self.set(False)
