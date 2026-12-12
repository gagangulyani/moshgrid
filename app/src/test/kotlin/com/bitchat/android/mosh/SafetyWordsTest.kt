package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

// The 6 safety words both phones show for a pair of friends. Synthetic keys only.
class SafetyWordsTest {
    private val ana = "a1".repeat(32)
    private val ben = "b2".repeat(32)
    private val cy = "c3".repeat(32)
    private val an = "d4".repeat(32); private val bn = "e5".repeat(32); private val forged = "f6".repeat(32)
    private fun words(me: String, myNet: String, them: String, theirNet: String) = SafetyWords.of(me, myNet, them, theirNet)

    @Test fun aForgedInternetKeyChangesTheWords() = assertNotEquals(words(ana, an, ben, bn), words(ana, an, ben, forged))

    @Test fun sameWordsOnBothPhones() = assertEquals(words(ana, an, ben, bn), words(ben, bn, ana, an))

    @Test fun sixDistinctListWords() {
        val w = words(ana, an, ben, bn)
        assertEquals(6, w.size)
        w.forEach { assert(it in SafetyWords.WORDS) { it } }
    }

    @Test fun anotherPersonGetsOtherWords() = assertNotEquals(words(ana, an, ben, bn), words(ana, an, cy, bn))

    @Test fun keyCaseDoesNotMatter() = assertEquals(words(ana, an, ben, bn), words(ana.uppercase(), an, ben, bn.uppercase()))

    @Test fun listHas256UniqueWords() = assertEquals(256, SafetyWords.WORDS.toSet().size)

    // Golden: any change to the words or the hashing breaks old pairs comparing with new ones.
    @Test fun goldenWords() = assertEquals(listOf("duck", "bread", "gold", "turtle", "fan", "net"), words(ana, an, ben, bn))
}
