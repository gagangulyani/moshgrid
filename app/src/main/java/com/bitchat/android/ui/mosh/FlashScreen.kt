package com.bitchat.android.ui.mosh

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material3.Icon
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bitchat.android.mosh.MoshFlash
import kotlinx.coroutines.delay

/** 1 flash per second (500 ms on, 500 ms off): under the 3 flashes/s photosensitivity limit. Steady with reduced motion. */
internal fun flashFrameOn(elapsedMs: Long, reducedMotion: Boolean): Boolean =
    reducedMotion || (elapsedMs / 500) % 2 == 0L

/**
 * The friend's phone while a friend is finding them: the whole screen flashes in the chosen colour
 * (and the torch with it), as bright as it goes, so they can be spotted in a crowd. Shown while
 * [MoshFlash.active] is set, so rotating or recreating the app keeps it; Stop ends it for both sides.
 */
@Composable
fun FlashScreen(flash: MoshFlash.Active) {
    val context = LocalContext.current
    val reduced = remember {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val torch = remember { Torch(context) }
    var elapsed by remember { mutableLongStateOf(0L) }
    val lifecycleNow = LocalLifecycleOwner.current.lifecycle
    var visible by remember { mutableLongStateOf(if (lifecycleNow.currentState.isAtLeast(Lifecycle.State.STARTED)) 1L else 0L) }
    val on = flashFrameOn(elapsed, reduced)
    val colour = Color(0xFF000000.toInt() or flash.color)

    BackHandler { MoshFlash.endMine() }
    // A keyboard left open by the page underneath (a chat) would cover the colour and the Stop button.
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(flash.flashId) { focus.clearFocus(force = true); keyboard?.hide() }
    LaunchedEffect(flash.flashId) {
        val start = android.os.SystemClock.elapsedRealtime()
        var lastExpiryCheck = 0L
        while (true) {
            elapsed = android.os.SystemClock.elapsedRealtime() - start
            if (elapsed - lastExpiryCheck >= 1_000) { lastExpiryCheck = elapsed; MoshFlash.checkExpiry() }
            delay(50)
        }
    }
    // Torch follows the screen, only while the app is on screen.
    LaunchedEffect(on, visible) { torch.set(on && visible == 1L) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(flash.flashId) {
        val activity = context as? android.app.Activity
        val window = activity?.window
        val oldBrightness = window?.attributes?.screenBrightness
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        // Their signal reading speeds up with ours: advertise at full rate while flashing.
        val releaseBoost = runCatching { com.bitchat.android.mesh.PowerManager.getInstance(context).acquireCloseRangeBoost() }.getOrNull()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> { visible = 0L; torch.set(false) }
                Lifecycle.Event.ON_START -> visible = 1L
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            torch.set(false)
            releaseBoost?.invoke()
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window?.attributes = window?.attributes?.apply {
                screenBrightness = oldBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }

    // Where the friend finding me is (1.7.7): my own fixes speed up while lit, theirs come straight to me.
    DisposableEffect(flash.flashId) {
        com.bitchat.android.mosh.LocationSharer.findOpen(true)
        onDispose { com.bitchat.android.mosh.LocationSharer.findOpen(false) }
    }
    val me by com.bitchat.android.mosh.MoshRuntime.myLocation.collectAsState()
    val locations by com.bitchat.android.mosh.MoshRuntime.store.locations.collectAsState()
    val compass = rememberHeading()
    val signal = rememberCloseRangeReading(flash.from)
    val line = com.bitchat.android.mosh.SeekerLine.of(flash.name, me, locations[flash.from], compass.headingDeg,
        signal?.band ?: com.bitchat.android.mosh.SignalBand.NONE, System.currentTimeMillis())

    Box(Modifier.fillMaxSize().background(if (on) colour else Color.Black)) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween) {
            // Board Lit.
            Column(Modifier.padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Hold me up", fontSize = 34.sp, fontWeight = FontWeight.ExtraBold,
                    color = if (on) Color.Black else Color.White, textAlign = TextAlign.Center)
                Text("${flash.name} is looking for this colour", fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    color = if (on) Color.Black else Color.White, textAlign = TextAlign.Center)
            }
            Column(Modifier.fillMaxWidth()) {
            SeekerCard(line)
            Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(64.dp).clip(RoundedCornerShape(32.dp)).background(Color.Black)
                .clickable(role = Role.Button, onClickLabel = "Turn off the light") { MoshFlash.endMine() },
                contentAlignment = Alignment.Center) {
                Text("Found each other", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            }
        }
    }
}

/** Solid black, never flashing, so it reads at a glance: arrow (with a compass), name and distance, direction. */
@Composable
private fun SeekerCard(line: com.bitchat.android.mosh.SeekerLine) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.Black)
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        line.arrowDeg?.let { deg ->
            Icon(Icons.Filled.Navigation, contentDescription = null,
                tint = Color.White, modifier = Modifier.padding(end = 14.dp).size(36.dp)
                    .rotate(deg.toFloat()))
        }
        Column {
            Text(line.main, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            line.sub?.let { Text(it, color = Color.White.copy(alpha = 0.75f), fontSize = 16.sp, maxLines = 1) }
        }
    }
}

/** The camera flash as a torch; every failure is ignored (no flash unit, camera in use). */
private class Torch(context: Context) {
    private val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val id: String? = runCatching {
        cm?.cameraIdList?.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
    }.getOrNull()
    private var lit = false

    fun set(on: Boolean) {
        val camera = id ?: return
        if (on == lit) return
        runCatching { cm?.setTorchMode(camera, on) }.onSuccess { lit = on }
    }
}
