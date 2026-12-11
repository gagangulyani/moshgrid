package com.bitchat.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.BitchatMessageType
import com.bitchat.android.mosh.ReplyQuote
import kotlinx.coroutines.launch

/** A reply's quote, resolved on this phone against a real message in the chat (see ReplyQuote). */
data class QuoteView(val name: String, val snippet: String, val targetId: String, val body: String)

/** Quotes for the messages on screen, by message id. */
val LocalQuotes = staticCompositionLocalOf<Map<String, QuoteView>> { emptyMap() }
/** Scroll to a message by id (tapping a quote). */
val LocalJumpTo = staticCompositionLocalOf<((String) -> Unit)?> { null }
/** Start a reply to a message (swipe right, or a screen reader's Reply action). */
val LocalReplyTo = staticCompositionLocalOf<((BitchatMessage) -> Unit)?> { null }

/** What a message reads as when quoted. */
fun quotedText(m: BitchatMessage): String = when {
    com.bitchat.android.mosh.DeletedMessage.isDeleted(m) -> "Deleted message"
    else -> quotedTextOfType(m)
}

private fun quotedTextOfType(m: BitchatMessage): String = when (m.type) {
    BitchatMessageType.Image -> "Photo"
    BitchatMessageType.Audio -> "Voice note"
    else -> m.content
}

/** The box for a reply whose quoted message was deleted for everyone: never the old text. */
const val DELETED_QUOTE = "Deleted message"

/**
 * Resolves every reply in [messages] (oldest first) to the message it quotes. A quote that matches no
 * earlier message gets no box: its line stays as plain text, so a typed "↩ Bob:" can't pose as Bob.
 * Except after a delete for everyone: the quoted text is gone, so an unmatched quote with a deleted
 * message before it shows "Deleted message" (the newest such message), never the snippet it carries.
 */
fun resolveQuotes(messages: List<BitchatMessage>, isMine: (BitchatMessage) -> Boolean, nameOf: (BitchatMessage) -> String): Map<String, QuoteView> {
    val out = HashMap<String, QuoteView>()
    val index = ReplyQuote.Index()
    val byId = HashMap<String, BitchatMessage>(messages.size)
    var lastDeleted: BitchatMessage? = null
    for (m in messages) {
        if (m.type == BitchatMessageType.Message && m.content.startsWith(ReplyQuote.MARK)) {
            ReplyQuote.parse(m.content)?.let { p ->
                val found = index.resolve(p)?.first?.let(byId::getValue)
                val target = found ?: lastDeleted
                if (target != null) {
                    val snippet = if (found == null) DELETED_QUOTE else ReplyQuote.snippetOf(quotedText(target))
                    out[m.id] = QuoteView(if (isMine(target)) "You" else nameOf(target), snippet, target.id, p.body)
                }
            }
        }
        index.add(m.id, quotedText(m))
        byId[m.id] = m
        if (com.bitchat.android.mosh.DeletedMessage.isDeleted(m)) lastDeleted = m
    }
    return out
}

/** The quote at the top of a reply bubble: a coloured bar, who, and one line. Tap to jump to it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuoteBox(quote: QuoteView, accent: Color, modifier: Modifier = Modifier, onLongPress: (() -> Unit)? = null) {
    val jump = LocalJumpTo.current
    Row(
        modifier.height(IntrinsicSize.Min).clip(RoundedCornerShape(8.dp)).background(accent.copy(alpha = 0.12f))
            .then(if (jump != null || onLongPress != null) Modifier.combinedClickable(
                onClickLabel = if (jump != null) "Go to the message" else null,
                onLongClickLabel = if (onLongPress != null) "Message actions" else null,
                onLongClick = onLongPress,
                onClick = { jump?.invoke(quote.targetId) }) else Modifier)
            .semantics(mergeDescendants = true) {},
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(accent))
        Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
            Text(quote.name, color = accent, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
            Text(quote.snippet, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Swipe a message right to reply (WhatsApp). Drags that start at the screen's left edge belong to the
 * system back gesture and are ignored. The bubble follows the finger, then springs back; a screen reader
 * gets a "Reply" action instead.
 */
@Composable
fun Modifier.swipeToReply(message: BitchatMessage): Modifier {
    val reply = LocalReplyTo.current ?: return this
    return swipeToReply(message.id) { reply(message) }
}

/** Swipe right to reply, for any bubble keyed by [key]. */
@Composable
fun Modifier.swipeToReply(key: Any, onReply: (() -> Unit)?): Modifier {
    val reply = onReply ?: return this
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val offset = remember(key) { Animatable(0f) }
    val windowX = remember(key) { floatArrayOf(0f) }
    val threshold = with(density) { 72.dp.toPx() }
    val edge = with(density) { 24.dp.toPx() }
    val maxDrag = with(density) { 96.dp.toPx() }
    return this
        .onGloballyPositioned { windowX[0] = it.positionInWindow().x }
        .semantics { customActions = listOf(CustomAccessibilityAction("Reply") { reply(); true }) }
        .pointerInput(key) {
            var ignore = false
            var fired = false
            detectHorizontalDragGestures(
                onDragStart = { start -> ignore = windowX[0] + start.x < edge; fired = false },
                onDragEnd = { scope.launch { offset.animateTo(0f) } },
                onDragCancel = { scope.launch { offset.animateTo(0f) } },
            ) { change, dx ->
                if (ignore) return@detectHorizontalDragGestures
                val next = (offset.value + dx).coerceIn(0f, maxDrag)
                if (next != offset.value) change.consume()
                scope.launch { offset.snapTo(next) }
                if (!fired && next >= threshold) {
                    fired = true
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    reply()
                }
            }
        }
        .offset { IntOffset(offset.value.toInt(), 0) }
}
