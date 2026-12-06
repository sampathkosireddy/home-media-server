"""The LAN-facing web app the TV talks to: DLNA documents, control, and media files."""

from __future__ import annotations

import logging
import uuid

from flask import Flask, Response, abort, request

from . import APP_NAME
from .dlna import descriptions as desc
from .dlna.soap import (ConnectionManager, ContentDirectory, SoapError, fault_envelope,
                        parse_request, response_envelope)
from .library import NotFound, all_mime_types
from .media import media_response

log = logging.getLogger(__name__)

XML = 'text/xml; charset="utf-8"'


def create_lan_app(ctx) -> Flask:
    """`ctx` is a controller.AppContext (config, library, streams, update id)."""
    app = Flask(__name__)
    services = {
        "ContentDirectory": ContentDirectory(lambda: ctx.library, lambda: ctx.update_id),
        "ConnectionManager": ConnectionManager(all_mime_types()),
    }

    def base_url() -> str:
        return f"http://{request.host}"

    @app.get("/")
    def index():
        name = ctx.config.get().friendly_name
        return Response(f"{APP_NAME} is running as “{name}”.\n", mimetype="text/plain")

    @app.get(desc.DESCRIPTION_PATH)
    def description():
        s = ctx.config.get()
        return Response(desc.device_description(s.friendly_name, s.device_uuid), mimetype=XML)

    @app.get(desc.CDS_SCPD_PATH)
    def cds_scpd():
        return Response(desc.CONTENT_DIRECTORY_SCPD, mimetype=XML)

    @app.get(desc.CMS_SCPD_PATH)
    def cms_scpd():
        return Response(desc.CONNECTION_MANAGER_SCPD, mimetype=XML)

    @app.get("/dlna/icon-<int:size>.png")
    def icon(size: int):
        if size not in desc.ICON_SIZES:
            abort(404)
        from .icon import icon_png
        return Response(icon_png(size), mimetype="image/png")

    @app.post("/dlna/control/<service>")
    def control(service: str):
        handler = services.get(service)
        if handler is None:
            abort(404)
        ctx.activity.touch()  # browsing counts as activity for the idle timer
        try:
            action, args = parse_request(request.get_data(cache=False))
            out = handler.handle(action, args, base_url())
            body = response_envelope(handler.service_type, action, out)
            return Response(body, 200, mimetype=XML, headers={"EXT": ""})
        except SoapError as err:
            log.info("SOAP %s error %s from %s", service, err, request.remote_addr)
            return Response(fault_envelope(err.code, err.description), 500, mimetype=XML)

    @app.route("/dlna/event/<service>", methods=["SUBSCRIBE", "UNSUBSCRIBE"])
    def events(service: str):
        # We never change state on our own, so accept subscriptions without sending events.
        if request.method == "UNSUBSCRIBE":
            return Response(b"", 200)
        sid = request.headers.get("SID") or f"uuid:{uuid.uuid4()}"
        return Response(b"", 200, headers={"SID": sid, "TIMEOUT": "Second-1800"})

    @app.route("/media/<path:object_id>", methods=["GET", "HEAD"])
    def media(object_id: str):
        ctx.activity.touch()
        try:
            entry = ctx.library.resolve_file(object_id)
        except NotFound:
            abort(404)
        log.info("%s %s range=%s from %s (%s)", request.method, object_id,
                 request.headers.get("Range", "-"), request.remote_addr,
                 request.headers.get("User-Agent", "-"))
        return media_response(entry, request, ctx.streams)

    return app
