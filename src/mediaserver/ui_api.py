"""The page and JSON API behind the app window. Listens on 127.0.0.1 only.

Two guards stop other software from driving it: the Host header must be our
own 127.0.0.1 address (blocks DNS-rebinding), and every /api call needs a
random per-run token that only our own page knows (blocks cross-site requests).
"""

from __future__ import annotations

import hmac
import logging
import os
import subprocess
import sys
import webbrowser
from pathlib import Path

from flask import Flask, Response, abort, jsonify, request

from . import __version__, autostart
from .idle import IDLE_CHOICES
from .library import folder_display_name
from .theme import accent_css
from .updates import is_ours

log = logging.getLogger(__name__)

WEB_DIR = Path(__file__).with_name("web")
MAX_NAME_LENGTH = 60
SOURCE_URL = "https://github.com/sampathkosireddy/home-media-server"


class ApiError(Exception):
    pass


def _same_path(a: str, b: str) -> bool:
    return os.path.normcase(os.path.abspath(a)) == os.path.normcase(os.path.abspath(b))


def create_ui_app(ctx, controller, tasks, token: str, window=None, updates=None, idle=None) -> Flask:
    """`window` provides pick_folder() and show(); None when running without a window.
    `updates` is the UpdateChecker and `idle` the IdleWatcher; None leaves them out (as in tests)."""
    app = Flask(__name__, static_folder=str(WEB_DIR), static_url_path="/static")
    app.config["ALLOWED_HOSTS"] = set()  # set once the port is known
    app.config["MAX_CONTENT_LENGTH"] = 64 * 1024

    @app.before_request
    def guard():
        if request.host not in app.config["ALLOWED_HOSTS"]:
            abort(403)
        if request.path.startswith("/api/"):
            if not hmac.compare_digest(request.headers.get("X-Api-Token", ""), token):
                abort(403)
        # Always read the body, even where it isn't used. Closing a connection with
        # unread data makes Windows reset it, which can wipe out our reply before
        # the caller reads it (e.g. a second copy of the app asking us to show).
        request.get_data(cache=True)

    @app.errorhandler(ApiError)
    def api_error(err: ApiError):
        return jsonify(error=str(err)), 400

    @app.after_request
    def no_cache(resp: Response):
        resp.headers["Cache-Control"] = "no-store"
        return resp

    def body() -> dict:
        data = request.get_json(silent=True)
        if not isinstance(data, dict):
            raise ApiError("Expected a JSON object.")
        return data

    def status() -> dict:
        s = ctx.config.get()
        counts = tasks.file_counts
        return {
            "version": __version__,
            "running": controller.running,
            "error": controller.error,
            "warning": controller.warning,
            "name": s.friendly_name,
            "port": s.media_port,
            "network": tasks.network,
            "keeping_awake": tasks.keeping_awake,
            "has_window": window is not None,
            "folders": [
                {"path": f, "name": folder_display_name(f), "files": counts.get(f),
                 "exists": os.path.isdir(f)}
                for f in s.folders
            ],
            "streams": ctx.streams.sessions(),
            "update": updates.status() if updates is not None else None,
            "idle": idle.status() if idle is not None else None,
            "settings": {
                "friendly_name": s.friendly_name,
                "keep_awake": s.keep_awake,
                "close_to_tray": s.close_to_tray,
                "stop_when_idle_minutes": s.stop_when_idle_minutes,
                "start_with_windows": autostart.is_enabled(),
            },
        }

    @app.get("/")
    def index():
        html = ((WEB_DIR / "index.html").read_text(encoding="utf-8")
                .replace("{{TOKEN}}", token)
                .replace("{{ACCENT_CSS}}", accent_css()))
        return Response(html, mimetype="text/html")

    @app.get("/api/status")
    def get_status():
        return jsonify(status())

    @app.post("/api/server")
    def server_action():
        action = body().get("action")
        if action == "start":
            controller.start()
        elif action == "stop":
            controller.stop()
        else:
            raise ApiError("Unknown action.")
        return jsonify(status())

    @app.post("/api/folders")
    def add_folder():
        raw = body().get("path")
        if not isinstance(raw, str) or not raw.strip():
            raise ApiError("Choose a folder to share.")
        path = os.path.abspath(os.path.expanduser(raw.strip().strip('"')))
        if not os.path.isdir(path):
            raise ApiError("That folder doesn't exist.")
        folders = ctx.config.get().folders
        if any(_same_path(path, f) for f in folders):
            raise ApiError("That folder is already shared.")
        ctx.config.update(folders=[*folders, path])
        log.info("Shared folder added: %s", path)
        return jsonify(status())

    @app.delete("/api/folders")
    def remove_folder():
        path = body().get("path")
        if not isinstance(path, str):
            raise ApiError("Missing folder.")
        folders = ctx.config.get().folders
        ctx.config.update(folders=[f for f in folders if not _same_path(f, path)])
        log.info("Shared folder removed: %s", path)
        return jsonify(status())

    @app.post("/api/settings")
    def update_settings():
        data = body()
        changes = {}
        if "friendly_name" in data:
            name = data["friendly_name"]
            if not isinstance(name, str) or not name.strip():
                raise ApiError("Enter a name for your TV to show.")
            if len(name.strip()) > MAX_NAME_LENGTH:
                raise ApiError(f"Keep the name under {MAX_NAME_LENGTH} characters.")
            changes["friendly_name"] = name.strip()
        for key in ("keep_awake", "close_to_tray", "check_for_updates"):
            if key in data:
                if not isinstance(data[key], bool):
                    raise ApiError(f"{key} must be true or false.")
                changes[key] = data[key]
        if "stop_when_idle_minutes" in data:
            minutes = data["stop_when_idle_minutes"]
            if isinstance(minutes, bool) or minutes not in IDLE_CHOICES:
                raise ApiError("Choose how long to wait before turning sharing off.")
            changes["stop_when_idle_minutes"] = minutes
        if changes:
            ctx.config.update(**changes)
            if changes.get("check_for_updates") and updates is not None:
                updates.check_soon()
        if "start_with_windows" in data:
            if not isinstance(data["start_with_windows"], bool):
                raise ApiError("start_with_windows must be true or false.")
            try:
                autostart.set_enabled(data["start_with_windows"])
            except OSError as exc:
                raise ApiError(f"Couldn't change the startup setting ({exc}).") from exc
        return jsonify(status())

    @app.post("/api/check-updates")
    def check_updates():
        """Check GitHub now; the page says what came of it."""
        if updates is None:
            raise ApiError("Update checks aren't available.")
        try:
            updates.check()
        except Exception as exc:  # noqa: BLE001 - offline, GitHub down, rate limit...
            log.info("Update check failed: %s", exc)
            raise ApiError("Couldn't reach GitHub. Try again later.") from exc
        return jsonify(status())

    @app.post("/api/open-update")
    def open_update():
        """Download the newer version in the browser; running it updates this app in place."""
        release = updates.available if updates is not None else None
        if release is None or not is_ours(release.url):
            raise ApiError("No newer version to download.")
        webbrowser.open(release.url)
        return jsonify(ok=True)

    @app.post("/api/open-source")
    def open_source():
        webbrowser.open(SOURCE_URL)
        return jsonify(ok=True)

    @app.post("/api/pick-folder")
    def pick_folder():
        if window is None:
            return jsonify(error="No folder picker without the app window."), 501
        return jsonify(path=window.pick_folder())

    @app.post("/api/fit-window")
    def fit_window():
        """The page reports the height it needs and its current height, in CSS px
        (the same units as the window's logical pixels)."""
        data = body()
        try:
            content, viewport = int(data["content"]), int(data["viewport"])
        except (KeyError, TypeError, ValueError) as exc:
            raise ApiError("Expected content and viewport heights.") from exc
        if window is not None:
            window.fit(content, viewport, center=bool(data.get("center")))
        return jsonify(ok=True)

    @app.post("/api/open-folder")
    def open_folder():
        path = body().get("path")
        if not isinstance(path, str) or not any(_same_path(path, f)
                                                for f in ctx.config.get().folders):
            raise ApiError("That folder isn't shared.")
        if sys.platform == "win32" and os.path.isdir(path):
            os.startfile(path)  # noqa: S606 - opens Explorer on a folder the user shared
        return jsonify(ok=True)

    @app.post("/api/open-network-settings")
    def open_network_settings():
        if sys.platform == "win32":
            os.startfile("ms-settings:network-wifi")  # noqa: S606 - opens the Settings app
        tasks.refresh_network()
        return jsonify(ok=True)

    @app.post("/api/open-firewall-settings")
    def open_firewall_settings():
        if sys.platform == "win32":
            # Control Panel → Windows Defender Firewall → Allow an app through firewall
            subprocess.Popen(["control.exe", "/name", "Microsoft.WindowsFirewall",  # noqa: S603, S607
                              "/page", "pageConfigureApps"])
        tasks.refresh_network()
        return jsonify(ok=True)

    @app.post("/api/refresh-network")
    def refresh_network():
        tasks.refresh_network()
        return jsonify(ok=True)

    @app.post("/api/show")
    def show():
        if window is not None:
            window.show()
        return jsonify(ok=True)

    return app
