"""Committed HA brand and Android launcher icons are what tools/brand_icon.py draws."""
from pathlib import Path
import sys

from PIL import Image, ImageChops

sys.path.insert(0, str(Path(__file__).resolve().parent))
import brand_icon  # noqa: E402


def same(rendered, path):
    with Image.open(path) as stored:
        return stored.size == rendered.size and ImageChops.difference(stored.convert('RGBA'), rendered).getbbox() is None


def test_brand_images_match_generator():
    assert same(brand_icon.brand_icon(256), brand_icon.BRAND / 'icon.png')
    assert same(brand_icon.brand_icon(512), brand_icon.BRAND / 'icon@2x.png')


def test_launcher_foregrounds_match_generator_per_density():
    for name, scale in brand_icon.DENSITIES.items():
        assert same(brand_icon.launcher_foreground(round(108 * scale)),
                    brand_icon.RES / f'mipmap-{name}' / 'ic_launcher_foreground.png')


def test_app_declares_the_adaptive_icon():
    manifest = (brand_icon.RES.parent / 'AndroidManifest.xml').read_text()
    assert 'android:icon="@mipmap/ic_launcher"' in manifest and 'android:roundIcon="@mipmap/ic_launcher"' in manifest
    adaptive = (brand_icon.RES / 'mipmap-anydpi-v26/ic_launcher.xml').read_text()
    assert '@color/ic_launcher_background' in adaptive and '@mipmap/ic_launcher_foreground' in adaptive
    assert '#18BCF2' in (brand_icon.RES / 'values/launcher.xml').read_text()
