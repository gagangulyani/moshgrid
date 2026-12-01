package com.bitchat.android.mosh

import android.content.Context
import com.bitchat.android.model.DeliveryStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.Date

@RunWith(RobolectricTestRunner::class)
class BroadcastBookTest {
    private fun prefs() = RuntimeEnvironment.getApplication().getSharedPreferences("broadcast-test", Context.MODE_PRIVATE)
        .also { it.edit().clear().commit() }

    @Test
    fun keeps_the_last_50() {
        var now = 1_000L
        val book = BroadcastBook(prefs()) { now }
        repeat(55) { i -> now = 1_000L + i; book.add("msg $i", mapOf("peer-a" to "id-$i")) }
        val recent = book.recent()
        assertEquals(50, recent.size)
        assertEquals("msg 5", recent.first().text)
        assertEquals("msg 54", recent.last().text)
        assertEquals(1_054L, recent.last().sentAtMs)
    }

    @Test
    fun survives_reload_from_prefs() {
        val p = prefs()
        BroadcastBook(p) { 42L }.add("Meet at the sound desk", mapOf("peer-a" to "id-1", "peer-b" to "id-2"))
        val again = BroadcastBook(p) { 99L }.recent()
        assertEquals(listOf(BroadcastBook.Broadcast("Meet at the sound desk", 42L, mapOf("peer-a" to "id-1", "peer-b" to "id-2"))), again)
    }

    @Test
    fun a_damaged_store_reads_as_empty() {
        val p = prefs()
        p.edit().putString("broadcasts_v1", "{not json").commit()
        assertEquals(emptyList<BroadcastBook.Broadcast>(), BroadcastBook(p) { 0L }.recent())
    }

    @Test
    fun wipe_forgets_every_broadcast() {
        val p = prefs()
        BroadcastBook(p) { 1L }.add("hi", mapOf("a" to "m1"))
        BroadcastBook(p) { 2L }.wipe()
        assertEquals(emptyList<BroadcastBook.Broadcast>(), BroadcastBook(p) { 3L }.recent())
    }

    @Test
    fun broadcast_counts_delivered_per_recipient() {
        val b = BroadcastBook.Broadcast("hi", 0L, mapOf("a" to "m1", "b" to "m2", "c" to "m3", "d" to "m4", "e" to "m5", "f" to "m6"))
        val status = mapOf(
            "m1" to DeliveryStatus.Delivered("a", Date(1)),
            "m2" to DeliveryStatus.Read("b", Date(2)),
            "m3" to DeliveryStatus.PartiallyDelivered(1, 2),
            "m4" to DeliveryStatus.Sent,
            "m5" to DeliveryStatus.Failed("no route"),
        )
        assertEquals(3, gotIt(b) { status[it] })
    }

    @Test
    fun picks_start_with_everyone_and_tick_new_friends() {
        // First time: nobody unticked, so everyone is picked.
        assertEquals(setOf("a", "b", "c"), broadcastPicks(listOf("a", "b", "c"), unticked = emptySet()))
        // "b" was unticked last time, "d" is new (starts ticked), "x" was removed (dropped silently).
        assertEquals(setOf("a", "c", "d"), broadcastPicks(listOf("a", "b", "c", "d"), unticked = setOf("b", "x")))
        // Saving keeps only who is unticked now.
        assertEquals(setOf("b"), broadcastUnticked(listOf("a", "b", "c"), picked = setOf("a", "c")))
    }
}
