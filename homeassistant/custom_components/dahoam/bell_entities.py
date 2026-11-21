"""Shared base for the doorbell's HA-side configuration entities."""
from homeassistant.const import EntityCategory
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.dispatcher import async_dispatcher_connect

from .bell import bell_signal
from .const import panel_device_info


class BellSetting:
    """Shows HA's desired value; the panel applies it on its next bell poll."""
    _attr_has_entity_name = True
    _attr_should_poll = False
    _attr_entity_category = EntityCategory.CONFIG

    def __init__(self, panel, key):
        self.bell = panel.bell
        self._attr_unique_id = f"{panel.entry.entry_id}_bell_{key}"
        self._attr_device_info = panel_device_info(panel)

    async def async_added_to_hass(self):
        self.async_on_remove(async_dispatcher_connect(
            self.hass, bell_signal(self.bell.panel.entry.entry_id), self.async_write_ha_state))

    @property
    def available(self):
        return self.bell.desired is not None

    @property
    def extra_state_attributes(self):
        return {"panel_status": self.bell.view()["status"]}

    async def _apply(self, **changes):
        try:
            await self.bell.update_settings(**changes)
        except ValueError as error:  # BellError and WorkspaceError carry user-facing text only.
            raise HomeAssistantError(str(error)) from None
