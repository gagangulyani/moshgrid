package com.bitchat.android.mosh

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The invite picture: black card, white QR tile holding the invite link, name and a hint line.
// Synthetic names and links only (AGENTS.md privacy rules).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InvitePictureTest {
    private val link = "https://example.invalid/add#" + "A1b2C3d4".repeat(30)

    @Test fun renderReturnsASquareBitmapOfSizePx() {
        val bmp = InvitePicture.render("Jo", link, 720)
        assertNotNull(bmp)
        assertEquals(720, bmp!!.width)
        assertEquals(720, bmp.height)
    }

    @Test fun theQrDecodesBackToTheLink() {
        val bmp = InvitePicture.render("Jo", link, 1080)!!
        val tile = InvitePicture.tileRect(1080)
        val crop = Bitmap.createBitmap(bmp, tile.left, tile.top, tile.width(), tile.height())
        val px = IntArray(crop.width * crop.height)
        crop.getPixels(px, 0, crop.width, 0, 0, crop.width, crop.height)
        val src = RGBLuminanceSource(crop.width, crop.height, px)
        val result = QRCodeReader().decode(
            BinaryBitmap(HybridBinarizer(src)), mapOf(DecodeHintType.TRY_HARDER to true)
        )
        assertEquals(link, result.text)
    }

    @Test fun everyTextLineFitsOnTheCard() {
        for (size in listOf(400, 720, 1080)) {
            InvitePicture.textLines(size).forEach { line ->
                val paint = android.graphics.Paint().apply { textSize = line.textSize }
                // Robolectric may report no font metrics; never trust a descent below 30% of the size.
                val descent = maxOf(paint.descent(), line.textSize * 0.3f)
                assertTrue("line at ${line.baseline} on $size px card", line.baseline + descent <= size - size * 0.03f)
                assertTrue(line.baseline - line.textSize >= 0f)
            }
        }
    }

    @Test fun writeToCacheOverwritesOneFile() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Unit tests have no merged manifest, so the FileProvider URI step is checked on a device, not here.
        val bmp = InvitePicture.render("Jo", link, 400)!!
        val first = InvitePicture.writeFile(ctx, bmp)
        val second = InvitePicture.writeFile(ctx, bmp)
        assertEquals(first, second)
        val files = File(ctx.cacheDir, "invite").listFiles()!!
        assertEquals(listOf("moshgrid-invite.png"), files.map { it.name })
        assertTrue(files[0].length() > 0)
    }
}
