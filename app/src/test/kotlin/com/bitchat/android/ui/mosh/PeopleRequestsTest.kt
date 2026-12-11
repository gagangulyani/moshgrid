package com.bitchat.android.ui.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PeopleRequestsTest {
    @Test fun `setup's we're together opens Add a friend on the Scan tab, once`() {
        PeopleRequests.openAddFriend(scan = true)
        assertEquals(true, PeopleRequests.take())
        assertNull(PeopleRequests.take())
        PeopleRequests.openAddFriend(scan = false)
        assertEquals(false, PeopleRequests.take())
    }
}
