package com.bitchat.android.ui.mosh

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.bitchat.android.mesh.AtAGig
import com.bitchat.android.mesh.PowerManager

/** Pure: the "At a gig" row's title and grey line. [until] is the formatted end time while it is on.
 * [short]: little room (small phone or large text), so the compass under it gets it. */
internal fun atAGigLines(until: String?, canStart: Boolean, short: Boolean = false): Pair<String, String> = when {
    until != null -> "At a gig until $until" to if (short) "Uses more battery" else "Finds friends faster. Uses more battery."
    !canStart -> "At a gig" to "Battery is at ${AtAGig.END_BATTERY_PERCENT}% or less. Charge first."
    else -> "At a gig" to if (short) "Uses more battery" else "Finds friends faster. Uses more battery. Ends by itself after 4 hours."
}

/** "At a gig" switch on Find: faster Bluetooth for one night, ends by itself (W9). */
@Composable
fun AtAGigRow(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val power = remember { PowerManager.getInstance(context.applicationContext) }
    val until by power.atAGigUntil.collectAsState()
    var refused by remember { mutableStateOf(false) }
    val canStart = !refused && AtAGig.canStart(power.batteryPercent())
    val untilText = until?.let { android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(it)) }
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    val (title, subtitle) = atAGigLines(untilText, canStart, short = screen.screenHeightDp / screen.fontScale < 600)
    MoshSwitchRow(title, subtitle, checked = until != null, modifier = modifier, enabled = until != null || canStart) { on ->
        if (on) refused = !power.startAtAGig() else power.stopAtAGig()
    }
}
