package com.bitchat.android.ui.mosh

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bitchat.android.mosh.CitySave
import com.bitchat.android.mosh.GeoBox
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.OfflineMapMath
import com.bitchat.android.mosh.OfflineMaps
import com.bitchat.android.mosh.SavedMap
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date

/**
 * Offline maps (board Maps): the saved maps with their size and day, or how far a save got, and "Add a map".
 * Saved maps let Find draw streets with no signal; built-in venue maps need nothing.
 */
@Composable
fun OfflineMapsScreen(onAdd: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val maps by OfflineMaps.maps.collectAsState()
    val internet = MoshRuntime.prefs.internet
    var deleting by remember { mutableStateOf<SavedMap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Maps you can use without signal.", fontSize = 16.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        if (!internet) Text("Use internet is off: saved maps still work. Turn it on in Phone check to save more.", fontSize = 14.sp,
            color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        error?.let { Text(it, fontSize = 14.sp, color = cs.error, modifier = Modifier.padding(horizontal = 8.dp)) }
        if (maps.isNotEmpty()) RowCard {
            val nextParts = CitySave.nextParts(maps)
            maps.forEach { m ->
                val next = nextParts[m.id]
                val part = m.part
                SavedMapRow(m,
                    onNextPart = if (next != null && part != null && internet) ({
                        error = null
                        if (!OfflineMaps.savePart(context, m.name, part.area, next) { error = it }) error = "Couldn't save this part."
                    }) else null,
                    nextLabel = if (next != null && part != null) "Save part $next of ${part.of}" else "",
                    onResume = { OfflineMaps.resume(m.id) }.takeIf { internet },
                    onUpdate = { error = null; if (!OfflineMaps.saveAgain(context, m.id) { error = it }) error = "Couldn't save this map again." }
                        .takeIf { internet },
                    onDelete = { deleting = m })
            }
        }
        if (internet) PillButton("Add a map", primary = true, onClick = onAdd)
    }
    deleting?.let { m ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${m.name}?") },
            text = { Text("It's removed from this phone. You'd need signal to save it again.") },
            confirmButton = { TextButton(onClick = { OfflineMaps.delete(context, m.id); deleting = null }) { Text("Delete map") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep it") } },
        )
    }
}

@Composable
private fun SavedMapRow(m: SavedMap, onNextPart: (() -> Unit)?, nextLabel: String, onResume: (() -> Unit)?,
                        onUpdate: (() -> Unit)?, onDelete: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val part = m.part
            Text(if (part != null && part.of > 1) "${m.name} · part ${part.index} of ${part.of}" else m.name,
                fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(when {
                // Saved before 1.8: OpenFreeMap's weekly data switch can leave it blank offline.
                m.needsUpdate && !m.downloading -> "Needs update · ${OfflineMapMath.sizeWords(m.bytes)}"
                m.atSizeLimit -> "Stopped at 50 MB, the most per map. Save a smaller area."
                else -> OfflineMapMath.savedLine(m.bytes, if (m.savedAtMs > 0) dayWords(m.savedAtMs) else null, m.percent, m.downloading)
            }, fontSize = 14.sp, color = cs.onSurfaceVariant)
            // Each part is its own download, started by a tap (OpenFreeMap's terms).
            if (onNextPart != null) TextButton(onClick = onNextPart) { Text(nextLabel) }
        }
        if (m.needsUpdate && !m.downloading && onUpdate != null) TextButton(onClick = onUpdate) { Text("Update") }
        else if (m.percent != null && !m.downloading && !m.atSizeLimit && onResume != null) TextButton(onClick = onResume) { Text("Continue") }
        IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Delete, contentDescription = "Delete ${m.name}")
        }
    }
}

/** "2 December". */
private fun dayWords(ms: Long): String = java.text.SimpleDateFormat("d MMMM", java.util.Locale.getDefault()).format(Date(ms))

/** "About 12 MB" for an area before it's saved, from its tile count (a guess: saved sizes are real). */
private fun aboutSize(area: GeoBox): String? = CitySave.parts(area)?.let { "About " + OfflineMapMath.sizeWords(it.sumOf { p -> CitySave.estimateBytes(p) }) +
    if (it.size > 1) ", in ${it.size} parts" else "" }

/**
 * Add a map (board MapAdd): around where I am, an area picked on the map, or a city near the map, each with its size
 * and Save. A city too big for one download is saved in parts, one tap each (OpenFreeMap's rule).
 */
@Composable
internal fun MapAddPage(onPickArea: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val cities by produceState(emptyList<CitySave.City>()) {
        value = withContext(Dispatchers.IO) {
            runCatching { CitySave.parseCities(context.assets.open("world_cities.geojson").bufferedReader().use { it.readText() }) }
                .getOrDefault(emptyList())
        }
    }
    val me = MoshRuntime.myLocation.collectAsState().value
    val internet = MoshRuntime.prefs.internet
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    fun save(name: String, area: GeoBox) {
        error = null
        if (OfflineMaps.savePart(context, name, area, 1) { error = it }) onSaved() else if (error == null) error = "That area is too big to save."
    }
    @Composable fun SaveRow(title: String, area: GeoBox) {
        val size = aboutSize(area)
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(size ?: "Too big to save", fontSize = 14.sp, color = cs.onSurfaceVariant)
            }
            if (size != null && internet) androidx.compose.material3.OutlinedButton(onClick = { save(title, area) },
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Save $title" }) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!internet) Text("Use internet is off. Turn it on in Phone check to save maps.", fontSize = 14.sp, color = cs.onSurfaceVariant)
        error?.let { Text(it, fontSize = 14.sp, color = cs.error) }
        RowHeading("Near you")
        RowCard {
            if (me != null) SaveRow("Around here, ${CitySave.AROUND_ME_KM.first()} km", CitySave.boxAround(me.lat, me.lon, CitySave.AROUND_ME_KM.first().toDouble()))
            else MoshActionRow("Around here", "Waiting for where you are", null) {}
            MoshActionRow("Pick an area", "Move the map to it", null, onPickArea)
        }
        OutlinedTextField(value = query, onValueChange = { query = it.take(40) }, label = { Text("Search cities") }, singleLine = true,
            modifier = Modifier.fillMaxWidth())
        val list = if (query.isBlank()) me?.let { CitySave.nearest(cities, it.lat, it.lon, 5) }.orEmpty() else CitySave.search(cities, query).take(8)
        if (list.isNotEmpty()) RowCard { list.forEach { c -> SaveRow(c.name, CitySave.cityArea(c)) } }
        else if (query.isNotBlank()) Text("No city by that name here. Use Pick an area.", fontSize = 14.sp, color = cs.onSurfaceVariant)
        Text("Saving tells OpenFreeMap your internet address and the area. The map then stays on this phone.", fontSize = 13.sp,
            color = cs.onSurfaceVariant)
    }
}

/** Pick an area (board MapArea): move the street map to any place, see its size, and save it. */
@Composable
internal fun MapAreaPage(onSaved: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val internet = MoshRuntime.prefs.internet
    var box by remember { mutableStateOf<GeoBox?>(null) }
    var failed by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val fits = box?.let { OfflineMapMath.fits(it) } == true
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            StreetMap(goTo = null, onFailed = { failed = true }, onMoved = { box = it; failed = false })
            val b = box
            val hint = when {
                !internet -> "Use internet is off: only saved maps show"
                b == null -> null
                !fits -> "Too big to save: zoom in"
                else -> "About " + OfflineMapMath.sizeWords(CitySave.estimateBytes(b))
            }
            hint?.let { MapChip(it, Modifier.align(Alignment.TopCenter).padding(12.dp), bold = true) }
            if (failed) Text(if (internet) "The map couldn't load. Check your connection." else "Turn on Use internet in Phone check to see new places.",
                fontSize = 14.sp, color = cs.onSurface,
                modifier = Modifier.align(Alignment.Center).padding(24.dp).clip(MoshShapes.Card).background(cs.surface.copy(alpha = 0.95f)).padding(16.dp))
            Text("OpenFreeMap © OpenMapTiles © OpenStreetMap", fontSize = 11.sp, color = cs.onSurfaceVariant,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                    .background(cs.surface.copy(alpha = 0.9f), MoshShapes.Pill).padding(horizontal = 6.dp, vertical = 2.dp))
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            error?.let { Text(it, fontSize = 14.sp, color = cs.error) }
            if (internet && fits) PillButton("Save this area", primary = true) { naming = true }
        }
    }
    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Save this area?") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, label = { Text("Name it") },
                placeholder = { Text("e.g. Hotel and the walk to the gig") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    naming = false
                    val b = box ?: return@TextButton
                    error = null
                    if (OfflineMaps.save(context, name.ifBlank { "Saved area" }, b) { error = it }) onSaved()
                    else if (error == null) error = "That area is too big. Zoom in and try again."
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
        )
    }
}

/** The street map, reporting the area in view when it stops moving. */
@Composable
private fun StreetMap(goTo: Pair<GeoBox, Int>?, onFailed: () -> Unit, onMoved: (GeoBox) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        OfflineMaps.ensure(context)
        MapView(context).apply { onCreate(Bundle()) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        mapView.onStart(); mapView.onResume()
        onDispose { lifecycle.removeObserver(obs); mapView.onPause(); mapView.onStop(); mapView.onDestroy() }
    }
    AndroidView(factory = {
        mapView.getMapAsync { m ->
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.uiSettings.isAttributionEnabled = false
            m.uiSettings.isLogoEnabled = false
            // Start where it's useful: around me, else the newest saved map, else the whole country.
            val me = MoshRuntime.myLocation.value
            val first = OfflineMaps.maps.value.firstOrNull()?.box
            m.cameraPosition = when {
                me != null -> CameraPosition.Builder().target(LatLng(me.lat, me.lon)).zoom(12.0).build()
                first != null -> CameraPosition.Builder().target(LatLng((first.south + first.north) / 2, (first.west + first.east) / 2)).zoom(11.0).build()
                else -> CameraPosition.Builder().target(LatLng(22.5, 79.0)).zoom(3.5).build()
            }
            m.addOnCameraIdleListener {
                val b = m.projection.visibleRegion.latLngBounds
                onMoved(GeoBox(b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast))
            }
            mapView.addOnDidFailLoadingMapListener {
                com.bitchat.android.mosh.MoshMonitor.event(context, "map_failed")
                onFailed()
            }
            m.setStyle(Style.Builder().fromUri(OfflineMaps.STREET_STYLE))
            map = m
        }
        mapView
    }, modifier = Modifier.fillMaxSize())

    val still = reducedMotion()
    LaunchedEffect(map, goTo) {
        val m = map ?: return@LaunchedEffect
        val b = goTo?.first ?: return@LaunchedEffect
        m.glide(still, CameraUpdateFactory.newLatLngBounds(
            LatLngBounds.from(b.north, b.east, b.south, b.west), (24 * context.resources.displayMetrics.density).toInt()))
    }
}

