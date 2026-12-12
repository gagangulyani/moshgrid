package com.bitchat.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.bitchat.android.ui.theme.BitchatFontFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What every message box (1:1 and groups) is measured from. A line of text and the buttons beside it are both
 * centred in [rowHeight], so they stay level at every text size. Don't line them up with separate paddings.
 */
internal object ComposerMetrics {
    private val FontSize = 16.sp
    private val LineHeight = 22.sp

    /**
     * Height of one line of typed text. From the font size: Android enlarges big text less than small text, and the line
     * grows with the letters, so 22.sp on its own comes out too short when the phone's text is larger.
     */
    val line: Dp @Composable get() = with(LocalDensity.current) { FontSize.toDp() * (LineHeight.value / FontSize.value) }

    /** Height of the box with one line in it, and of the space each button is centred in. */
    val rowHeight: Dp @Composable get() = max(48.dp, line + 20.dp)

    @Composable
    fun textStyle(color: Color): TextStyle = MaterialTheme.typography.bodyMedium.copy(
        color = color, fontFamily = BitchatFontFamily, fontSize = FontSize, lineHeight = LineHeight,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
}

/**
 * Saves the unsent text once typing pauses, and at once when the chat closes or the app goes to the background.
 * Saving encrypts every draft and refreshes the Chats list, so it must never run for each letter.
 */
internal class DraftSaver(initial: String, private val scope: CoroutineScope, private val save: (String) -> Unit) {
    private var saved = initial
    private var current = initial
    private var pending: Job? = null

    fun typed(text: String) {
        current = text
        pending?.cancel()
        pending = scope.launch { delay(PAUSE_MS); flush() }
    }

    fun flush() {
        if (current == saved) return
        saved = current
        save(current)
    }

    companion object { const val PAUSE_MS = 600L }
}

@Composable
internal fun rememberDraftSaver(chatKey: String, initial: String, save: (String) -> Unit): DraftSaver {
    val scope = rememberCoroutineScope()
    // save belongs to this chat: kept from the first call for chatKey, so a late save can't land in the next chat.
    val saver = remember(chatKey) { DraftSaver(initial, scope, save) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { saver.flush() }
    DisposableEffect(saver) { onDispose { saver.flush() } }
    return saver
}
