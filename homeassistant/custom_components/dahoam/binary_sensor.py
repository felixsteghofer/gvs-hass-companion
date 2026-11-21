"""Panel connectivity: whether the APK currently holds this profile's stream."""
from homeassistant.components.binary_sensor import BinarySensorDeviceClass, BinarySensorEntity
from homeassistant.const import EntityCategory
from homeassistant.helpers.dispatcher import async_dispatcher_connect

from .const import DOMAIN, connectivity_signal, panel_device_info


async def async_setup_entry(hass, entry, async_add_entities):
    async_add_entities([PanelConnected(hass.data[DOMAIN][entry.entry_id])])


class PanelConnected(BinarySensorEntity):
    _attr_has_entity_name = True
    _attr_name = "Connected"
    _attr_should_poll = False
    _attr_device_class = BinarySensorDeviceClass.CONNECTIVITY
    _attr_entity_category = EntityCategory.DIAGNOSTIC

    def __init__(self, panel):
        self.panel = panel
        self._attr_unique_id = f"{panel.entry.entry_id}_connected"
        self._attr_device_info = panel_device_info(panel)

    async def async_added_to_hass(self):
        self.async_on_remove(async_dispatcher_connect(
            self.hass, connectivity_signal(self.panel.entry.entry_id), self.async_write_ha_state))

    @property
    def is_on(self):
        return self.panel.connected
