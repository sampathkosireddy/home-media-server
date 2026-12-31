"""Write every icon file that is made from the drawing in src/mediaserver/icon.py.

    uv run python packaging/make_icons.py          write the files
    uv run python packaging/make_icons.py --check  say which files are out of date, change nothing

The Windows app draws its own icons when it runs (and packaging/build.py makes the .ico), so the
files here are the Android app's resources and the SVGs in design/.

The chair is the same drawing everywhere: a mint cushion and a teal seat with a thin navy edge.
Windows shows it with nothing behind it; Android puts it on white or on black.
"""

from __future__ import annotations

import io
import sys
from pathlib import Path

from PIL import Image

from mediaserver import icon

ROOT = Path(__file__).resolve().parent.parent
DESIGN = ROOT / "design"
ANDROID = ROOT / "android" / "app" / "src" / "main"

NAVY, MINT, TEAL = ("%02X%02X%02X" % c for c in (icon.NAVY, icon.MINT, icon.TEAL))
WHITE, BLACK = "FFFFFF", "000000"
CUSHION = icon.CUSHION + icon.PLAY              # the play button is a hole in the cushion
CUSHION_SMALL = icon.CUSHION_SMALL + icon.PLAY
G = icon.GRID

# A launcher shows the middle 72dp of a 108dp layer, so the drawing's 1024 grid is those 72dp.
LAYER = G * 108 // 72
MARGIN = (LAYER - G) // 2
# How much the chair is grown about the centre in each place. On a home screen it has to stay
# inside the circle some launchers crop to; elsewhere it fills its box.
LAUNCHER_SCALE, STATUS_SCALE = 1.18, 1.4
LOGO_SCALE = round(icon.bare_scale(icon.RIM, 0.98), 4)
WINDOWS_SCALE = round(icon.bare_scale(icon.WINDOWS_RIM), 4)
WINDOWS_SCALE_SMALL = round(icon.bare_scale(icon.WINDOWS_RIM_SMALL), 4)
# The line drawing: a square a little wider than the chair, centred on it, and the line width.
OUTLINE_BOX = icon.WIDTH + 52
OUTLINE_MOVE = (G - OUTLINE_BOX) // 2
OUTLINE_WIDTH = 14


# ---- SVG ------------------------------------------------------------------------------------

def svg(body: str, title: str = "HomeStream") -> str:
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{G}" height="{G}" viewBox="0 0 {G} {G}">\n'
            f"  <title>{title}</title>\n{body}</svg>\n")


def grown(scale: float, body: str) -> str:
    c = G // 2
    return f'  <g transform="translate({c} {c}) scale({scale}) translate(-{c} -{c})">\n{body}  </g>\n'


def chair_svg(cushion: str, rim: int) -> str:
    """The chair as three shapes: a navy edge behind, then the cushion and the seat."""
    edge = (f'    <path fill="#{NAVY}" stroke="#{NAVY}" stroke-width="{2 * rim}" stroke-linejoin="round" '
            f'd="{cushion.replace(icon.PLAY, "")}{icon.SEAT}"/>\n')
    return edge + f'    <path fill="#{MINT}" d="{cushion}"/>\n    <path fill="#{TEAL}" d="{icon.SEAT}"/>\n'


def tile_svg(background: str, title: str) -> str:
    """The chair on a full square of colour, as on an Android home screen."""
    return svg(f'  <rect width="{G}" height="{G}" fill="#{background}"/>\n'
               + grown(LAUNCHER_SCALE, chair_svg(CUSHION, icon.RIM)), title)


# ---- Android vector drawables ------------------------------------------------------------------

def vector(dp: int, viewport: int, body: str, comment: str) -> str:
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            f"<!-- {comment} Made by packaging/make_icons.py: don't edit by hand. -->\n"
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:width="{dp}dp"\n    android:height="{dp}dp"\n'
            f'    android:viewportWidth="{viewport}"\n    android:viewportHeight="{viewport}">\n'
            f"{body}</vector>\n")


def path(colour: str, data: str, indent: int = 8, stroke: int = 0) -> str:
    """One filled shape; `stroke` also draws its outline that many units wide, to make it larger."""
    pad = " " * indent
    edge = (f'\n{pad}    android:strokeColor="#FF{colour}"\n{pad}    android:strokeLineJoin="round"'
            f'\n{pad}    android:strokeWidth="{stroke}"') if stroke else ""
    return f'{pad}<path\n{pad}    android:fillColor="#FF{colour}"{edge}\n{pad}    android:pathData="{data}" />\n'


def line(data: str, width: int, indent: int = 8) -> str:
    """One shape drawn as its outline only, in a colour the app tints."""
    pad = " " * indent
    return (f'{pad}<path\n{pad}    android:fillColor="#00000000"\n{pad}    android:strokeColor="#FF000000"'
            f'\n{pad}    android:strokeWidth="{width}"\n{pad}    android:strokeLineJoin="round"'
            f'\n{pad}    android:pathData="{data}" />\n')


def chair(cushion: str, rim: int, indent: int = 8) -> str:
    """The chair as three shapes: a navy edge behind, then the cushion and the seat."""
    return (path(NAVY, cushion.replace(icon.PLAY, "") + icon.SEAT, indent, stroke=2 * rim)
            + path(MINT, cushion, indent) + path(TEAL, icon.SEAT, indent))


def group(body: str, *, scale: float = 1.0, move: int = 0, indent: int = 4) -> str:
    pad = " " * indent
    attrs = f' android:translateX="{move}" android:translateY="{move}"' if move else ""
    if scale != 1.0:
        attrs += f' android:pivotX="{G // 2}" android:pivotY="{G // 2}" android:scaleX="{scale}" android:scaleY="{scale}"'
    return f"{pad}<group{attrs}>\n{body}{pad}</group>\n"


def launcher_layer(shapes: str, comment: str) -> str:
    return vector(108, LAYER, group(group(shapes, scale=LAUNCHER_SCALE, indent=8), move=MARGIN), comment)


def adaptive(background: str) -> str:
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            "<!-- Made by packaging/make_icons.py: don't edit by hand. -->\n"
            '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
            f'    <background android:drawable="{background}" />\n'
            '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n'
            '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
            "</adaptive-icon>\n")


def background_colour(colour: str) -> str:
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            "<!-- Made by packaging/make_icons.py: don't edit by hand. -->\n<resources>\n"
            f'    <color name="ic_launcher_background">#FF{colour}</color>\n</resources>\n')


def png(size: int) -> bytes:
    """The chair with nothing behind it, with the same rim as the phone's own icon."""
    buf = io.BytesIO()
    icon.render(size, rim=icon.RIM, scale=icon.bare_scale(icon.RIM, 0.98)).save(buf, format="PNG")
    return buf.getvalue()


def files() -> dict[Path, str | bytes]:
    """Every generated file and what it should contain."""
    res = ANDROID / "res"
    return {
        # --- the drawing itself, for anything else that needs it (a web page, a store listing)
        DESIGN / "homestream.svg": svg(grown(WINDOWS_SCALE, chair_svg(CUSHION, icon.WINDOWS_RIM))),
        DESIGN / "homestream-small.svg": svg(
            grown(WINDOWS_SCALE_SMALL, chair_svg(CUSHION_SMALL, icon.WINDOWS_RIM_SMALL)), "HomeStream, for 16 to 32 pixels"),
        DESIGN / "homestream-light.svg": tile_svg(WHITE, "HomeStream on white"),
        DESIGN / "homestream-dark.svg": tile_svg(BLACK, "HomeStream on black"),
        DESIGN / "homestream-mono.svg": svg(
            grown(STATUS_SCALE, f'    <path d="{CUSHION_SMALL}{icon.SEAT}"/>\n'), "HomeStream, one colour"),
        # --- Android home-screen icons: the same chair on white or on black. The first takes its
        #     background from a colour that differs in dark mode; the other two are fixed.
        res / "values" / "ic_launcher_background.xml": background_colour(WHITE),
        res / "values-night" / "ic_launcher_background.xml": background_colour(BLACK),
        res / "mipmap-anydpi" / "ic_launcher.xml": adaptive("@color/ic_launcher_background"),
        res / "mipmap-anydpi" / "ic_launcher_light.xml": adaptive("@android:color/white"),
        res / "mipmap-anydpi" / "ic_launcher_dark.xml": adaptive("@android:color/black"),
        res / "drawable" / "ic_launcher_foreground.xml": launcher_layer(
            chair(CUSHION, icon.RIM, 12), "Home-screen icon, front layer: the armchair."),
        res / "drawable" / "ic_launcher_monochrome.xml": launcher_layer(
            path(WHITE, CUSHION, 12) + path(WHITE, icon.SEAT, 12),
            "Home-screen icon in one colour, which Android 13+ tints for themed icons."),
        # --- inside the app
        res / "drawable" / "ic_logo.xml": vector(
            48, G, group(chair(CUSHION, icon.RIM), scale=LOGO_SCALE), "The chair on its own, for the top bar."),
        # The chair as lines on a square just around it: back and play button, then the seat.
        res / "drawable" / "ic_chair_outline.xml": vector(
            200, OUTLINE_BOX, group(line(CUSHION, OUTLINE_WIDTH) + line(icon.SEAT, OUTLINE_WIDTH), move=-OUTLINE_MOVE),
            "The armchair drawn in lines, for empty space on the Share screen."),
        res / "drawable" / "ic_notification.xml": vector(
            24, G, group(path(WHITE, CUSHION_SMALL + icon.SEAT), scale=STATUS_SCALE),
            "Status bar icon: the armchair, white on transparent."),
        # --- what a TV shows next to the phone's name
        ANDROID / "assets" / "icon-120.png": png(120),
        ANDROID / "assets" / "icon-48.png": png(48),
    }


def current(path: Path, want: str | bytes) -> bool:
    if not path.is_file():
        return False
    if isinstance(want, str):
        return path.read_text(encoding="utf-8").replace("\r\n", "\n") == want
    # PNG bytes vary with the zlib in use; the pixels are what matter.
    return Image.open(path).convert("RGBA").tobytes() == Image.open(io.BytesIO(want)).convert("RGBA").tobytes()


def main() -> int:
    check = "--check" in sys.argv[1:]
    stale = [p for p, want in files().items() if not current(p, want)]
    if check:
        for p in stale:
            print("out of date:", p.relative_to(ROOT))
        return 1 if stale else 0
    for p, want in files().items():
        if p in stale:
            p.parent.mkdir(parents=True, exist_ok=True)
            if isinstance(want, str):
                p.write_text(want, encoding="utf-8", newline="\n")
            else:
                p.write_bytes(want)
            print("wrote", p.relative_to(ROOT))
    print(f"{len(stale)} written, {len(files()) - len(stale)} already current")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
