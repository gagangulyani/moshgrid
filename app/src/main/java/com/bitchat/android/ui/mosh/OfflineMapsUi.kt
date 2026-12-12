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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bitchat.android.mosh.CitySave
import com.bitchat.android.mosh.GeoBox
import com.bitchat.android.mosh.sizeKm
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
import java.text.DateFormat
import java.util.Date

/**
 * Offline maps: move the street map to any place and save it, so Find can draw it with no signal.
 * Built-in venue maps need nothing; this is for everywhere else (the walk to the gig, the hotel).
 */
@Composable
fun OfflineMapsScreen() {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val maps by OfflineMaps.maps.collectAsState()
    val internet = MoshRuntime.prefs.internet
    var box by remember { mutableStateOf<GeoBox?>(null) }
    var failed by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var pickingCity by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<SavedMap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    // A tap counter rides along so tapping the same map again still moves there.
    var goTo by remember { mutableStateOf<Pair<GeoBox, Int>?>(null) }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            StreetMap(goTo = goTo, onFailed = { failed = true }, onMoved = { box = it; failed = false })
            val b = box
            val hint = when {
                !internet -> "Internet is off: only saved maps show"
                b == null -> null
                !OfflineMapMath.fits(b) -> "Too big to save: zoom in"
                else -> b.sizeKm().let { (w, h) -> "Area about %s × %s km".format(km(w), km(h)) }
            }
            hint?.let { MapChip(it, Modifier.align(Alignment.TopCenter).padding(12.dp), bold = true) }
            if (failed) {
                Text(if (internet) "The map couldn't load. Check your connection."
                    else "Turn Internet on (Network) to see and save maps of new places.",
                    fontSize = 14.sp, color = cs.onSurface,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp).clip(MoshShapes.Card)
                        .background(cs.surface.copy(alpha = 0.95f)).padding(16.dp))
            }
            Text("OpenFreeMap © OpenMapTiles © OpenStreetMap", fontSize = 11.sp, color = cs.onSurfaceVariant,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                    .background(cs.surface.copy(alpha = 0.9f), MoshShapes.Pill).padding(horizontal = 6.dp, vertical = 2.dp))
        }
        Column(Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val canSave = internet && box?.let { OfflineMapMath.fits(it) } == true
            if (internet) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (canSave) FindPill("Save this area") { naming = true }
                FindPill("Save a city") { pickingCity = true }
                MoshRuntime.myLocation.collectAsState().value?.let { at ->
                    FindPill("Around me") { com.bitchat.android.mosh.fitBox(listOf(at.lat to at.lon), minSpanM = 3_000.0)?.let { goTo = it to ((goTo?.second ?: 0) + 1) } }
                }
            }
            Text(if (internet) "Move and zoom the map to the place you need, then save it. Saving tells OpenFreeMap your internet address and the area; the map then stays on this phone and works with no signal."
                else "Saved maps work with Internet off. Turn it on in Network to save more.",
                fontSize = 13.sp, color = cs.onSurfaceVariant)
            error?.let { Text(it, fontSize = 14.sp, color = MaterialTheme.colorScheme.error) }
            if (maps.isEmpty()) Text("No saved maps yet.", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            else Text("${maps.size} saved, ${mb(maps.sumOf { it.bytes })} in all", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            val nextParts = CitySave.nextParts(maps)
            maps.forEach { m ->
                val next = nextParts[m.id]
                val part = m.part
                SavedMapRow(m,
                    onNextPart = if (next != null && part != null && internet) ({
                        error = null
                        if (OfflineMaps.savePart(context, m.name, part.area, next) { error = it }) goTo = part.area to ((goTo?.second ?: 0) + 1)
                        else error = "Couldn't save this part."
                    }) else null,
                    nextLabel = if (next != null && part != null) "Save part $next of ${part.of}" else "", onOpen = { goTo = m.box to ((goTo?.second ?: 0) + 1) }, onResume = { OfflineMaps.resume(m.id) }.takeIf { internet },
                    onUpdate = { error = null; if (!OfflineMaps.saveAgain(context, m.id) { error = it }) error = "Couldn't save this map again." }
                        .takeIf { internet },
                    onDelete = { deleting = m })
            }
        }
    }

    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Save this map?") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, label = { Text("Name it") },
                placeholder = { Text("e.g. Hotel and the walk to the gig") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    naming = false
                    val b = box ?: return@TextButton
                    error = null
                    if (!OfflineMaps.save(context, name.ifBlank { "Saved map" }, b) { error = it }) error = "That area is too big. Zoom in and try again."
                }) { Text("Save map") }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
        )
    }
    if (pickingCity) {
        CityDialog(
            center = box?.let { (it.south + it.north) / 2 to (it.west + it.east) / 2 },
            onShow = { goTo = it to ((goTo?.second ?: 0) + 1) },
            onDismiss = { pickingCity = false },
            onSave = { name, area ->
                pickingCity = false
                error = null
                if (!OfflineMaps.savePart(context, name, area, 1) { error = it }) error = "That city is too big to save."
            },
        )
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
private fun SavedMapRow(m: SavedMap, onNextPart: (() -> Unit)?, nextLabel: String, onOpen: () -> Unit, onResume: (() -> Unit)?,
                        onUpdate: (() -> Unit)?, onDelete: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(MoshShapes.Card).background(cs.surface).clickable(onClick = onOpen)
        .padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val part = m.part
            Text(if (part != null && part.of > 1) "${m.name} · part ${part.index} of ${part.of}" else m.name,
                fontSize = 16.sp, fontWeight = FontWeight.Bold)
            val size = mb(m.bytes)
            Text(when {
                // Saved before 1.8: OpenFreeMap's weekly data switch can leave it blank offline.
                m.needsUpdate && !m.downloading -> "Needs update · $size"
                m.atSizeLimit -> "Stopped at 50 MB, the most per map. Save a smaller area."
                m.percent == null -> "Saved · $size" + if (m.savedAtMs > 0) " · " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(m.savedAtMs)) else ""
                m.downloading -> "Saving… ${m.percent}% · $size"
                else -> "Stopped at ${m.percent}%"
            }, fontSize = 13.sp, color = cs.onSurfaceVariant)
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

/**
 * Pick a city from the bundled list (nearest to the map first) or "Around me", see its size, then save it:
 * one download, or part 1 of several (W7.3). [onShow] moves the map to the chosen area.
 */
@Composable
private fun CityDialog(center: Pair<Double, Double>?, onShow: (GeoBox) -> Unit, onDismiss: () -> Unit, onSave: (String, GeoBox) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val cities by produceState(emptyList<CitySave.City>()) {
        value = withContext(Dispatchers.IO) {
            runCatching { CitySave.parseCities(context.assets.open("world_cities.geojson").bufferedReader().use { it.readText() }) }
                .getOrDefault(emptyList())
        }
    }
    val me = MoshRuntime.myLocation.value
    var query by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<Pair<String, GeoBox>?>(null) }
    fun choose(name: String, area: GeoBox) { chosen = name to area; onShow(area) }

    val pick = chosen
    if (pick == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Save a city") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(value = query, onValueChange = { query = it.take(40) }, label = { Text("Search cities") }, singleLine = true)
                    if (me != null && query.isBlank()) {
                        Text("Around me", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CitySave.AROUND_ME_KM.forEach { km ->
                                TextButton(onClick = { choose("Around me, $km km", CitySave.boxAround(me.lat, me.lon, km.toDouble())) }) { Text("$km km") }
                            }
                        }
                    }
                    val list = if (query.isBlank()) (center ?: me?.let { it.lat to it.lon })?.let { (lat, lon) -> CitySave.nearest(cities, lat, lon, 5) }.orEmpty()
                        else CitySave.search(cities, query).take(8)
                    if (query.isBlank() && list.isNotEmpty()) Text("Near the map", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                    list.forEach { c ->
                        Text(c.name, fontSize = 16.sp, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clickable { choose(c.name, CitySave.cityArea(c)) }.padding(vertical = 12.dp))
                    }
                    if (query.isNotBlank() && list.isEmpty())
                        Text("No city by that name here. Move the map there and use Save this area.", fontSize = 13.sp, color = cs.onSurfaceVariant)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )
        return
    }
    val (name, area) = pick
    val parts = CitySave.parts(area)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save $name?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (parts == null) Text("Too big to save here. Pick a smaller distance.")
                else {
                    val (w, h) = area.sizeKm()
                    Text("Area about %s × %s km · about %s".format(km(w), km(h), mb(parts.sumOf { CitySave.estimateBytes(it) })))
                    if (parts.size > 1) Text("Saved in ${parts.size} parts, one download each (OpenFreeMap's rule). " +
                        "When part 1 is done, tap Save part 2 of ${parts.size} in the list.")
                }
            }
        },
        confirmButton = {
            if (parts != null) TextButton(onClick = { onSave(name, area) }) {
                Text(if (parts.size > 1) "Save part 1 of ${parts.size}" else "Save city")
            }
        },
        dismissButton = { TextButton(onClick = { chosen = null }) { Text("Back") } },
    )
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

private fun km(v: Double) = if (v < 10) "%.1f".format(v) else v.toInt().toString()
private fun mb(bytes: Long) = if (bytes < 1_000_000) "${bytes / 1000} KB" else "%.1f MB".format(bytes / 1e6)
