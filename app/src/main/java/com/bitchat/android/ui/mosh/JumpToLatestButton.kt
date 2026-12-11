package com.bitchat.android.ui.mosh

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.JumpToLatest

/** Round "jump to latest" button for a chat scrolled up (1.8), with how many new messages wait below. */
@Composable
fun JumpToLatestButton(visible: Boolean, newCount: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    AnimatedVisibility(visible, modifier = modifier, enter = fadeIn(), exit = fadeOut()) {
        Box {
            Surface(shape = CircleShape, color = cs.surface, shadowElevation = 6.dp, border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.padding(top = 8.dp)) {
                IconButton(onClick = onClick, modifier = Modifier.size(48.dp).semantics { contentDescription = JumpToLatest.label(newCount) }) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = cs.onSurface)
                }
            }
            JumpToLatest.badge(newCount)?.let { n ->
                Box(Modifier.align(Alignment.TopEnd).heightIn(min = 20.dp).widthIn(min = 20.dp).clip(RoundedCornerShape(10.dp))
                    .background(cs.secondary).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                    Text(n, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
