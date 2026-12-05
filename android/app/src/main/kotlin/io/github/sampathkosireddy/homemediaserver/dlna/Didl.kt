package io.github.sampathkosireddy.homemediaserver.dlna

/** DIDL-Lite: the XML a Browse result uses to describe folders and files. */
object Didl {
    private const val OPEN = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
        "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
        "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" " +
        "xmlns:dlna=\"urn:schemas-dlna-org:metadata-1-0/\">"
    private const val CLOSE = "</DIDL-Lite>"

    private fun itemClass(kind: MediaTypes.Kind?): String = when (kind) {
        MediaTypes.Kind.AUDIO -> "object.item.audioItem.musicTrack"
        MediaTypes.Kind.IMAGE -> "object.item.imageItem.photo"
        else -> "object.item.videoItem"
    }

    /** Path-style URL ending in the real file name, so players can see the extension. */
    fun mediaUrl(baseUrl: String, entry: Entry): String = "$baseUrl/media/${quotePath(entry.mediaPath)}"

    // No childCount on folders: none of VLC, Nova or Kodi reads it, and on a
    // phone counting every subfolder's contents makes each listing slow.
    fun entryXml(entry: Entry, baseUrl: String): String {
        val oid = xmlAttr(entry.objectId)
        val pid = xmlAttr(entry.parentId)
        val title = xmlEscape(entry.title)
        if (entry.isDir) {
            return "<container id=$oid parentID=$pid restricted=\"1\" searchable=\"0\">" +
                "<dc:title>$title</dc:title>" +
                "<upnp:class>object.container.storageFolder</upnp:class></container>"
        }
        val url = xmlEscape(mediaUrl(baseUrl, entry))
        return "<item id=$oid parentID=$pid restricted=\"1\"><dc:title>$title</dc:title>" +
            "<upnp:class>${itemClass(entry.kind)}</upnp:class>" +
            "<res protocolInfo=${xmlAttr(protocolInfo(entry.mime ?: "application/octet-stream"))} " +
            "size=\"${entry.size}\">$url</res></item>"
    }

    fun document(entries: List<Entry>, baseUrl: String): String =
        OPEN + entries.joinToString("") { entryXml(it, baseUrl) } + CLOSE
}
