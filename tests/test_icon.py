import importlib.util
from pathlib import Path

import pytest
from PIL import Image

from mediaserver import icon

ROOT = Path(__file__).resolve().parent.parent


def near(pixel, colour, slack=6):
    return all(abs(a - b) <= slack for a, b in zip(pixel[:3], colour))


@pytest.mark.parametrize("size", [16, 24, 32, 48, 120, 256])
def test_draws_the_armchair_at_every_size(size):
    img = icon.make_icon(size)
    assert img.size == (size, size) and img.mode == "RGBA"
    # No tile behind the chair: the corners and the strip above it are clear.
    assert img.getpixel((0, 0))[3] == 0 and img.getpixel((size - 1, 0))[3] == 0
    solid = [c[:3] for _, c in img.getcolors(size * size) if c[3] == 255]
    assert any(near(c, icon.MINT) for c in solid) and any(near(c, icon.TEAL) for c in solid)
    # The chair nearly fills the square from side to side.
    columns = [x for x in range(size) if any(img.getpixel((x, y))[3] > 128 for y in range(size))]
    assert (max(columns) - min(columns) + 1) / size > 0.95


def test_large_icon_has_each_part_where_it_belongs():
    img = icon.make_icon(256)
    assert near(img.getpixel((128, 35)), icon.MINT)   # back cushion, above the play button
    assert near(img.getpixel((122, 90)), icon.NAVY)   # play button
    assert near(img.getpixel((128, 201)), icon.TEAL)  # seat
    assert near(img.getpixel((128, 173)), icon.NAVY)  # the gap between cushion and seat
    assert img.getpixel((128, 2))[3] == 0             # nothing above the chair


def test_small_sizes_use_the_simplified_drawing():
    def same(a, b):
        return a.tobytes() == b.tobytes()

    def drawn(size, small):
        rim = icon.WINDOWS_RIM_SMALL if small else icon.WINDOWS_RIM
        return icon.render(size, small=small, rim=rim, scale=icon.bare_scale(rim))

    below, at = icon.SMALL_BELOW - 8, icon.SMALL_BELOW
    assert same(icon.make_icon(below), drawn(below, True)) and not same(icon.make_icon(below), drawn(below, False))
    assert same(icon.make_icon(at), drawn(at, False))
    assert same(icon.tray_icon(), drawn(64, True))


def test_can_draw_on_a_background_in_other_colours():
    # What the Android home-screen icons look like: used for previews, not shipped by the Windows app.
    img = icon.render(256, scale=1.18, cushion=icon.NAVY, play=(255, 255, 255), background=(255, 255, 255))
    assert img.getpixel((0, 0)) == (255, 255, 255, 255)
    assert near(img.getpixel((128, 70)), icon.NAVY) and near(img.getpixel((124, 98)), (255, 255, 255))


def test_ico_holds_every_size(tmp_path):
    path = tmp_path / "app.ico"
    icon.save_ico(path)
    assert Image.open(path).ico.sizes() == {(s, s) for s in (16, 20, 24, 32, 40, 48, 64, 128, 256)}


def test_outline_understands_the_path_commands_used():
    square = icon.outline("M0 0H10V10L0 10Z")
    assert square == [[(0.0, 0.0), (10.0, 0.0), (10.0, 10.0), (0.0, 10.0)]]
    (arc,) = icon.outline("M10 0A10 10 0 0 1 0 10")     # a quarter turn about the origin
    assert all(abs((x * x + y * y) ** 0.5 - 10) < 1e-9 for x, y in arc)
    assert arc[-1] == pytest.approx((0, 10))


def test_generated_icon_files_are_current():
    """The Android resources and design/*.svg are made from icon.py; rerun packaging/make_icons.py if this fails."""
    spec = importlib.util.spec_from_file_location("make_icons", ROOT / "packaging" / "make_icons.py")
    make_icons = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(make_icons)
    stale = [str(p.relative_to(ROOT)) for p, want in make_icons.files().items() if not make_icons.current(p, want)]
    assert not stale
