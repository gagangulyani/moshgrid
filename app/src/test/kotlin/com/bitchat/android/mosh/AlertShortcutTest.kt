package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** "Alert friends" app icon shortcut and Quick Settings tile (1.8, W5.4): declared and wired to the same action. */
class AlertShortcutTest {
    private val ns = "http://schemas.android.com/apk/res/android"
    private fun xml(path: String) = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(File(path)).documentElement
    private fun Element.all(tag: String): List<Element> =
        getElementsByTagName(tag).let { l -> (0 until l.length).map { l.item(it) as Element } }
    private val manifest = xml("src/main/AndroidManifest.xml")

    @Test fun `MainActivity takes the alert action`() {
        val main = manifest.all("activity").single { it.getAttributeNS(ns, "name") == "com.bitchat.android.MainActivity" ||
            it.getAttributeNS(ns, "name") == ".MainActivity" }
        val actions = main.all("action").map { it.getAttributeNS(ns, "name") }
        assertTrue(actions.toString(), AlertShortcut.ACTION in actions)
    }

    @Test fun `the Quick Settings tile is declared, bound only by the system`() {
        val tile = manifest.all("service").single { it.getAttributeNS(ns, "name") == ".mosh.AlertTileService" }
        assertEquals("android.permission.BIND_QUICK_SETTINGS_TILE", tile.getAttributeNS(ns, "permission"))
        assertEquals(listOf("android.service.quicksettings.action.QS_TILE"), tile.all("action").map { it.getAttributeNS(ns, "name") })
        assertEquals(".mosh.AlertTileService", "." + AlertTileService::class.java.name.removePrefix("com.bitchat.android."))
    }

    @Test fun `the app icon shortcut opens MainActivity with the alert action`() {
        val shortcut = xml("src/main/res/xml/shortcuts.xml").all("shortcut").single { it.getAttributeNS(ns, "shortcutId") == "alert" }
        val intent = shortcut.all("intent").single()
        assertEquals(AlertShortcut.ACTION, intent.getAttributeNS(ns, "action"))
        assertEquals("com.bitchat.android.MainActivity", intent.getAttributeNS(ns, "targetClass"))
    }

    @Test fun `a request is taken once`() {
        AlertShortcut.request()
        assertTrue(AlertShortcut.requests.value != 0L)
        AlertShortcut.taken()
        assertEquals(0L, AlertShortcut.requests.value)
    }
}
