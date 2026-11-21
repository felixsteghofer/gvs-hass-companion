"""Render the GVS Hass Companion icon for Home Assistant and the panel app.

    .local/companion/venv/bin/python tools/brand_icon.py

Concept "Panel": the S7's wide 2:1 screen showing a connected house, with the
rotary dial and its LED ring beside it, on Home Assistant blue. One drawing
feeds both outputs:

- HA brand images: custom_components/dahoam/brand/icon.png (256) and icon@2x.png (512)
- Android adaptive launcher icon: HA-blue background colour plus the panel as a
  foreground layer per density (108 dp), kept inside the 66 dp safe zone so any
  launcher mask (circle, squircle, rounded square) leaves it whole
"""
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
BRAND = ROOT / 'homeassistant/custom_components/dahoam/brand'
RES = ROOT / 'apps/dahoam-native/res'

HA = (24, 188, 242, 255)       # Home Assistant blue (also the launcher background)
CYAN = (0, 159, 199, 255)      # panel app accent (LED ring)
WHITE = (255, 255, 255, 255)
BODY = (34, 44, 54, 255)       # panel housing
GLASS = (12, 22, 31, 255)      # screen
KNOB = (70, 84, 98, 255)
DENSITIES = {'mdpi': 1, 'hdpi': 1.5, 'xhdpi': 2, 'xxhdpi': 3, 'xxxhdpi': 4}


class Pen:
    """Draws on a 24-unit icon grid: px = offset + unit * value."""

    def __init__(self, image, unit, offset=(0, 0)):
        self.d, self.u, self.ox, self.oy = ImageDraw.Draw(image), unit, *offset

    def pt(self, x, y):
        return self.ox + x * self.u, self.oy + y * self.u

    def box(self, x0, y0, x1, y1):
        return [*self.pt(x0, y0), *self.pt(x1, y1)]

    def stroke(self, pts, width, fill):
        p = [self.pt(x, y) for x, y in pts]
        self.d.line(p, fill=fill, width=round(width * self.u), joint='curve')
        r = width * self.u / 2
        for x, y in (p[0], p[-1]):
            self.d.ellipse([x - r, y - r, x + r, y + r], fill=fill)

    def dot(self, x, y, r, fill):
        self.d.ellipse(self.box(x - r, y - r, x + r, y + r), fill=fill)


def connected_house(pen, ox, oy, s, col, w):
    """House outline with a small node tree inside, on a 16-unit sub-grid."""
    at = lambda pts: [(ox + x * s, oy + y * s) for x, y in pts]
    pen.stroke(at([(1, 9), (8, 2), (15, 9)]), w, col)
    pen.stroke(at([(2.6, 7.8), (2.6, 15), (13.4, 15), (13.4, 7.8)]), w, col)
    pen.stroke(at([(8, 15), (8, 9)]), w * .8, col)
    pen.stroke(at([(8, 12.2), (5.5, 10.2)]), w * .8, col)
    pen.stroke(at([(8, 11), (10.5, 9)]), w * .8, col)
    for x, y in at([(8, 8.6), (5.3, 10), (10.7, 8.8)]):
        pen.dot(x, y, .85, col)


def panel(pen):
    """The S7 front. Spans x 1.6–22.4 and y 6.2–17.8, centred on (12, 12)."""
    u = pen.u
    pen.d.rounded_rectangle(pen.box(1.6, 6.2, 22.4, 17.8), radius=2.2 * u, fill=BODY)
    pen.d.rounded_rectangle(pen.box(2.8, 7.4, 15.4, 16.6), radius=1.1 * u, fill=GLASS)  # 2:1 screen
    connected_house(pen, 5.1, 7.7, .52, HA, 1.0)
    pen.d.arc(pen.box(16.6, 9.6, 21.4, 14.4), 0, 360, fill=CYAN, width=round(.7 * u))  # LED ring
    pen.dot(19, 12, 1.6, KNOB)                                                        # dial


def brand_icon(size, n=2048):
    """HA brand image: panel on a rounded HA-blue tile (fixed 2048 px supersampling)."""
    img = Image.new('RGBA', (n, n), (0, 0, 0, 0))
    pen = Pen(img, n / 24)
    pen.d.rounded_rectangle(pen.box(0, 0, 24, 24), radius=5.2 * pen.u, fill=HA)
    panel(pen)
    return img.resize((size, size), Image.LANCZOS)


def launcher_foreground(size, k=8):
    """Adaptive icon foreground: transparent 108 dp layer, panel within the 66 dp circle."""
    n = size * k
    img = Image.new('RGBA', (n, n), (0, 0, 0, 0))
    # Panel diagonal (20.8 x 11.6 grid units) fits the safe circle (66 of 108).
    unit = n * (66 / 108) / (20.8 ** 2 + 11.6 ** 2) ** .5
    panel(Pen(img, unit, (n / 2 - 12 * unit, n / 2 - 12 * unit)))
    return img.resize((size, size), Image.LANCZOS)


def main():
    BRAND.mkdir(parents=True, exist_ok=True)
    brand_icon(256).save(BRAND / 'icon.png', optimize=True)
    brand_icon(512).save(BRAND / 'icon@2x.png', optimize=True)
    for name, scale in DENSITIES.items():
        folder = RES / f'mipmap-{name}'
        folder.mkdir(parents=True, exist_ok=True)
        launcher_foreground(round(108 * scale)).save(folder / 'ic_launcher_foreground.png', optimize=True)


if __name__ == '__main__':
    main()
