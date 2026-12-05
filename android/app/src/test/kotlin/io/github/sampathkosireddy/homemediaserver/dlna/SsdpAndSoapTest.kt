package io.github.sampathkosireddy.homemediaserver.dlna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SsdpAndSoapTest {
    private val uuid = "11111111-2222-3333-4444-555555555555"
    private val location = "http://192.168.1.26:8200/dlna/description.xml"

    private fun search(st: String, man: String = "\"ssdp:discover\"", mx: String = "2") =
        "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: $man\r\nMX: $mx\r\nST: $st\r\n\r\n"

    @Test
    fun answersSearchesForEverythingWeAre() {
        val (mx, all) = SsdpMessages.replies(search("ssdp:all"), uuid, location, "test")!!
        assertEquals(2, mx)
        assertEquals(5, all.size)
        assertTrue(all.all { "LOCATION: $location" in it && it.startsWith("HTTP/1.1 200 OK") })
        // ssdp:all replies carry each specific target as ST.
        assertTrue(all.any { "ST: $DEVICE_TYPE\r\n" in it && "USN: uuid:$uuid::$DEVICE_TYPE" in it })

        val (_, one) = SsdpMessages.replies(search(DEVICE_TYPE), uuid, location, "test")!!
        assertEquals(1, one.size)
        assertTrue("ST: $DEVICE_TYPE\r\n" in one.single())
    }

    @Test
    fun ignoresOtherPackets() {
        assertNull(SsdpMessages.replies(search("urn:schemas-upnp-org:device:MediaRenderer:1"), uuid, location, "t"))
        assertNull(SsdpMessages.replies(search("ssdp:all", man = "\"nope\""), uuid, location, "t"))
        assertNull(SsdpMessages.replies("NOTIFY * HTTP/1.1\r\nNT: upnp:rootdevice\r\n\r\n", uuid, location, "t"))
        assertNull(SsdpMessages.replies("garbage", uuid, location, "t"))
    }

    @Test
    fun mxIsClamped() {
        assertEquals(5, SsdpMessages.replies(search("ssdp:all", mx = "120"), uuid, location, "t")!!.first)
        assertEquals(1, SsdpMessages.replies(search("ssdp:all", mx = "x"), uuid, location, "t")!!.first)
    }

    @Test
    fun notifyMessages() {
        val alive = SsdpMessages.notify("upnp:rootdevice", "uuid:$uuid::upnp:rootdevice", location, true, "t")
        assertTrue("NTS: ssdp:alive" in alive && "LOCATION: $location" in alive && alive.endsWith("\r\n\r\n"))
        val bye = SsdpMessages.notify("upnp:rootdevice", "uuid:$uuid::upnp:rootdevice", null, false, "t")
        assertTrue("NTS: ssdp:byebye" in bye && "LOCATION" !in bye)
    }

    @Test
    fun parsesSoapWithAnyPrefixes() {
        val body = """<?xml version="1.0"?>
            <SOAP-ENV:Envelope xmlns:SOAP-ENV="http://schemas.xmlsoap.org/soap/envelope/">
              <SOAP-ENV:Body>
                <m:Browse xmlns:m="urn:schemas-upnp-org:service:ContentDirectory:1">
                  <ObjectID>0</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag>
                  <Filter>*</Filter><StartingIndex>0</StartingIndex><RequestedCount>200</RequestedCount>
                  <SortCriteria/>
                </m:Browse>
              </SOAP-ENV:Body>
            </SOAP-ENV:Envelope>""".toByteArray()
        val (action, args) = Soap.parseRequest(body)
        assertEquals("Browse", action)
        assertEquals("0", args["ObjectID"])
        assertEquals("200", args["RequestedCount"])
        assertEquals("", args["SortCriteria"])
    }

    @Test
    fun badSoapIsAnInvalidAction() {
        val e = assertThrows(SoapError::class.java) { Soap.parseRequest("not xml".toByteArray()) }
        assertEquals(401, e.code)
        val doctype = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY a "b">]><x>&a;</x>""".toByteArray()
        assertThrows(SoapError::class.java) { Soap.parseRequest(doctype) }
    }

    @Test
    fun didlEscapesAndQuotes() {
        val entry = Entry("r/a~26b", "r", "Tom & \"Jerry\"", false, 5, MediaTypes.Kind.VIDEO, "video/mp4",
            mediaPath = "r/Tom & Jerry #1.mp4")
        val xml = Didl.document(listOf(entry), "http://1.2.3.4:8200")
        assertTrue(xml, "<dc:title>Tom &amp; \"Jerry\"</dc:title>" in xml)
        assertTrue(xml, ">http://1.2.3.4:8200/media/r/Tom%20%26%20Jerry%20%231.mp4</res>" in xml)
        assertTrue(xml, "protocolInfo=\"http-get:*:video/mp4:DLNA.ORG_OP=01;" in xml)
    }
}
