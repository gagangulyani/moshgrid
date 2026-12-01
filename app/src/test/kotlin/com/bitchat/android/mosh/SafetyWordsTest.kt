package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

// The 6 safety words both phones show for a pair of friends. Synthetic keys only.
class SafetyWordsTest {
    private val ana = "a1".repeat(32)
    private val ben = "b2".repeat(32)
    private val cy = "c3".repeat(32)

    @Test fun sameWordsOnBothPhones() = assertEquals(SafetyWords.of(ana, ben), SafetyWords.of(ben, ana))

    @Test fun sixDistinctListWords() {
        val w = SafetyWords.of(ana, ben)
        assertEquals(6, w.size)
        w.forEach { assert(it in SafetyWords.WORDS) { it } }
    }

    @Test fun anotherPersonGetsOtherWords() = assertNotEquals(SafetyWords.of(ana, ben), SafetyWords.of(ana, cy))

    @Test fun keyCaseDoesNotMatter() = assertEquals(SafetyWords.of(ana, ben), SafetyWords.of(ana.uppercase(), ben))

    @Test fun listHas256UniqueWords() = assertEquals(256, SafetyWords.WORDS.toSet().size)

    // Golden: any change to the words or the hashing breaks old pairs comparing with new ones.
    @Test fun goldenWords() = assertEquals(listOf("lock", "tiger", "paint", "scarf", "glass", "lemon"), SafetyWords.of(ana, ben))
}
