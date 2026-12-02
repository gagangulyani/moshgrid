package com.bitchat.android.mosh

import com.bitchat.android.model.DeliveryStatus
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadReceiptPolicyTest {
    @Test fun `receipts on send them and show seen`() {
        assertTrue(ReadReceiptPolicy.send(on = true))
        val read = DeliveryStatus.Read("Ben", Date(0))
        assertEquals(read, ReadReceiptPolicy.shown(read, on = true))
    }

    @Test fun `receipts off send none and show others seen as delivered, as in WhatsApp`() {
        assertFalse(ReadReceiptPolicy.send(on = false))
        val shown = ReadReceiptPolicy.shown(DeliveryStatus.Read("Ben", Date(5)), on = false)
        assertTrue(shown is DeliveryStatus.Delivered)
    }

    @Test fun `other statuses are untouched`() {
        val sent = DeliveryStatus.Sent
        assertEquals(sent, ReadReceiptPolicy.shown(sent, on = false))
    }
}
