"""Doorbell volume for the panel-local KNX bell."""
from homeassistant.components.number import NumberEntity, NumberMode
from homeassistant.const import PERCENTAGE

from .bell_entities import BellSetting
from .settings_entities import PanelSetting, keys
from .const import DOMAIN


async def async_setup_entry(hass, entry, async_add_entities):
    panel = hass.data[DOMAIN][entry.entry_id]
    async_add_entities([BellVolume(panel)] + [SettingNumber(panel, key) for key in keys("number")])


class BellVolume(BellSetting, NumberEntity):
    _attr_name = "Doorbell volume"
    _attr_icon = "mdi:volume-high"
    _attr_native_min_value = 0
    _attr_native_max_value = 100
    _attr_native_step = 5
    _attr_native_unit_of_measurement = PERCENTAGE
    _attr_mode = NumberMode.SLIDER

    def __init__(self, panel):
        super().__init__(panel, "volume")

    @property
    def native_value(self):
        volume = (self.bell.desired or {}).get("volume")
        return None if volume is None else round(volume * 100)

    async def async_set_native_value(self, value):
        await self._apply(volume=round(value) / 100)


class SettingNumber(PanelSetting, NumberEntity):
    def __init__(self, panel, key):
        super().__init__(panel, key)
        low, high, step, unit = self.spec
        self._attr_native_min_value, self._attr_native_max_value, self._attr_native_step = low, high, step
        self._attr_native_unit_of_measurement = unit
        self._attr_mode = NumberMode.SLIDER if unit == "%" else NumberMode.BOX

    @property
    def native_value(self):
        return self.current

    async def async_set_native_value(self, value):
        self.set(int(value))
