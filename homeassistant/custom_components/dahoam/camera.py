"""Panel camera: live MJPEG demand opens capture; thumbnails never do."""
import asyncio
from pathlib import Path

from aiohttp import web
from homeassistant.components.camera import Camera
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.dispatcher import async_dispatcher_connect

from .const import DOMAIN, panel_device_info
from .cameras import camera_signal

IDLE_IMAGE = Path(__file__).with_name("camera_idle.jpg").read_bytes()


async def async_setup_entry(hass, entry, async_add_entities):
    async_add_entities([PanelCamera(hass.data[DOMAIN][entry.entry_id])])


class PanelCamera(Camera):
    _attr_has_entity_name = True
    _attr_name = "Camera"
    _attr_should_poll = False

    def __init__(self, panel):
        super().__init__()
        self.receiver = panel.camera
        self._attr_unique_id = f"{panel.entry.entry_id}_camera"
        self._attr_device_info = panel_device_info(panel)

    async def async_added_to_hass(self):
        await super().async_added_to_hass()
        self.async_on_remove(async_dispatcher_connect(
            self.hass, camera_signal(self.receiver.panel.entry.entry_id), self.async_write_ha_state))

    @property
    def available(self):
        return self.receiver.available

    @property
    def is_streaming(self):
        return bool(self.receiver.viewers) and self.receiver.state.get("active", False)

    @property
    def extra_state_attributes(self):
        return {"on_demand": True, "viewers": len(self.receiver.viewers),
                "capture_active": self.receiver.state.get("active", False),
                "capture_error": self.receiver.state.get("error", False),
                "interaction_test": self.receiver.state.get("test_mode", True)}

    async def async_camera_image(self, width=None, height=None):
        # HA dashboard polling must never wake the physical sensor.
        return self.receiver.frame or IDLE_IMAGE

    async def handle_async_mjpeg_stream(self, request):
        response = web.StreamResponse(headers={
            "Content-Type": "multipart/x-mixed-replace; boundary=frame",
            "Cache-Control": "no-store", "X-Accel-Buffering": "no",
        })
        try:
            async with self.receiver.viewer():
                stream_id = self.receiver.stream_id
                version = -1
                async with asyncio.timeout(12):
                    version, image = await self.receiver.next_frame(version, stream_id)
                await response.prepare(request)
                first = True
                while True:
                    packet = (b"--frame\r\nContent-Type: image/jpeg\r\nContent-Length: "
                              + str(len(image)).encode() + b"\r\n\r\n" + image + b"\r\n")
                    async with asyncio.timeout(5):
                        await response.write(packet)
                        if first:
                            await response.write(packet)  # Browser MJPEG displays the preceding frame.
                            first = False
                    async with asyncio.timeout(10):
                        version, image = await self.receiver.next_frame(version, stream_id)
        except (HomeAssistantError, TimeoutError, ConnectionError):
            if not response.prepared:
                return web.Response(status=503, text="Panel camera unavailable")
        # Cancellation also unwinds the viewer context and stops the last capture.
        return response
