"""Folder and file names with spaces and symbols, as players send their IDs back."""

import re
from urllib.parse import quote_plus, unquote, unquote_plus, urlsplit

import pytest

from mediaserver.library import Library, NotFound, decode_name, encode_name
from test_dlna import NS, browse

TRICKY_NAMES = [
    "Resident Evil 2002.mkv",
    "C++ & Friends #1 (50% off).mp4",
    "Tom's ~Movie~ [1080p], part 2.mkv",
    "సలార్ Salaar.mkv",
    "Amélie.mp4",
    "a~20b.mkv",
    "100%.mkv",
]
SAFE_ID = re.compile(r"^[A-Za-z0-9._~/-]+$")


def java_url_encode(text: str) -> str:
    """java.net.URLEncoder.encode(text, "UTF-8"): space -> "+", keeps only A-Za-z0-9 . - * _"""
    return quote_plus(text, safe="*").replace("~", "%7E")


# What Nova Video Player sends back for an ID we gave it. It URL-encodes the ID
# into a Uri, reads it back with Uri.getLastPathSegment() (decodes %XX but not
# "+") and, in its folder listing, URLDecoder.decode()s it again ("+" -> space).
PLAYER_MANGLING = {
    "as given": lambda oid: oid,
    "nova listing": lambda oid: unquote_plus(unquote(java_url_encode(oid))),
    "nova without URLDecoder": lambda oid: unquote(java_url_encode(oid)),
    "percent-encoded": lambda oid: quote_plus(oid, safe="/").replace("+", "%20"),
}


@pytest.fixture
def tricky_dir(tmp_path):
    root = tmp_path / "Videos"
    folder = root / "Resident Evil"
    folder.mkdir(parents=True)
    for i, name in enumerate(TRICKY_NAMES):
        (folder / name).write_bytes(bytes([i]) * (100 + i))
    (root / "Screen Recordings").mkdir()
    (root / "C++ & 100% (Telugu) తెలుగు").mkdir()
    (tmp_path / "secret.mkv").write_bytes(b"outside")
    return root


@pytest.fixture
def lib(tricky_dir):
    return Library([str(tricky_dir)])


@pytest.mark.parametrize("name", TRICKY_NAMES + ["Resident Evil", "~", "", "plain-name_1.0"])
def test_names_round_trip_and_stay_plain(name):
    encoded = encode_name(name)
    assert re.fullmatch(r"[A-Za-z0-9._~-]*", encoded)
    assert decode_name(encoded) == name


def test_ids_are_plain(lib):
    root = lib.children("0")[0]
    folders = lib.children(root.object_id)
    assert [e.title for e in folders] == ["C++ & 100% (Telugu) తెలుగు", "Resident Evil",
                                          "Screen Recordings"]
    evil = folders[1]
    assert evil.object_id == f"{root.object_id}/Resident~20Evil"
    for entry in folders + lib.children(evil.object_id):
        assert SAFE_ID.match(entry.object_id), entry.object_id
        assert SAFE_ID.match(entry.parent_id), entry.parent_id


@pytest.mark.parametrize("mangle", PLAYER_MANGLING.values(), ids=PLAYER_MANGLING.keys())
def test_ids_survive_what_players_do_to_them(lib, mangle):
    root = lib.children("0")[0]
    for folder in lib.children(root.object_id):
        sent = mangle(folder.object_id)
        assert lib.entry(sent).object_id == folder.object_id
        children = lib.children(sent)
        for child in children:
            assert lib.entry(mangle(child.object_id)).path == child.path


def test_old_style_ids_still_work(lib, tricky_dir):
    """IDs from before the encoding (real names), e.g. remembered by a player."""
    rid = lib.children("0")[0].object_id
    assert lib.entry(f"{rid}/Resident Evil").title == "Resident Evil"
    movie = lib.entry(f"{rid}/Resident Evil/C++ & Friends #1 (50% off).mp4")
    assert movie.path == str(tricky_dir / "Resident Evil" / "C++ & Friends #1 (50% off).mp4")
    assert movie.object_id.endswith("C~2B~2B~20~26~20Friends~20~231~20~2850~25~20off~29.mp4")


@pytest.mark.parametrize("bad", [
    "{rid}/~2E~2E/secret.mkv",
    "{rid}/..~2Fsecret.mkv",
    "{rid}/~2E~2E~5Csecret.mkv",
    "{rid}/%2E%2E/secret.mkv",
    "{rid}/..%2Fsecret.mkv",
    "{rid}/~3A",
    "{rid}/Resident~ZZEvil",
])
def test_encoded_escapes_are_refused(lib, bad):
    rid = lib.children("0")[0].object_id
    with pytest.raises(NotFound):
        lib.entry(bad.format(rid=rid))


@pytest.fixture
def tricky_client(tmp_path, tricky_dir):
    from mediaserver.config import Config
    from mediaserver.controller import AppContext
    from mediaserver.lan_app import create_lan_app

    cfg = Config(tmp_path / "config.json")
    cfg.update(folders=[str(tricky_dir)])
    return create_lan_app(AppContext(cfg)).test_client()


@pytest.mark.parametrize("mangle", PLAYER_MANGLING.values(), ids=PLAYER_MANGLING.keys())
def test_browse_and_play_tricky_names_over_dlna(tricky_client, mangle):
    _, top = browse(tricky_client, "0")
    rid = top.find("d:container", NS).get("id")
    _, folders = browse(tricky_client, rid)
    evil = next(c for c in folders.findall("d:container", NS)
                if c.find("dc:title", NS).text == "Resident Evil")

    _, meta = browse(tricky_client, mangle(evil.get("id")), flag="BrowseMetadata")
    assert meta.find("d:container", NS).get("id") == evil.get("id")

    _, listing = browse(tricky_client, mangle(evil.get("id")))
    items = listing.findall("d:item", NS)
    assert len(items) == len(TRICKY_NAMES)
    for item in items:
        _, one = browse(tricky_client, mangle(item.get("id")), flag="BrowseMetadata")
        assert one.find("d:item/dc:title", NS).text == item.find("dc:title", NS).text
        url = item.find("d:res", NS).text
        assert " " not in url
        path = urlsplit(url).path
        r = tricky_client.get(path)
        assert r.status_code == 200, (path, r.status_code)
        index = TRICKY_NAMES.index(unquote(path.rsplit("/", 1)[1]))
        assert r.data == bytes([index]) * (100 + index)
        r.close()


def test_unknown_id_is_logged_as_sent(tricky_client, caplog):
    caplog.set_level("INFO", logger="mediaserver.dlna.soap")
    from test_dlna import CDS, call

    call(tricky_client, "ContentDirectory", CDS, "Browse", ObjectID="nope/Some Folder",
         BrowseFlag="BrowseDirectChildren", Filter="*", StartingIndex=0, RequestedCount=0,
         SortCriteria="")
    assert "'nope/Some Folder' -> no such object" in caplog.text
