package io.github.sampathkosireddy.homemediaserver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The icon choices only work if the manifest has a matching launcher entry for each. */
class AppIconTest {
    private val android = "http://schemas.android.com/apk/res/android"

    private val allAliases: Map<String, Element> by lazy {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = factory.newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val nodes = doc.getElementsByTagName("activity-alias")
        (0 until nodes.length).map { nodes.item(it) as Element }
            .associateBy { it.getAttributeNS(android, "name").removePrefix(".") }
    }

    /** The launcher entries: every alias the home screen can show. */
    private val aliases get() = allAliases.filterValues { it.getElementsByTagName("category").length > 0 }

    @Test
    fun theNudgeEntryIsNotAWayIntoTheApp() {
        val nudge = allAliases.getValue(AppIcon.NUDGE_ALIAS)
        assertEquals("false", nudge.getAttributeNS(android, "exported"))
        assertEquals("false", nudge.getAttributeNS(android, "enabled"))
        assertEquals(0, nudge.getElementsByTagName("intent-filter").length)
        assertEquals(AppIcon.entries.size + 1, allAliases.size)
    }

    @Test
    fun everyChoiceHasALauncherEntry() {
        assertEquals(AppIcon.entries.map { it.alias }.toSet(), aliases.keys)
        for ((name, alias) in aliases) {
            assertEquals(name, ".AppActivity", alias.getAttributeNS(android, "targetActivity"))
            assertEquals(name, "true", alias.getAttributeNS(android, "exported"))
            assertTrue(name, alias.getAttributeNS(android, "icon").startsWith("@mipmap/ic_launcher"))
            val category = (alias.getElementsByTagName("category").item(0) as Element).getAttributeNS(android, "name")
            assertEquals(name, "android.intent.category.LAUNCHER", category)
        }
    }

    @Test
    fun onlyTheThemeMatchingIconStartsEnabled() {
        val enabled = aliases.filterValues { it.getAttributeNS(android, "enabled") != "false" }.keys
        assertEquals(setOf(AppIcon.MATCH_THEME.alias), enabled)
        // Versions up to 0.3.0 put ".MainActivity" on the home screen; keeping the name keeps that icon.
        assertEquals("MainActivity", AppIcon.MATCH_THEME.alias)
    }

    @Test
    fun namespaceIsTheOneTheBuildUses() {
        // AppIcon spells the namespace out (the release build renames classes); keep it in step with Gradle.
        val gradle = File("build.gradle.kts").readText()
        assertTrue(gradle.contains("namespace = \"${AppIcon.MANIFEST_NAMESPACE}\""))
    }

    @Test
    fun eachChoiceUsesItsOwnIcon() {
        assertEquals("@mipmap/ic_launcher", aliases.getValue(AppIcon.MATCH_THEME.alias).getAttributeNS(android, "icon"))
        assertEquals("@mipmap/ic_launcher_light", aliases.getValue(AppIcon.LIGHT.alias).getAttributeNS(android, "icon"))
        assertEquals("@mipmap/ic_launcher_dark", aliases.getValue(AppIcon.DARK.alias).getAttributeNS(android, "icon"))
    }
}
