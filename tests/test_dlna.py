import xml.etree.ElementTree as ET
from urllib.parse import urlsplit
from xml.sax.saxutils import escape

import pytest

CDS = "urn:schemas-upnp-org:service:ContentDirectory:1"
CMS = "urn:schemas-upnp-org:service:ConnectionManager:1"
NS = {
    "d": "urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/",
    "dc": "http://purl.org/dc/elements/1.1/",
    "upnp": "urn:schemas-upnp-org:metadata-1-0/upnp/",
    "dev": "urn:schemas-upnp-org:device-1-0",
    "e": "urn:schemas-upnp-org:control-1-0",
}
BASE = "http://192.168.1.5:8200"


def soap(service, action, args):
    body = "".join(f"<{k}>{escape(str(v))}</{k}>" for k, v in args.items())
    return (
        '<?xml version="1.0" encoding="utf-8"?>'
        '<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" '
        's:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>'
        f'<u:{action} xmlns:u="{service}">{body}</u:{action}></s:Body></s:Envelope>'
    )


def call(client, service_name, service, action, **args):
    return client.post(
        f"/dlna/control/{service_name}", data=soap(service, action, args), base_url=BASE,
        headers={"SOAPACTION": f'"{service}#{action}"', "Content-Type": 'text/xml; charset="utf-8"'})


def browse(client, object_id, flag="BrowseDirectChildren", start=0, count=0):
    r = call(client, "ContentDirectory", CDS, "Browse", ObjectID=object_id, BrowseFlag=flag,
             Filter="*", StartingIndex=start, RequestedCount=count, SortCriteria="")
    assert r.status_code == 200, r.data
    resp = ET.fromstring(r.data).find(f".//{{{CDS}}}BrowseResponse")
    didl = ET.fromstring(resp.find("Result").text)
    return resp, didl


def test_device_description(lan_client, config):
    r = lan_client.get("/dlna/description.xml")
    assert r.status_code == 200
    root = ET.fromstring(r.data)
    assert root.find(".//dev:friendlyName", NS).text == "Test laptop"
    assert root.find(".//dev:UDN", NS).text == f"uuid:{config.get().device_uuid}"
    assert len(root.findall(".//dev:service", NS)) == 2


def test_service_descriptions_are_valid(lan_client):
    for path in ("/dlna/ContentDirectory.xml", "/dlna/ConnectionManager.xml"):
        ET.fromstring(lan_client.get(path).data)
    scpd = ET.fromstring(lan_client.get("/dlna/ContentDirectory.xml").data)
    names = [a.text for a in scpd.iter("{urn:schemas-upnp-org:service-1-0}name")]
    assert "Browse" in names and "GetSystemUpdateID" in names


def test_icons(lan_client):
    r = lan_client.get("/dlna/icon-120.png")
    assert r.status_code == 200 and r.data.startswith(b"\x89PNG")
    assert lan_client.get("/dlna/icon-7.png").status_code == 404


def test_browse_root_lists_shared_folders(lan_client, rid):
    resp, didl = browse(lan_client, "0")
    containers = didl.findall("d:container", NS)
    assert [(c.get("id"), c.find("dc:title", NS).text) for c in containers] == [(rid, "Movies")]
    assert resp.find("NumberReturned").text == "1"
    assert resp.find("TotalMatches").text == "1"


def test_browse_folder_returns_playable_items(lan_client, rid):
    _, didl = browse(lan_client, rid)
    items = didl.findall("d:item", NS)
    movie = next(i for i in items if i.find("dc:title", NS).text == "Interstellar (2014)")
    res = movie.find("d:res", NS)
    assert movie.find("upnp:class", NS).text == "object.item.videoItem"
    assert res.get("protocolInfo").startswith("http-get:*:video/x-matroska:DLNA.ORG_OP=01")
    assert res.get("size") == "10240"
    assert res.text.startswith(f"{BASE}/media/{rid}/Interstellar")
    # The advertised URL actually serves the file.
    path = urlsplit(res.text).path
    assert lan_client.get(path, headers={"Range": "bytes=0-9"}).status_code == 206


def test_browse_paging(lan_client, rid):
    resp, didl = browse(lan_client, rid, start=1, count=2)
    titles = [e.find("dc:title", NS).text for e in didl]
    assert titles == ["Episode 2", "Episode 10"]
    assert resp.find("NumberReturned").text == "2"
    assert resp.find("TotalMatches").text == "4"


def test_browse_metadata_of_root(lan_client):
    _, didl = browse(lan_client, "0", flag="BrowseMetadata")
    root = didl.find("d:container", NS)
    assert (root.get("id"), root.get("parentID")) == ("0", "-1")
    assert root.find("dc:title", NS).text == "Test laptop"


def test_names_with_xml_characters(lan_client, rid, media_dir):
    (media_dir / "Tom & Jerry's Best.mp4").write_bytes(b"z")  # & and ' must be escaped
    _, didl = browse(lan_client, rid)
    assert "Tom & Jerry's Best" in [e.find("dc:title", NS).text for e in didl]


@pytest.mark.parametrize("object_id", ["nope", "ffffffff", "{rid}/../x"])
def test_unknown_object_is_a_701_fault(lan_client, rid, object_id):
    r = call(lan_client, "ContentDirectory", CDS, "Browse", ObjectID=object_id.format(rid=rid),
             BrowseFlag="BrowseDirectChildren", Filter="*", StartingIndex=0, RequestedCount=0, SortCriteria="")
    assert r.status_code == 500
    assert ET.fromstring(r.data).find(".//e:errorCode", NS).text == "701"


def test_bad_arguments_and_actions(lan_client):
    r = call(lan_client, "ContentDirectory", CDS, "Browse", ObjectID="0", BrowseFlag="Sideways")
    assert ET.fromstring(r.data).find(".//e:errorCode", NS).text == "402"
    r = call(lan_client, "ContentDirectory", CDS, "Frobnicate")
    assert ET.fromstring(r.data).find(".//e:errorCode", NS).text == "401"
    r = lan_client.post("/dlna/control/ContentDirectory", data=b"not xml")
    assert r.status_code == 500


def test_other_content_directory_actions(lan_client):
    r = call(lan_client, "ContentDirectory", CDS, "GetSystemUpdateID")
    assert ET.fromstring(r.data).find(".//Id").text.isdigit()
    r = call(lan_client, "ContentDirectory", CDS, "GetSortCapabilities")
    assert r.status_code == 200


def test_connection_manager(lan_client):
    r = call(lan_client, "ConnectionManager", CMS, "GetProtocolInfo")
    assert "http-get:*:video/x-matroska:*" in ET.fromstring(r.data).find(".//Source").text
    r = call(lan_client, "ConnectionManager", CMS, "GetCurrentConnectionIDs")
    assert ET.fromstring(r.data).find(".//ConnectionIDs").text == "0"


def test_event_subscription_is_accepted(lan_client):
    r = lan_client.open("/dlna/event/ContentDirectory", method="SUBSCRIBE",
                        headers={"CALLBACK": "<http://192.168.1.20:4004/>", "NT": "upnp:event"})
    assert r.status_code == 200
    assert r.headers["SID"].startswith("uuid:")
    assert r.headers["TIMEOUT"] == "Second-1800"


def test_update_id_changes_when_folders_change(ctx, config, tmp_path):
    before = ctx.update_id
    extra = tmp_path / "Music"
    extra.mkdir()
    config.update(folders=[*config.get().folders, str(extra)])
    assert ctx.update_id == before + 1
    assert len(ctx.library.roots) == 2
