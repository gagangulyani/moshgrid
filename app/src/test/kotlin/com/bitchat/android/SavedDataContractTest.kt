package com.bitchat.android

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * MoshGrid's own code never saves or reads its classes with Gson by reflection (1.7.11). Release builds (R8) rename
 * fields and strip list element types, so reflection works in debug builds and unit tests and breaks on real
 * phones: saved groups read back as maps and stopped start-up in 1.7.9. Write field by field instead (SavedJson).
 *
 * The two files allowed below read classes that proguard-rules.pro keeps whole (venues.json, Nostr events).
 */
class SavedDataContractTest {
    private val allowed = setOf("FindLogic.kt", "MoshAnnouncements.kt")

    @Test fun `no MoshGrid class is saved or read by Gson reflection`() {
        val reflection = Regex("""\bGson\(\)|\.fromJson\(|\.toJson\(|TypeToken""")
        val offenders = File("src/main/java/com/bitchat/android/mosh").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name !in allowed }
            .filter { f -> f.readLines().any { line -> !line.trimStart().startsWith("//") && !line.trimStart().startsWith("*") && reflection.containsMatchIn(line) } }
            .map { it.name }.sorted().toList()
        assertEquals(emptyList<String>(), offenders)
    }
}
