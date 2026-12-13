"""The app icon (an armchair with a play button), drawn in code so there are no image files to ship.

The shapes are SVG path data on a 1024 grid. The same strings are in design/*.svg and in the
Android app's vector drawables: packaging/make_icons.py writes those files from this module, so
change the icon here and run it.
"""

from __future__ import annotations

import io
import math
import re
from functools import lru_cache

from PIL import Image, ImageDraw

GRID = 1024
WIDTH, HEIGHT = 668, 600  # the chair itself, centred on the grid
NAVY = (7, 27, 53)       # #071B35, the play button and the edges
MINT = (183, 252, 226)   # #B7FCE2, the back cushion
TEAL = (8, 191, 179)     # #08BFB3, the seat, arms and feet

SEAT = (
    "M297 767.57C257.49 759.07 234.92 728.54 225 681C222.94 671.11 222.62 637.28 200 614"
    "C192.49 606.27 178 586.68 178 559C178 514 212.1 473 259 473C300.82 473 334.12 502.34 343 553"
    "C355.02 621.52 372.05 646 450 646H574C651.95 646 668.98 621.52 681 553"
    "C689.88 502.34 723.18 473 765 473C811.9 473 846 514 846 559C846 586.68 831.51 606.27 824 614"
    "C801.38 637.28 801.06 671.11 799 681C789.08 728.54 766.51 759.07 727 767.57"
    "V787A25 25 0 0 1 702 812H676A25 25 0 0 1 651 787V770H373V787A25 25 0 0 1 348 812H322A25 25 0 0 1 297 787Z"
)
# The cushion sits in the seat with an even gap around it: 23 units normally...
CUSHION = (
    "M512 212C375.58 212 247.11 230.75 295.63 456.47C330.49 469.47 357.34 501.65 365.65 549.03"
    "C376.17 609 386.15 623 450 623H574C637.85 623 647.83 609 658.35 549.03"
    "C666.66 501.65 693.51 469.47 728.37 456.47C776.89 230.75 648.42 212 512 212Z"
)
# ...and 48 where the icon is drawn very small, so the gap doesn't close up.
CUSHION_SMALL = (
    "M512 212C381.39 212 258.07 229.18 290.38 428.74C339.86 440.89 379.3 482.09 390.28 544.71"
    "C398.98 594.35 400.82 598 450 598H574C623.18 598 625.02 594.35 633.72 544.71"
    "C644.7 482.09 684.14 440.89 733.62 428.74C765.93 229.18 642.61 212 512 212Z"
)
# Wound the other way from the cushion, so that together they make a cushion with a hole in it.
PLAY = "M426 329.8A25 25 0 0 1 463.5 308.15L602.41 388.35A25 25 0 0 1 602.41 431.65L463.5 511.85A25 25 0 0 1 426 490.2Z"

# A thin navy rim around the chair keeps the pale cushion visible on light backgrounds. On
# Android's white or black square it is as wide as the gap inside the chair. On Windows the chair
# has nothing behind it and runs the full width of its square, so the rim is thinner there, which
# leaves the chair itself as large as it can be.
RIM = 23
WINDOWS_RIM, WINDOWS_RIM_SMALL = 12, 18
SMALL_BELOW = 40   # pixels: below this Windows gets the simplified drawing


def bare_scale(rim: float, fill: float = 1.0) -> float:
    """How much to grow the chair so that it and its rim take up `fill` of the square's width."""
    return fill * GRID / (WIDTH + 2 * rim)


_TOKEN = re.compile(r"[MLHVCAZ]|-?\d+(?:\.\d+)?")


def outline(d: str, steps: int = 24) -> list[list[tuple[float, float]]]:
    """Turn path data into polygons. Handles what the paths above use: absolute M L H V C A Z,
    with arcs that are circular and less than half a turn."""
    tokens = _TOKEN.findall(d)
    polys: list[list[tuple[float, float]]] = []
    cur: list[tuple[float, float]] = []
    i, x, y = 0, 0.0, 0.0

    def nums(n: int) -> list[float]:
        nonlocal i
        vals = [float(t) for t in tokens[i:i + n]]
        i += n
        return vals

    while i < len(tokens):
        cmd = tokens[i]
        i += 1
        if cmd == "M":
            x, y = nums(2)
            cur = [(x, y)]
            polys.append(cur)
        elif cmd == "L":
            x, y = nums(2)
            cur.append((x, y))
        elif cmd == "H":
            (x,) = nums(1)
            cur.append((x, y))
        elif cmd == "V":
            (y,) = nums(1)
            cur.append((x, y))
        elif cmd == "C":
            x1, y1, x2, y2, x3, y3 = nums(6)
            for k in range(1, steps + 1):
                t = k / steps
                u = 1 - t
                cur.append((u ** 3 * x + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t ** 3 * x3,
                            u ** 3 * y + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t ** 3 * y3))
            x, y = x3, y3
        elif cmd == "A":
            r, _, _, _, sweep, x1, y1 = nums(7)
            dx, dy = x1 - x, y1 - y
            chord = math.hypot(dx, dy)
            h = math.sqrt(max(r * r - chord * chord / 4, 0.0)) * (1 if sweep else -1)
            cx, cy = (x + x1) / 2 - dy / chord * h, (y + y1) / 2 + dx / chord * h
            a0, a1 = math.atan2(y - cy, x - cx), math.atan2(y1 - cy, x1 - cx)
            if sweep and a1 < a0:
                a1 += 2 * math.pi
            if not sweep and a1 > a0:
                a1 -= 2 * math.pi
            for k in range(1, 9):
                a = a0 + (a1 - a0) * k / 8
                cur.append((cx + r * math.cos(a), cy + r * math.sin(a)))
            x, y = x1, y1
    return polys


def render(size: int, *, small: bool = False, scale: float = 1.0, cushion=MINT, seat=TEAL, play=NAVY,
           background=None, rim: float = 0.0) -> Image.Image:
    """Draw the chair `size` pixels square, grown by `scale` about the centre.

    background=None leaves everything around the chair clear; `rim` adds a navy edge that many
    grid units wide around the chair, which also fills the gap between cushion and seat.
    """
    ss = 8 if size < 64 else 4  # draw large, then downsample for smooth edges
    s = size * ss
    k = s / GRID * scale
    off = s / 2 - GRID / 2 * k

    def polygons(path):
        return [[(px * k + off, py * k + off) for px, py in poly] for poly in outline(path)]

    cushion_path = CUSHION_SMALL if small else CUSHION
    img = Image.new("RGBA", (s, s), (background or NAVY) + ((255,) if background else (0,)))
    d = ImageDraw.Draw(img)
    if rim:
        width = max(1, round(2 * rim * k))
        for path in (cushion_path, SEAT):
            for poly in polygons(path):
                d.polygon(poly, fill=NAVY + (255,))
                d.line(poly + poly[:2], fill=NAVY + (255,), width=width, joint="curve")
    # The play button is a hole in the cushion, which here is painted in the colour behind it.
    for path, colour in ((cushion_path, cushion), (PLAY, play), (SEAT, seat)):
        for poly in polygons(path):
            d.polygon(poly, fill=colour + (255,))
    return img.resize((size, size), Image.LANCZOS)


def make_icon(size: int = 256) -> Image.Image:
    """The icon as Windows and TVs show it: the chair alone, simplified when it is tiny."""
    small = size < SMALL_BELOW
    rim = WINDOWS_RIM_SMALL if small else WINDOWS_RIM
    return render(size, small=small, rim=rim, scale=bare_scale(rim))


def tray_icon() -> Image.Image:
    """The tray shows this at 16 to 32 pixels, so it is the simplified drawing at every size."""
    return render(64, small=True, rim=WINDOWS_RIM_SMALL, scale=bare_scale(WINDOWS_RIM_SMALL))


def save_ico(path, sizes=(16, 20, 24, 32, 40, 48, 64, 128, 256)) -> None:
    """Write a .ico in which every size is drawn for that size, not shrunk from the largest."""
    images = [make_icon(s) for s in sorted(sizes, reverse=True)]
    images[0].save(path, format="ICO", sizes=[(s, s) for s in sizes], append_images=images[1:])


@lru_cache(maxsize=8)
def icon_png(size: int) -> bytes:
    buf = io.BytesIO()
    make_icon(size).save(buf, format="PNG")
    return buf.getvalue()
