import os

import pytest

from mediaserver.library import (Library, NotFound, count_media_files, folder_display_name,
                                 natural_key, root_id_for)


@pytest.fixture
def lib(config):
    return Library(config.get().folders)


def test_root_lists_shared_folders(lib, rid):
    roots = lib.children("0")
    assert [(e.object_id, e.title, e.parent_id) for e in roots] == [(rid, "Movies", "0")]
    assert roots[0].child_count == 4  # Extras + 3 media files; .txt and hidden files excluded


def test_children_are_sorted_naturally_folders_first(lib, rid):
    titles = [e.title for e in lib.children(rid)]
    assert titles == ["Extras", "Episode 2", "Episode 10", "Interstellar (2014)"]


def test_entry_metadata(lib, rid):
    movie = lib.entry(f"{rid}/Interstellar (2014).mkv")
    assert (movie.is_dir, movie.kind, movie.mime, movie.size) == (False, "video", "video/x-matroska", 10240)
    assert movie.parent_id == rid
    assert lib.entry(f"{rid}/Extras/clip.avi").parent_id == f"{rid}/Extras"
    assert lib.entry(rid).parent_id == "0"
    assert lib.entry("0").parent_id == "-1"


@pytest.mark.parametrize("bad", [
    "{rid}/../secret.mkv",
    "{rid}/..",
    "{rid}/Extras/../../secret.mkv",
    "{rid}/..\\secret.mkv",
    "{rid}/C:\\Windows\\win.ini",
    "{rid}//Extras",
    "{rid}/a\x00b.mkv",
    "deadbeef/Interstellar (2014).mkv",
    "{rid}/notes.txt",
    "{rid}/missing.mkv",
])
def test_rejects_unsafe_or_unknown_ids(lib, rid, bad):
    with pytest.raises(NotFound):
        lib.entry(bad.format(rid=rid))


def test_symlink_escaping_the_folder_is_refused(lib, rid, media_dir, tmp_path):
    link = media_dir / "escape.mkv"
    try:
        os.symlink(tmp_path / "secret.mkv", link)
    except OSError:
        pytest.skip("creating symlinks needs Developer Mode on Windows")
    assert "escape" not in [e.title for e in lib.children(rid)]
    with pytest.raises(NotFound):
        lib.entry(f"{rid}/escape.mkv")


def test_resolve_file_refuses_folders(lib, rid):
    with pytest.raises(NotFound):
        lib.resolve_file(f"{rid}/Extras")


def test_count_media_files(media_dir):
    assert count_media_files(str(media_dir)) == 4


def test_duplicate_folder_names_are_disambiguated(tmp_path):
    a, b = tmp_path / "a" / "Videos", tmp_path / "b" / "Videos"
    a.mkdir(parents=True)
    b.mkdir(parents=True)
    names = sorted(r.name for r in Library([str(a), str(b)]).roots)
    assert names[0] != names[1] and all(n.startswith("Videos (") for n in names)


def test_same_folder_added_twice_counts_once(media_dir):
    assert len(Library([str(media_dir), str(media_dir) + os.sep]).roots) == 1


def test_root_ids_are_stable_and_case_insensitive_on_windows(media_dir):
    assert root_id_for(str(media_dir)) == root_id_for(str(media_dir))
    if os.name == "nt":
        assert root_id_for(str(media_dir).upper()) == root_id_for(str(media_dir))


def test_folder_display_name():
    assert folder_display_name("D:\\") == "D: drive" if os.name == "nt" else True
    assert folder_display_name(os.path.join("x", "Movies")) == "Movies"


def test_natural_key():
    names = ["Episode 10", "episode 2", "Episode 1"]
    assert sorted(names, key=natural_key) == ["Episode 1", "episode 2", "Episode 10"]
