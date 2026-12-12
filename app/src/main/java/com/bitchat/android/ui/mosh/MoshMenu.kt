package com.bitchat.android.ui.mosh

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One row of a menu. [danger]: deletes or ends something, shown in red. A null entry in a list is a dividing line. */
data class MenuEntry(val label: String, val icon: ImageVector, val danger: Boolean = false, val onClick: () -> Unit)

/** 1.8.1: every ⋮ menu: rounded, an icon per row, related rows together. Put it in the same Box as its button. */
@Composable
fun MoshMenu(expanded: Boolean, onDismiss: () -> Unit, entries: List<MenuEntry?>) {
    val cs = MaterialTheme.colorScheme
    DropdownMenu(expanded, onDismiss, offset = DpOffset(0.dp, 4.dp), shape = MoshShapes.Card, containerColor = cs.surface,
        shadowElevation = 8.dp, border = BorderStroke(1.dp, cs.outlineVariant)) { MenuRows(entries, onDismiss) }
}

/** The rows alone, also used by the menu beside a held message. Closes the menu first, then acts. */
@Composable
internal fun MenuRows(entries: List<MenuEntry?>, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.widthIn(min = 200.dp, max = 280.dp)) {
        entries.forEach { e ->
            if (e == null) { HorizontalDivider(Modifier.padding(vertical = 4.dp), color = cs.outlineVariant); return@forEach }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { onDismiss(); e.onClick() }
                .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(e.icon, contentDescription = null, tint = if (e.danger) cs.error else cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
                Text(e.label, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = if (e.danger) cs.error else cs.onSurface)
            }
        }
    }
}
