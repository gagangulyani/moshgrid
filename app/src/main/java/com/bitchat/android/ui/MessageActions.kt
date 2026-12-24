package com.bitchat.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.BitchatMessageType

/** The one-line quote a reply carries as its first line ("↩ Jo: On my way"). */
fun replyQuote(name: String, m: BitchatMessage): String =
    // The receiving phone matches this snippet to the real message (ReplyQuote), so both sides cut it the same way.
    "↩ $name: " + com.bitchat.android.mosh.ReplyQuote.snippetOf(quotedText(m))

/**
 * 1.8.1: the message being held, and its menu. A chat provides one through [LocalMessageMenu]; each message row sits
 * in a [MessageMenuAnchor], so the menu opens beside the message itself, as in WhatsApp's 2026 Android menu.
 */
class MessageMenuState {
    data class Open(val key: String, val mine: Boolean, val entries: List<com.bitchat.android.ui.mosh.MenuEntry?>)
    var open by mutableStateOf<Open?>(null)
}

val LocalMessageMenu = staticCompositionLocalOf<MessageMenuState?> { null }

/** Where the menu goes: on the message's own side, under it if it fits, else above it, else as low as the screen allows. */
object MessageMenuPlace {
    fun at(anchor: IntRect, window: IntSize, menu: IntSize, mine: Boolean, gap: Int, margin: Int): IntOffset {
        val x = if (mine) anchor.right - margin - menu.width else anchor.left + margin
        val below = anchor.bottom + gap
        val above = anchor.top - gap - menu.height
        val lowest = window.height - margin - menu.height
        val y = when { below <= lowest -> below; above >= margin -> above; else -> lowest }
        return IntOffset(x.coerceIn(margin, maxOf(margin, window.width - margin - menu.width)), y.coerceAtLeast(margin))
    }
}

/**
 * Wraps one message row. While its menu is open the row is tinted and the other messages fade, so it's clear which one
 * this is about. [stamp]: the message's content; if it changes (deleted for everyone meanwhile) the menu closes.
 */
@Composable
fun MessageMenuAnchor(key: String, stamp: Any?, content: @Composable () -> Unit) {
    val state = LocalMessageMenu.current ?: return content()
    val held = state.open?.takeIf { it.key == key }
    val tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
    Box(Modifier.fillMaxWidth()
        .graphicsLayer { alpha = if (state.open.let { it != null && it.key != key }) 0.4f else 1f }
        .then(if (held != null) Modifier.background(tint) else Modifier)) {
        content()
        if (held != null) {
            MessageMenuPopup(held) { state.open = null }
            // Also when the row leaves the list: the menu must not come back when it's scrolled into view again.
            DisposableEffect(stamp) { onDispose { if (state.open?.key == key) state.open = null } }
        }
    }
}

@Composable
private fun MessageMenuPopup(open: MessageMenuState.Open, onDismiss: () -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val cs = MaterialTheme.colorScheme
    val place = remember(open, density) {
        val gap = with(density) { 6.dp.roundToPx() }; val margin = with(density) { 12.dp.roundToPx() }
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
                MessageMenuPlace.at(anchorBounds, windowSize, popupContentSize, open.mine, gap, margin)
        }
    }
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(130)) }
    Popup(popupPositionProvider = place, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Surface(shape = com.bitchat.android.ui.mosh.MoshShapes.Card, color = cs.surface, shadowElevation = 8.dp,
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier.semantics { paneTitle = "Message actions" }.graphicsLayer {
                alpha = shown.value; scaleX = 0.9f + 0.1f * shown.value; scaleY = scaleX
                transformOrigin = TransformOrigin(if (open.mine) 1f else 0f, 0f)
            }) {
            Column(Modifier.width(IntrinsicSize.Max).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                com.bitchat.android.ui.mosh.MenuRows(open.entries, onDismiss)
            }
        }
    }
}

/**
 * The rows for one message, most used first: Try again (mine, not sent), Reply, Copy, Message info (mine), Delete.
 * Null leaves a row out; a message deleted for everyone only has Delete.
 */
fun messageEntries(context: android.content.Context, onTryAgain: (() -> Unit)?, onReply: (() -> Unit)?, copyText: String?,
                   onInfo: (() -> Unit)?, onDelete: () -> Unit): List<com.bitchat.android.ui.mosh.MenuEntry?> = buildList {
    fun add(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, danger: Boolean = false, go: () -> Unit) =
        add(com.bitchat.android.ui.mosh.MenuEntry(label, icon, danger, go))
    if (onTryAgain != null) add("Try again", Icons.Outlined.Refresh, go = onTryAgain)
    if (onReply != null) add("Reply", Icons.AutoMirrored.Filled.Reply, go = onReply)
    if (copyText != null) add("Copy", Icons.Outlined.ContentCopy) {
        (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
            .setPrimaryClip(android.content.ClipData.newPlainText("Message", copyText))
        // Android 13 and newer show their own "copied" note.
        if (android.os.Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(context, "Copied", android.widget.Toast.LENGTH_SHORT).show()
    }
    if (onInfo != null) add("Who has it", Icons.Outlined.Info, go = onInfo)
    if (isNotEmpty()) add(null)
    add("Delete", Icons.Outlined.Delete, danger = true, go = onDelete)
}

/** Delete asks first: for everyone (my own text, [onEveryone]) or only on this phone. */
@Composable
fun DeleteMessageDialog(everyoneBody: String?, onEveryone: (() -> Unit)?, onMe: () -> Unit, onDismiss: () -> Unit,
                        everyoneLabel: String = "Delete for both") {
    val cs = MaterialTheme.colorScheme
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("Delete this message?") },
        text = { Text(if (onEveryone != null && everyoneBody != null) everyoneBody
            else "It goes from this phone only.") },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                if (onEveryone != null) TextButton(onClick = { onDismiss(); onEveryone() }) { Text(everyoneLabel, color = cs.error) }
                TextButton(onClick = { onDismiss(); onMe() }) { Text("Delete only for me", color = cs.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        })
}

/** Message info in a 1:1 chat (a group has its own list of who has it). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun MessageInfoSheet(message: BitchatMessage, name: String, onDismiss: () -> Unit) {
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp).padding(top = 24.dp, bottom = 24.dp)) {
            Text("Who has it", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp))
            MessageInfo(message, name)
        }
    }
}
