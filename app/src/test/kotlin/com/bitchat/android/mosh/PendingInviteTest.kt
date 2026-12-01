package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingInviteTest {
    private var now = 1_700_000_000_000L
    private val saved = HashMap<String, String>()
    private val store = object : PendingInvite.Store {
        override fun read(): String? = saved["p"]
        override fun write(value: String?) { if (value == null) saved.remove("p") else saved["p"] = value }
    }
    private val pending = PendingInvite(store) { now }

    @Test fun `a short code waiting for signal is kept`() {
        pending.keep("K7QX2M9P")
        assertEquals("K7QX2M9P", pending.peek())
    }

    @Test fun `it survives a restart`() {
        pending.keep("K7QX2M9P")
        assertEquals("K7QX2M9P", PendingInvite(store) { now }.peek())
    }

    @Test fun `only the newest one is kept`() {
        pending.keep("K7QX2M9P"); pending.keep("ABCD2345")
        assertEquals("ABCD2345", pending.peek())
    }

    @Test fun `it is dropped after 4 days, like the link`() {
        pending.keep("K7QX2M9P")
        now += 4 * 24 * 3600_000L + 1
        assertNull(pending.peek())
    }

    @Test fun `done clears it`() {
        pending.keep("K7QX2M9P")
        pending.done("K7QX2M9P")
        assertNull(pending.peek())
    }

    @Test fun `done for an older code keeps the newer one`() {
        pending.keep("ABCD2345")
        pending.done("K7QX2M9P")
        assertEquals("ABCD2345", pending.peek())
    }

    @Test fun `erase everything forgets a waiting invite`() {
        pending.keep("K7QX2M9P")
        pending.clear()
        assertNull(pending.peek())
    }

    @Test fun `a broken stored value is ignored`() {
        saved["p"] = "garbage"
        assertNull(pending.peek())
    }

    @Test fun `a key is shown short, in groups of four`() {
        assertEquals("AB12 CD34 EF56", shortKey("ab12cd34ef5678900000000000000000000000000000000000000000000000ff"))
    }
}
