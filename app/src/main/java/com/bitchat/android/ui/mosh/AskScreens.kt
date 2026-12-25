package com.bitchat.android.ui.mosh

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.LocationUpdate
import com.bitchat.android.mosh.whereabouts

/**
 * What a friend asks of me on the whole screen, also over the lock screen: one sentence, one picture of what is asked,
 * one main answer. The same places on every one, so nothing has to be searched for. Always dark: it is night at a gig.
 * Scrolls only when it doesn't fit (large text, small phone).
 */
@Composable
internal fun AskPage(title: String, sub: String?, note: String? = null, picture: @Composable (Dp) -> Unit, answers: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        // A short screen (small phone, split screen): a smaller picture and title, so the main answer stays on screen
        // without scrolling; the picture never goes below 88 dp.
        val short = maxHeight < 560.dp
        val side = minOf(maxWidth - 64.dp, maxHeight - 430.dp, 320.dp).coerceAtLeast(if (short) 88.dp else 150.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
            .padding(start = 20.dp, end = 20.dp, top = if (short) 12.dp else 28.dp, bottom = 20.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, color = Color.White, fontSize = if (short) 26.sp else 34.sp, lineHeight = if (short) 30.sp else 38.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.semantics { heading() })
                if (sub != null) Text(sub, color = ASK_SOFT, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.fillMaxWidth().padding(vertical = if (short) 6.dp else 16.dp), contentAlignment = Alignment.Center) { picture(side) }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (note != null) Text(note, color = Color.White, fontSize = 16.sp)
                answers()
            }
        }
    }
}

private val ASK_SOFT = Color(0xFFDADADA)
private val ASK_LINE = Color(0xFF3A3A3A)

@Composable
internal fun AskButton(label: String, icon: ImageVector?, bg: Color = MoshColors.Acid, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(MoshShapes.Pill).background(bg).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
        if (icon != null) Icon(icon, null, tint = Color.Black, modifier = Modifier.size(22.dp))
        Text(label, color = Color.Black, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun AskNo(label: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(MoshShapes.Pill).border(1.5.dp, Color(0xFF6A6A6A), MoshShapes.Pill)
        .clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

/** A smaller answer, side by side with others: icon over a word. */
@Composable
internal fun RowScope.AskTile(label: String, icon: ImageVector, onClick: () -> Unit) {
    Column(Modifier.weight(1f).heightIn(min = 72.dp).clip(RoundedCornerShape(22.dp)).background(Color(0xFF1F1F1F))
        .clickable(role = Role.Button, onClick = onClick).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(23.dp))
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

/** 0 to 1 over and over, or still at [still] when the phone's animations are off. Read it only while drawing. */
@Composable
private fun beat(ms: Int, still: Float, mode: RepeatMode = RepeatMode.Restart): State<Float> {
    if (reducedMotion()) return remember { androidx.compose.runtime.mutableFloatStateOf(still) }
    return rememberInfiniteTransition(label = "ask").animateFloat(0f, 1f, infiniteRepeatable(tween(ms, easing = LinearEasing), mode), label = "ask")
}

/** They are ringing: their face, a bell, and sound coming off both sides. */
@Composable
internal fun RingPicture(name: String, key: String, side: Dp) {
    val wave = beat(1_600, 0.5f)
    val color = avatarColor(key)
    Box(Modifier.size(side).drawBehind {
        listOf(0.36f, 0.47f).forEachIndexed { i, r ->
            val a = 1f - Math.abs(((wave.value + 1f - i * 0.25f) % 1f) - 0.5f) * 1.5f
            val d = size.minDimension * r * 2
            val at = Offset((size.width - d) / 2, (size.height - d) / 2)
            for (start in listOf(-32f, 148f)) drawArc(color.copy(alpha = a.coerceIn(0.25f, 1f)), start, 64f, false, at, Size(d, d),
                style = Stroke(8.dp.toPx(), cap = StrokeCap.Round))
        }
    }, contentAlignment = Alignment.Center) {
        Box {
            MoshAvatar(name, key, side * 0.52f)
            Box(Modifier.align(Alignment.BottomEnd).size(side * 0.19f).clip(CircleShape).background(Color.Black).padding(5.dp).clip(CircleShape)
                .background(MoshColors.Acid), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.NotificationsActive, null, tint = Color.Black, modifier = Modifier.fillMaxSize().padding(8.dp))
            }
        }
    }
}

/** They can't see me: my phone, lit up. */
@Composable
internal fun LightPicture(color: Color, side: Dp) {
    val glow = beat(1_000, 1f, RepeatMode.Reverse)
    Box(Modifier.size(side).drawBehind {
        val c = center
        for (deg in listOf(0, 45, 135, 180, 225, 315)) {
            val x = Math.cos(Math.toRadians(deg.toDouble())).toFloat(); val y = Math.sin(Math.toRadians(deg.toDouble())).toFloat()
            val from = size.minDimension * 0.35f; val to = size.minDimension * 0.47f
            drawLine(color.copy(alpha = 0.35f + 0.65f * glow.value), Offset(c.x + x * from, c.y + y * from), Offset(c.x + x * to, c.y + y * to),
                8.dp.toPx(), StrokeCap.Round)
        }
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(side * 0.38f, side * 0.72f).clip(RoundedCornerShape(24.dp)).background(Color.White).padding(6.dp)
            .clip(RoundedCornerShape(18.dp)).background(color), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.FlashlightOn, null, tint = Color.Black, modifier = Modifier.size(side * 0.18f))
        }
    }
}

/**
 * They are coming: me in the middle, them where they really are, turning as I turn. [locked]: no place over the lock
 * screen, so their face waits in the middle. Without a place or a compass it says what is known and draws no direction.
 */
@Composable
internal fun ComingPicture(name: String, key: String, me: LocationUpdate?, them: LocationUpdate?, locked: Boolean, heading: State<Compass>, side: Dp,
                           wedge: Color = Color(0xFF24300B)) {
    val way by remember(me, them, heading, locked) {
        derivedStateOf { if (locked || me == null || them == null) null else whereabouts(me, them, heading.value.headingDeg) }
    }
    val turn = remember(me, them) { if (me == null || them == null) 0.0 else com.bitchat.android.mosh.bearingDeg(me.lat, me.lon, them.lat, them.lon) }
    val pointed = way?.arrowDeg != null
    val inward = beat(3_000, 0f)
    val color = avatarColor(key)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(side).drawBehind {
            val r = size.minDimension / 2 - 1.dp.toPx()
            if (pointed) drawArc(wedge, -90f - 17f, 34f, true, Offset(center.x - r, center.y - r), Size(r * 2, r * 2))
            drawCircle(ASK_LINE, r, style = Stroke(1.5.dp.toPx())); drawCircle(ASK_LINE, r * 0.52f, style = Stroke(1.5.dp.toPx()))
            // Getting closer: the ring closes in on the middle.
            if (!pointed && inward.value > 0f) drawCircle(color.copy(alpha = 0.8f * (1 - inward.value)), r * (1 - 0.5f * inward.value), style = Stroke(2.dp.toPx()))
        }, contentAlignment = Alignment.Center) {
            if (pointed) {
                Icon(Icons.Filled.Navigation, null, tint = Color.White, modifier = Modifier.size(44.dp))
                val out = side * 0.36f
                Box(Modifier.graphicsLayer {
                    val rad = Math.toRadians(turn - (heading.value.headingDeg ?: 0.0))
                    translationX = (Math.sin(rad) * out.toPx()).toFloat(); translationY = (-Math.cos(rad) * out.toPx()).toFloat()
                }) { MoshAvatar(name, key, side * 0.26f) }
            } else MoshAvatar(name, key, side * 0.4f)
        }
        val w = way
        if (locked) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(Icons.Outlined.Lock, null, tint = ASK_SOFT, modifier = Modifier.size(20.dp))
            Text("Unlock to see the way", color = ASK_SOFT, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        } else if (w == null) Text("No place from $name yet", color = ASK_SOFT, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(w.distance.replaceFirstChar { it.uppercase() }, color = Color.White, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold)
            w.direction?.let { Text(it, color = ASK_SOFT, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/** They need help: their face with red rings spreading from it. */
@Composable
internal fun AlertPicture(name: String, key: String, side: Dp) {
    val wave = beat(2_400, 0.4f)
    Box(Modifier.size(side).drawBehind {
        for (i in 0..2) {
            val p = (wave.value + i / 3f) % 1f
            drawCircle(MoshColors.Red.copy(alpha = 1f - p), size.minDimension * (0.22f + 0.27f * p), style = Stroke(3.dp.toPx()))
        }
    }, contentAlignment = Alignment.Center) { MoshAvatar(name, key, side * 0.42f) }
}
