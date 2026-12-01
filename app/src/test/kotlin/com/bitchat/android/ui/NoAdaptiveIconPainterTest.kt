package com.bitchat.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * painterResource can't load an adaptive icon (R.mipmap.ic_launcher is one on Android 8+): it throws
 * "Only VectorDrawables and rasterized asset types are supported" and the screen crashes (About, 1.6 E2E).
 */
class NoAdaptiveIconPainterTest {
    @Test
    fun noComposeCodeLoadsAMipmapWithPainterResource() {
        val offenders = File("src/main/java").walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> f.readLines().mapIndexedNotNull { i, line ->
                if (Regex("""painterResource\([^)]*R\.mipmap\.""").containsMatchIn(line)) "${f.name}:${i + 1}" else null } }
            .toList()
        assertEquals(emptyList<String>(), offenders)
    }
}
