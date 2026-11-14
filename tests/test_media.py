import pytest

from conftest import MOVIE_BYTES
from mediaserver.media import RangeNotSatisfiable, parse_range


@pytest.mark.parametrize("header,size,expected", [
    (None, 100, None),
    ("bytes=0-", 100, (0, 99)),
    ("bytes=10-19", 100, (10, 19)),
    ("bytes=90-200", 100, (90, 99)),
    ("bytes=-10", 100, (90, 99)),
    ("bytes=-500", 100, (0, 99)),
    ("BYTES = 5 - 6", 100, (5, 6)),
    ("bytes=5-1", 100, None),
    ("bytes=0-1,5-6", 100, None),
    ("items=0-1", 100, None),
    ("bytes=-", 100, None),
])
def test_parse_range(header, size, expected):
    assert parse_range(header, size) == expected


@pytest.mark.parametrize("header,size", [("bytes=100-", 100), ("bytes=-0", 100), ("bytes=0-", 0)])
def test_parse_range_unsatisfiable(header, size):
    with pytest.raises(RangeNotSatisfiable):
        parse_range(header, size)


def movie_url(rid):
    return f"/media/{rid}/Interstellar%20(2014).mkv"


def test_full_get(lan_client, rid):
    r = lan_client.get(movie_url(rid))
    assert r.status_code == 200
    assert r.data == MOVIE_BYTES
    assert r.headers["Content-Length"] == "10240"
    assert r.headers["Accept-Ranges"] == "bytes"
    assert r.headers["Content-Type"] == "video/x-matroska"
    assert r.headers["contentFeatures.dlna.org"].startswith("DLNA.ORG_OP=01")
    assert r.headers["transferMode.dlna.org"] == "Streaming"


def test_range_get(lan_client, rid):
    r = lan_client.get(movie_url(rid), headers={"Range": "bytes=100-199"})
    assert r.status_code == 206
    assert r.data == MOVIE_BYTES[100:200]
    assert r.headers["Content-Range"] == "bytes 100-199/10240"
    assert r.headers["Content-Length"] == "100"


def test_open_ended_range_like_players_send(lan_client, rid):
    r = lan_client.get(movie_url(rid), headers={"Range": "bytes=10000-"})
    assert r.status_code == 206
    assert r.data == MOVIE_BYTES[10000:]
    assert r.headers["Content-Range"] == "bytes 10000-10239/10240"


def test_range_past_end_is_416(lan_client, rid):
    r = lan_client.get(movie_url(rid), headers={"Range": "bytes=20000-"})
    assert r.status_code == 416
    assert r.headers["Content-Range"] == "bytes */10240"


def test_head_sends_headers_only(lan_client, rid):
    r = lan_client.head(movie_url(rid))
    assert r.status_code == 200
    assert r.data == b""
    assert r.headers["Content-Length"] == "10240"


@pytest.mark.parametrize("path", [
    "/media/{rid}/%2E%2E/secret.mkv",
    "/media/{rid}/..%5Csecret.mkv",
    "/media/{rid}/Extras",
    "/media/{rid}/notes.txt",
    "/media/ffffffff/Interstellar%20(2014).mkv",
])
def test_refuses_anything_but_shared_media_files(lan_client, rid, path):
    assert lan_client.get(path.format(rid=rid)).status_code == 404


def test_streams_are_tracked(ctx, lan_client, rid):
    r = lan_client.get(movie_url(rid), headers={"Range": "bytes=0-", "User-Agent": "VLC/3.0.21 LibVLC/3.0.21"})
    r.get_data()
    r.close()
    rows = ctx.streams.sessions()
    assert len(rows) == 1
    assert rows[0]["file"] == "Interstellar (2014).mkv"
    assert rows[0]["player"] == "VLC"
    assert rows[0]["progress"] == 1.0
    assert rows[0]["active"] is False
    assert ctx.streams.any_active()  # lingers briefly after closing
