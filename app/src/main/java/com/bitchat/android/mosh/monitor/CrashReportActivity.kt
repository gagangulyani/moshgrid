package com.bitchat.android.mosh.monitor

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.bitchat.android.MainActivity

/**
 * The crash screen (1.7.10): what went wrong, with Copy, so it can be sent on without a computer.
 * Plain Android views in its own process (":crash"), with none of MoshGrid's own start-up, so whatever
 * crashed MoshGrid can't crash this screen too.
 */
class CrashReportActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val report = CrashCatcher.read(this) ?: run { finish(); return }
        CrashCatcher.markSeen(this)
        val dp = resources.displayMetrics.density
        val pad = (16 * dp).toInt()

        val title = TextView(this).apply {
            text = "MoshGrid stopped"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
        }
        val line = TextView(this).apply {
            text = "This is where it went wrong. Tap Copy and send it to whoever looks after MoshGrid. " +
                "It has no messages, names or places in it, only the app's own code."
            textSize = 15f
            setPadding(0, pad / 2, 0, pad / 2)
        }
        val details = TextView(this).apply {
            text = report
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(details) }

        val copy = Button(this).apply {
            text = "Copy"
            setOnClickListener {
                val cm = getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("MoshGrid crash", report))
                // Android 13+ shows its own "Copied" note.
                if (Build.VERSION.SDK_INT < 33) Toast.makeText(this@CrashReportActivity, "Copied", Toast.LENGTH_SHORT).show()
            }
        }
        val open = Button(this).apply {
            text = "Open MoshGrid"
            setOnClickListener {
                startActivity(Intent(this@CrashReportActivity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
            }
        }
        val close = Button(this).apply { text = "Close"; setOnClickListener { finish() } }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(copy); addView(open); addView(close)
        }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(title)
            addView(line)
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(buttons)
        }
        // Edge to edge on Android 15+: keep the content clear of the status and navigation bars.
        val root = FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        setContentView(root)
    }
}
