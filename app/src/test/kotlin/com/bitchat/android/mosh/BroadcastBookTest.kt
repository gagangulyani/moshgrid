package com.bitchat.android.mosh

import android.content.Context
import com.bitchat.android.model.DeliveryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun records_once_every_send_settles_with_the_ids_that_arrived() {
        val s = BroadcastSends(listOf("a", "b", "c"))
        assertNull(s.settle("a", "m1"))
        assertNull(s.settle("b", null))
        assertNull(s.settle("a", "dup"))  // a second result for the same friend is ignored
        assertEquals(BroadcastSends.Outcome(mapOf("a" to "m1", "c" to "m3"), notSent = listOf("b")), s.settle("c", "m3"))
        assertNull(s.settle("c", "again"))  // settles only once
    }

    @Test
    fun nothing_sent_is_an_outcome_with_no_ids() {
        val s = BroadcastSends(listOf("a", "b"))
        s.settle("a", null)
        assertEquals(BroadcastSends.Outcome(emptyMap(), notSent = listOf("a", "b")), s.settle("b", null))
    }

    @Test
    fun not_sent_line_names_one_or_two_and_counts_more() {
        assertNull(notSentLine(emptyList()))
        assertEquals("Not sent to Ben", notSentLine(listOf("Ben")))
        assertEquals("Not sent to Ben and Jo", notSentLine(listOf("Ben", "Jo")))
        assertEquals("Not sent to 3 friends", notSentLine(listOf("Ben", "Jo", "Kai")))
    }

    @Test
    fun meta_counts_got_it_when_every_status_is_known() {
        val b = BroadcastBook.Broadcast("hi", 0L, mapOf("a" to "m1", "b" to "m2"))
        val status = mapOf("m1" to DeliveryStatus.Read("a", Date(1)), "m2" to DeliveryStatus.Sent)
        assertEquals("To 2 · 1 got it · 20:14", broadcastMeta(b, "20:14") { status[it] })
    }

    @Test
    fun meta_leaves_out_got_it_when_a_status_is_unknown() {
        val b = BroadcastBook.Broadcast("hi", 0L, mapOf("a" to "m1", "b" to "m2"))
        val status = mapOf("m1" to DeliveryStatus.Read("a", Date(1)))
        assertEquals("To 2 · 20:14", broadcastMeta(b, "20:14") { status[it] })
    }

    @Test
    fun recent_is_cached_until_a_broadcast_is_added() {
        val p = prefs()
        val book = BroadcastBook(p) { 5L }
        book.add("one", mapOf("a" to "m1"))
        // Another writer changing the store underneath is not re-read: the book keeps its own copy.
        p.edit().putString("broadcasts_v1", "{not json").commit()
        assertEquals(listOf("one"), book.recent().map { it.text })
        book.add("two", mapOf("a" to "m2"))
        assertEquals(listOf("one", "two"), book.recent().map { it.text })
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

    /** Release builds up to 1.7.10 wrote fields under letters (R8); they must still be read. */
    @Test
    fun broadcasts_saved_by_an_older_release_build_are_read() {
        val p = prefs()
        p.edit().putString("broadcasts_v1", """{"a":[{"a":"Meet at the sound desk","b":42,"c":{"peer-a":"id-1"}},{"b":1},7]}""").commit()
        assertEquals(listOf(BroadcastBook.Broadcast("Meet at the sound desk", 42L, mapOf("peer-a" to "id-1"))), BroadcastBook(p) { 99L }.recent())
    }

    @Test
    fun what_is_saved_uses_fixed_names() {
        val json = BroadcastBook.encode(listOf(BroadcastBook.Broadcast("hi", 1L, mapOf("peer-a" to "id-1"))))
        assertEquals("""{"items":[{"text":"hi","sentAtMs":1,"ids":{"peer-a":"id-1"}}]}""", json)
    }
}
