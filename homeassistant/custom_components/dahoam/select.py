"""Choice-type panel settings (screen timeout, approach sensitivity, rotary steps)."""
from homeassistant.components.select import SelectEntity

from .const import DOMAIN
from .settings_entities import PanelSetting, keys


async def async_setup_entry(hass, entry, async_add_entities):
    panel = hass.data[DOMAIN][entry.entry_id]
    async_add_entities([SettingSelect(panel, key) for key in keys("select")])


class SettingSelect(PanelSetting, SelectEntity):
    """Options are labels; a value set on the panel outside the list is shown as its own option."""

    def label(self, value):
        if value in self.spec:
            return self.spec[value]
        return f"{value} seconds" if self.key == "display.timeout_seconds" else str(value)

    @property
    def options(self):
        labels = list(self.spec.values())
        current = self.current
        if current is not None and current not in self.spec:
            labels.append(self.label(current))
        return labels

    @property
    def current_option(self):
        current = self.current
        return None if current is None else self.label(current)

    async def async_select_option(self, option):
        value = next((v for v, label in self.spec.items() if label == option), None)
        if value is None:
            current = self.current
            if current is not None and option == self.label(current):
                return  # Re-selecting the panel's own custom value changes nothing.
        self.set(value)
