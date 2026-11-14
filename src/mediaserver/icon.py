"""The app icon (a TV with a play button), drawn in code so there are no image files to ship."""

from __future__ import annotations

import io
from functools import lru_cache

from PIL import Image, ImageDraw

ACCENT = (37, 99, 235, 255)
WHITE = (255, 255, 255, 255)


def make_icon(size: int = 256) -> Image.Image:
    scale = 4  # draw large, then downsample for smooth edges
    s = size * scale
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle((0, 0, s - 1, s - 1), radius=int(s * 0.22), fill=ACCENT)
    # TV screen outline
    left, top, right, bottom = s * 0.18, s * 0.24, s * 0.82, s * 0.70
    d.rounded_rectangle((left, top, right, bottom), radius=int(s * 0.06),
                        outline=WHITE, width=max(1, int(s * 0.055)))
    # stand
    d.rounded_rectangle((s * 0.36, s * 0.76, s * 0.64, s * 0.80), radius=int(s * 0.02), fill=WHITE)
    # play triangle
    cx, cy, r = s * 0.51, s * 0.47, s * 0.11
    d.polygon([(cx - r * 0.75, cy - r), (cx - r * 0.75, cy + r), (cx + r, cy)], fill=WHITE)
    return img.resize((size, size), Image.LANCZOS)


@lru_cache(maxsize=8)
def icon_png(size: int) -> bytes:
    buf = io.BytesIO()
    make_icon(size).save(buf, format="PNG")
    return buf.getvalue()
