package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The version history bundled in the app (assets/changes.json), also the source for the website and version.json. */
class ChangesTest {
    private val json = File("src/main/assets/changes.json").readText()

    @Test fun parsesNewestFirstWithHighlights() {
        val all = Changes.parse(json)
        assertTrue(all.size >= 17)
        // The newest entry is the version being built, so a release can't ship without its history.
        val versionName = Regex("""versionName = "([^"]+)"""").find(File("build.gradle.kts").readText())!!.groupValues[1]
        assertEquals(versionName.removeSuffix("-moshgrid"), all.first().version)
        assertTrue(all.all { it.highlights.isNotEmpty() && it.highlights.size <= 5 && it.details.isNotEmpty() })
    }

    @Test fun findsAVersionIgnoringTheSuffix() {
        val all = Changes.parse(json)
        assertEquals("1.5.0", Changes.find(all, "1.5.0-moshgrid")?.version)
        assertNull(Changes.find(all, "9.9.9"))
    }

    @Test fun showsWhatsNewOnlyAfterAnUpdate() {
        assertTrue(Changes.showAfterUpdate(lastSeen = "1.5.0", current = "1.6.0-moshgrid"))
        assertEquals(false, Changes.showAfterUpdate(lastSeen = null, current = "1.6.0"))        // fresh install: no pop-up
        assertTrue(Changes.showAfterUpdate(lastSeen = "1.6.0", current = "1.7.0"))              // 1.7.0 drops the suffix
        assertEquals(false, Changes.showAfterUpdate(lastSeen = "1.6.0", current = "1.6.0-moshgrid"))
    }

    @Test fun badJsonIsEmpty() = assertEquals(0, Changes.parse("nope").size)
}
