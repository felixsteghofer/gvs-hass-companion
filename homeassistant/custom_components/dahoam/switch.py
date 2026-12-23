"""Doorbell sound on/off for the panel-local KNX bell."""
from homeassistant.components.switch import SwitchEntity

from homeassistant.helpers import entity_registry as er

from .panel_settings import HOLIDAY_KEYS
from .bell_entities import BellSetting
from .settings_entities import PanelSetting, keys
from .const import DOMAIN


async def async_setup_entry(hass, entry, async_add_entities):
    # Retire only the four 0.1.90 entities, including any renamed by the user.
    # Their values remain on the panel and sync through the Calendar editor.
    registry = er.async_get(hass)
    for key in HOLIDAY_KEYS:
        unique_id = f"{entry.entry_id}_setting_{key.replace('.', '_')}"
        entity_id = registry.async_get_entity_id("switch", DOMAIN, unique_id)
        if entity_id:
            registry.async_remove(entity_id)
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
