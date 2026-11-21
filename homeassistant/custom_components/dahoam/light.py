"""Panel RGB button indicators and rotary ambient pixels."""
from homeassistant.components.light import ColorMode, LightEntity, LightEntityFeature
from homeassistant.helpers.dispatcher import async_dispatcher_connect

from .const import DOMAIN, panel_device_info
from .leds import EFFECTS, LIGHT_IDS, leds_signal

# Front view of the rotary extension in the GVS manual, section 3.2.3.
BUTTON_LIGHT_NAMES = {
    "button_1": "Button top",
    "button_2": "Button right",
    "button_3": "Button bottom",
    "button_4": "Button left",
}


async def async_setup_entry(hass, entry, async_add_entities):
    panel = hass.data[DOMAIN][entry.entry_id]
    async_add_entities([PanelLight(panel, light_id) for light_id in LIGHT_IDS])


class PanelLight(LightEntity):
    _attr_should_poll = False
    _attr_has_entity_name = True
    _attr_color_mode = ColorMode.RGB
    _attr_supported_color_modes = {ColorMode.RGB}
    _attr_supported_features = LightEntityFeature.TRANSITION | LightEntityFeature.EFFECT
    _attr_effect_list = list(EFFECTS)

    def __init__(self, panel, light_id):
        self.receiver = panel.leds
        self.light_id = light_id
        self._attr_unique_id = f"{panel.entry.entry_id}_led_{light_id}"
        if light_id == "ambient":
            self._attr_name = "Ambient"
        elif light_id in BUTTON_LIGHT_NAMES:
            self._attr_name = BUTTON_LIGHT_NAMES[light_id]
        else:
            self._attr_name = f"Ambient pixel {light_id[6:]}"
        self._attr_entity_registry_enabled_default = not light_id.startswith("pixel_")
        self._attr_device_info = panel_device_info(panel)

    async def async_added_to_hass(self):
        await super().async_added_to_hass()
        self.async_on_remove(async_dispatcher_connect(
            self.hass, leds_signal(self.receiver.panel.entry.entry_id), self.async_write_ha_state))

    @property
    def output(self):
        return self.receiver.lights.get(self.light_id, {})

    @property
    def available(self):
        return self.receiver.available and bool(self.output)

    @property
    def is_on(self):
        return self.output.get("on") if self.output.get("applied") else None

    @property
    def brightness(self):
        return self.output.get("brightness") if self.output.get("applied") else None

    @property
    def rgb_color(self):
        value = self.output.get("rgb") if self.output.get("applied") else None
        return tuple(value) if value is not None else None

    @property
    def effect(self):
        return self.output.get("effect")

    @property
    def extra_state_attributes(self):
        return {"mixed": self.output.get("mixed", False), "state_source": "last_acknowledged_output", "output_applied": self.output.get("applied", False),
                "interaction_test": self.receiver.state.get("test_mode"),
                "output_error": self.receiver.state.get("error", False)}

    async def async_turn_on(self, **kwargs):
        data = {key: kwargs[key] for key in ("brightness", "transition", "effect") if key in kwargs}
        if "rgb_color" in kwargs:
            data["rgb"] = kwargs["rgb_color"]
        if data.get("effect") == "Panel default":
            await self.receiver.command(self.light_id, "restore")
        else:
            await self.receiver.command(self.light_id, "turn_on", **data)

    async def async_turn_off(self, **kwargs):
        data = {"transition": kwargs["transition"]} if "transition" in kwargs else {}
        await self.receiver.command(self.light_id, "turn_off", **data)
