package com.bitchat.android.mosh

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Alert friends" from outside the app (1.8, W5.4): the app icon's long-press shortcut and a Quick Settings tile.
 * Both only open the Alert screen; sending still needs the 3-second hold there, so a pocket tap can't alert anyone.
 */
object AlertShortcut {
    const val ACTION = "com.moshgrid.action.ALERT"

    private val _requests = MutableStateFlow(0L)
    /** Non-zero while a request waits for the app's screen to open Alert. */
    val requests: StateFlow<Long> = _requests.asStateFlow()
    fun request() { _requests.value = System.nanoTime() }
    fun taken() { _requests.value = 0L }

    fun intent(context: android.content.Context): Intent =
        Intent(ACTION).setClassName(context, "com.bitchat.android.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** Quick Settings tile "Alert friends": opens the app on the Alert screen (the phone asks to unlock first). */
class AlertTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val intent = AlertShortcut.intent(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION") startActivityAndCollapse(intent)
        }
    }
}
