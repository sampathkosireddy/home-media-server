import logging

from mediaserver.streams import LOG_MIN_BYTES, StreamRegistry


def test_stream_end_is_logged_for_real_playback(caplog):
    reg = StreamRegistry()
    conn = reg.open("192.168.1.13", "Nova/1.0", r"C:\Videos\Salaar.mkv", 100_000_000, 90_000_000)
    reg.progress(conn, 5_000_000)
    with caplog.at_level(logging.INFO, logger="mediaserver.streams"):
        reg.close(conn, completed=False)
    assert "Stream stopped early: Salaar.mkv to 192.168.1.13, 5.0 MB" in caplog.text
    assert "at 95% of the file" in caplog.text


def test_finished_stream_says_so(caplog):
    reg = StreamRegistry()
    conn = reg.open("192.168.1.13", "Nova/1.0", "movie.mkv", 10_000_000, 0)
    reg.progress(conn, 10_000_000)
    with caplog.at_level(logging.INFO, logger="mediaserver.streams"):
        reg.close(conn, completed=True)
    assert "Stream finished: movie.mkv" in caplog.text


def test_tiny_probe_reads_are_not_logged(caplog):
    reg = StreamRegistry()
    conn = reg.open("192.168.1.13", "Nova/1.0", "movie.mkv", 10_000_000, 9_990_000)
    reg.progress(conn, LOG_MIN_BYTES // 100)
    with caplog.at_level(logging.INFO, logger="mediaserver.streams"):
        reg.close(conn, completed=True)
    assert caplog.text == ""
