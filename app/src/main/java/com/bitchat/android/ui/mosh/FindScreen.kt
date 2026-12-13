package com.bitchat.android.ui.mosh

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.drawscope.rotate as rotateDraw
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.bitchat.android.mosh.dotField
import com.bitchat.android.mosh.contains
import com.bitchat.android.mosh.radarFraction
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PinDrop
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.bitchat.android.mosh.Friend
import com.bitchat.android.mosh.FriendStatus
import com.bitchat.android.mosh.Guidance
import com.bitchat.android.mosh.HelpRepeater
import com.bitchat.android.mosh.LocationUpdate
import com.bitchat.android.mosh.MapMarker
import com.bitchat.android.mosh.MarkerKind
import com.bitchat.android.mosh.mapMarkers
import com.bitchat.android.mosh.MeetingPoint
import com.bitchat.android.mosh.MoshRuntime
import com.bitchat.android.mosh.Venue
import com.bitchat.android.mosh.VenueRegistry
import com.bitchat.android.mosh.compassWords
import com.bitchat.android.mosh.fitBox
import com.bitchat.android.mosh.headingFromRotationMatrix
import com.bitchat.android.mosh.directionWords
import com.bitchat.android.mosh.distanceM
import com.bitchat.android.mosh.guidance
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import java.util.UUID

private const val MEETING = com.bitchat.android.mosh.MeetingNotifier.OPEN_MEETING
private const val ME = "__me__"
private const val ACID = "#C6FF3D"
private const val CYAN = "#3DF2FF"
private const val PINK = "#FF5CDB"
private const val RED = "#E8222B"
private const val GREY = "#6E6E6E"

/** OpenFreeMap street tiles: outside the built-in venue maps, with Internet on or from a saved offline map. */
private const val STREET_STYLE = com.bitchat.android.mosh.OfflineMaps.STREET_STYLE
/** Background-only style: venue features come from the bundled GeoJSON, so no tiles or glyphs are needed. */
private fun baseStyle(light: Boolean) =
    """{"version":8,"sources":{},"layers":[{"id":"bg","type":"background","paint":{"background-color":"${if (light) "#F2F1EC" else "#050505"}"}}]}"""

/** Venue colours for a dark or a light map (the map follows the app's theme, like other map apps). */
private class MapInk(val green: String, val water: String, val building: String, val amenity: String,
                     val path: String, val minor: String, val major: String)
private val DARK_INK = MapInk("#12301A", "#0B2A3D", "#1F1F1F", "#3A1214", "#3A3A3A", "#4A4A4A", "#7A7A7A")
private val LIGHT_INK = MapInk("#D4EACB", "#B7D8EC", "#DEDCD6", "#F6D7D8", "#C8C6C0", "#B5B3AD", "#8E8C86")

/** The three ways to look for friends, as tabs under the Find title. */
internal enum class FindView(val label: String) { COMPASS("Compass"), LIST("List"), MAP("Map") }

@Composable
internal fun FindScreen(
    focusPeerID: String? = null,
    focusMeeting: Boolean = false,
    onAddFriend: () -> Unit = {},
    onMessage: (String) -> Unit = {},
    onMenu: List<MenuEntry?> = emptyList(),
    onOfflineMaps: () -> Unit = {},
    helpOn: Boolean = false,
    onHelp: (() -> Unit)? = null,
    /** Goes up when the Find tab is tapped while Find is open: closes someone's compass, keeps the map and the list as they are. */
    tabAgain: Int = 0,
    /** The view Find was left on: coming back from a chat must not turn the map into the compass. */
    lastView: androidx.compose.runtime.MutableState<FindView> = remember { mutableStateOf(FindView.COMPASS) },
) {
    val context = LocalContext.current
    val venues = remember { loadVenues(context) }
    FindOnScreen()
    val me by MoshRuntime.myLocation.collectAsState()
    val sharedLocations by MoshRuntime.store.locations.collectAsState()
    val alertsNow by MoshRuntime.store.activeHelp.collectAsState()
    val locations = remember(sharedLocations, alertsNow) { com.bitchat.android.mosh.withAlertPositions(sharedLocations, alertsNow) }
    val meeting by MoshRuntime.store.meetingPoint.collectAsState()
    val help by MoshRuntime.store.activeHelp.collectAsState()
    val lastHeard by MoshRuntime.store.lastHeardMs.collectAsState()
    var friends by remember { mutableStateOf(MoshRuntime.friends.friends()) }
    var selected by remember { mutableStateOf(if (focusMeeting) MEETING else focusPeerID) }
    val openedAt = remember { tabAgain }
    LaunchedEffect(tabAgain) { if (tabAgain != openedAt) selected = null }
    var view by lastView
    // Who is picked on the map. Kept here, so opening the compass and going back returns to them on the map.
    var mapPick by remember { mutableStateOf<String?>(null) }
    var longPress by remember { mutableStateOf<LatLng?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var locationOn by remember { mutableStateOf(locationUsable(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            friends = MoshRuntime.friends.friends(); locationOn = locationUsable(context)
            delay(3_000); now = System.currentTimeMillis()
        }
    }
    val turnOnLocation = rememberTurnOnLocation { locationOn = locationUsable(context) }
    var meetHere by remember { mutableStateOf(false) }
    val (kept, audience) = friends.filter { it.status == FriendStatus.FRIEND }.partition { it.peerID in MoshRuntime.prefs.pausedFriends }
    val ends = android.text.format.DateFormat.getTimeFormat(context)
        .format(java.util.Date(now + com.bitchat.android.mosh.FriendStateStore.MEETING_MS))
    val whoSees = com.bitchat.android.mosh.MeetHere.who(audience.map { it.displayName }.ifEmpty { listOf("Nobody") }, kept.map { it.displayName }, ends)

    val target = friends.firstOrNull { it.peerID == selected }
    val mp = meeting
    // Finding someone fills the screen; back returns to the view it was opened from.
    androidx.activity.compose.BackHandler(enabled = selected != null) { selected = null }
    if (selected == MEETING && mp != null) {
        MeetingView(mp, friends, me, now, locationOn, turnOnLocation, helpOn, onHelp,
            onShowOnMap = { mapPick = MEETING; view = FindView.MAP; selected = null }) { selected = null }
        return
    }
    if (target != null) {
        FindingView("Finding ${target.displayName}", me, locations[target.peerID], now, avatarColor(target.peerID),
            locationOn, turnOnLocation, name = target.displayName, onMessage = { onMessage(target.peerID) },
            peerID = target.peerID, helpOn = helpOn, onHelp = onHelp,
            onShowOnMap = locations[target.peerID]?.let { { mapPick = target.peerID; view = FindView.MAP; selected = null } }) { selected = null }
        return
    }

    // Bluetooth says who is right beside me (GPS can't, inside its error).
    val nextToYou = rememberNextToYou(friends.filter { it.status == FriendStatus.FRIEND }.map { it.peerID })
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        MoshTitle("Find") {
            if (onHelp != null) HelpButton(helpOn, Modifier.padding(end = 4.dp), onClick = onHelp)
            if (onMenu.isNotEmpty()) Box {
                var open by remember { mutableStateOf(false) }
                IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                }
                MoshMenu(open, { open = false }, onMenu)
            }
        }
        FindTabs(view) { view = it }
        // At a gig (W9): on Find too, where people are at the gig. Not over the map, which needs the room.
        if (view != FindView.MAP) AtAGigRow(Modifier.padding(horizontal = 20.dp))
        when (view) {
            FindView.COMPASS -> Box(Modifier.weight(1f)) {
                CompassView(friends, locations, me, meeting, now, locationOn, turnOnLocation, onAddFriend, nextToYou) { selected = it }
            }
            FindView.LIST -> Column(Modifier.weight(1f)) {
                if (!locationOn) WarnNote("Your location is off, so distances can't be shown.", "Turn on", turnOnLocation)
                else if (!MoshRuntime.prefs.shareLocation) WarnNote("You're not sharing your location, so friends can't find you.", null, null)
                val heading = rememberHeadingState()
                meeting?.let { MeetingRow(it, me, heading, onFind = { selected = MEETING }) }
                FriendList(friends, locations, lastHeard, me, heading, now, onAddFriend, nextToYou) { selected = it }
            }
            FindView.MAP -> {
                val pins = buildPins(friends, locations, me, meeting, help, now, selected)
                val saved by com.bitchat.android.mosh.OfflineMaps.maps.collectAsState()
                // Nobody located yet: open on the newest saved map, else preview the first venue.
                val openOn = com.bitchat.android.mosh.MapChoice.openOn(pins.isNotEmpty(), saved)
                // Draw the venue around me, else around a friend.
                val venue = VenueRegistry.around(pins.sortedByDescending { it.color == CYAN }.map { it.lat to it.lon }, venues)
                    ?: venues.firstOrNull().takeIf { pins.isEmpty() && openOn == null }
                var fitRequest by remember { mutableIntStateOf(0) }
                var streetFailed by remember { mutableStateOf(false) }
                // The saved-map fallback after a failed live map failed too.
                var savedFailed by remember { mutableStateOf(false) }
                val internet = MoshRuntime.prefs.internet
                // A failed load is tried again when signal comes back or Internet is switched (it used to stick).
                val online = com.bitchat.android.mosh.TakeOver.isOnline(context)
                LaunchedEffect(online, internet) { streetFailed = false; savedFailed = false }
                // A saved map draws with no signal wherever the map is (not only around a pin); half-saved ones don't count.
                val savedHere = com.bitchat.android.mosh.MapChoice.covers(pins.map { it.lat to it.lon }, saved)
                // The live map failed: a saved map covering the people (or the view) is used instead of "No map".
                val savedCoversView = com.bitchat.android.mosh.MapChoice.coversView(pins.map { it.lat to it.lon }, openOn, saved)
                val streetMap = com.bitchat.android.mosh.MapChoice.streetMap(venue != null, streetFailed, internet, saved,
                    savedCoversView, savedFailed)
                val markers = mapMarkers(friends, locations, me, meeting, help.filterValues { !HelpRepeater.isLocationUnknown(it) },
                    now, MEETING, ME)
                var recenter by remember { mutableIntStateOf(0) }
                val heading = rememberHeadingState()
                androidx.activity.compose.BackHandler(enabled = mapPick != null) { mapPick = null }
                var about by remember { mutableStateOf(false) }
                val picked = markers.firstOrNull { it.id == mapPick }
                // Their pin is gone (alert over, meeting point cleared): nobody is picked any more.
                LaunchedEffect(picked == null) { if (picked == null) mapPick = null }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    VenueMap(venue = venue, pins = pins, markers = markers, picked = mapPick, fitRequest = fitRequest, openOn = openOn,
                        recenter = recenter, me = me, heading = heading, streetMap = streetMap, fromSaved = streetFailed && streetMap,
                        // Light street map only when it can really load: from a saved light copy, or online.
                        lightStreetOk = pins.any { com.bitchat.android.mosh.SavedMapPairs.lightCovers(saved.map { m -> m.box to m.lightReady }, it.lat, it.lon) } ||
                            (internet && !savedHere && com.bitchat.android.mosh.TakeOver.isOnline(context)),
                        onStreetMapFailed = { if (venue == null) { if (streetFailed) savedFailed = true else streetFailed = true } },
                        onLongPress = { longPress = it },
                        onMarkerTap = { mapPick = it }, onMapTap = { mapPick = null })
                    if (venue != null) MapChip(venue.name, Modifier.align(Alignment.TopStart).padding(12.dp), bold = true)
                    else if (streetMap && !internet && pins.isNotEmpty() && !savedHere)
                        MapChip("This area isn't saved", Modifier.align(Alignment.TopStart).padding(12.dp))
                    Row(Modifier.align(Alignment.TopEnd).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (pins.isNotEmpty()) MapChip("Show everyone", Modifier, bold = true, onClick = { fitRequest++ })
                        MapRoundButton(Icons.Filled.Info, "About this map") { about = true }
                    }
                    // Like other map apps: one tap centres on you and zooms in.
                    MapRoundButton(Icons.Filled.MyLocation, "Go to my location",
                        Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 24.dp), size = 52.dp) {
                        if (!locationOn) turnOnLocation() else if (me != null) recenter++
                    }
                    // Maps are built in for festival grounds only (downloading one would tell a server where you are).
                    // Anywhere else there is nothing to draw but dots, so say so instead of showing a black screen.
                    if (venue == null && !streetMap) {
                        Column(Modifier.align(Alignment.Center).padding(24.dp).clip(MoshShapes.Card)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)).padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("No map for this place", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            Text((if (streetFailed) "The street map couldn't load and this area isn't saved on your phone. "
                                else "Street maps need Internet on (Network), or a map you saved. ") +
                                "Festival grounds work offline: " + venues.joinToString { it.name } + ".",
                                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Here, the dots still show where friends are around you. The compass is easier to read.",
                                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FindPill("Use the compass") { view = FindView.COMPASS }
                            FindPill("Save maps for offline") { onOfflineMaps() }
                        }
                    }
                    // The map data licences ask for visible credit, so this stays on the map.
                    Text(
                        if (streetMap) "OpenFreeMap © OpenMapTiles © OpenStreetMap" else "© OpenStreetMap contributors",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    picked?.let { m ->
                        MarkerCard(m, me, when (m.kind) {
                                MarkerKind.FRIEND -> locations[m.peerID]
                                // With its own accuracy, so the card is as unsure as the compass would be.
                                MarkerKind.HELP -> help[m.peerID]?.let { LocationUpdate(it.lat, it.lon, it.accuracyM, it.raisedAtMs, 0) }
                                else -> null
                            }, heading, now,
                            Modifier.align(Alignment.BottomCenter), onClose = { mapPick = null },
                            onCompass = when (m.kind) {
                                MarkerKind.ME -> null
                                MarkerKind.MEETING -> ({ selected = MEETING })
                                else -> m.peerID?.let { p -> { selected = p } }
                            },
                            onMessage = m.peerID?.let { p -> { onMessage(p) } })
                    }
                }
                if (about) AlertDialog(
                    onDismissRequest = { about = false },
                    title = { Text("About this map") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Tap anyone on the map: the dashed line is the straight way to them, and the beam on your dot is the way you face.")
                            Text("Grey means an old location: it was sent more than 10 minutes ago, so they may have moved.")
                            Text("Press and hold the map to set a meeting point for all your friends.")
                            Text(when {
                                streetMap && !internet -> "This street map is saved on your phone, so it works with no signal."
                                streetMap -> "The street map comes from OpenFreeMap. It sees your internet address and the area you look at."
                                venue != null -> "This festival map is built in and works with no signal."
                                else -> "No street map here. Turn on Internet (Network) or save maps for offline."
                            }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    confirmButton = { TextButton(onClick = { about = false }) { Text("OK") } },
                )
            }
        }
        // Nobody to show it to yet: no button.
        if (audience.isNotEmpty() && mapPick == null)
            PillButton("Meet here", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface,
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(), Icons.Outlined.PinDrop) { meetHere = true }
    }
    if (meetHere) {
        val spot = com.bitchat.android.mosh.MeetHere.spot(me, now)
        val here = me
        if (spot == com.bitchat.android.mosh.MeetHere.Spot.GOOD && here != null) AlertDialog(
            onDismissRequest = { meetHere = false },
            title = { Text("Meet at your spot?") },
            text = { Text(whoSees) },
            confirmButton = { TextButton(onClick = {
                MoshRuntime.setMeetingPoint(MeetingPoint(UUID.randomUUID().toString().take(12), here.lat, here.lon, "Meeting point",
                    System.currentTimeMillis(), "me", cleared = false))
                meetHere = false
            }) { Text("Show them this spot") } },
            dismissButton = { TextButton(onClick = { meetHere = false }) { Text("Cancel") } },
        ) else AlertDialog(
            onDismissRequest = { meetHere = false },
            title = { Text("Not sure where you are yet") },
            text = { Text(when {
                !locationOn -> "Your location is off. Turn it on, so friends are sent to the right place."
                spot == com.bitchat.android.mosh.MeetHere.Spot.ROUGH ->
                    "Your phone only knows roughly where you are, so friends could end up somewhere else. Step into the open, or press and hold the map where you want to meet."
                else -> "Your phone has no fresh position. Step into the open and wait a moment, or press and hold the map where you want to meet."
            }) },
            confirmButton = { TextButton(onClick = { meetHere = false; if (!locationOn) turnOnLocation() }) {
                Text(if (locationOn) "OK" else "Turn on location") } },
            dismissButton = if (locationOn) null else ({ TextButton(onClick = { meetHere = false }) { Text("Cancel") } }),
        )
    }

    longPress?.let { at ->
        var label by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { longPress = null },
            title = { Text("Set meeting point here?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(whoSees)
                OutlinedTextField(value = label, onValueChange = { label = it.take(40) }, label = { Text("Name it") },
                    placeholder = { Text("e.g. Big tree by the bar") },
                    supportingText = { Text("Something everyone can spot. Left blank, it's called Meeting point.") })
            } },
            confirmButton = {
                TextButton(onClick = {
                    MoshRuntime.setMeetingPoint(MeetingPoint(UUID.randomUUID().toString().take(12), at.latitude, at.longitude,
                        label.ifBlank { "Meeting point" }, System.currentTimeMillis(), "me", cleared = false))
                    longPress = null
                }) { Text("Set for all friends") }
            },
            dismissButton = { TextButton(onClick = { longPress = null }) { Text("Cancel") } },
        )
    }
}

/** While Find (or a group's compass) is on screen: the screen doesn't sleep, and my fixes come fast. */
@Composable
private fun FindOnScreen() {
    // The screen doesn't sleep (user, 1.7.7): finding someone means looking at the phone.
    val screen = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(screen) { screen.keepScreenOn = true; onDispose { screen.keepScreenOn = false } }
    // While on screen (not in the background), fixes every few seconds: walking toward a friend moves me.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var open = false
        fun set(on: Boolean) { if (on != open) { open = on; com.bitchat.android.mosh.LocationSharer.findOpen(on) } }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            set(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); set(false) }
    }
}

/**
 * A group's compass (W7.1): everyone in the group who shares a location on one compass, the rest
 * listed under it with why. Tap someone for their Finding page; Back returns here.
 */
@Composable
fun GroupCompassScreen(groupId: String, onBack: () -> Unit, onMessage: (String) -> Unit, helpOn: Boolean = false, onHelp: (() -> Unit)? = null) {
    val context = LocalContext.current
    val groups by com.bitchat.android.mosh.MoshGroups.store.groups.collectAsState()
    val g = groups.firstOrNull { it.id == groupId }
    var selected by remember { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler { if (selected != null) selected = null else onBack() }
    if (g == null) { LaunchedEffect(Unit) { onBack() }; return }
    FindOnScreen()
    val me by MoshRuntime.myLocation.collectAsState()
    val sharedLocations by MoshRuntime.store.locations.collectAsState()
    val alertsNow by MoshRuntime.store.activeHelp.collectAsState()
    val locations = remember(sharedLocations, alertsNow) { com.bitchat.android.mosh.withAlertPositions(sharedLocations, alertsNow) }
    val meeting by MoshRuntime.store.meetingPoint.collectAsState()
    var friends by remember { mutableStateOf(MoshRuntime.friends.friends()) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var locationOn by remember { mutableStateOf(locationUsable(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            friends = MoshRuntime.friends.friends(); locationOn = locationUsable(context)
            delay(3_000); now = System.currentTimeMillis()
        }
    }
    val turnOnLocation = rememberTurnOnLocation { locationOn = locationUsable(context) }
    val split = com.bitchat.android.mosh.GroupCompass.split(g, com.bitchat.android.mosh.MoshGroups.myKeyHex(), friends, locations, now)
    val mp = meeting
    if (selected == MEETING && mp != null) {
        MeetingView(mp, friends, me, now, locationOn, turnOnLocation, helpOn, onHelp, onShowOnMap = null) { selected = null }
        return
    }
    val target = friends.firstOrNull { it.peerID == selected }
    if (target != null) {
        FindingView("Finding ${target.displayName}", me, locations[target.peerID], now, avatarColor(target.peerID),
            locationOn, turnOnLocation, name = target.displayName, onMessage = { onMessage(target.peerID) },
            peerID = target.peerID, helpOn = helpOn, onHelp = onHelp) { selected = null }
        return
    }
    val nextToYou = rememberNextToYou(split.onCompass.map { it.peerID } + split.off.mapNotNull { it.peerID })
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column(Modifier.weight(1f)) {
                Text(g.roster.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(split.countLine, fontSize = 14.sp, color = soft)
            }
            if (onHelp != null) HelpButton(helpOn, onClick = onHelp)
        }
        CompassView(split.onCompass, locations, me, meeting, now, locationOn, turnOnLocation, onAddFriend = {}, nextToYou,
            groupOff = {
                if (split.off.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(top = 12.dp, start = 12.dp, end = 12.dp)) {
                    Text("Not on the compass (${split.off.size})", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = soft)
                    split.off.forEach { o ->
                        val line = o.name + " · " + com.bitchat.android.mosh.GroupCompass.offLine(o, now, o.peerID in nextToYou)
                        // Friends open their Finding page (it asks them to share); others can't be found.
                        val row = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        Box(o.peerID?.let { p -> row.clickable(role = Role.Button, onClickLabel = "Find ${o.name}") { selected = p } } ?: row,
                            contentAlignment = Alignment.CenterStart) {
                            Text(line, fontSize = 14.sp, color = soft, maxLines = 1)
                        }
                    }
                }
            }) { selected = it }
    }
}

/** Location permission given and location switched on. */
private fun locationUsable(context: Context): Boolean {
    val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED ||
        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
    val on = (context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager)
        ?.let { androidx.core.location.LocationManagerCompat.isLocationEnabled(it) } == true
    return granted && on
}

/** Asks for location permission if it is missing, else opens the phone's location switch. */
@Composable
private fun rememberTurnOnLocation(onResult: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { onResult() }
    return {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) ask.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
        else runCatching {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { com.bitchat.android.mosh.MoshMonitor.failed("settings_open_failed", it) }
    }
}

/** Segmented Compass | List | Map control from the design. */
@Composable
private fun FindTabs(view: FindView, onPick: (FindView) -> Unit) {
    Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(MaterialTheme.colorScheme.surface).padding(3.dp)) {
        FindView.entries.forEach { v ->
            val on = v == view
            Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(24.dp))
                .background(if (on) MaterialTheme.colorScheme.background else Color.Transparent)
                .selectable(selected = on, role = Role.Tab) { onPick(v) }, contentAlignment = Alignment.Center) {
                Text(v.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Amber note above the list, with an optional action. */
@Composable
private fun WarnNote(text: String, action: String?, onAction: (() -> Unit)?) {
    Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(MoshColors.Amber.copy(alpha = 0.18f)).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
        if (action != null && onAction != null) TextButton(onClick = onAction, modifier = Modifier.heightIn(min = 44.dp)) {
            Text(action, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Full-width centred message with one acid action, for empty and off states. */
@Composable
private fun CentreCard(title: String, text: String, action: String, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(text, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Box(Modifier.heightIn(min = 52.dp).clip(MoshShapes.Pill).background(MaterialTheme.colorScheme.primary)
            .clickable(role = Role.Button, onClick = onAction).padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
            Text(action, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

/** True when the phone's animator scale is off, so the sweep and pings stay still. */
@Composable
internal fun reducedMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/** Moves the map smoothly, or straight there when the phone's animations are off. */
internal fun org.maplibre.android.maps.MapLibreMap.glide(still: Boolean, to: org.maplibre.android.camera.CameraUpdate, ms: Int = 600) =
    if (still) moveCamera(to) else animateCamera(to, ms)

private data class Blip(val id: String, val name: String, val color: Color, val distanceM: Double, val bearingDeg: Double,
                        val stale: Boolean, val place: Boolean, val closeSlot: Int? = null, val closeSlots: Int = 0,
                        val nextToYou: Boolean = false, val closeDirectionDeg: Double? = null) {
    /** Same spot as me by GPS (under 5 m, fresh): "with you", not "close" or "0 m". */
    val withYou: Boolean get() = !stale && !place && distanceM < com.bitchat.android.mosh.SAME_PLACE_M
    /** (fraction of the radius, screen angle): friends inside GPS error share the inner ring; with a Bluetooth direction, that way. */
    fun placement(headingDeg: Double) = com.bitchat.android.mosh.radarPlacement(distanceM, bearingDeg, headingDeg, closeSlot, closeSlots, closeDirectionDeg)
}

/**
 * The design's compass: rings at 50, 200 and 600 m, a sweep, the way the phone faces at the top,
 * you in the middle and each friend placed by direction and distance. Tap someone for an arrow.
 */
@Composable
private fun CompassView(
    friends: List<Friend>, locations: Map<String, LocationUpdate>, me: LocationUpdate?, meeting: MeetingPoint?, now: Long,
    locationOn: Boolean, turnOnLocation: () -> Unit, onAddFriend: () -> Unit, nextToYou: Set<String>,
    /** A group's compass: its own "not on the compass" list replaces the line, and an empty compass still shows. */
    groupOff: (@Composable () -> Unit)? = null, onPick: (String) -> Unit,
) {
    val mates = friends.filter { it.status == FriendStatus.FRIEND }
    when {
        !locationOn -> {
            CentreCard("Your location is off", "The compass needs it to show which way your friends are.",
                "Turn on location", turnOnLocation, Modifier.fillMaxSize())
            return
        }
        friends.isEmpty() && meeting == null && groupOff == null -> {
            CentreCard("Nobody to find yet", "Friends appear here once you've added each other.", "Add a friend", onAddFriend,
                Modifier.fillMaxSize())
            return
        }
        me == null -> {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Text("Finding where you are…", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Stand in the open for a moment. The compass appears once your phone has a GPS fix.", fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            return
        }
    }
    val my = me!!
    val compass = rememberHeading()
    val heading = compass.headingDeg
    val located = mates.mapNotNull { f -> locations[f.peerID]?.let { f to it } }
    // Bluetooth plus the compass can say which way a friend probably is (same estimate as the Finding page), for
    // anyone Bluetooth hears, whatever the band: a direction is worth showing whenever there is one.
    val closeDirections = rememberCloseDirections(mates.map { it.peerID }, compass)
    // Inside GPS error GPS can't give a direction (the problem with very close friends). Close by Bluetooth, or with
    // a Bluetooth direction, counts as close too, whatever GPS says: they sit on their wedge, not at a stale GPS dot.
    val btClose = rememberNextToYou(mates.map { it.peerID }, com.bitchat.android.mosh.CloseByBluetooth::from)
    val closeIds = located.filter { (f, l) -> f.peerID in nextToYou || f.peerID in btClose || f.peerID in closeDirections ||
        (now - l.takenAtMs <= 600_000 && guidance(my, l) == Guidance.CloseLookAround) }.map { it.first.peerID }
    val blips = located.map { (f, l) ->
        val dot = com.bitchat.android.mosh.compassDot(my, l, now)
        Blip(f.peerID, f.displayName, avatarColor(f.peerID), dot.distanceM, dot.bearingDeg, stale = dot.stale, place = false,
            closeSlot = closeIds.indexOf(f.peerID).takeIf { it >= 0 }, closeSlots = closeIds.size, nextToYou = f.peerID in nextToYou,
            closeDirectionDeg = closeDirections[f.peerID])
    } + listOfNotNull(meeting?.let {
        Blip(MEETING, "Meeting point", MoshColors.Acid, distanceM(my.lat, my.lon, it.lat, it.lon),
            com.bitchat.android.mosh.bearingDeg(my.lat, my.lon, it.lat, it.lon), stale = false, place = true)
    })
    val off = friends.filter { f -> f.status != FriendStatus.FRIEND || locations[f.peerID] == null }.map { f ->
        f.displayName + if (f.status != FriendStatus.FRIEND) " (hasn't added you yet)" else if (f.peerID in nextToYou) " (next to you)" else " (no location yet)"
    }
    // The compass shrinks when banners (a friend's Help, a warning) take room, so "Phone facing" stays in view.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    // The radar is the screen: as wide as the phone allows, leaving room for the two lines under it.
    val side = minOf(maxWidth - 16.dp, maxHeight - 150.dp, 520.dp).coerceAtLeast(180.dp)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Radar(blips, heading ?: 0.0, onPick, side)
        Spacer(Modifier.height(6.dp))
        Text(if (heading != null) "Phone facing ${compassWords(heading)}" else "Top of the circle is north",
            fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(
            when {
                heading != null -> "Turn with your phone. Tap someone to get an arrow to them."
                compass.available -> "Hold your phone flat to turn the compass with you. Tap someone to get an arrow to them."
                else -> "No compass on this phone. Tap someone to get an arrow to them."
            },
            fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        if (compass.needsCalibration) {
            Text("Compass unsure: move your phone in a figure of 8.", fontSize = 14.sp, color = amberText(),
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        }
        if (groupOff != null) groupOff()
        else if (off.isNotEmpty()) {
            Text("Not on the compass: ${off.joinToString(", ")}", fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        }
        Spacer(Modifier.height(16.dp))
    }
    }
}

@Composable
private fun Radar(blips: List<Blip>, headingDeg: Double, onPick: (String) -> Unit, maxSide: androidx.compose.ui.unit.Dp = 330.dp) {
    val photos by com.bitchat.android.mosh.ProfilePhotos.images.collectAsState()
    val reduce = reducedMotion()
    val line = MaterialTheme.colorScheme.outlineVariant
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val bg = MaterialTheme.colorScheme.background
    val accent = MaterialTheme.colorScheme.primary
    val spin = androidx.compose.animation.core.rememberInfiniteTransition(label = "sweep")
    val sweep by spin.animateFloat(0f, if (reduce) 0f else 360f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(4_000, easing = androidx.compose.animation.core.LinearEasing)),
        label = "sweepAngle")
    val ping by spin.animateFloat(0f, if (reduce) 0f else 1f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1_800, easing = androidx.compose.animation.core.LinearEasing)),
        label = "ping")
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxSide)
        val k = side.value / 330f
        // Taps go to the nearest dot where the dots are at the moment of release: with a live compass the dots
        // shift as the phone turns, and a dot sliding out from under the finger cancelled its own click.
        val tapBlips by androidx.compose.runtime.rememberUpdatedState(blips)
        val tapHeading by androidx.compose.runtime.rememberUpdatedState(headingDeg)
        val tapK by androidx.compose.runtime.rememberUpdatedState(k)
        val tapPick by androidx.compose.runtime.rememberUpdatedState(onPick)
        Box(Modifier.size(side)
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    val dots = tapBlips.map { b ->
                        val (fr, deg) = b.placement(tapHeading)
                        val r = fr * 150 * tapK
                        val a = Math.toRadians(deg)
                        b.id to ((165 * tapK + r * Math.sin(a)) to (165 * tapK - r * Math.cos(a)))
                    }
                    nearestBlip(pos.x / density.toDouble(), pos.y / density.toDouble(), dots, 36.0)?.let(tapPick)
                }
            }
            .semantics { contentDescription = "Compass: friends around you. The top is the way your phone is facing." }) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val c = androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2)
                val outer = 150.dp.toPx() * k
                listOf(50.0, 200.0, 600.0).forEach { d ->
                    drawCircle(line, radius = (radarFraction(d) * outer).toFloat(), center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                }
                // Sweep: a soft acid tail behind the leading edge, turning once every four seconds.
                rotateDraw(sweep - 90f, c) {
                    drawCircle(androidx.compose.ui.graphics.Brush.sweepGradient(
                        0f to Color.Transparent, 290f / 360f to Color.Transparent, 1f to accent.copy(alpha = 0.33f), center = c),
                        radius = outer, center = c)
                }
                // A close friend's probable direction: a wide wedge (±45°) in their colour inside the 50 m ring.
                blips.forEach { b ->
                    val dir = b.closeDirectionDeg ?: return@forEach
                    val wr = (radarFraction(50.0) * outer).toFloat()
                    val start = (dir - headingDeg - 90 - 45).toFloat()
                    val tl = androidx.compose.ui.geometry.Offset(c.x - wr, c.y - wr)
                    val sz = androidx.compose.ui.geometry.Size(wr * 2, wr * 2)
                    drawArc(b.color.copy(alpha = 0.32f), start, 90f, useCenter = true, topLeft = tl, size = sz)
                    drawArc(b.color, start, 90f, useCenter = false, topLeft = tl, size = sz,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
                // Heading line from the top edge to you, with a pointer at the top.
                drawLine(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(accent, Color.Transparent), startY = 0f, endY = c.y),
                    androidx.compose.ui.geometry.Offset(c.x, 0f), c, strokeWidth = 2.dp.toPx())
                val tri = androidx.compose.ui.graphics.Path().apply {
                    moveTo(c.x, -2.dp.toPx()); lineTo(c.x + 8.dp.toPx(), 10.dp.toPx()); lineTo(c.x - 8.dp.toPx(), 10.dp.toPx()); close()
                }
                drawPath(tri, accent)
                // You: cyan dot with a dark ring and a halo.
                drawCircle(MoshColors.Cyan.copy(alpha = 0.22f), radius = 18.dp.toPx(), center = c)
                drawCircle(bg, radius = 10.dp.toPx(), center = c)
                drawCircle(MoshColors.Cyan, radius = 7.dp.toPx(), center = c)
            }
            // North, east, south and west on the rim, turned against the heading so N always points to real north.
            listOf(0.0 to "N", 90.0 to "E", 180.0 to "S", 270.0 to "W").forEach { (deg, letter) ->
                val a = Math.toRadians(deg - headingDeg)
                val r = 154 * k
                val north = letter == "N"
                val d = 18.0
                // Letters only, never a filled dot: a dot on the rim reads as a person.
                Box(Modifier.offset(x = (165 * k + r * Math.sin(a) - d / 2).dp, y = (165 * k - r * Math.cos(a) - d / 2).dp)
                    .size(d.dp).background(bg)
                    .semantics { if (north) contentDescription = "North" },
                    contentAlignment = Alignment.Center) {
                    Text(letter, fontSize = if (north) 13.sp else 11.sp, fontWeight = if (north) FontWeight.ExtraBold else FontWeight.Bold,
                        color = if (north) accent else soft)
                }
            }
            listOf(50.0 to "50 m", 200.0 to "200 m", 600.0 to "600 m").forEach { (d, label) ->
                val r = (radarFraction(d) * 150 * k).toFloat()
                Text(label, fontSize = 12.sp, color = soft,
                    modifier = Modifier.offset(x = (172 * k).dp, y = (165 * k - r + 2).dp))
            }
            // Names of friends at the same spot would cover each other: stack them under the dots.
            val spots = blips.map { b ->
                val (fr, deg) = b.placement(headingDeg)
                val r = fr * 150 * k; val a = Math.toRadians(deg)
                (165 * k + r * Math.sin(a)) to (165 * k - r * Math.cos(a))
            }
            val nameRows = com.bitchat.android.mosh.LabelStack.rows(spots.map { (x, y) -> (x - 60).toFloat() to (y + 18).toFloat() }, 120f, 18f)
            blips.forEachIndexed { i, b ->
                val (x, y) = spots[i]
                val dist = if (b.nextToYou) "next to you" else if (b.withYou) "with you" else if (b.closeSlot != null) "close" else (if (b.stale) "~" else "") + metres(b.distanceM)
                Column(
                    Modifier.offset(x = (x - 60).dp, y = (y - 24).dp).width(120.dp)
                        .alpha(if (b.stale) 0.5f else 1f)
                        // Finger taps are handled by the compass (nearest dot); this keeps a screen-reader action.
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                            contentDescription = "${b.name}, $dist, " +
                                (if (b.closeSlot != null) b.closeDirectionDeg?.let { "probably " + directionWords(it - headingDeg) } ?: "direction unknown"
                                    else directionWords(b.bearingDeg - headingDeg)) +
                                (if (b.stale) ", old location" else "") + ". Get an arrow."
                            onClick(label = "Get an arrow") { onPick(b.id); true }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        val shape = if (b.place) RoundedCornerShape(8.dp) else CircleShape
                        if (!b.stale && !b.place) {
                            Box(Modifier.size(40.dp).graphicsLayer { scaleX = 1f + ping * 0.8f; scaleY = 1f + ping * 0.8f; alpha = 1f - ping }
                                .border(2.dp, b.color, shape))
                        }
                        Box(Modifier.size(40.dp).rotate(if (b.place) 45f else 0f).clip(shape).background(b.color).border(3.dp, bg, shape),
                            contentAlignment = Alignment.Center) {
                            val photo = if (b.place) null else photos[b.id]
                            if (photo != null) {
                                androidx.compose.foundation.Image(photo, contentDescription = null,
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    alpha = if (b.stale) 0.55f else 1f, modifier = Modifier.fillMaxSize())
                            } else {
                                Text(initials(if (b.place) "M P" else b.name), color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                                    modifier = Modifier.rotate(if (b.place) -45f else 0f))
                            }
                        }
                    }
                    if (nameRows[i] > 0) Spacer(Modifier.height((nameRows[i] * 18).dp))
                    Text(if (b.place) "Meeting point" else "${b.name} · $dist", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(bg).padding(horizontal = 6.dp))
                }
            }
        }
    }
}

private fun initials(name: String) = avatarInitials(name)

/** [stroke] is white for whoever is being found, so they stand out among several friends. */
private data class Pin(val lat: Double, val lon: Double, val color: String, val radius: Float, val stroke: String = "#000000")

/** Rounded overlay on the map; tappable when [onClick] is given. */
@Composable
internal fun MapChip(text: String, modifier: Modifier, bold: Boolean = false, onClick: (() -> Unit)? = null) {
    val base = modifier.clip(MoshShapes.Pill).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
    val m = if (onClick != null) base.clickable(onClick = onClick).heightIn(min = 48.dp) else base.heightIn(min = 36.dp)
    Box(m.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 14.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

/** Round button floating on the map, like the locate button in other map apps. */
@Composable
private fun MapRoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String,
                           modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 48.dp, onClick: () -> Unit) {
    Box(modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f))
        .clickable(role = Role.Button, onClickLabel = description, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = description, tint = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * A pin's face and name, centred on its dot: the friend's photo or initials, a diamond for the
 * meeting point, a red "!" for Help. Old locations are dimmed and say how old they are.
 */
@Composable
private fun MapMarkerLabel(m: MapMarker, picked: Boolean, heading: androidx.compose.runtime.State<Compass>, modifier: Modifier, nameRow: Int = 0, onTap: () -> Unit, onHold: () -> Unit) {
    val bg = MaterialTheme.colorScheme.background
    val now = System.currentTimeMillis()
    val label = when (m.kind) {
        MarkerKind.ME -> "You"
        MarkerKind.HELP -> "${m.name} needs help"
        MarkerKind.MEETING -> m.name
        MarkerKind.FRIEND -> if (m.stale) "${m.name} · ${ago(now - m.atMs)}" else m.name
    }
    Column(modifier.width(140.dp).alpha(if (m.stale) 0.6f else 1f)
        // Holding a pin does what holding the map does: a meeting point, here.
        .combinedClickable(role = Role.Button, onClickLabel = "Show details", onClick = onTap, onLongClick = onHold)
        .semantics(mergeDescendants = true) { contentDescription = label + if (m.stale) ", old location" else "" },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val ring = if (picked) Color.White else bg
        when (m.kind) {
            // Your own dot is drawn by the map; this keeps a tap target over it.
            // The beam is the way you face. Read while drawing only, so turning the phone doesn't rebuild the labels.
            MarkerKind.ME -> Box(Modifier.size(36.dp).drawBehind {
                val facing = heading.value.headingDeg ?: return@drawBehind
                val reach = 44.dp.toPx()
                drawArc(androidx.compose.ui.graphics.Brush.radialGradient(
                    listOf(MoshColors.Cyan.copy(alpha = 0.75f), MoshColors.Cyan.copy(alpha = 0f)), center, reach),
                    startAngle = (facing - 90 - 30).toFloat(), sweepAngle = 60f, useCenter = true,
                    topLeft = center - androidx.compose.ui.geometry.Offset(reach, reach),
                    size = androidx.compose.ui.geometry.Size(reach * 2, reach * 2))
            })
            MarkerKind.FRIEND -> Box(Modifier.size(36.dp).border(3.dp, ring, CircleShape).padding(3.dp)) {
                if (m.stale) Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xFF6E6E6E)), contentAlignment = Alignment.Center) {
                    Text(initials(m.name), color = Color.Black, fontWeight = FontWeight.ExtraBold, fontSize = 10.sp)
                } else MoshAvatar(m.name, m.peerID ?: m.id, size = 30.dp)
            }
            MarkerKind.MEETING -> Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(24.dp).rotate(45f).clip(RoundedCornerShape(4.dp)).background(MoshColors.Acid).border(2.dp, ring, RoundedCornerShape(4.dp)))
            }
            MarkerKind.HELP -> Box(Modifier.size(36.dp).clip(CircleShape).background(Color(0xFFE8222B)).border(3.dp, ring, CircleShape),
                contentAlignment = Alignment.Center) {
                Text("!", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            }
        }
        if (nameRow > 0) Spacer(Modifier.height((nameRow * 20).dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(bg.copy(alpha = 0.85f)).padding(horizontal = 6.dp, vertical = 1.dp))
    }
}

/**
 * What a tapped pin is: who, how far and which way, how old. The map stays: the compass opens only when asked.
 * No arrow here: it would turn with the phone while the map's line points north-up, and the two would disagree.
 */
@Composable
private fun MarkerCard(m: MapMarker, me: LocationUpdate?, shared: LocationUpdate?, heading: androidx.compose.runtime.State<Compass>,
                       now: Long, modifier: Modifier, onClose: () -> Unit, onCompass: (() -> Unit)?, onMessage: (() -> Unit)?) {
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth().padding(12.dp).clip(MoshShapes.Card).background(MaterialTheme.colorScheme.surface)
        .pointerInput(Unit) { detectTapGestures { } }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            when (m.kind) {
                MarkerKind.FRIEND, MarkerKind.HELP -> MoshAvatar(m.name, m.peerID ?: m.id, size = 44.dp)
                MarkerKind.MEETING -> Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center) { Text("◆", color = MaterialTheme.colorScheme.primary, fontSize = 18.sp) }
                MarkerKind.ME -> Box(Modifier.size(44.dp).clip(CircleShape).background(MoshColors.Cyan.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center) { Box(Modifier.size(14.dp).clip(CircleShape).background(MoshColors.Cyan)) }
            }
            Column(Modifier.weight(1f)) {
                Text(when (m.kind) {
                    MarkerKind.ME -> "You"
                    MarkerKind.HELP -> "${m.name} needs help"
                    MarkerKind.MEETING -> "Meeting point"
                    MarkerKind.FRIEND -> m.name
                }, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
                if (m.kind == MarkerKind.MEETING) Text(m.name, fontSize = 14.sp, color = soft, maxLines = 1)
                if (m.kind != MarkerKind.ME && me != null) WayLine(me, shared ?: LocationUpdate(m.lat, m.lon, 0f, m.atMs, 0), heading,
                    MaterialTheme.colorScheme.onSurface, arrow = false, fontSize = 16.sp)
                Text(when (m.kind) {
                    MarkerKind.ME -> "Your location from ${ago(now - m.atMs)}"
                    MarkerKind.MEETING -> "Set ${ago(now - m.atMs)}"
                    MarkerKind.HELP -> "Asked for help ${ago(now - m.atMs)}"
                    MarkerKind.FRIEND -> if (m.stale) "Old location · updated ${ago(now - m.atMs)}" else "Updated ${ago(now - m.atMs)}"
                }, fontSize = 14.sp, color = if (m.stale) amberText() else soft)
            }
            IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "Close")
            }
        }
        if (onCompass != null || onMessage != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onCompass != null) PillButton("Open compass",
                MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, Modifier.weight(1.3f), Icons.Outlined.Explore, onCompass)
            if (onMessage != null) PillButton("Message", MaterialTheme.colorScheme.background,
                MaterialTheme.colorScheme.onSurface, Modifier.weight(1f), Icons.Outlined.ChatBubbleOutline, onMessage)
        }
    }
}

private fun buildPins(
    friends: List<Friend>, locations: Map<String, LocationUpdate>, me: LocationUpdate?,
    meeting: MeetingPoint?, help: Map<String, com.bitchat.android.mosh.HelpAlert>, now: Long, selected: String?,
): List<Pin> {
    val pins = mutableListOf<Pin>()
    fun stroke(isSelected: Boolean) = if (isSelected) "#FFFFFF" else "#000000"
    meeting?.let { pins += Pin(it.lat, it.lon, ACID, if (selected == MEETING) 14f else 11f, stroke(selected == MEETING)) }
    friends.forEach { f ->
        locations[f.peerID]?.let { l ->
            val stale = now - l.takenAtMs > 600_000
            pins += Pin(l.lat, l.lon, if (stale) GREY else PINK, if (f.peerID == selected) 11f else 8f, stroke(f.peerID == selected))
        }
    }
    help.filterValues { !HelpRepeater.isLocationUnknown(it) }.forEach { (peer, h) -> pins += Pin(h.lat, h.lon, RED, 13f, stroke(peer == selected)) }
    me?.let { pins += Pin(it.lat, it.lon, CYAN, 7f) }
    return pins
}

@Composable
private fun VenueMap(venue: Venue?, pins: List<Pin>, markers: List<MapMarker>, picked: String?, fitRequest: Int, openOn: com.bitchat.android.mosh.GeoBox?, recenter: Int,
                     me: LocationUpdate?, heading: androidx.compose.runtime.State<Compass>, streetMap: Boolean, fromSaved: Boolean = false, onStreetMapFailed: () -> Unit, onLongPress: (LatLng) -> Unit,
                     lightStreetOk: Boolean = false,
                     onMarkerTap: (String) -> Unit, onMapTap: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val mapView = remember {
        com.bitchat.android.mosh.OfflineMaps.ensure(context)
        MapView(context).apply { onCreate(Bundle()) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf<Style?>(null) }
    // Bumped whenever the camera moves, so the name labels follow their dots while panning and zooming.
    var cameraTick by remember { mutableIntStateOf(0) }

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
            map = m
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isAttributionEnabled = false
            m.uiSettings.isLogoEnabled = false
            m.addOnMapLongClickListener { onLongPress(it); true }
            m.addOnMapClickListener { onMapTap(); false }
            m.addOnCameraMoveListener { cameraTick++ }
            m.addOnCameraIdleListener { cameraTick++ }
            mapView.addOnDidFailLoadingMapListener {
                com.bitchat.android.mosh.MoshMonitor.event(context, "map_failed")
                onStreetMapFailed()
            }
        }
        mapView
    }, modifier = Modifier.fillMaxSize())

    // Names over the dots, drawn in Compose: the map styles carry no fonts, and these can be tapped.
    val shown = map
    // cameraTick is read here so the labels recompose, and move, with the camera.
    if (shown != null && styleReady != null && cameraTick >= 0) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        Box(Modifier.fillMaxSize()) {
            val spots = markers.map { mk ->
                val p = shown.projection.toScreenLocation(LatLng(mk.lat, mk.lon))
                with(density) { p.x.toDp() } to with(density) { p.y.toDp() }
            }
            // Names of people at the same spot would cover each other: stack them under the dots.
            val nameRows = com.bitchat.android.mosh.LabelStack.rows(spots.map { (x, y) -> (x.value - 70f) to (y.value + 20f) }, 140f, 20f)
            // You first, so a friend standing close to you is drawn over your pin and can be tapped.
            markers.indices.sortedBy { markers[it].kind != MarkerKind.ME }.forEach { i ->
                val mk = markers[i]
                val (x, y) = spots[i]
                MapMarkerLabel(mk, picked == mk.id, heading, Modifier.offset(x = x - 70.dp, y = y - 18.dp), nameRow = nameRows[i],
                    onTap = { onMarkerTap(mk.id) }, onHold = { onLongPress(LatLng(mk.lat, mk.lon)) })
            }
        }
    }

    // Someone picked: show the two of you together, once. After that the map is yours to move.
    val to = markers.firstOrNull { it.id == picked && it.kind != MarkerKind.ME }
    var framed by remember { mutableStateOf<String?>(null) }
    val still = reducedMotion()
    LaunchedEffect(styleReady, to?.id, me != null) {
        if (to == null) { framed = null; return@LaunchedEffect }
        val m = map ?: return@LaunchedEffect
        styleReady ?: return@LaunchedEffect
        val key = to.id + (me != null)
        if (framed == key) return@LaunchedEffect   // a theme or style reload must not jump back here
        kotlinx.coroutines.delay(150)   // after the fit-everyone move that runs on the same style load
        val box = fitBox(listOfNotNull(to.lat to to.lon, me?.let { it.lat to it.lon }), minSpanM = 100.0) ?: return@LaunchedEffect
        val px = context.resources.displayMetrics.density
        // Room for the buttons above and the card below; on a short map at most 3/5 of it, or nothing would fit between.
        val tall = minOf(1f, mapView.height * 0.6f / (318 * px))
        m.glide(still, CameraUpdateFactory.newLatLngBounds(
            LatLngBounds.Builder().include(LatLng(box.south, box.west)).include(LatLng(box.north, box.east)).build(),
            (56 * px).toInt(), (88 * px * tall).toInt(), (56 * px).toInt(), (230 * px * tall).toInt()), 600)
        framed = key
    }
    // The straight way from you to them.
    LaunchedEffect(styleReady, to?.lat, to?.lon, me?.lat, me?.lon) {
        val source = styleReady?.getSource("way") as? GeoJsonSource ?: return@LaunchedEffect
        source.setGeoJson(FeatureCollection.fromFeatures(if (to == null || me == null) emptyList() else listOf(Feature.fromGeometry(
            org.maplibre.geojson.LineString.fromLngLats(listOf(Point.fromLngLat(me.lon, me.lat), Point.fromLngLat(to.lon, to.lat)))))))
    }

    LaunchedEffect(recenter) {
        if (recenter == 0) return@LaunchedEffect
        val here = me ?: return@LaunchedEffect
        // No padding: the map keeps the one from showing a friend, which would put you off centre.
        map?.glide(still, CameraUpdateFactory.newCameraPosition(org.maplibre.android.camera.CameraPosition.Builder()
            .target(LatLng(here.lat, here.lon)).zoom(17.0).padding(0.0, 0.0, 0.0, 0.0).build()), 600)
    }

    // Built-in venue maps never touch the network. Elsewhere, with Internet on, street tiles come from OpenFreeMap.
    // [fromSaved]: the live map failed and a saved map covers the view: load again, with the style it was saved with.
    LaunchedEffect(map, streetMap, light, lightStreetOk, fromSaved) {
        val m = map ?: return@LaunchedEffect
        styleReady = null
        // Light theme: light street map online; a saved (offline) map was saved with the dark style, so it stays dark.
        val street = if (light && lightStreetOk && !fromSaved) com.bitchat.android.mosh.OfflineMaps.STREET_STYLE_LIGHT else STREET_STYLE
        val builder = if (streetMap) Style.Builder().fromUri(street) else Style.Builder().fromJson(baseStyle(light))
        m.setStyle(builder) { style ->
            style.addSource(GeoJsonSource("way"))
            style.addLayer(LineLayer("way", "way").withProperties(
                PropertyFactory.lineColor(if (light) "#111111" else "#FFFFFF"), PropertyFactory.lineWidth(3f),
                PropertyFactory.lineDasharray(arrayOf(1.5f, 1.5f))))
            style.addSource(GeoJsonSource("pins"))
            style.addLayer(CircleLayer("pins", "pins").withProperties(
                PropertyFactory.circleColor(Expression.get("color")),
                PropertyFactory.circleRadius(Expression.get("radius")),
                PropertyFactory.circleStrokeColor(Expression.get("stroke")),
                PropertyFactory.circleStrokeWidth(2.5f),
            ))
            styleReady = style
        }
    }

    // Venue drawing follows the venue (it changes when your first fix arrives or you walk to another one).
    LaunchedEffect(styleReady, venue?.id, light) {
        val style = styleReady ?: return@LaunchedEffect
        replaceVenueLayers(context, style, venue, if (light) LIGHT_INK else DARK_INK)
    }

    // Frame everyone: when the venue changes, someone appears or disappears, or "Show everyone" is tapped.
    // Position updates alone do not move the camera, so it never fights the user's panning.
    // Nor does anyone coming or going while someone is picked: you are following that one person.
    var fitted by remember { mutableIntStateOf(-1) }
    LaunchedEffect(styleReady, venue?.id, pins.size, fitRequest, openOn) {
        val m = map ?: return@LaunchedEffect
        styleReady ?: return@LaunchedEffect
        if (picked != null && fitted == fitRequest) return@LaunchedEffect
        fitted = fitRequest
        val box = fitBox(pins.map { it.lat to it.lon })
        if (box != null) {
            val bounds = LatLngBounds.Builder().include(LatLng(box.south, box.west)).include(LatLng(box.north, box.east)).build()
            val pad = (48 * context.resources.displayMetrics.density).toInt()
            m.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad))
        } else if (venue != null) {
            m.moveCamera(CameraUpdateFactory.newLatLngBounds(
                LatLngBounds.Builder().include(LatLng(venue.bbox[1], venue.bbox[0])).include(LatLng(venue.bbox[3], venue.bbox[2])).build(), 0))
            m.moveCamera(CameraUpdateFactory.zoomBy(1.5))
        } else if (openOn != null) {
            m.moveCamera(CameraUpdateFactory.newLatLngBounds(
                LatLngBounds.Builder().include(LatLng(openOn.south, openOn.west)).include(LatLng(openOn.north, openOn.east)).build(), 0))
        }
    }

    LaunchedEffect(styleReady, pins) {
        val style = styleReady ?: return@LaunchedEffect
        val fc = FeatureCollection.fromFeatures(pins.map { p ->
            Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply {
                addStringProperty("color", p.color); addNumberProperty("radius", p.radius); addStringProperty("stroke", p.stroke)
            }
        })
        (style.getSource("pins") as? GeoJsonSource)?.setGeoJson(fc)
    }
}

private val VENUE_LAYERS = listOf("green", "water", "building", "amenity", "path", "road_minor", "road_major")

/** Swap the drawn venue. Venue layers sit below the pins and the line to a friend, so neither is hidden. */
private fun replaceVenueLayers(context: Context, style: Style, venue: Venue?, ink: MapInk) {
    VENUE_LAYERS.forEach { style.removeLayer(it) }
    style.removeSource("venue")
    venue ?: return
    val json = runCatching { context.assets.open(venue.asset).bufferedReader().use { it.readText() } }.getOrNull()
        ?: return com.bitchat.android.mosh.MoshMonitor.event(context, "venue_map_missing")
    style.addSource(GeoJsonSource("venue", json))
    fun kind(k: String) = Expression.eq(Expression.get("kind"), Expression.literal(k))
    fun add(layer: org.maplibre.android.style.layers.Layer) = style.addLayerBelow(layer, "way")
    add(FillLayer("green", "venue").withFilter(kind("green")).withProperties(PropertyFactory.fillColor(ink.green)))
    add(FillLayer("water", "venue").withFilter(kind("water")).withProperties(PropertyFactory.fillColor(ink.water)))
    add(FillLayer("building", "venue").withFilter(kind("building")).withProperties(PropertyFactory.fillColor(ink.building)))
    add(FillLayer("amenity", "venue").withFilter(kind("amenity")).withProperties(PropertyFactory.fillColor(ink.amenity)))
    add(LineLayer("path", "venue").withFilter(kind("path")).withProperties(
        PropertyFactory.lineColor(ink.path), PropertyFactory.lineWidth(1f)))
    add(LineLayer("road_minor", "venue").withFilter(kind("road_minor")).withProperties(
        PropertyFactory.lineColor(ink.minor), PropertyFactory.lineWidth(1.5f)))
    add(LineLayer("road_major", "venue").withFilter(kind("road_major")).withProperties(
        PropertyFactory.lineColor(ink.major), PropertyFactory.lineWidth(3f)))
}

private fun loadVenues(context: Context): List<Venue> = runCatching {
    VenueRegistry.load(context.assets.open("venues/venues.json").bufferedReader().use { it.readText() })
}.onFailure { com.bitchat.android.mosh.MoshMonitor.failed("venues_load_failed", it) }.getOrDefault(emptyList())

private fun ago(ms: Long): String = when {
    ms < 60_000 -> "just now"
    ms < 3_600_000 -> "${ms / 60_000} min ago"
    else -> "${ms / 3_600_000} h ago"
}

private fun metres(d: Double): String = com.bitchat.android.mosh.distanceWords(d)

/**
 * "120 m · to your left", with a small arrow that turns as you do. One look and one wording wherever a distance is
 * shown. Reads the compass itself, so turning the phone redraws this line and not the page around it.
 */
@Composable
internal fun WayLine(me: LocationUpdate, them: LocationUpdate, heading: androidx.compose.runtime.State<Compass>, color: Color,
                     arrow: Boolean = true, fontSize: androidx.compose.ui.unit.TextUnit = 14.sp, arrowColor: Color = MaterialTheme.colorScheme.primary) {
    val way by remember(me, them, heading) {
        androidx.compose.runtime.derivedStateOf { com.bitchat.android.mosh.whereabouts(me, them, heading.value.headingDeg).copy(arrowDeg = null) }
    }
    val bearing = remember(me, them) { com.bitchat.android.mosh.bearingDeg(me.lat, me.lon, them.lat, them.lon) }
    val showArrow by remember(me, them, heading) {
        androidx.compose.runtime.derivedStateOf { com.bitchat.android.mosh.whereabouts(me, them, heading.value.headingDeg).arrowDeg != null }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (arrow && showArrow) Icon(Icons.Filled.Navigation, contentDescription = null, tint = arrowColor,
            modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = (bearing - (heading.value.headingDeg ?: bearing)).toFloat() })
        Text(way.line, fontSize = fontSize, fontWeight = FontWeight.SemiBold, color = color)
    }
}

/** Small acid pill, the design's "Find" button. */
@Composable
internal fun FindPill(label: String, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clip(MoshShapes.Pill).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
        .clickable(onClick = onClick).padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
        Text(label, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun FriendList(friends: List<Friend>, locations: Map<String, LocationUpdate>, lastHeard: Map<String, Long>, me: LocationUpdate?,
                       heading: androidx.compose.runtime.State<Compass>, now: Long, onAddFriend: () -> Unit, nextToYou: Set<String> = emptySet(), onPick: (String) -> Unit) {
    if (friends.isEmpty()) {
        CentreCard("Nobody to find yet", "Friends appear here once you've added each other.", "Add a friend", onAddFriend,
            Modifier.padding(vertical = 40.dp))
        return
    }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
        if (friends.size > SEARCH_FROM) item(key = "search") {
            MoshSearch("Search friends", query, { query = it }, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
        items(friends.filter { query.isBlank() || it.displayName.contains(query.trim(), ignoreCase = true) }, key = { it.peerID }) { f ->
            val l = locations[f.peerID]
            val heard = lastHeard[f.peerID]
            val stale = l != null && now - l.takenAtMs > 600_000
            val line = when {
                f.status == FriendStatus.WAITING_FOR_THEM -> "Waiting for them to add you"
                f.peerID in nextToYou -> "Next to you"
                l == null -> "No location yet"
                else -> (if (stale) "Old location, " else "Updated ") + ago(now - l.takenAtMs) +
                    com.bitchat.android.mosh.FriendBattery.suffix(l.batteryPct)
            }
            val lowBattery = l != null && com.bitchat.android.mosh.FriendBattery.isLow(l.batteryPct)
            val silent = heard == null || now - heard > 900_000
            Row(Modifier.fillMaxWidth().clickable(enabled = f.status == FriendStatus.FRIEND, onClickLabel = "Find ${f.displayName}") { onPick(f.peerID) }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MoshAvatar(f.displayName, f.peerID, size = 48.dp)
                Column(Modifier.weight(1f)) {
                    Text(f.displayName, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
                    if (me != null && l != null && f.status == FriendStatus.FRIEND && f.peerID !in nextToYou)
                        WayLine(me, l, heading, if (stale) amberText() else MaterialTheme.colorScheme.onSurface)
                    Text(line, fontSize = 14.sp, fontWeight = if (f.peerID in nextToYou) FontWeight.Bold else null,
                        color = when { f.peerID in nextToYou -> MaterialTheme.colorScheme.primary; stale || lowBattery -> amberText()
                            else -> MaterialTheme.colorScheme.onSurfaceVariant })
                    if (silent && f.status == FriendStatus.FRIEND) {
                        Text(if (heard == null) "Not heard from yet" else "Last heard ${ago(now - heard)}", fontSize = 13.sp, color = amberText())
                    }
                }
                if (f.status == FriendStatus.FRIEND) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MeetingRow(mp: MeetingPoint, me: LocationUpdate?, heading: androidx.compose.runtime.State<Compass>, onFind: () -> Unit) {
    val mine = MoshRuntime.store.ownLatestMeeting?.pointId == mp.pointId
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Find the meeting point", onClick = onFind).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center) {
            Text("◆", color = MaterialTheme.colorScheme.primary, fontSize = 20.sp)
        }
        Column(Modifier.weight(1f)) {
            Text("Meeting point", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            if (me != null) WayLine(me, LocationUpdate(mp.lat, mp.lon, 0f, mp.setAtMs, 0), heading, MaterialTheme.colorScheme.onSurface)
            Text(mp.label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
        var confirm by remember { mutableStateOf(false) }
        TextButton(onClick = {
            if (mine) confirm = true
            else { MoshRuntime.store.hideMeeting(); com.bitchat.android.mosh.MeetingNotifier.cancel(context) }
        }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(if (mine) "Clear" else "Hide", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Clear the meeting point?") },
            text = { Text("It disappears for all your friends.") },
            confirmButton = {
                TextButton(onClick = {
                    MoshRuntime.setMeetingPoint(mp.copy(setAtMs = System.currentTimeMillis(), setBy = "me", cleared = true))
                    confirm = false
                }) { Text("Clear for everyone") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep it") } },
        )
    }
}

/** The design's huge distance: number in 88sp ExtraBold, unit smaller and grey. */
@Composable
private fun BigDistance(d: Double, approx: Boolean = false) {
    val (num, unit) = metres(d).split(" ").let { it[0] to it.getOrElse(1) { "" } }
    // Big, but always on one line with its unit: long numbers ("12,775 km") step down in size.
    val shown = (if (approx) "~" else "") + num
    val size = when { shown.length <= 3 -> 88; shown.length == 4 -> 76; shown.length == 5 -> 64; else -> 52 }
    Text(buildAnnotatedString {
        append(shown)
        withStyle(SpanStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)) { append(" $unit") }
    }, fontSize = size.sp, fontWeight = FontWeight.ExtraBold, lineHeight = size.sp, letterSpacing = (-2).sp, maxLines = 1, softWrap = false)
}

/** The way to the meeting point: who set it, when it ends, and, when a friend set it, taking it off my phone. */
@Composable
private fun MeetingView(mp: MeetingPoint, friends: List<Friend>, me: LocationUpdate?, now: Long, locationOn: Boolean, turnOnLocation: () -> Unit,
                        helpOn: Boolean, onHelp: (() -> Unit)?, onShowOnMap: (() -> Unit)?, onBack: () -> Unit) {
    val context = LocalContext.current
    val clock = android.text.format.DateFormat.getTimeFormat(context)
    val mine = MoshRuntime.store.ownLatestMeeting?.pointId == mp.pointId
    val setter = if (mine) "you" else friends.firstOrNull { it.peerID == mp.setBy }?.displayName ?: "a friend"
    FindingView(mp.label.ifBlank { "Meeting point" }, me, LocationUpdate(mp.lat, mp.lon, 0f, mp.setAtMs, 0), now, MoshColors.Acid,
        locationOn, turnOnLocation, place = true, onMessage = null, helpOn = helpOn, onHelp = onHelp, onShowOnMap = onShowOnMap,
        placeLine = "Set by $setter at ${clock.format(java.util.Date(mp.setAtMs))}. Ends at " +
            "${clock.format(java.util.Date(mp.setAtMs + com.bitchat.android.mosh.FriendStateStore.MEETING_MS))}.",
        onRemove = if (mine) null else ({ MoshRuntime.store.hideMeeting(); com.bitchat.android.mosh.MeetingNotifier.cancel(context); onBack() }),
        onBack = onBack)
}

/**
 * Finding one person or the meeting point, as in the design: a dot-field arrow in their colour, the
 * distance huge, the direction in words, how old their location is. Looking tells nobody: "Tell Jo I'm coming" does.
 */
@Composable
private fun FindingView(
    title: String, me: LocationUpdate?, target: LocationUpdate?, now: Long, color: Color,
    locationOn: Boolean, turnOnLocation: () -> Unit, name: String = "", place: Boolean = false,
    onMessage: (() -> Unit)?, peerID: String? = null, helpOn: Boolean = false, onHelp: (() -> Unit)? = null,
    onShowOnMap: (() -> Unit)? = null,
    /** Meeting point: who set it and when it ends. */
    placeLine: String? = null,
    /** Meeting point set by a friend: take it off my phone. */
    onRemove: (() -> Unit)? = null,
    onBack: () -> Unit,
) {
    val compass = rememberHeading()
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val context = LocalContext.current
    val stale = !place && target != null && now - target.takenAtMs > 600_000
    val g = if (me != null && target != null) guidance(me, target) else null
    val dist = when (g) { is Guidance.Arrow -> g.distanceM; Guidance.CloseLookAround -> 0.0; null -> null }
    val rough = (g as? Guidance.Arrow)?.rough == true
    val together = !stale && me != null && target != null && com.bitchat.android.mosh.samePlace(me, target)
    val close = g == Guidance.CloseLookAround || (dist != null && dist <= 20)
    // Inside GPS error the arrow can't know a direction: switch to Bluetooth signal guidance (friends only).
    val signal = rememberCloseRangeReading(peerID)
    val closeMode = remember { com.bitchat.android.mosh.CloseMode() }
    val flashOut by com.bitchat.android.mosh.MoshFlash.outgoing.collectAsState()
    val flashOn = peerID != null && flashOut[peerID]?.state.let {
        it == com.bitchat.android.mosh.MoshFlash.OutState.ASKING || it == com.bitchat.android.mosh.MoshFlash.OutState.FLASHING
    }
    val closeRange = peerID != null && closeMode.update(close, stale || target == null || me == null,
        signal?.band ?: com.bitchat.android.mosh.SignalBand.NONE, android.os.SystemClock.elapsedRealtime(), flashOn)
    // "Help improve MoshGrid" (1.7.5): how this search went, in buckets, kept only after a yes.
    val search = remember(peerID) {
        com.bitchat.android.mosh.FindResults.Session(System.currentTimeMillis(), target?.let { System.currentTimeMillis() - it.takenAtMs })
    }
    var found by remember(peerID) { mutableStateOf(false) }
    signal?.band?.let { search.onBand(it) }
    if (peerID != null) search.onLight(flashOut[peerID]?.state)
    // Leaving this page (found them, or gave up) stops a flash I asked for; switching views inside it doesn't.
    // 1.8.1: only "Tell Jo I'm coming" asks them to stay put. 1.8: leaving keeps the search ("Finding Jo · Stop"
    // notification); only Found here tells them they can move.
    if (peerID != null && !place) DisposableEffect(peerID) {
        onDispose { if (found) com.bitchat.android.mosh.MoshFindSession.endSeeking(peerID, true) }
    }
    val asks by com.bitchat.android.mosh.MoshFindSession.mine.collectAsState()
    val ask = if (peerID != null && !place) asks[peerID] else null
    if (peerID != null) DisposableEffect(peerID) { onDispose {
        com.bitchat.android.mosh.MoshFlash.stopAsking(peerID)
        com.bitchat.android.mosh.MoshImprove.record(com.bitchat.android.mosh.MoshRuntime.prefs,
            search.finish(found, System.currentTimeMillis(), com.bitchat.android.BuildConfig.VERSION_NAME))
    } }
    // Buzz once, by itself, on getting within 20 m: not when they were that close from the start.
    var wasFar by remember(peerID) { mutableStateOf(false) }
    var buzzed by remember(peerID) { mutableStateOf(false) }
    val far = dist != null && dist > 20 && !stale
    LaunchedEffect(far, close, stale) {
        if (far) wasFar = true
        else if (close && !stale && wasFar && !buzzed) { buzzed = true; vibrate(context) }
    }
    // "Next to you": the whole screen turns the friend's colour (approved mockup, 2026-12-03).
    val flood = closeRange && signal?.band == com.bitchat.android.mosh.SignalBand.VERY_CLOSE
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides if (flood) onFriendColour(color) else androidx.compose.material3.LocalContentColor.current,
    ) {
    Column(Modifier.fillMaxSize().background(if (flood) color else MaterialTheme.colorScheme.background)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
            if (onHelp != null) HelpButton(helpOn, onColour = flood, onClick = onHelp)
        }
        val ringScope = androidx.compose.runtime.rememberCoroutineScope()
        val headInk = if (flood) androidx.compose.material3.LocalContentColor.current else soft
        val canTell = ask == null && peerID != null && !place && com.bitchat.android.mosh.MoshFindSession.canTell(peerID)
        // One line on whether they know, and their answer.
        (if (ask != null) com.bitchat.android.mosh.FindSessionBook.statusLine(name, ask, now) else if (canTell) "$name doesn't know yet" else null)?.let {
            Text(it, fontSize = 15.sp, color = headInk, maxLines = 1, modifier = Modifier.padding(start = 56.dp, end = 16.dp))
        }
        val stopFinding = { peerID?.let { com.bitchat.android.mosh.MoshFindSession.stopSeeking(context, it) }; onBack() }
        when {
            closeRange && peerID != null -> CloseRangePanel(peerID, name, color, compass, signal, flood, onFound = { found = true; onBack() },
                modifier = Modifier.weight(1f), samePlace = together)
            !locationOn -> CentreCard("Your location is off",
                "Turn it on so MoshGrid can point you to ${if (place) "the meeting point" else name}.",
                "Turn on location", turnOnLocation, Modifier.weight(1f))
            target == null -> CentreCard("No location from $name yet",
                "It appears once they're in reach and sharing. Send a message and it arrives when they are.",
                "Message $name", { onMessage?.invoke() }, Modifier.weight(1f))
            me == null -> Column(Modifier.weight(1f).fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Text("Finding where you are…", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("The arrow appears once your phone has a GPS fix.", fontSize = 16.sp, color = soft, textAlign = TextAlign.Center)
            }
            else -> {
                val bearing = com.bitchat.android.mosh.bearingDeg(me.lat, me.lon, target.lat, target.lon)
                val heading = compass.headingDeg
                val rel = if (heading != null) bearing - heading else bearing
                // The arrow shrinks when banners (a friend's Help) take room, so distance and direction stay on screen.
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // The arrow takes the room there is (it was capped at 300 dp, leaving the bottom empty).
                val arrowSize = (maxHeight - 230.dp).coerceIn(140.dp, minOf(maxWidth - 48.dp, 440.dp))
                // Centred in the space above the buttons; scrolls when it doesn't fit.
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    DotArrow(if (close) null else rel, color, dim = stale || rough, side = arrowSize,
                        description = if (close) "Close by" else "Arrow pointing ${if (rough) "roughly " else ""}${directionWords(rel)}, ${metres(dist ?: 0.0)}")
                    Spacer(Modifier.height(12.dp))
                    if (together) {
                        Text("Here", fontSize = 88.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 88.sp)
                    } else if (g == Guidance.CloseLookAround) {
                        Text("Close", fontSize = 88.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 88.sp)
                    } else BigDistance(dist ?: 0.0, approx = stale)
                    Text(
                        when {
                            stale -> "Last known direction"
                            together -> if (place) "You're at the meeting point" else "You're in the same place"
                            close -> "Right around you"
                            rough && heading != null -> "Roughly ${directionWords(rel)}"
                            rough -> "Roughly to the ${compassWords(bearing)}"
                            heading != null -> directionWords(rel).replaceFirstChar { it.uppercase() }
                            else -> "To the ${compassWords(bearing)}"
                        },
                        fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
                    )
                    Text(
                        when {
                            place -> placeLine ?: "Set on the map"
                            stale -> "$name's location is ${ago(now - target.takenAtMs).removeSuffix(" ago")} old. $name may have moved."
                            else -> "Location from ${ago(now - target.takenAtMs)}"
                        } + com.bitchat.android.mosh.FriendBattery.suffix(target.batteryPct), // meeting point: 0, none
                        fontSize = 15.sp, color = if (stale) amberText() else soft, textAlign = TextAlign.Center,
                    )
                    if (heading == null && !close) {
                        Text(if (compass.available) "Hold your phone flat to point the arrow the way you face."
                            else "No compass on this phone: the arrow points as if up is north.",
                            fontSize = 14.sp, color = soft, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                    } else if (compass.needsCalibration && !close) {
                        Text("Compass unsure: move your phone in a figure of 8.", fontSize = 14.sp, color = amberText(),
                            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                    }
                    if (close) {
                        Box(Modifier.padding(top = 16.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                            .padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(if (place) "You're there." else "Within 20 m. GPS can't tell the last few metres: look up and wave.",
                                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                        }
                    }
                }
                }
            }
        }
        val low = if (flood) Color.Black.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface
        val lowInk = if (flood) onFriendColour(color) else MaterialTheme.colorScheme.onSurface
        if (locationOn) Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Right beside them the page is about looking up: light up their phone, or Found.
            if (canTell && !closeRange && peerID != null) PillButton("Tell $name I'm coming", MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.onPrimary, Modifier.fillMaxWidth(), Icons.Outlined.NotificationsActive) {
                ringScope.launch(kotlinx.coroutines.Dispatchers.Default) { com.bitchat.android.mosh.MoshFindSession.startSeeking(peerID) }
            }
            // They asked for help: their phone stays silent, so the words go to their alert page instead.
            val alertId = peerID?.let { p -> MoshRuntime.store.activeHelp.collectAsState().value[p]?.alertId }
            if (peerID != null && alertId != null) {
                var coming by remember(alertId) { mutableStateOf(com.bitchat.android.mosh.AlertProof.isComing(peerID)) }
                if (coming) Text("You said you're on your way", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (flood) onFriendColour(color) else MaterialTheme.colorScheme.onSurface)
                else PillButton("On my way", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, Modifier.fillMaxWidth(),
                    Icons.AutoMirrored.Filled.DirectionsWalk) {
                    coming = true
                    ringScope.launch(kotlinx.coroutines.Dispatchers.Default) { com.bitchat.android.mosh.AlertProof.sayComing(context, peerID) }
                }
            }
            // 1.8 (W3.4): Ring again alerts them as a new search; offered a minute after the last one started.
            val ringAgain = ask != null && com.bitchat.android.mosh.FindSessionBook.canRingAgain(ask, now)
            val running = ask != null && ask.state != com.bitchat.android.mosh.FindSessionBook.Mine.NOT_NOW
            if (peerID != null && (ringAgain || running)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (ringAgain) PillButton("Ring again", low, lowInk, Modifier.weight(1f), Icons.Outlined.NotificationsActive) {
                    ringScope.launch(kotlinx.coroutines.Dispatchers.Default) { com.bitchat.android.mosh.MoshFindSession.ringAgain(peerID) }
                }
                if (running) PillButton("Stop finding", low, lowInk, Modifier.weight(1f), Icons.Outlined.Close, stopFinding)
            }
            if (target != null && !closeRange && (onMessage != null || onShowOnMap != null)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // "Ask for an update" fits half the width ("Ask <name> for an update" didn't).
                if (onMessage != null) PillButton(if (stale) "Ask for an update" else "Message", low, lowInk, Modifier.weight(1f),
                    if (stale) null else Icons.Outlined.ChatBubbleOutline, onMessage)
                if (onShowOnMap != null) PillButton("Show on map", low, lowInk, Modifier.weight(1f), Icons.Outlined.Map, onShowOnMap)
            }
            if (onRemove != null) PillButton("Hide for me", low, lowInk, Modifier.fillMaxWidth(), null, onRemove)
        }
    }
    }
}

@Composable
internal fun PillButton(label: String, bg: Color, fg: Color, modifier: Modifier,
                        icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    Row(modifier.height(52.dp).clip(MoshShapes.Pill).background(bg).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        if (icon != null && !tightScreen()) Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
        Text(label, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** The 17 by 17 dot field; [relativeDeg] null lights only the centre (they are close). */
@Composable
internal fun DotArrow(relativeDeg: Double?, color: Color, dim: Boolean, description: String, side: androidx.compose.ui.unit.Dp = 300.dp) {
    val dots = remember(relativeDeg?.let { Math.round(it / 2) }) { dotField(relativeDeg ?: 0.0) }
    val grey = Color(0xFF8A8A8A)
    val ink = MaterialTheme.colorScheme.onSurface
    androidx.compose.foundation.Canvas(Modifier.padding(top = 12.dp).size(side)
        .semantics { contentDescription = description }) {
        val cell = size.width / 17
        dots.forEachIndexed { i, d ->
            if (d.alpha == 0f) return@forEachIndexed
            val cx = (i % 17 + 0.5f) * cell; val cy = (i / 17 + 0.5f) * cell
            val (c, a) = when {
                d.centre -> ink to 1f
                relativeDeg != null && d.lit -> color to d.alpha * (if (dim) 0.4f else 1f)
                else -> grey to 0.22f
            }
            drawCircle(c.copy(alpha = a), radius = cell * (if (d.centre) 0.4f else 0.26f),
                center = androidx.compose.ui.geometry.Offset(cx, cy))
        }
    }
}

@Suppress("DEPRECATION")
private fun vibrate(context: Context) {
    val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator ?: return
    if (android.os.Build.VERSION.SDK_INT >= 26) {
        v.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300), -1))
    } else v.vibrate(longArrayOf(0, 300, 150, 300), -1)
}

/** [unreliable]: too unsure even for the ±45° direction wedge (needsCalibration alone still allows it). */
internal data class Compass(val headingDeg: Double?, val available: Boolean, val needsCalibration: Boolean, val unreliable: Boolean = false)

/**
 * Where the phone points (0 = north). Rotation vector first, then the magnetometer-only rotation
 * vector, then accelerometer plus magnetometer (budget phones often have no gyroscope). Smoothed so
 * the arrow does not jitter. [Compass.headingDeg] is null with no compass, or while the phone points
 * straight up or down.
 */
@Composable
internal fun rememberHeading(): Compass = rememberHeadingState().value

/** The same, to be read only where it is drawn: it changes many times a second. */
@Composable
internal fun rememberHeadingState(): androidx.compose.runtime.State<Compass> {
    val context = LocalContext.current
    val sensed = remember { mutableStateOf(Compass(null, available = false, needsCalibration = false)) }
    var compass by sensed
    DisposableEffect(Unit) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val rotation = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sm?.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val magnet = sm?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        val available = rotation != null || (accel != null && magnet != null)
        compass = Compass(null, available, needsCalibration = false)
        val r = FloatArray(9); val gravity = FloatArray(3); val field = FloatArray(3)
        var haveGravity = false; var calibrate = false; var unreliable = false
        var sx = 0.0; var sy = 0.0; var smoothed = false
        fun update() {
            val h = headingFromRotationMatrix(r)
            if (h == null) { compass = compass.copy(headingDeg = null); return }
            val x = Math.cos(Math.toRadians(h)); val y = Math.sin(Math.toRadians(h))
            if (!smoothed) { sx = x; sy = y; smoothed = true } else { sx += 0.25 * (x - sx); sy += 0.25 * (y - sy) }
            val next = Compass((Math.toDegrees(Math.atan2(sy, sx)) + 360) % 360, available, calibrate, unreliable)
            if (worthShowing(compass, next)) compass = next
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                when (e.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> {
                        SensorManager.getRotationMatrixFromVector(r, e.values); update()
                    }
                    Sensor.TYPE_ACCELEROMETER -> {
                        e.values.copyInto(gravity, 0, 0, 3); haveGravity = true
                        // Walking or standing, for the walk direction (plan revision 6 A). Only friends being found use it.
                        com.bitchat.android.mosh.CloseRangeSignal.onAccel(android.os.SystemClock.elapsedRealtime(),
                            Math.sqrt((e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]).toDouble()))
                    }
                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        e.values.copyInto(field, 0, 0, 3)
                        if (rotation == null && haveGravity && SensorManager.getRotationMatrix(r, null, gravity, field)) update()
                    }
                }
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {
                if (s?.type == Sensor.TYPE_MAGNETIC_FIELD || s?.type == rotation?.type) {
                    calibrate = com.bitchat.android.mosh.HeadingAccuracy.needsCalibration(accuracy)
                    unreliable = !com.bitchat.android.mosh.HeadingAccuracy.usableForDirection(accuracy)
                }
            }
        }
        if (rotation != null) sm?.registerListener(listener, rotation, SensorManager.SENSOR_DELAY_UI)
        // The magnetometer's accuracy tells us when the compass needs calibrating, whichever source is used.
        if (magnet != null) sm?.registerListener(listener, magnet, SensorManager.SENSOR_DELAY_UI)
        // Also with a rotation vector: the accelerometer tells walking from standing.
        if (accel != null) sm?.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm?.unregisterListener(listener) }
    }
    // Debug only (emulator tests): an emulator's compass can't be turned, so a test hook may sweep the heading.
    val demo = com.bitchat.android.mosh.CompassDemo.heading.collectAsState()
    return remember { androidx.compose.runtime.derivedStateOf { demo.value?.let { Compass(it, available = true, needsCalibration = false) } ?: sensed.value } }
}

/** A phone lying still wobbles by fractions of a degree: redrawing for that only costs battery. */
internal fun worthShowing(shown: Compass, next: Compass): Boolean {
    val a = shown.headingDeg; val b = next.headingDeg
    if (a == null || b == null || shown.copy(headingDeg = b) != next) return shown != next
    return Math.abs((b - a + 540) % 360 - 180) >= 1.0
}

/** The id of the dot nearest to a tap at ([x], [y]) (dp), if one is within [maxDp]. */
internal fun nearestBlip(x: Double, y: Double, dots: List<Pair<String, Pair<Double, Double>>>, maxDp: Double): String? =
    dots.map { (id, p) -> id to Math.hypot(p.first - x, p.second - y) }
        .filter { it.second <= maxDp }.minByOrNull { it.second }?.first
