import pytest

from mediaserver.config import Config
from mediaserver.controller import AppContext
from mediaserver.lan_app import create_lan_app
from mediaserver.library import root_id_for

MOVIE_BYTES = bytes(range(256)) * 40  # 10240 bytes with a recognisable pattern


@pytest.fixture
def media_dir(tmp_path):
    root = tmp_path / "Movies"
    root.mkdir()
    (root / "Interstellar (2014).mkv").write_bytes(MOVIE_BYTES)
    (root / "Episode 10.mp4").write_bytes(b"b" * 100)
    (root / "Episode 2.mp4").write_bytes(b"a" * 100)
    (root / "notes.txt").write_text("not media")
    (root / ".hidden.mkv").write_bytes(b"x")
    extras = root / "Extras"
    extras.mkdir()
    (extras / "clip.avi").write_bytes(b"c" * 10)
    (tmp_path / "secret.mkv").write_bytes(b"outside the shared folder")
    return root


@pytest.fixture
def rid(media_dir):
    return root_id_for(str(media_dir))


@pytest.fixture
def config(tmp_path, media_dir):
    cfg = Config(tmp_path / "config.json")
    cfg.update(folders=[str(media_dir)], friendly_name="Test laptop")
    return cfg


@pytest.fixture
def ctx(config):
    return AppContext(config)


@pytest.fixture
def lan_client(ctx):
    return create_lan_app(ctx).test_client()
