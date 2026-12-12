package com.bitchat.android.mosh.monitor

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.bitchat.android.features.media.ImageUtils
import com.bitchat.android.features.media.PhotoCompressor
import com.bitchat.android.mosh.MoshMonitor

/** A screenshot for "Report a problem": made small on the phone, with nothing stored in the file but the picture. */
object ReportPicture {
    const val MAX = 3
    /** Three of these, as text, stay well under the error server's 5 MB a report. */
    const val MAX_BYTES = 250_000
    /** Taller than a chat photo, so small text in a phone screenshot stays readable. */
    private val SIDES = listOf(1920, 1600, 1280, 1024, 800, 480)
    val KEY = Regex("^screenshot_[1-$MAX]$")

    /** Off the main thread. Null if it can't be read as a picture. */
    fun read(context: Context, uri: Uri): ByteArray? = try {
        val cr = context.contentResolver
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) }
        val long = maxOf(size.outWidth, size.outHeight)
        if (size.outWidth <= 0 || size.outHeight <= 0) null
        else cr.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = ImageUtils.sampleFor(long, 4096) })
        }?.let { bitmap ->
            val turn = cr.openInputStream(uri)?.use { runCatching { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrNull() } ?: 1
            PhotoCompressor.compress(bitmap, turn, SIDES, MAX_BYTES).takeIf { it.size <= MAX_BYTES }
        }
    } catch (e: Exception) {
        MoshMonitor.failed("report_picture_failed", e); null
    } catch (_: OutOfMemoryError) { null }
}
