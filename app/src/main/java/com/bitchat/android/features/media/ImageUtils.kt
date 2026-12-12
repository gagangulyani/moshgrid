package com.bitchat.android.features.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

object ImageUtils {
    /**
     * A received picture, never bigger in memory than about [maxPx] on its long side: a tiny file can unpack to
     * hundreds of megabytes. Null if it isn't a readable picture.
     */
    fun decodeBounded(path: String, maxPx: Int = 2048): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        val long = maxOf(o.outWidth, o.outHeight)
        if (o.outWidth <= 0 || o.outHeight <= 0 || long > 20_000) null
        else BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sampleFor(long, maxPx) })
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

    /** The power of two that brings [longSide] to [maxPx] or less. */
    fun sampleFor(longSide: Int, maxPx: Int): Int { var s = 1; while (longSide / s > maxPx) s *= 2; return s }

    fun downscaleAndSaveToAppFiles(context: Context, uri: Uri, maxDim: Int = 512, quality: Int = 85): String? {
        return try {
            val resolver = context.contentResolver
            val exifRotation = resolver.openInputStream(uri)?.use { getRotationDegreesFromExif(it) } ?: 0

            // Reopen for decode as the previous stream is consumed
            val input = resolver.openInputStream(uri) ?: return null
            val original = BitmapFactory.decodeStream(input)
            input.close()
            original ?: return null

            val oriented = if (exifRotation != 0) rotateBitmap(original, exifRotation) else original

            val scaled = oriented // PhotoCompressor sizes it
            val dir = File(context.filesDir, "images/outgoing").apply { mkdirs() }
            // MoshGrid: upright, ≤1024 px WebP ≤100 KB with no EXIF (PhotoCompressor), from the oriented original.
            val outFile = File(dir, "img_${System.currentTimeMillis()}.webp")
            FileOutputStream(outFile).use { fos -> fos.write(PhotoCompressor.compress(oriented, ExifInterface.ORIENTATION_NORMAL)) }
            try { if (oriented !== original) original.recycle() } catch (_: Exception) {}
            try { if (scaled !== oriented) oriented.recycle() } catch (_: Exception) {}
            outFile.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    fun downscalePathAndSaveToAppFiles(context: Context, path: String, maxDim: Int = 512, quality: Int = 85): String? {
        return try {
            val original = BitmapFactory.decodeFile(path) ?: return null
            val exifRotation = getRotationDegreesFromExif(path)
            val oriented = if (exifRotation != 0) rotateBitmap(original, exifRotation) else original

            val scaled = oriented // PhotoCompressor sizes it
            val dir = File(context.filesDir, "images/outgoing").apply { mkdirs() }
            // MoshGrid: upright, ≤1024 px WebP ≤100 KB with no EXIF (PhotoCompressor), from the oriented original.
            val outFile = File(dir, "img_${System.currentTimeMillis()}.webp")
            FileOutputStream(outFile).use { fos -> fos.write(PhotoCompressor.compress(oriented, ExifInterface.ORIENTATION_NORMAL)) }
            try { if (oriented !== original) original.recycle() } catch (_: Exception) {}
            try { if (scaled !== oriented) oriented.recycle() } catch (_: Exception) {}
            outFile.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    fun loadBitmapWithExifOrientation(path: String): Bitmap? {
        return try {
            val base = BitmapFactory.decodeFile(path) ?: return null
            val rotation = getRotationDegreesFromExif(path)
            if (rotation != 0) rotateBitmap(base, rotation) else base
        } catch (_: Exception) {
            null
        }
    }

    private fun rotateBitmap(src: Bitmap, degrees: Int): Bitmap {
        return try {
            val m = Matrix()
            m.postRotate(degrees.toFloat())
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true).also {
                try { src.recycle() } catch (_: Exception) {}
            }
        } catch (_: Exception) {
            src
        }
    }

    private fun getRotationDegreesFromExif(path: String): Int = try {
        val exif = ExifInterface(path)
        orientationToDegrees(exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL))
    } catch (_: Exception) { 0 }

    private fun getRotationDegreesFromExif(stream: InputStream): Int = try {
        val exif = ExifInterface(stream)
        orientationToDegrees(exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL))
    } catch (_: Exception) { 0 }

    private fun orientationToDegrees(orientation: Int): Int = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        ExifInterface.ORIENTATION_TRANSPOSE -> 90
        ExifInterface.ORIENTATION_TRANSVERSE -> 270
        else -> 0
    }
}
