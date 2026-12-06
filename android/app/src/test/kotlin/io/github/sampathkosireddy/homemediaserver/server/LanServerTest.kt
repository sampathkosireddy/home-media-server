package io.github.sampathkosireddy.homemediaserver.server

import io.github.sampathkosireddy.homemediaserver.FileStorage
import io.github.sampathkosireddy.homemediaserver.PLAYER_MANGLING
import io.github.sampathkosireddy.homemediaserver.TRICKY_NAMES
import io.github.sampathkosireddy.homemediaserver.dlna.Library
import io.github.sampathkosireddy.homemediaserver.dlna.Root
import io.github.sampathkosireddy.homemediaserver.dlna.rootIdFor
import io.github.sampathkosireddy.homemediaserver.makeTrickyTree
import io.github.sampathkosireddy.homemediaserver.rawRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Element
import java.io.File
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

/** The real HTTP server and routes on 127.0.0.1, browsing and streaming plain files. */
class LanServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var root: File
    private lateinit var rid: String
    private lateinit var server: HttpServer
    private val streams = StreamRegistry()
    private var port = 0
    private var activity = 0

    @Before
    fun setUp() {
        root = makeTrickyTree(tmp.root)
        rid = rootIdFor(root.path)
        val library = Library(listOf(Root(rid, root.path, "Videos")), FileStorage())
        val info = object : ServerInfo {
            override val appName = "Home Media Server"
            override val version = "0.1.0"
            override val friendlyName = "Test phone & co"
            override val deviceUuid = "11111111-2222-3333-4444-555555555555"
            override val library = library
            override val updateId = 7
            override fun icon(size: Int) = if (size == 48) byteArrayOf(1, 2, 3) else null
        }
        server = HttpServer(LanHandler(info, streams, onActivity = { activity++ }), maxThreads = 4)
        port = server.start(0)
    }

    @After
    fun tearDown() = server.stop()

    private fun browse(objectId: String, flag: String = "BrowseDirectChildren", start: Int = 0, count: Int = 0): Pair<Element, Element> {
        val body = """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
            <u:Browse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
            <ObjectID>${objectId.replace("&", "&amp;").replace("<", "&lt;")}</ObjectID><BrowseFlag>$flag</BrowseFlag>
            <Filter>*</Filter><StartingIndex>$start</StartingIndex><RequestedCount>$count</RequestedCount>
            <SortCriteria></SortCriteria></u:Browse></s:Body></s:Envelope>""".toByteArray()
        val r = rawRequest(port, "POST", "/dlna/control/ContentDirectory", mapOf(
            "Content-Type" to "text/xml; charset=\"utf-8\"",
            "SOAPACTION" to "\"urn:schemas-upnp-org:service:ContentDirectory:1#Browse\"",
        ), body)
        assertEquals(r.text, 200, r.status)
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val envelope = factory.newDocumentBuilder().parse(r.body.inputStream()).documentElement
        val result = envelope.getElementsByTagName("Result").item(0).textContent
        val didl = factory.newDocumentBuilder().parse(result.byteInputStream()).documentElement
        return envelope to didl
    }

    private fun Element.children(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun Element.title() = getElementsByTagName("dc:title").item(0).textContent

    @Test
    fun onlyBrowsingAndPlayingCountAsActivity() {
        // What TVs fetch on their own while discovering servers doesn't keep sharing on.
        rawRequest(port, "GET", "/dlna/description.xml")
        rawRequest(port, "GET", "/dlna/icon-48.png")
        rawRequest(port, "SUBSCRIBE", "/dlna/event/ContentDirectory")
        assertEquals(0, activity)
        browse("0")
        assertEquals(1, activity)
        val (_, didl) = browse(rid)
        val url = didl.children("item").first().getElementsByTagName("res").item(0).textContent
        rawRequest(port, "GET", URI(url).rawPath, mapOf("Range" to "bytes=0-9"))
        assertEquals(3, activity)
    }

    @Test
    fun descriptionAndServiceDocuments() {
        val d = rawRequest(port, "GET", "/dlna/description.xml")
        assertEquals(200, d.status)
        assertTrue(d.text, "<friendlyName>Test phone &amp; co</friendlyName>" in d.text)
        assertTrue("<UDN>uuid:11111111-2222-3333-4444-555555555555</UDN>" in d.text)
        assertEquals(200, rawRequest(port, "GET", "/dlna/ContentDirectory.xml").status)
        assertEquals(200, rawRequest(port, "GET", "/dlna/ConnectionManager.xml").status)
        assertArrayEquals(byteArrayOf(1, 2, 3), rawRequest(port, "GET", "/dlna/icon-48.png").body)
        assertEquals(404, rawRequest(port, "GET", "/dlna/icon-120.png").status)
        assertEquals(404, rawRequest(port, "GET", "/nope").status)
    }

    @Test
    fun browseAndPlayTrickyNamesHoweverPlayersMangleIds() {
        val (_, top) = browse("0")
        val videos = top.children("container").single()
        assertEquals("Videos", videos.title())
        val (_, folder) = browse(videos.getAttribute("id"))
        val evil = folder.children("container").first { it.title() == "Resident Evil" }

        for ((how, mangle) in PLAYER_MANGLING) {
            val (_, meta) = browse(mangle(evil.getAttribute("id")), flag = "BrowseMetadata")
            assertEquals(how, "Resident Evil", meta.children("container").single().title())
            val (_, listing) = browse(mangle(evil.getAttribute("id")))
            val items = listing.children("item")
            assertEquals(how, TRICKY_NAMES.size, items.size)
            for (item in items) {
                val res = item.getElementsByTagName("res").item(0).textContent
                val path = URI(res).rawPath
                val name = io.github.sampathkosireddy.homemediaserver.dlna.Ids.percentDecode(path.substringAfterLast('/'))
                val index = TRICKY_NAMES.indexOf(name)
                assertTrue("$how: $name", index >= 0)
                val got = rawRequest(port, "GET", path)
                assertEquals("$how: $path", 200, got.status)
                assertArrayEquals(ByteArray(100 + index) { index.toByte() }, got.body)
            }
        }
    }

    @Test
    fun pagingAndUnknownIds() {
        val (envelope, page) = browse(rid, start = 1, count = 2)
        assertEquals(2, page.children("container").size + page.children("item").size)
        assertEquals("5", envelope.getElementsByTagName("TotalMatches").item(0).textContent)
        val r = rawRequest(port, "POST", "/dlna/control/ContentDirectory", body = """<?xml version="1.0"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
            <u:Browse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1"><ObjectID>nope/x</ObjectID>
            <BrowseFlag>BrowseMetadata</BrowseFlag></u:Browse></s:Body></s:Envelope>""".toByteArray())
        assertEquals(500, r.status)
        assertTrue(r.text, "<errorCode>701</errorCode>" in r.text)
    }

    @Test
    fun rangesForSeeking() {
        val path = "/media/$rid/Episode%202.mp4"
        File(root, "Episode 2.mp4").writeBytes(ByteArray(1000) { (it % 251).toByte() })
        val full = rawRequest(port, "GET", path)
        assertEquals(200, full.status)
        assertEquals("1000", full.headers["content-length"])
        assertEquals("bytes", full.headers["accept-ranges"])
        assertEquals("video/mp4", full.headers["content-type"])

        val part = rawRequest(port, "GET", path, mapOf("Range" to "bytes=10-19"))
        assertEquals(206, part.status)
        assertEquals("bytes 10-19/1000", part.headers["content-range"])
        assertArrayEquals(ByteArray(10) { ((it + 10) % 251).toByte() }, part.body)

        val tail = rawRequest(port, "GET", path, mapOf("Range" to "bytes=990-"))
        assertEquals(10, tail.body.size)

        assertEquals(416, rawRequest(port, "GET", path, mapOf("Range" to "bytes=1000-")).status)

        val head = rawRequest(port, "HEAD", path)
        assertEquals(200, head.status)
        assertEquals("1000", head.headers["content-length"])
        assertEquals(0, head.body.size)
    }

    @Test
    fun refusesAnythingButSharedMediaFiles() {
        for (bad in listOf("/media/$rid/../secret.mkv", "/media/$rid/%2E%2E/secret.mkv", "/media/$rid/notes.txt",
            "/media/$rid/Resident%20Evil", "/media/nope/secret.mkv")) {
            assertEquals(bad, 404, rawRequest(port, "GET", bad).status)
        }
        assertEquals(405, rawRequest(port, "POST", "/media/$rid/Episode%202.mp4", body = ByteArray(0)).status)
    }

    @Test
    fun subscriptionsAreAccepted() {
        val r = rawRequest(port, "SUBSCRIBE", "/dlna/event/ContentDirectory",
            mapOf("CALLBACK" to "<http://1.2.3.4/cb>", "NT" to "upnp:event"))
        assertEquals(200, r.status)
        assertTrue(r.headers["sid"]!!.startsWith("uuid:"))
        assertEquals("Second-1800", r.headers["timeout"])
    }

    @Test
    fun replySurvivesALateRequestBody() {
        // A client that sends the body in a second packet must still get the reply.
        val r = rawRequest(port, "POST", "/dlna/control/ConnectionManager", body = """<?xml version="1.0"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
            <u:GetProtocolInfo xmlns:u="urn:schemas-upnp-org:service:ConnectionManager:1"/>
            </s:Body></s:Envelope>""".toByteArray(), bodyDelayMs = 300)
        assertEquals(200, r.status)
        assertTrue("http-get:*:video/x-matroska:*" in r.text)
    }

    @Test
    fun streamsAreTracked() {
        rawRequest(port, "GET", "/media/$rid/Episode%2010.mp4", mapOf("User-Agent" to "NovaVideoPlayer/6.6"))
        val sessions = streams.sessions()
        assertEquals(1, sessions.size)
        assertEquals("Episode 10.mp4", sessions.single().fileName)
        assertEquals("Nova", sessions.single().player)
        assertEquals(100, sessions.single().percent)
    }
}
