"""Configuration entities for panel-local settings (see panel_settings)."""
from homeassistant.const import EntityCategory
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.dispatcher import async_dispatcher_connect

from .const import connectivity_signal, panel_device_info
from .panel_settings import SETTINGS, settings_signal


def keys(platform):
    return [key for key, (kind, *_rest) in SETTINGS.items() if kind == platform]


class PanelSetting:
    """Shows the panel's value (or the change HA is waiting for); unavailable while offline."""
    _attr_has_entity_name = True
    _attr_should_poll = False
    _attr_entity_category = EntityCategory.CONFIG

    def __init__(self, panel, key):
        self.panel, self.key = panel, key
        _, name, icon, self.spec = SETTINGS[key]
        self._attr_name, self._attr_icon = name, icon
        self._attr_unique_id = f"{panel.entry.entry_id}_setting_{key.replace('.', '_')}"
        self._attr_device_info = panel_device_info(panel)

    async def async_added_to_hass(self):
        for signal in (settings_signal(self.panel.entry.entry_id), connectivity_signal(self.panel.entry.entry_id)):
            self.async_on_remove(async_dispatcher_connect(self.hass, signal, self.async_write_ha_state))

    @property
    def available(self):
        return self.panel.settings.available and self.key in self.panel.settings.reported

    @property
    def extra_state_attributes(self):
        return {"pending": self.key in self.panel.settings.pending}

    @property
    def current(self):
        return self.panel.settings.value(self.key)

    def set(self, value):
        try:
            self.panel.settings.request(self.key, value)
        except ValueError as error:
            raise HomeAssistantError(str(error)) from None
