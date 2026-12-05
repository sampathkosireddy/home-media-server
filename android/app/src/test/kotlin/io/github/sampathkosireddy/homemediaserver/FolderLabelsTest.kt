package io.github.sampathkosireddy.homemediaserver

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderLabelsTest {
    @Test
    fun locations() {
        assertEquals("Phone storage › DCIM", FolderLabels.location("primary:DCIM/Camera"))
        assertEquals("Phone storage", FolderLabels.location("primary:Movies"))
        assertEquals("Phone storage › Download › Films", FolderLabels.location("primary:Download/Films/2024"))
        assertEquals("SD card", FolderLabels.location("1A2B-3C4D:Movies"))
        assertEquals("Storage", FolderLabels.location("downloads"))
    }
}
