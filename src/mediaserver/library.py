"""Shared folders: listing, object IDs and safe path resolution.

Object IDs (what DLNA Browse uses):
  "0"                     the top level, listing every shared folder
  "<root>"                a shared folder (8 hex chars derived from its path)
  "<root>/<a>/<b.mkv>"    something inside it: its relative path, one encoded
                          name per folder level, joined with "/"

Each name is encoded so the ID only contains letters, digits, "-", "." and "_".
Anything else becomes "~XX" per UTF-8 byte, so "Resident Evil" is
"Resident~20Evil". Players mangle IDs that contain spaces, "+" or "%": Nova
URL-encodes an ID, then decodes it twice before sending it back, which turns
"+" into a space and breaks "%". Plain IDs survive that.

Media URLs use the real names instead (/media/<root>/<a>/<b.mkv>, percent-
encoded), so players see the real file name and extension.
"""

from __future__ import annotations

import hashlib
import os
import re
import stat
import string
import threading
from collections import Counter
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import unquote

ROOT_ID = "0"
ROOT_PARENT_ID = "-1"

VIDEO_TYPES = {
    ".mkv": "video/x-matroska", ".mp4": "video/mp4", ".m4v": "video/mp4",
    ".mov": "video/quicktime", ".avi": "video/x-msvideo", ".divx": "video/x-msvideo",
    ".wmv": "video/x-ms-wmv", ".asf": "video/x-ms-asf", ".webm": "video/webm",
    ".flv": "video/x-flv", ".ts": "video/mp2t", ".m2ts": "video/mp2t", ".mts": "video/mp2t",
    ".mpg": "video/mpeg", ".mpeg": "video/mpeg", ".vob": "video/mpeg",
    ".3gp": "video/3gpp", ".ogv": "video/ogg",
}
AUDIO_TYPES = {
    ".mp3": "audio/mpeg", ".flac": "audio/flac", ".m4a": "audio/mp4", ".aac": "audio/aac",
    ".ogg": "audio/ogg", ".opus": "audio/ogg", ".wav": "audio/wav", ".wma": "audio/x-ms-wma",
}
IMAGE_TYPES = {
    ".jpg": "image/jpeg", ".jpeg": "image/jpeg", ".png": "image/png", ".gif": "image/gif",
    ".webp": "image/webp", ".bmp": "image/bmp", ".heic": "image/heic",
}

MEDIA_TYPES: dict[str, tuple[str, str]] = {}
for _kind, _table in (("video", VIDEO_TYPES), ("audio", AUDIO_TYPES), ("image", IMAGE_TYPES)):
    for _ext, _mime in _table.items():
        MEDIA_TYPES[_ext] = (_kind, _mime)


def media_type(name: str) -> tuple[str, str] | None:
    """(kind, mime) for a media file name, or None if we don't serve it."""
    return MEDIA_TYPES.get(os.path.splitext(name)[1].lower())


def all_mime_types() -> list[str]:
    return sorted({mime for _, mime in MEDIA_TYPES.values()})


_HIDDEN_ATTRS = getattr(stat, "FILE_ATTRIBUTE_HIDDEN", 2) | getattr(stat, "FILE_ATTRIBUTE_SYSTEM", 4)
_BAD_PART_CHARS = ("/", "\\", ":", "\x00")
_DIGITS = re.compile(r"(\d+)")

_ID_SAFE = frozenset(string.ascii_letters + string.digits + "-._")
_ID_ESCAPE = "~"


def encode_name(name: str) -> str:
    """One file or folder name as it appears in an object ID."""
    out = []
    for ch in name:
        if ch in _ID_SAFE:
            out.append(ch)
        else:
            out.extend(f"{_ID_ESCAPE}{b:02X}" for b in ch.encode("utf-8", "surrogatepass"))
    return "".join(out)


def decode_name(text: str) -> str | None:
    """Undo encode_name(), or None if `text` isn't in that form."""
    buf = bytearray()
    i = 0
    while i < len(text):
        ch = text[i]
        if ch == _ID_ESCAPE:
            pair = text[i + 1:i + 3]
            if len(pair) != 2 or not all(c in string.hexdigits for c in pair):
                return None
            buf.append(int(pair, 16))
            i += 3
        elif ch in _ID_SAFE:
            buf.append(ord(ch))
            i += 1
        else:
            return None
    try:
        return buf.decode("utf-8", "surrogatepass")
    except UnicodeDecodeError:
        return None


def make_id(root_id: str, parts: list[str]) -> str:
    return "/".join([root_id, *(encode_name(p) for p in parts)])


def _id_variants(object_id: str):
    """The ID as sent, then forms a player may have turned ours into."""
    yield object_id
    if "+" in object_id:
        yield object_id.replace("+", " ")
    if "%" in object_id:
        yield unquote(object_id)


def _skip(entry: os.DirEntry) -> bool:
    """Hidden/system files, $RECYCLE.BIN and links are never listed."""
    if entry.name.startswith((".", "$")):
        return True
    try:
        if entry.is_symlink() or entry.is_junction():
            return True
        attrs = entry.stat(follow_symlinks=False).st_file_attributes
    except (AttributeError, OSError):
        return False
    return bool(attrs & _HIDDEN_ATTRS)


def natural_key(name: str) -> list:
    """Sort "Episode 2" before "Episode 10"."""
    parts = _DIGITS.split(name.casefold())
    return [int(p) if i % 2 else p for i, p in enumerate(parts)]


def root_id_for(path: str) -> str:
    norm = os.path.normcase(os.path.abspath(path))
    return hashlib.sha1(norm.encode("utf-8")).hexdigest()[:8]


def folder_display_name(path: str) -> str:
    p = Path(path)
    if p.name:
        return p.name
    return f"{(p.drive or str(p)).rstrip(os.sep)} drive"


class NotFound(Exception):
    pass


@dataclass(frozen=True)
class Root:
    id: str
    path: str
    name: str


@dataclass
class Entry:
    object_id: str
    parent_id: str
    title: str
    is_dir: bool
    path: str | None = None
    size: int = 0
    kind: str | None = None
    mime: str | None = None
    child_count: int = 0
    media_path: str = ""  # "<root>/<real>/<names>", for /media URLs


class Library:
    def __init__(self, folders: list[str], title: str = "Media"):
        self.title = title
        roots: dict[str, Root] = {}
        for folder in folders:
            path = os.path.abspath(folder)
            rid = root_id_for(path)
            roots.setdefault(rid, Root(rid, path, folder_display_name(path)))
        counts = Counter(r.name.casefold() for r in roots.values())
        self._roots = {
            rid: r if counts[r.name.casefold()] == 1
            else Root(r.id, r.path, f"{r.name} ({os.path.dirname(r.path)})")
            for rid, r in roots.items()
        }

    @property
    def roots(self) -> list[Root]:
        return list(self._roots.values())

    # -- lookups -----------------------------------------------------------

    def entry(self, object_id: str) -> Entry:
        """Metadata for one object (folder or media file)."""
        if object_id == ROOT_ID:
            return Entry(ROOT_ID, ROOT_PARENT_ID, self.title, True,
                         child_count=len(self._available_roots()))
        root, parts, path = self._locate(object_id)
        canonical = make_id(root.id, parts)
        parent_id = make_id(root.id, parts[:-1]) if parts else ROOT_ID
        media_path = "/".join([root.id, *parts])
        if os.path.isdir(path):
            title = parts[-1] if parts else root.name
            return Entry(canonical, parent_id, title, True, path,
                         child_count=_count_children(path), media_path=media_path)
        kind_mime = media_type(path) if parts else None
        if kind_mime and os.path.isfile(path):
            kind, mime = kind_mime
            return Entry(canonical, parent_id, os.path.splitext(parts[-1])[0], False, path,
                         os.path.getsize(path), kind, mime, media_path=media_path)
        raise NotFound(object_id)

    def resolve_file(self, object_id: str) -> Entry:
        """A media file, by object ID or by its /media path."""
        entry = self.entry(object_id)
        if entry.is_dir:
            raise NotFound(object_id)
        return entry

    def children(self, object_id: str) -> list[Entry]:
        if object_id == ROOT_ID:
            roots = sorted(self._available_roots(), key=lambda r: natural_key(r.name))
            return [Entry(r.id, ROOT_ID, r.name, True, r.path, child_count=_count_children(r.path),
                          media_path=r.id)
                    for r in roots]
        root, parts, path = self._locate(object_id)
        if not os.path.isdir(path):
            raise NotFound(object_id)
        parent_id = make_id(root.id, parts)
        parent_media = "/".join([root.id, *parts])
        dirs: list[Entry] = []
        files: list[Entry] = []
        try:
            with os.scandir(path) as it:
                for item in it:
                    if _skip(item):
                        continue
                    child_id = f"{parent_id}/{encode_name(item.name)}"
                    media_path = f"{parent_media}/{item.name}"
                    try:
                        if item.is_dir():
                            dirs.append(Entry(child_id, parent_id, item.name, True, item.path,
                                              child_count=_count_children(item.path),
                                              media_path=media_path))
                        elif item.is_file() and (kind_mime := media_type(item.name)):
                            kind, mime = kind_mime
                            files.append(Entry(child_id, parent_id, os.path.splitext(item.name)[0],
                                               False, item.path, item.stat().st_size, kind, mime,
                                               media_path=media_path))
                    except OSError:
                        continue
        except OSError as exc:
            raise NotFound(object_id) from exc
        dirs.sort(key=lambda e: natural_key(e.title))
        files.sort(key=lambda e: natural_key(os.path.basename(e.path or e.title)))
        return dirs + files

    # -- helpers -----------------------------------------------------------

    def _available_roots(self) -> list[Root]:
        return [r for r in self._roots.values() if os.path.isdir(r.path)]

    def _locate(self, object_id: str) -> tuple[Root, list[str], str]:
        """(root, real names, real path) for an object ID or a /media path.

        Tries our encoded form first, then the names as written, then the forms
        players turn IDs into (see the module docstring). The first one that
        exists wins; every candidate gets the same safety checks.
        """
        tried: set[tuple[str, ...]] = set()
        for variant in _id_variants(object_id):
            rid, _, rest = variant.partition("/")
            root = self._roots.get(rid)
            if root is None:
                continue
            raw = rest.split("/") if rest else []
            decoded = [decode_name(p) for p in raw]
            candidates = [raw]
            if all(d is not None for d in decoded):
                candidates.insert(0, decoded)
            for parts in candidates:
                key = (rid, *parts)
                if key in tried or not _safe_parts(parts):
                    continue
                tried.add(key)
                try:
                    return root, parts, self._real_path(root, parts)
                except NotFound:
                    continue
        raise NotFound(object_id)

    @staticmethod
    def _real_path(root: Root, parts: list[str]) -> str:
        """Resolve inside the shared folder, refusing anything that escapes it."""
        base = os.path.realpath(root.path)
        target = os.path.realpath(os.path.join(base, *parts))
        try:
            inside = os.path.commonpath([os.path.normcase(base), os.path.normcase(target)]) \
                == os.path.normcase(base)
        except ValueError:  # different drives
            inside = False
        if not inside or not os.path.exists(target):
            raise NotFound("/".join([root.id, *parts]))
        return target


def _safe_parts(parts: list[str]) -> bool:
    return all(p not in ("", ".", "..") and not any(c in p for c in _BAD_PART_CHARS)
               for p in parts)


def _count_children(path: str) -> int:
    count = 0
    try:
        with os.scandir(path) as it:
            for item in it:
                try:
                    if _skip(item):
                        continue
                    if item.is_dir() or (item.is_file() and media_type(item.name)):
                        count += 1
                except OSError:
                    continue
    except OSError:
        return 0
    return count


def count_media_files(path: str, stop: threading.Event | None = None) -> int:
    """Recursively count media files (for the UI). Skips hidden folders and links."""
    total = 0
    stack = [path]
    while stack:
        if stop is not None and stop.is_set():
            break
        current = stack.pop()
        try:
            with os.scandir(current) as it:
                for item in it:
                    try:
                        if _skip(item):
                            continue
                        if item.is_dir():
                            stack.append(item.path)
                        elif item.is_file() and media_type(item.name):
                            total += 1
                    except OSError:
                        continue
        except OSError:
            continue
    return total
