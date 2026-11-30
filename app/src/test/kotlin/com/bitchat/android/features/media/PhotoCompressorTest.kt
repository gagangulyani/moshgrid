package com.bitchat.android.features.media

import android.graphics.Bitmap
import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

// Synthetic images only (AGENTS.md privacy rules).
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoCompressorTest {
    @Test fun longest_side_is_at_most_1024() {
        assertEquals(1024 to 683, PhotoCompressor.targetSize(3000, 2000))
        assertEquals(683 to 1024, PhotoCompressor.targetSize(2000, 3000))
        assertEquals(640 to 480, PhotoCompressor.targetSize(640, 480))   // never upscaled
        assertEquals(800 to 533, PhotoCompressor.targetSize(3000, 2000, maxSide = 800))
    }

    @Test fun quality_steps_down_then_size_shrinks() {
        // Fits only at 1024 px and quality 50.
        assertEquals(1024 to 50, PhotoCompressor.chooseScaleAndQuality { side, q -> if (side == 1024 && q <= 50) 90_000 else 150_000 })
        // Never fits at 1024: falls back to 800 px.
        assertEquals(800 to 70, PhotoCompressor.chooseScaleAndQuality { side, _ -> if (side == 800) 80_000 else 200_000 })
        // Never fits: smallest settings.
        assertEquals(320 to 40, PhotoCompressor.chooseScaleAndQuality { _, _ -> 500_000 })
    }

    // Size and WebP format need Android's real encoder (Robolectric writes PNG for WEBP): checked on an
    // emulator by the photo_compress_check hook in mosh_e2e.py. Here: what it must never carry.
    @Test fun output_has_no_exif() {
        val bmp = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        val out = PhotoCompressor.compress(bmp, ExifInterface.ORIENTATION_NORMAL)
        assertTrue(out.isNotEmpty())
        val exif = ExifInterface(out.inputStream())
        assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        assertNull(exif.latLong)
    }

    @Test fun rotation_is_applied_before_encoding() {
        val bmp = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        val out = PhotoCompressor.compress(bmp, ExifInterface.ORIENTATION_ROTATE_90)
        val decoded = android.graphics.BitmapFactory.decodeByteArray(out, 0, out.size)
        assertEquals(200, decoded.width); assertEquals(400, decoded.height)
    }
}
