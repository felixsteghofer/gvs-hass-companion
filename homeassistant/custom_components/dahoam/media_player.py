"""The panel app’s native audio output, controlled through its outbound HA socket."""
import math

from homeassistant.components import media_source
from homeassistant.components.media_player import (
    MediaPlayerEntity, MediaPlayerEntityFeature, MediaPlayerDeviceClass,
    MediaPlayerState, MediaType, async_process_play_media_url,
)
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.dispatcher import async_dispatcher_connect

from .audio import audio_signal, audio_url
from .const import DOMAIN, panel_device_info


async def async_setup_entry(hass, entry, async_add_entities):
    async_add_entities([PanelAudio(hass.data[DOMAIN][entry.entry_id])])


class PanelAudio(MediaPlayerEntity):
    _attr_should_poll = False
    _attr_has_entity_name = True
    _attr_name = "Audio"
    _attr_device_class = MediaPlayerDeviceClass.SPEAKER
    _attr_supported_features = (
        MediaPlayerEntityFeature.PLAY_MEDIA | MediaPlayerEntityFeature.PLAY
        | MediaPlayerEntityFeature.PAUSE | MediaPlayerEntityFeature.STOP
        | MediaPlayerEntityFeature.VOLUME_SET | MediaPlayerEntityFeature.VOLUME_MUTE
        | MediaPlayerEntityFeature.BROWSE_MEDIA
    )

    def __init__(self, panel):
        self.receiver = panel.audio
        self._attr_unique_id = f"{panel.entry.entry_id}_audio"
        self._attr_device_info = panel_device_info(panel)

    async def async_added_to_hass(self):
        await super().async_added_to_hass()
        self.async_on_remove(async_dispatcher_connect(
            self.hass, audio_signal(self.receiver.panel.entry.entry_id), self.async_write_ha_state))

    @property
    def available(self):
        return self.receiver.available and bool(self.receiver.state)

    @property
    def state(self):
        return self.receiver.state.get("state", MediaPlayerState.IDLE)

    @property
    def volume_level(self):
        return self.receiver.state.get("volume")

    @property
    def is_volume_muted(self):
        return self.receiver.state.get("muted")

    @property
    def extra_state_attributes(self):
        return {"interaction_test": self.receiver.state.get("test_mode"),
                "playback_error": self.receiver.state.get("error", False)}

    async def async_play_media(self, media_type, media_id, **kwargs):
        if kwargs.get("announce") or kwargs.get("enqueue") not in (None, "replace"):
            raise HomeAssistantError("Announcements and queues are not supported yet")
        if media_source.is_media_source_id(media_id):
            item = await media_source.async_resolve_media(self.hass, media_id, self.entity_id)
            media_id, media_type = item.url, item.mime_type
        if media_type not in (MediaType.MUSIC, MediaType.URL) and not str(media_type).startswith("audio/"):
            raise HomeAssistantError("Only audio is supported")
        media_id = async_process_play_media_url(self.hass, media_id)
        if not audio_url(media_id):
            raise HomeAssistantError("Audio requires an HTTP(S) URL without embedded credentials")
        await self.receiver.command("play_media", url=media_id)

    async def async_media_play(self):
        await self.receiver.command("play")

    async def async_media_pause(self):
        await self.receiver.command("pause")

    async def async_media_stop(self):
        await self.receiver.command("stop")

    async def async_set_volume_level(self, volume):
        if not isinstance(volume, (int, float)) or not math.isfinite(volume) or not 0 <= volume <= 1:
            raise HomeAssistantError("Volume must be between zero and one")
        await self.receiver.command("volume", volume=volume)

    async def async_mute_volume(self, mute):
        await self.receiver.command("mute", muted=mute)

    async def async_browse_media(self, media_content_type=None, media_content_id=None):
        return await media_source.async_browse_media(
            self.hass, media_content_id,
            content_filter=lambda item: item.media_content_type.startswith("audio/"))
