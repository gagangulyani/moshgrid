package com.bitchat.android.mosh

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.FileProvider
import com.bitchat.android.hotspot.QrCodeGenerator
import java.io.File

/**
 * The picture sent with an invite: a black card with a white QR tile that holds the invite LINK (never the
 * in-person friend code, which changes every few minutes), the name, and one line on how to use it.
 */
object InvitePicture {
    private const val FILE_NAME = "moshgrid-invite.png"

    /** Where the white QR tile sits on a card of [sizePx], so tests and drawing agree. */
    internal fun tileRect(sizePx: Int): Rect {
        val side = (sizePx * 0.64f).toInt()
        val left = (sizePx - side) / 2
        val top = (sizePx * 0.2f).toInt()
        return Rect(left, top, left + side, top + side)
    }

    /** Blocking; call off the main thread. Null when the QR could not be made. */
    fun render(name: String, link: String, sizePx: Int = 1080): Bitmap? {
        val tile = tileRect(sizePx)
        val pad = (tile.width() * 0.05f).toInt()
        val qr = QrCodeGenerator.generateUrlQr(link, tile.width() - 2 * pad) ?: return null
        val card = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(card)
        canvas.drawColor(Color.BLACK)
        val s = sizePx / 1080f
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }
        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = 44f * s
        text.letterSpacing = 0.15f
        canvas.drawText("MOSHGRID INVITE", sizePx / 2f, sizePx * 0.12f, text)
        canvas.drawRoundRect(
            tile.left.toFloat(), tile.top.toFloat(), tile.right.toFloat(), tile.bottom.toFloat(),
            28f * s, 28f * s, Paint().apply { color = Color.WHITE; isAntiAlias = true }
        )
        canvas.drawBitmap(qr, (tile.left + pad).toFloat(), (tile.top + pad).toFloat(), null)
        text.letterSpacing = 0f
        text.textSize = 64f * s
        canvas.drawText("Add ${name.take(24)}", sizePx / 2f, tile.bottom + sizePx * 0.1f, text)
        text.typeface = Typeface.DEFAULT
        text.textSize = 38f * s
        text.color = Color.LTGRAY
        canvas.drawText("Scan with MoshGrid or a phone camera", sizePx / 2f, tile.bottom + sizePx * 0.17f, text)
        return card
    }

    /** Blocking file write; call off the main thread. Overwrites the one file so nothing piles up. */
    internal fun writeFile(context: Context, bitmap: Bitmap): File {
        val dir = File(context.cacheDir, "invite").apply { mkdirs() }
        val file = File(dir, FILE_NAME)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    /** Writes the picture and returns a shareable content URI for it (blocking; call off the main thread). */
    fun writeToCache(context: Context, bitmap: Bitmap): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".fileprovider", writeFile(context, bitmap))
}
