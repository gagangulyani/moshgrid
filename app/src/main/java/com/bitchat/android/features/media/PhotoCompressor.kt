package com.bitchat.android.features.media

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream

/**
 * Shrinks a photo on the phone before it is sent, over Bluetooth or the relay.
 * - Longest side at most 1024 px (never upscaled), WebP, quality 70 stepping down to 40, until it
 *   fits in [MAX_BYTES]; if it never fits, 800 px and the same steps.
 * - The picture is turned upright first, then encoded from pixels: the output carries no EXIF at
 *   all (no GPS, no camera model, no time), which is the point.
 */
object PhotoCompressor {
    const val MAX_BYTES = 100_000
    // 1024 then 800 (spec); smaller sides only as a last resort so the cap always holds.
    private val SIDES = listOf(1024, 800, 640, 480, 320)
    private val QUALITIES = listOf(70, 60, 50, 40)

    fun targetSize(width: Int, height: Int, maxSide: Int = 1024): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (longest <= maxSide) return width to height
        val scale = maxSide.toDouble() / longest
        return Math.round(width * scale).toInt().coerceAtLeast(1) to Math.round(height * scale).toInt().coerceAtLeast(1)
    }

    /** First (side, quality) whose encoded size fits; the smallest settings when none does. */
    fun chooseScaleAndQuality(sides: List<Int> = SIDES, maxBytes: Int = MAX_BYTES, encode: (maxSide: Int, quality: Int) -> Int): Pair<Int, Int> {
        for (side in sides) for (q in QUALITIES) if (encode(side, q) <= maxBytes) return side to q
        return sides.last() to QUALITIES.last()
    }

    fun compress(src: Bitmap, exifOrientation: Int, sides: List<Int> = SIDES, maxBytes: Int = MAX_BYTES): ByteArray {
        val upright = rotate(src, exifOrientation)
        val scaled = HashMap<Int, Bitmap>()
        val encoded = HashMap<Pair<Int, Int>, ByteArray>()
        fun bitmapFor(side: Int) = scaled.getOrPut(side) {
            val (w, h) = targetSize(upright.width, upright.height, side)
            if (w == upright.width && h == upright.height) upright else Bitmap.createScaledBitmap(upright, w, h, true)
        }
        fun encode(side: Int, q: Int) = encoded.getOrPut(side to q) {
            ByteArrayOutputStream().also { bitmapFor(side).compress(webp(), q, it) }.toByteArray()
        }
        val choice = chooseScaleAndQuality(sides, maxBytes) { side, q -> encode(side, q).size }
        return encode(choice.first, choice.second)
    }

    @Suppress("DEPRECATION")
    private fun webp(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    private fun rotate(b: Bitmap, orientation: Int): Bitmap {
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return b
        }
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(degrees) }, true)
    }
}
