package com.bitchat.android.ui.mosh

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.DayLabels
import kotlinx.coroutines.delay

/** A centred day pill between messages from different days ("Today", "Yesterday", "Monday", "3 June"). */
@Composable
fun DayPill(label: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(label, fontSize = 12.sp, color = cs.onSurfaceVariant,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(cs.surface)
                .padding(horizontal = 12.dp, vertical = 4.dp).semantics { heading() })
    }
}

/** True when the message at [atMs] starts a new day after [previousAtMs] (or is the first). */
fun startsNewDay(previousAtMs: Long?, atMs: Long): Boolean = previousAtMs == null || !DayLabels.sameDay(previousAtMs, atMs)

/**
 * The day of the message at the top of the screen, floating while the list scrolls and fading
 * out a moment after it stops. [topAtMs] gives that message's time, or null when there is none.
 */
@Composable
fun FloatingDayPill(listState: LazyListState, topAtMs: () -> Long?, modifier: Modifier = Modifier) {
    val label by remember(listState) { derivedStateOf { topAtMs()?.let { DayLabels.label(it) } } }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) shown = true else { delay(1200); shown = false }
    }
    AnimatedVisibility(shown && label != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        DayPill(label ?: "")
    }
}
