from mediaserver.screens import MINIMIZED, parked, placed, reachable

# This PC's layout when the window got lost: a 100% screen on the left, a 150% one on its right.
PRIMARY = (0, 0, 2560, 1392)
SECOND = (2560, 9, 6400, 2097)


def test_a_window_where_a_screen_used_to_be_cannot_be_reached():
    # Where HomeStream's window was: left of the primary screen, after the laptop's screen went.
    assert not reachable((-1889, 132, -908, 1176), [PRIMARY, SECOND])


def test_windows_on_a_screen_can_be_reached():
    assert reachable((100, 100, 1080, 860), [PRIMARY, SECOND])
    assert reachable((3000, 400, 4400, 1500), [PRIMARY, SECOND])
    # Straddling the two screens is fine too.
    assert reachable((2000, 300, 3200, 900), [PRIMARY, SECOND])


def test_mostly_off_screen_is_fine_while_the_title_bar_can_be_grabbed():
    assert reachable((-900, 100, 100, 900), [PRIMARY])         # 100 px of title bar showing
    assert not reachable((-900, 100, 30, 900), [PRIMARY])      # only 30 px: too little to grab
    assert not reachable((100, 1380, 1080, 2000), [PRIMARY])   # title bar under the taskbar
    assert not reachable((100, -200, 1080, 10), [PRIMARY])     # title bar above the screen


def test_no_screens_means_nothing_is_reachable():
    assert not reachable((0, 0, 100, 100), [])


def test_minimized_windows_are_parked_on_purpose():
    assert parked((MINIMIZED, MINIMIZED, MINIMIZED + 160, MINIMIZED + 28))
    assert not parked((-1889, 132, -908, 1176))


def test_placed_in_the_middle_of_the_screen():
    assert placed((-1889, 132, -908, 1176), PRIMARY) == (789, 174, 1770, 1218)


def test_placed_on_a_screen_with_another_scale():
    # 981 x 1044 at 100% becomes 1472 x 1566 on the 150% screen, so it starts at the top-left
    # that centres that size, and keeps its 100% size until Windows rescales it.
    left, top, right, bottom = placed((-1889, 132, -908, 1176), SECOND, scale=1.5)
    assert (right - left, bottom - top) == (981, 1044)
    assert left == SECOND[0] + (3840 - 1472) // 2
    assert top == SECOND[1] + (2088 - 1566) // 2


def test_placed_shrinks_a_window_that_does_not_fit():
    left, top, right, bottom = placed((0, 0, 3000, 2000), PRIMARY)
    assert (left, top, right, bottom) == (0, 0, 2560, 1392)
    # On a 150% screen the size that comes back is in the window's current scale.
    left, top, right, bottom = placed((0, 0, 3000, 2000), SECOND, scale=1.5)
    assert (right - left) * 1.5 <= 3840 + 1 and (bottom - top) * 1.5 <= 2088 + 1
    assert SECOND[0] <= left and SECOND[1] <= top
