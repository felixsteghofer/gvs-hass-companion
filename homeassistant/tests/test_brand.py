"""Brand images that HA serves for this custom integration (no CDN, no network)."""
from pathlib import Path

import pytest
from PIL import Image
from homeassistant import loader
from homeassistant.components.brands import _read_brand_file
from homeassistant.core import HomeAssistant

CONFIG = Path(__file__).resolve().parents[1]  # holds custom_components/dahoam
BRAND = CONFIG / "custom_components/dahoam/brand"


def test_brand_images_follow_ha_brand_sizes():
    for name, size in (("icon.png", 256), ("icon@2x.png", 512)):
        with Image.open(BRAND / name) as image:
            assert image.format == "PNG" and image.size == (size, size) and image.mode == "RGBA"


def test_ha_resolves_icons_including_dark_fallback():
    icon = (BRAND / "icon.png").read_bytes()
    assert _read_brand_file(BRAND, "icon.png") == icon
    assert _read_brand_file(BRAND, "dark_icon.png") == icon
    assert _read_brand_file(BRAND, "logo.png") == icon


@pytest.mark.asyncio
async def test_loader_reports_branding(tmp_path):
    hass = HomeAssistant(str(CONFIG))
    loader.async_setup(hass)
    integration = (await loader.async_get_custom_components(hass))["dahoam"]
    assert integration.has_branding
