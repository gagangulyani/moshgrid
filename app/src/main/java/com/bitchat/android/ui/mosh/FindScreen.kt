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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import com.bitchat.android.mosh.dotField
import com.bitchat.android.mosh.contains
import com.bitchat.android.mosh.radarFraction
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PinDrop
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Map
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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

/** Find shows the friends around you (the compass) or the same on the map; one button switches (boards Find, FindMap). */
internal enum class FindView { AROUND, MAP }

@Composable
internal fun FindScreen(
    focusPeerID: String? = null,
    focusMeeting: Boolean = false,
    onAddFriend: () -> Unit = {},
    onMessage: (String) -> Unit = {},
    /** Sends a chat line to a friend (peer, text): "Ask Sam" and "Ask Sam for a new place" (R3). */
    onSend: (String, String) -> Unit = { _, _ -> },
    onOfflineMaps: () -> Unit = {},
    helpOn: Boolean = false,
    onHelp: (() -> Unit)? = null,
    /** Goes up when the Find tab is tapped while Find is open: closes someone's compass, keeps the map as it is. */
    tabAgain: Int = 0,
    /** The view Find was left on: coming back from a chat must not turn the map into the compass. */
    lastView: androidx.compose.runtime.MutableState<FindView> = remember { mutableStateOf(FindView.AROUND) },
    /** A group's Find (boards FindGroup, FindMapGroup, MeetGroup, RingGroup): only its members, titled with it. */
    groupId: String? = null,
    /** A group's Find: back to the group chat. */
    onBack: (() -> Unit)? = null,
    /** 1.9 (8.1): "Look for Jo" on a quiet friend opens the QuietJo page; null: Ring them instead. */
    onLookFor: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val venues = remember { loadVenues(context) }
    FindOnScreen()
    // A light asked for from the map's card stops when Find goes, as it does when the arrow page closes.
    DisposableEffect(Unit) { onDispose { com.bitchat.android.mosh.MoshFlash.outgoing.value.keys.forEach { com.bitchat.android.mosh.MoshFlash.stopAsking(it) } } }
    val me by MoshRuntime.myLocation.collectAsState()
    val sharedLocations by MoshRuntime.store.locations.collectAsState()
    val alertsNow by MoshRuntime.store.activeHelp.collectAsState()
    val locations = remember(sharedLocations, alertsNow) { com.bitchat.android.mosh.withAlertPositions(sharedLocations, alertsNow) }
    val meeting by MoshRuntime.store.meetingPoint.collectAsState()
    val helpAll by MoshRuntime.store.activeHelp.collectAsState()
    val lastHeard by MoshRuntime.store.lastHeardMs.collectAsState()
    var allFriends by remember { mutableStateOf(MoshRuntime.friends.friends()) }
    val groups by com.bitchat.android.mosh.MoshGroups.store.groups.collectAsState()
    val group = groupId?.let { id -> groups.firstOrNull { it.id == id } }
    if (groupId != null && group == null) { LaunchedEffect(Unit) { onBack?.invoke() }; return }
    // A group's Find draws only its members who are my friends (only friends share where they are).
    val friends = if (group == null) allFriends else {
        val split = com.bitchat.android.mosh.GroupCompass.split(group, com.bitchat.android.mosh.MoshGroups.myKeyHex(), allFriends, emptyMap(), 0L)
        val keys = (split.onCompass.map { it.noiseKeyHex } + split.off.map { it.keyHex }).toSet()
        allFriends.filter { it.noiseKeyHex in keys }
    }
    // A group's Find: only its members' Help on its map and compass.
    val help = if (group == null) helpAll else helpAll.filterKeys { k -> friends.any { it.peerID == k } }
    var selected by remember { mutableStateOf(if (focusMeeting) MEETING else focusPeerID) }
    val openedAt = remember { tabAgain }
    LaunchedEffect(tabAgain) { if (tabAgain != openedAt) selected = null }
    var view by lastView
    // Who is picked on the map. Kept here, so opening the compass and going back returns to them on the map.
    var mapPick by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var locationOn by remember { mutableStateOf(locationUsable(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            allFriends = MoshRuntime.friends.friends(); locationOn = locationUsable(context)
            delay(3_000); now = System.currentTimeMillis()
        }
    }
    val turnOnLocation = rememberTurnOnLocation { locationOn = locationUsable(context) }
    var meetHere by remember { mutableStateOf(false) }
    var ringAll by remember { mutableStateOf(false) }
    // Move it keeps who the meet-up went to; a new one from Find goes to every friend, from a group to the group (R5).
    var moving by remember { mutableStateOf(false) }
    // Board MeetMap: the pin picker; [pickedSpot]: the spot it gave, for the sheet (board MeetPicked).
    var pickingSpot by remember { mutableStateOf(false) }
    var pickedSpot by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var meetLabel by remember { mutableStateOf("") }
    var missingOpen by remember { mutableStateOf(false) }
    // Who the sheet names is who it is sent to: a new one goes to this page's people, Move it keeps the saved audience (R5).
    val (audience, kept) = com.bitchat.android.mosh.MeetAudience.sheet(moving, group?.let { friends.map { f -> f.peerID }.toSet() },
        MoshRuntime.prefs.meetAudience, MoshRuntime.mutualFriends().map { it.peerID }, MoshRuntime.prefs.pausedFriends)
        .let { (gets, paused) -> gets.map(::friendName) to paused.map(::friendName) }
    val ends = android.text.format.DateFormat.getTimeFormat(context)
        .format(java.util.Date(now + com.bitchat.android.mosh.FriendStateStore.MEETING_MS))

    val target = friends.firstOrNull { it.peerID == selected }
    val mp = meeting
    if (pickingSpot) {
        MeetMapPage(venues, me, pickedSpot ?: mp?.takeIf { meetLabel.isNotEmpty() }?.let { it.lat to it.lon },
            onBack = { pickingSpot = false; meetHere = true }) { lat, lon ->
            pickedSpot = lat to lon; pickingSpot = false; meetHere = true
        }
        return
    }
    // Finding someone fills the screen; back returns to the view it was opened from. A group's Find: then the chat.
    androidx.activity.compose.BackHandler(enabled = onBack != null && selected == null) { onBack?.invoke() }
    androidx.activity.compose.BackHandler(enabled = selected != null) { selected = null }
    if (selected == MEETING && mp != null) {
        MeetingView(mp, friends, me, locations, now, locationOn, turnOnLocation, helpOn, onHelp,
            onShowOnMap = { mapPick = MEETING; view = FindView.MAP; selected = null }, onSend = onSend,
            onMove = { meetLabel = mp.label; moving = true; pickedSpot = null; selected = null; pickingSpot = true }) { selected = null }
        return
    }
    if (target != null) {
        FindingView(target.displayName, me, locations[target.peerID], now, avatarColor(target.peerID),
            locationOn, turnOnLocation, name = target.displayName, onMessage = { onMessage(target.peerID) },
            peerID = target.peerID, helpOn = helpOn, onHelp = onHelp, onSend = { onSend(target.peerID, it) },
            onMeet = { selected = null; meetHere = true }, onLookFor = onLookFor,
            onShowOnMap = locations[target.peerID]?.let { { mapPick = target.peerID; view = FindView.MAP; selected = null } }) { selected = null }
        return
    }

    // Bluetooth says who is right beside me (GPS can't, inside its error).
    val nextToYou = rememberNextToYou(friends.filter { it.status == FriendStatus.FRIEND }.map { it.peerID })
    val faces = com.bitchat.android.mosh.FindFaces.of(friends, locations, nextToYou, now, me, lastHeard, help.keys)
    // Location off, nobody yet and no fix yet fill the page with their own button: no Map / Meet me here under them.
    val ready = locationOn && (friends.isNotEmpty() || meeting != null) && me != null
    // A friend picked on the map (board FindMapJo): their name on top and the arrow page's buttons at the bottom.
    val markers = mapMarkers(friends, locations, me, meeting, help.filterValues { !HelpRepeater.isLocationUnknown(it) },
        now, MEETING, ME)
    val picked = if (view == FindView.MAP) markers.firstOrNull { it.id == mapPick } else null
    val pickedFriend = picked?.takeIf { it.kind == MarkerKind.FRIEND || it.kind == MarkerKind.HELP }?.peerID
        ?.let { p -> friends.firstOrNull { it.peerID == p && it.status == FriendStatus.FRIEND } }
    val mapHeading = rememberHeadingState()
    val pickedFind = pickedFriend?.let { f ->
        val l = locations[f.peerID]
        val g = if (me != null && l != null) guidance(me!!, l) else null
        val near = g == Guidance.CloseLookAround || (g as? Guidance.Arrow)?.let { it.distanceM <= 20 } == true
        rememberFriendFind(f.peerID, f.displayName, l, now, close = near && l != null && now - l.takenAtMs <= com.bitchat.android.mosh.STALE_AFTER_MS,
            compassUnsure = false, onMap = true, onMessage = { onMessage(f.peerID) }, onSend = { onSend(f.peerID, it) },
            onShowOnMap = null, onCompass = { selected = f.peerID }, onMeet = { mapPick = null; meetHere = true },
            onStopped = { mapPick = null }, onLookFor = onLookFor)
    }
    // Board FindMapNone: the "No map here" card fills the page with its own two buttons, nothing under it.
    var noMap = false
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (pickedFriend != null && pickedFind != null) {
            val l = locations[pickedFriend.peerID]
            val way = if (me != null && l != null) com.bitchat.android.mosh.whereabouts(me!!, l, mapHeading.value.headingDeg).line else null
            FindHeader(pickedFriend.displayName, pickedFriend.peerID,
                com.bitchat.android.mosh.FindActions.headLine(pickedFind.state, pickedFind.note, now) ?: way, helpOn, onHelp) { mapPick = null }
        } else if (group != null) Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            // Board FindGroup: back, the group's face and name, Help.
            IconButton(onClick = { onBack?.invoke() }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            GroupAvatar(group.roster.name, group.id, 40.dp); Spacer(Modifier.width(12.dp))
            Text(group.roster.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (onHelp != null) HelpButton(helpOn, onClick = onHelp)
        } else MoshTitle("Find") {
            if (onHelp != null) HelpButton(helpOn, Modifier.padding(end = 4.dp), onClick = onHelp)
        }
        // Board NearbyIn (task 6.8): a friend I asked to hear about just came into Bluetooth range.
        if (pickedFriend == null && group == null) {
            val nearPeer by com.bitchat.android.mosh.MoshNearby.strip.collectAsState()
            friends.firstOrNull { it.peerID == nearPeer }?.let { f -> NearbyStrip(f.displayName, f.peerID) {
                com.bitchat.android.mosh.MoshNearby.dismissStrip(); selected = f.peerID } }
        }
        when (view) {
            FindView.AROUND -> Box(Modifier.weight(1f)) {
                CompassView(faces, friends, locations, me, meeting, now, locationOn, turnOnLocation, onAddFriend,
                    onMissing = { missingOpen = true }, onOpenMap = { view = FindView.MAP }) { selected = it }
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
                var recenter by remember { mutableIntStateOf(0) }
                val heading = mapHeading
                androidx.activity.compose.BackHandler(enabled = mapPick != null) { mapPick = null }
                // Their pin is gone (alert over, meeting point cleared): nobody is picked any more.
                LaunchedEffect(picked == null) { if (picked == null) mapPick = null }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    VenueMap(venue = venue, pins = pins, markers = markers, picked = mapPick, fitRequest = fitRequest, openOn = openOn,
                        recenter = recenter, me = me, heading = heading, streetMap = streetMap, fromSaved = streetFailed && streetMap,
                        // Light street map only when it can really load: from a saved light copy, or online.
                        lightStreetOk = pins.any { com.bitchat.android.mosh.SavedMapPairs.lightCovers(saved.map { m -> m.box to m.lightReady }, it.lat, it.lon) } ||
                            (internet && !savedHere && com.bitchat.android.mosh.TakeOver.isOnline(context)),
                        onStreetMapFailed = { if (venue == null) { if (streetFailed) savedFailed = true else streetFailed = true } },
                        // Board FindMapSpot: the spot opens its page (SpotMine / FindSpot).
                        onMarkerTap = { if (it == MEETING) selected = MEETING else mapPick = it }, onMapTap = { mapPick = null })
                    if (venue != null) MapChip(venue.name, Modifier.align(Alignment.TopStart).padding(12.dp), bold = true)
                    else if (streetMap && !internet && pins.isNotEmpty() && !savedHere)
                        MapChip("This area isn't saved", Modifier.align(Alignment.TopStart).padding(12.dp))
                    Row(Modifier.align(Alignment.TopEnd).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (pins.isNotEmpty()) MapChip("Show all", Modifier, bold = true, onClick = { fitRequest++ })
                    }
                    // Like other map apps: one tap centres on you and zooms in.
                    MapRoundButton(Icons.Filled.MyLocation, "Go to my location",
                        Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 24.dp), size = 52.dp) {
                        if (!locationOn) turnOnLocation() else if (me != null) recenter++
                    }
                    // The map data licences ask for visible credit, so this stays on the map.
                    Text(
                        if (streetMap) "OpenFreeMap © OpenMapTiles © OpenStreetMap" else "© OpenStreetMap contributors",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    // You and the meeting point keep a small card; a friend gets the arrow page's buttons below the map.
                    picked?.takeIf { it.kind == MarkerKind.ME }?.let { m ->
                        MarkerCard(m, me, null, heading, now,
                            Modifier.align(Alignment.BottomCenter), onClose = { mapPick = null }, onCompass = null, onMessage = null)
                    }
                    // Maps are built in for festival grounds only (downloading one would tell a server where you are).
                    // Anywhere else there is nothing to draw but dots, so the page says so (board FindMapNone).
                    noMap = venue == null && !streetMap
                    if (noMap) FindStateCard(Icons.Outlined.Map, MoshColors.Amber, "No map here",
                        (if (streetFailed) "The map couldn't load and this area isn't saved." else "You're offline and this area isn't saved.") +
                            " The compass still works.",
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                        primary = "Use the compass" to { view = FindView.AROUND }, primaryIcon = Icons.Outlined.Explore,
                        secondary = "Offline maps" to onOfflineMaps, secondaryIcon = Icons.Outlined.Map)
                }
            }
        }
        if (pickedFind != null) FindButtons(pickedFind, Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
        // Board Find: Map (or Compass on the map) and Meet me here, side by side. Nobody to meet yet: no Meet me here.
        else if ((ready || view == FindView.MAP) && !noMap) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()
            // A group's Find has no tab bar under it: keep the row above the gesture bar.
            .then(if (group != null) Modifier.navigationBarsPadding() else Modifier).padding(horizontal = 16.dp, vertical = 8.dp)) {
            val onMap = view == FindView.MAP
            val cs = MaterialTheme.colorScheme
            val mapButton: @Composable (Modifier) -> Unit = { m ->
                PillButton(if (onMap) "Compass" else "Map", cs.surface, cs.onSurface, m,
                    if (onMap) Icons.Outlined.Explore else Icons.Outlined.Map) { view = if (onMap) FindView.AROUND else FindView.MAP }
            }
            // Board FindSpotOn: with a meet-up on, "Meet-up" opens it instead.
            val meetButton: @Composable (Modifier) -> Unit = { m ->
                if (mp != null) PillButton("Meet-up", cs.primary, cs.onPrimary, m, Icons.Outlined.PinDrop) { selected = MEETING }
                else if (audience.isNotEmpty()) PillButton("Meet me here", cs.primary, cs.onPrimary, m, Icons.Outlined.PinDrop) {
                    moving = false; meetHere = true
                }
            }
            val ringButton: @Composable (Modifier) -> Unit = { m ->
                PillButton("Ring all", cs.surface, cs.onSurface, m, Icons.Outlined.NotificationsActive) { ringAll = true }
            }
            val gap = Arrangement.spacedBy(10.dp)
            // Board FindGroup: Meet me here, Ring all (GroupRingSheet; its reasons are 6.6's), Map. Three in a row cut
            // "Meet me here" on a normal phone: there it takes its own row above the other two. Find: Map, Meet me here.
            if (group != null && maxWidth >= 440.dp) Row(Modifier.fillMaxWidth(), horizontalArrangement = gap) {
                meetButton(Modifier.weight(1.35f)); ringButton(Modifier.weight(1.05f)); mapButton(Modifier.weight(0.85f))
            } else if (group != null) Column(Modifier.fillMaxWidth(), verticalArrangement = gap) {
                meetButton(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = gap) { ringButton(Modifier.weight(1f)); mapButton(Modifier.weight(1f)) }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = gap) {
                mapButton(Modifier.weight(1f)); meetButton(Modifier.weight(1f))
            }
        }
    }
    if (ringAll && group != null) GroupRingSheet(group.id, group.roster.name) { ringAll = false }
    if (missingOpen) FindMissingSheet(faces.missing, now, onDismiss = { missingOpen = false }, onOpen = { selected = it }, onSend = onSend, onLookFor = onLookFor)
    if (meetHere) MeetHereSheet(com.bitchat.android.mosh.MeetHere.spot(me, now), locationOn, picked = pickedSpot != null,
        audience = audience, paused = kept, until = ends, startLabel = meetLabel,
        onDismiss = { meetHere = false; pickedSpot = null; meetLabel = ""; moving = false },
        onSend = { label ->
            val at = pickedSpot ?: me?.let { it.lat to it.lon }
            val p = MoshRuntime.prefs
            if (at != null && !moving) p.meetAudience = if (group == null) null else com.bitchat.android.mosh.MeetAudience.of(
                friends.map { it.peerID }.toSet(), MoshRuntime.mutualFriends().map { it.peerID }.toSet(), p.pausedFriends)
            if (at != null) MoshRuntime.setMeetingPoint(MeetingPoint(UUID.randomUUID().toString().take(12), at.first, at.second, label,
                System.currentTimeMillis(), "me", cleared = false))
            meetHere = false; pickedSpot = null; meetLabel = ""; moving = false
        },
        onPickOnMap = { meetHere = false; pickingSpot = true }, onTurnOnLocation = turnOnLocation,
        onTryAgain = {
            if (com.bitchat.android.mosh.MeetHere.spot(MoshRuntime.myLocation.value, System.currentTimeMillis()) != com.bitchat.android.mosh.MeetHere.Spot.GOOD)
                android.widget.Toast.makeText(context, "Still not sure where you are", android.widget.Toast.LENGTH_SHORT).show()
        })
}

/**
 * Board MeetMap: move the map under the pin, then "Use this spot". Opens on [start] (the spot being moved or picked
 * before), else on me.
 */
@Composable
private fun MeetMapPage(venues: List<Venue>, me: LocationUpdate?, start: Pair<Double, Double>?, onBack: () -> Unit,
                        onUse: (Double, Double) -> Unit) {
    val context = LocalContext.current
    androidx.activity.compose.BackHandler(onBack = onBack)
    val centre = start ?: me?.let { it.lat to it.lon }
    val pts = listOfNotNull(centre)
    val pins = listOfNotNull(me?.let { Pin(it.lat, it.lon, CYAN, 7f) })
    val saved by com.bitchat.android.mosh.OfflineMaps.maps.collectAsState()
    val venue = VenueRegistry.around(pts, venues)
    var streetFailed by remember { mutableStateOf(false) }
    var savedFailed by remember { mutableStateOf(false) }
    val internet = MoshRuntime.prefs.internet
    val openOn = com.bitchat.android.mosh.MapChoice.openOn(pts.isNotEmpty(), saved)
    val savedCoversView = com.bitchat.android.mosh.MapChoice.coversView(pts, openOn, saved)
    val streetMap = com.bitchat.android.mosh.MapChoice.streetMap(venue != null, streetFailed, internet, saved, savedCoversView, savedFailed)
    val savedHere = com.bitchat.android.mosh.MapChoice.covers(pts, saved)
    var at by remember { mutableStateOf(centre) }
    var recenter by remember { mutableIntStateOf(0) }
    val heading = rememberHeadingState()
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(cs.background)) {
        FindHeader("Pick a spot", null, null, helpOn = false, onHelp = null, onBack = onBack)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            VenueMap(venue = venue, pins = pins, markers = emptyList(), picked = null, fitRequest = 0, openOn = openOn, recenter = recenter,
                me = me, heading = heading, streetMap = streetMap, fromSaved = streetFailed && streetMap,
                lightStreetOk = pts.any { com.bitchat.android.mosh.SavedMapPairs.lightCovers(saved.map { m -> m.box to m.lightReady }, it.first, it.second) } ||
                    (internet && !savedHere && com.bitchat.android.mosh.TakeOver.isOnline(context)),
                onStreetMapFailed = { if (venue == null) { if (streetFailed) savedFailed = true else streetFailed = true } },
                onMarkerTap = {}, onMapTap = {}, startAt = centre, onCenter = { lat, lon -> at = lat to lon })
            // The pin stands on the map's centre: its tip is the spot.
            Icon(Icons.Outlined.PinDrop, contentDescription = null, tint = cs.primary,
                modifier = Modifier.align(Alignment.Center).offset(y = (-22).dp).size(44.dp))
            if (venue != null) MapChip(venue.name, Modifier.align(Alignment.TopStart).padding(12.dp), bold = true)
            MapRoundButton(Icons.Filled.MyLocation, "Go to where I am",
                Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 24.dp), size = 52.dp) { if (me != null) recenter++ }
            Text(if (streetMap) "OpenFreeMap © OpenMapTiles © OpenStreetMap" else "© OpenStreetMap contributors",
                fontSize = 11.sp, color = cs.onSurfaceVariant,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                    .background(cs.surface.copy(alpha = 0.9f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
            if (venue == null && !streetMap) FindStateCard(Icons.Outlined.Map, MoshColors.Amber, "No map here",
                "You're offline and this area isn't saved, so there is nothing to pick on.",
                Modifier.fillMaxSize().background(cs.background))
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Move the map under the pin", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            PillButton("Use this spot", cs.primary, cs.onPrimary, Modifier.fillMaxWidth()) { at?.let { (lat, lon) -> onUse(lat, lon) } }
        }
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
        fun set(on: Boolean) {
            if (on != open) { open = on; com.bitchat.android.mosh.LocationSharer.findOpen(on); com.bitchat.android.mosh.AutoGigRunner.findOnScreen(on) }
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            set(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); set(false) }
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

/**
 * A state that fills the page (boards FindOff, FindEmpty, FindWait, FindMapNone): a round icon, a title, one line,
 * then a lime button and/or a grey one.
 */
@Composable
internal fun FindStateCard(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, title: String, text: String,
                           modifier: Modifier = Modifier,
                           primary: Pair<String, () -> Unit>? = null, primaryIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
                           secondary: Pair<String, () -> Unit>? = null, secondaryIcon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        StateIcon(icon, tint)
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 18.dp))
        Text(text, fontSize = 16.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 18.dp))
        primary?.let { (label, go) -> PillButton(label, cs.primary, cs.onPrimary, Modifier.fillMaxWidth(), primaryIcon, go) }
        if (primary != null && secondary != null) Spacer(Modifier.height(12.dp))
        secondary?.let { (label, go) -> PillButton(label, cs.surface, cs.onSurface, Modifier.fillMaxWidth(), secondaryIcon, go) }
    }
}

/**
 * Board FindMissing: who isn't on the compass, why, and the one thing that helps. A friend's row opens their page;
 * someone who hasn't accepted has none yet.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun FindMissingSheet(missing: List<com.bitchat.android.mosh.FindFaces.Missing>, now: Long, onDismiss: () -> Unit,
                             onOpen: (String) -> Unit, onSend: (String, String) -> Unit, onLookFor: ((String) -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val invite = rememberInviteActions()
    com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Not showing", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f).semantics { heading() })
                Box(Modifier.size(48.dp).clip(CircleShape).background(cs.surfaceVariant).clickable(role = Role.Button, onClick = onDismiss)
                    .semantics { contentDescription = "Close" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cs.surface).padding(vertical = 4.dp)) {
                missing.forEach { m ->
                    val ring = rememberRingAction(m.peerID)
                    val waiting = m.why == com.bitchat.android.mosh.FindFaces.Why.WAITING
                    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp)
                        .let { r -> if (waiting) r else r.clickable(role = Role.Button, onClickLabel = "Open ${m.name}") { onDismiss(); onOpen(m.peerID) } }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MoshAvatar(m.name, m.peerID, size = 44.dp)
                        Column(Modifier.weight(1f)) {
                            Text(m.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(m.line(now), fontSize = 14.sp, color = cs.onSurfaceVariant)
                        }
                        m.action?.let { label ->
                            Box(Modifier.heightIn(min = 44.dp).clip(MoshShapes.Pill).background(cs.surfaceVariant)
                                .clickable(role = Role.Button) {
                                    when (m.why) {
                                        com.bitchat.android.mosh.FindFaces.Why.WAITING -> invite.share()
                                        com.bitchat.android.mosh.FindFaces.Why.QUIET -> if (onLookFor != null) { onDismiss(); onLookFor(m.peerID) } else ring?.invoke()
                                        com.bitchat.android.mosh.FindFaces.Why.NO_PLACE -> {
                                            onSend(m.peerID, com.bitchat.android.mosh.FindActions.ASK_PLACE_TEXT)
                                            android.widget.Toast.makeText(context, "Asked ${m.name} in your chat", android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                        com.bitchat.android.mosh.FindFaces.Why.PAUSED -> Unit
                                    }
                                }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                                Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                }
            }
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

/** [label]: the words under the face ("Priya · 64 m", "Priya needs help"); [help]: a red ring round the face. */
private data class Blip(val id: String, val name: String, val color: Color, val distanceM: Double, val bearingDeg: Double,
                        val stale: Boolean, val place: Boolean, val closeSlot: Int? = null, val closeSlots: Int = 0,
                        val closeDirectionDeg: Double? = null, val label: String = name, val help: Boolean = false) {
    /** (fraction of the radius, screen angle): friends inside GPS error share the inner ring; with a Bluetooth direction, that way. */
    fun placement(headingDeg: Double) = com.bitchat.android.mosh.radarPlacement(distanceM, bearingDeg, headingDeg, closeSlot, closeSlots, closeDirectionDeg)
}

/**
 * The design's compass (board Find): who is with you on top, rings at 50 and 200 m, a sweep, the way the phone faces at
 * the top, you in the middle and each friend placed by direction and distance, then who isn't showing. Tap a face for the arrow.
 */
@Composable
private fun CompassView(
    faces: com.bitchat.android.mosh.FindFaces.Faces, friends: List<Friend>, locations: Map<String, LocationUpdate>,
    me: LocationUpdate?, meeting: MeetingPoint?, now: Long, locationOn: Boolean, turnOnLocation: () -> Unit, onAddFriend: () -> Unit,
    onMissing: (() -> Unit)? = null, onOpenMap: (() -> Unit)? = null,
    onPick: (String) -> Unit,
) {
    // Boards FindOff, FindEmpty, FindWait.
    when {
        !locationOn -> {
            FindStateCard(Icons.Outlined.PinDrop, MoshColors.Amber, "Your location is off",
                "Find needs it to show which way your friends are.", Modifier.fillMaxSize(), primary = "Turn on location" to turnOnLocation)
            return
        }
        friends.isEmpty() && meeting == null -> {
            FindStateCard(Icons.Outlined.Explore, MaterialTheme.colorScheme.primary, "Nobody to find yet",
                "Friends show up here once you've added each other.", Modifier.fillMaxSize(),
                primary = "Add a friend" to onAddFriend, primaryIcon = Icons.Outlined.PersonAdd)
            return
        }
        me == null -> {
            FindStateCard(Icons.Outlined.PinDrop, MaterialTheme.colorScheme.primary, "Finding where you are",
                "Step outside or away from tall walls. It can take a minute.", Modifier.fillMaxSize(),
                secondary = onOpenMap?.let { "Open the map" to it }, secondaryIcon = Icons.Outlined.Map)
            return
        }
    }
    val my = me!!
    val compass = rememberHeading()
    val heading = compass.headingDeg
    val ids = faces.faces.map { it.peerID }
    // Bluetooth plus the compass can say which way a friend probably is (same estimate as the Finding page), for
    // anyone Bluetooth hears, whatever the band: a direction is worth showing whenever there is one.
    val closeDirections = rememberCloseDirections(ids, compass)
    // Inside GPS error GPS can't give a direction (the problem with very close friends). Close by Bluetooth, or with
    // a Bluetooth direction, counts as close too, whatever GPS says: they sit on their wedge, not at a stale GPS dot.
    val btClose = rememberNextToYou(ids, com.bitchat.android.mosh.CloseByBluetooth::from)
    val closeIds = faces.faces.filter { f -> f.peerID in btClose || f.peerID in closeDirections ||
        (!f.stale && locations[f.peerID]?.let { guidance(my, it) } == Guidance.CloseLookAround) }.map { it.peerID }
    val blips = faces.faces.map { f ->
        val slot = closeIds.indexOf(f.peerID).takeIf { it >= 0 }
        Blip(f.peerID, f.name, avatarColor(f.peerID), f.distanceM, f.bearingDeg, stale = f.stale, place = false,
            closeSlot = slot, closeSlots = closeIds.size, closeDirectionDeg = closeDirections[f.peerID],
            label = if (slot != null && !f.help) "${f.name} · close" else f.label, help = f.help)
    } + listOfNotNull(meeting?.let {
        val d = distanceM(my.lat, my.lon, it.lat, it.lon)
        // Board FindSpotOn: "Big tree · 90 m".
        Blip(MEETING, it.label, MoshColors.Acid, d, com.bitchat.android.mosh.bearingDeg(my.lat, my.lon, it.lat, it.lon), stale = false,
            place = true, label = com.bitchat.android.mosh.SpotLines.face(it.label.ifBlank { com.bitchat.android.mosh.MeetHere.DEFAULT_LABEL }, d))
    })
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // The radar is the screen: as wide as the phone allows, never shrunk to fit the height (a short phone scrolls).
        val side = minOf(maxWidth - 16.dp, 520.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
            verticalArrangement = Arrangement.SpaceBetween) {
            if (faces.withYou.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                faces.withYou.forEach { w -> WithYouChip(w) { onPick(w.peerID) } }
            } else Spacer(Modifier.height(0.dp))
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Radar(blips, heading ?: 0.0, onPick, side)
            }
            faces.missingLine?.let { line ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .let { m -> if (onMissing != null) m.clickable(role = Role.Button, onClick = onMissing) else m }
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Text(line, fontSize = 15.sp, color = soft, textAlign = TextAlign.Center)
                    if (onMissing != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = soft, modifier = Modifier.size(20.dp))
                }
            } ?: Spacer(Modifier.height(0.dp))
        }
    }
}

/** "Ben is with you": a friend in the same spot, or next to you by Bluetooth. Tap for their page. */
@Composable
private fun WithYouChip(w: com.bitchat.android.mosh.FindFaces.WithYou, onClick: () -> Unit) {
    Row(Modifier.heightIn(min = 44.dp).clip(MoshShapes.Pill).background(MaterialTheme.colorScheme.surface)
        .clickable(role = Role.Button, onClickLabel = "Open ${w.name}", onClick = onClick).padding(start = 6.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MoshAvatar(w.name, w.peerID, size = 32.dp)
        Text(w.label, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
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
                listOf(50.0, 200.0).forEach { d ->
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
            listOf(50.0 to "50 m", 200.0 to "200 m").forEach { (d, label) ->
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
            val nameRows = com.bitchat.android.mosh.LabelStack.rows(spots.map { (x, y) -> (x - 60).toFloat() to (y + 18).toFloat() }, 120f, 18f, maxRows = 2)
            blips.forEachIndexed { i, b ->
                val (x, y) = spots[i]
                Column(
                    Modifier.offset(x = (x - 60).dp, y = (y - 24).dp).width(120.dp)
                        .alpha(if (b.stale) 0.5f else 1f)
                        // Finger taps are handled by the compass (nearest dot); this keeps a screen-reader action.
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                            contentDescription = "${b.label}, " +
                                (if (b.closeSlot != null) b.closeDirectionDeg?.let { "probably " + directionWords(it - headingDeg) } ?: "direction unknown"
                                    else directionWords(b.bearingDeg - headingDeg)) +
                                (if (b.stale) ", old location" else "") + ". Get an arrow."
                            onClick(label = "Get an arrow") { onPick(b.id); true }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        val shape = if (b.place) RoundedCornerShape(8.dp) else CircleShape
                        // Needs help: a red ring round the face (board FindNeedsHelp).
                        if (b.help) Box(Modifier.requiredSize(52.dp).border(4.dp, MoshColors.Red, CircleShape))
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
                            } else if (b.place) {
                                // The meet-up spot: a pin, not letters that read as someone's initials.
                                Icon(Icons.Filled.Place, contentDescription = null, tint = Color.Black, modifier = Modifier.size(20.dp).rotate(-45f))
                            } else {
                                Text(initials(b.name), color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                    if (nameRows[i] > 0) Spacer(Modifier.height((nameRows[i] * 18).dp))
                    // A long name ("Meeting point · here") overflows the 120 dp slot, centred, instead of losing its end.
                    // A name pushed more than two rows from its face (many friends one way) isn't drawn; the face and its screen-reader name stay.
                    if (nameRows[i] >= 0) Text(b.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        modifier = Modifier.wrapContentWidth(unbounded = true).clip(RoundedCornerShape(8.dp)).background(bg).padding(horizontal = 6.dp))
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
private fun MapMarkerLabel(m: MapMarker, picked: Boolean, heading: androidx.compose.runtime.State<Compass>, modifier: Modifier, nameRow: Int = 0,
                           me: LocationUpdate? = null, onTap: () -> Unit) {
    val bg = MaterialTheme.colorScheme.background
    val now = System.currentTimeMillis()
    val label = when (m.kind) {
        MarkerKind.ME -> "You"
        MarkerKind.HELP -> "${m.name} needs help"
        MarkerKind.MEETING -> me?.let { com.bitchat.android.mosh.SpotLines.face(m.name, distanceM(it.lat, it.lon, m.lat, m.lon)) } ?: m.name
        // Board FindMap: "Priya · 64 m", as on the compass (an old place is faded); without my place, how old theirs is.
        MarkerKind.FRIEND -> me?.let { "${m.name} · " + metres(distanceM(it.lat, it.lon, m.lat, m.lon)) }
            ?: if (m.stale) "${m.name} · ${ago(now - m.atMs)}" else m.name
    }
    Column(modifier.width(140.dp).alpha(if (m.stale) 0.6f else 1f)
        .clickable(role = Role.Button, onClickLabel = "Show details", onClick = onTap)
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
        if (nameRow >= 0) Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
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
                     me: LocationUpdate?, heading: androidx.compose.runtime.State<Compass>, streetMap: Boolean, fromSaved: Boolean = false, onStreetMapFailed: () -> Unit,
                     lightStreetOk: Boolean = false,
                     onMarkerTap: (String) -> Unit, onMapTap: () -> Unit,
                     /** The pin picker: open here, and say where the map's centre is after each move. */
                     startAt: Pair<Double, Double>? = null, onCenter: ((Double, Double) -> Unit)? = null) {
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
    val centerTo = androidx.compose.runtime.rememberUpdatedState(onCenter)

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
            m.addOnMapClickListener { onMapTap(); false }
            m.addOnCameraMoveListener { cameraTick++ }
            m.addOnCameraIdleListener { cameraTick++; m.cameraPosition.target?.let { t -> centerTo.value?.invoke(t.latitude, t.longitude) } }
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
        // Clipped, so a friend off the top of the map is not drawn over the header (the name and line above the map).
        Box(Modifier.fillMaxSize().clipToBounds()) {
            val spots = markers.map { mk ->
                val p = shown.projection.toScreenLocation(LatLng(mk.lat, mk.lon))
                with(density) { p.x.toDp() } to with(density) { p.y.toDp() }
            }
            // Names of people at the same spot would cover each other: stack them under the dots.
            val nameRows = com.bitchat.android.mosh.LabelStack.rows(spots.map { (x, y) -> (x.value - 70f) to (y.value + 20f) }, 140f, 20f, maxRows = 2)
            // You first, so a friend standing close to you is drawn over your pin and can be tapped.
            markers.indices.sortedBy { markers[it].kind != MarkerKind.ME }.forEach { i ->
                val mk = markers[i]
                val (x, y) = spots[i]
                MapMarkerLabel(mk, picked == mk.id, heading, Modifier.offset(x = x - 70.dp, y = y - 18.dp), nameRow = nameRows[i],
                    me = me, onTap = { onMarkerTap(mk.id) })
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
        // The pin picker opens on its spot, close in, once.
        if (startAt != null) { if (fitted < 0) m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(startAt.first, startAt.second), 17.5)); fitted = fitRequest; return@LaunchedEffect }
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

/**
 * A meet-up is on (boards SpotMine, SpotEnd, FindSpot, SpotThere): the way to the spot, who set it and until when.
 * Mine: End the meet-up (asks first), Move it, Map. A friend's: Tell Ben I'm coming (a chat line, R2), Map, Hide for me.
 * Within [com.bitchat.android.mosh.SpotLines.HERE_M] of it: "You're here", who is with you, Done.
 * [onSend]: a chat line to a friend (peer, text); [onMove]: the pin picker on this spot.
 */
@Composable
private fun MeetingView(mp: MeetingPoint, friends: List<Friend>, me: LocationUpdate?, locations: Map<String, LocationUpdate>, now: Long,
                        locationOn: Boolean, turnOnLocation: () -> Unit, helpOn: Boolean, onHelp: (() -> Unit)?, onShowOnMap: (() -> Unit)?,
                        onSend: (String, String) -> Unit, onMove: (() -> Unit)?, onBack: () -> Unit) {
    val context = LocalContext.current
    val lines = com.bitchat.android.mosh.SpotLines
    val clock = android.text.format.DateFormat.getTimeFormat(context)
    val until = clock.format(java.util.Date(mp.setAtMs + com.bitchat.android.mosh.FriendStateStore.MEETING_MS))
    val mine = MoshRuntime.store.ownLatestMeeting?.pointId == mp.pointId
    val setter = if (mine) null else friends.firstOrNull { it.peerID == mp.setBy }
    var ending by remember { mutableStateOf(false) }
    val label = mp.label.ifBlank { com.bitchat.android.mosh.MeetHere.DEFAULT_LABEL }
    // Who is near the spot: fresh places only (an old one says nothing about now).
    val near = friends.filter { it.status == FriendStatus.FRIEND }.mapNotNull { f ->
        locations[f.peerID]?.takeIf { now - it.takenAtMs <= com.bitchat.android.mosh.STALE_AFTER_MS }
            ?.let { f.displayName to distanceM(mp.lat, mp.lon, it.lat, it.lon) }
    }
    val cs = MaterialTheme.colorScheme
    val here = me != null && lines.isHere(distanceM(me.lat, me.lon, mp.lat, mp.lon))
    FindingView(label, me, LocationUpdate(mp.lat, mp.lon, 0f, mp.setAtMs, 0), now, MoshColors.Acid,
        locationOn, turnOnLocation, place = true, onMessage = null, helpOn = helpOn, onHelp = onHelp, onShowOnMap = onShowOnMap,
        placeHead = if (mine) lines.mine(until) else lines.setBy(setter?.displayName ?: "a friend", until),
        hereLine = if (here) lines.there(near) else null,
        placeButtons = { m ->
            Column(m.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    // My own spot keeps End and Move it while I stand on it (Meet me here puts me there at once).
                    here && !mine -> PillButton("Done", cs.primary, cs.onPrimary, Modifier.fillMaxWidth(), null, onBack)
                    mine -> {
                        PillButton("End the meet-up", cs.surface, cs.onSurface, Modifier.fillMaxWidth(), null) { ending = true }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (onMove != null) FindRowButton("Move it", Icons.Outlined.PinDrop, Modifier.weight(1f), onMove)
                            if (onShowOnMap != null) FindRowButton("Map", Icons.Outlined.Map, Modifier.weight(1f), onShowOnMap)
                        }
                    }
                    else -> {
                        if (setter != null) PillButton(lines.tellLabel(setter.displayName), cs.primary, cs.onPrimary, Modifier.fillMaxWidth(),
                            Icons.AutoMirrored.Filled.DirectionsWalk) {
                            onSend(setter.peerID, lines.comingText(label))
                            android.widget.Toast.makeText(context, "Told ${setter.displayName} in your chat", android.widget.Toast.LENGTH_SHORT).show()
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (onShowOnMap != null) FindRowButton("Map", Icons.Outlined.Map, Modifier.weight(1f), onShowOnMap)
                            FindRowButton("Hide for me", Icons.Outlined.Close, Modifier.weight(1f)) {
                                MoshRuntime.store.hideMeeting(); com.bitchat.android.mosh.MeetingNotifier.cancel(context); onBack()
                            }
                        }
                    }
                }
            }
        },
        onBack = onBack)
    if (ending) {
        val p = MoshRuntime.prefs
        val gets = com.bitchat.android.mosh.MeetAudience.endNames(p.meetAudience, MoshRuntime.mutualFriends().map { it.peerID }, p.pausedFriends) {
            MoshRuntime.friends.displayName(it) }
        AlertDialog(
            onDismissRequest = { ending = false },
            title = { Text("End the meet-up?") },
            text = { Text(lines.endBody(gets)) },
            confirmButton = {
                TextButton(onClick = {
                    MoshRuntime.setMeetingPoint(mp.copy(setAtMs = System.currentTimeMillis(), setBy = "me", cleared = true))
                    ending = false; onBack()
                }) { Text("End it") }
            },
            dismissButton = { TextButton(onClick = { ending = false }) { Text("Keep it") } },
        )
    }
}

/** One friend's [FindActions] state and what each button does, shared by the arrow page and the map's card. */
internal class FriendFind(val state: com.bitchat.android.mosh.FindActions.State, val note: String?,
                          val onDo: (com.bitchat.android.mosh.FindActions.Do) -> Unit)

/**
 * [close]: within 20 m; [onSend]: sends a chat line to them ("Ask Sam", R3); [onShowOnMap] / [onCompass]: Map and Compass;
 * [onMeet]: "Meet me here" after they said not now; [onStopped]: after Stop.
 */
@Composable
internal fun rememberFriendFind(
    peerID: String, name: String, target: LocationUpdate?, now: Long, close: Boolean, compassUnsure: Boolean, onMap: Boolean,
    onMessage: (() -> Unit)?, onSend: ((String) -> Unit)?, onShowOnMap: (() -> Unit)?, onCompass: (() -> Unit)?,
    onMeet: (() -> Unit)?, onStopped: () -> Unit, onLookFor: ((String) -> Unit)? = null,
): FriendFind {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val asks by com.bitchat.android.mosh.MoshFindSession.mine.collectAsState()
    val ask = asks[peerID]
    val alerts by MoshRuntime.store.activeHelp.collectAsState()
    val alert = alerts[peerID]
    val flashOut by com.bitchat.android.mosh.MoshFlash.outgoing.collectAsState()
    val lightOn = flashOut[peerID]?.state.let {
        it == com.bitchat.android.mosh.MoshFlash.OutState.ASKING || it == com.bitchat.android.mosh.MoshFlash.OutState.FLASHING
    }
    var coming by remember(alert?.alertId) { mutableStateOf(com.bitchat.android.mosh.AlertProof.isComing(peerID)) }
    val ring = rememberRingAction(peerID)
    val heard by MoshRuntime.store.lastHeardMs.collectAsState()
    val state = com.bitchat.android.mosh.FindActions.State(
        name, ask = ask, canTell = com.bitchat.android.mosh.MoshFindSession.canTell(peerID), theirHelp = alert != null,
        coming = coming, locationAgeMs = target?.let { (now - it.takenAtMs).coerceAtLeast(0) }, close = close, lightOn = lightOn,
        compassUnsure = compassUnsure, onMap = onMap,
        canRingAgain = ask != null && com.bitchat.android.mosh.FindSessionBook.canRingAgain(ask, now),
        findingMe = com.bitchat.android.mosh.MoshFindSession.isFindingMe(peerID),
        quiet = onLookFor != null && com.bitchat.android.mosh.QuietFriend.isQuiet(heard[peerID], now, com.bitchat.android.mosh.MoshLooking.quietMs))
    return FriendFind(state, alert?.note) { d ->
        val io = kotlinx.coroutines.Dispatchers.Default
        when (d) {
            com.bitchat.android.mosh.FindActions.Do.TELL -> scope.launch(io) { com.bitchat.android.mosh.MoshFindSession.startSeeking(peerID) }
            com.bitchat.android.mosh.FindActions.Do.STOP -> { com.bitchat.android.mosh.MoshFindSession.stopSeeking(context, peerID); onStopped() }
            com.bitchat.android.mosh.FindActions.Do.MESSAGE -> onMessage?.invoke()
            com.bitchat.android.mosh.FindActions.Do.LIGHT -> if (!askToLightUp(context, peerID))
                android.widget.Toast.makeText(context, "Couldn't reach $name. Try again in a moment.", android.widget.Toast.LENGTH_SHORT).show()
            com.bitchat.android.mosh.FindActions.Do.LIGHT_OFF -> com.bitchat.android.mosh.MoshFlash.stopAsking(peerID)
            com.bitchat.android.mosh.FindActions.Do.ASK_PLACE -> {
                onSend?.invoke(com.bitchat.android.mosh.FindActions.ASK_PLACE_TEXT)
                android.widget.Toast.makeText(context, "Asked $name in your chat", android.widget.Toast.LENGTH_SHORT).show()
            }
            com.bitchat.android.mosh.FindActions.Do.ON_MY_WAY -> {
                coming = true
                scope.launch(io) { com.bitchat.android.mosh.AlertProof.sayComing(context, peerID) }
            }
            com.bitchat.android.mosh.FindActions.Do.USE_MAP, com.bitchat.android.mosh.FindActions.Do.MAP -> onShowOnMap?.invoke()
            com.bitchat.android.mosh.FindActions.Do.COMPASS -> onCompass?.invoke()
            com.bitchat.android.mosh.FindActions.Do.RING -> ring?.invoke()
            com.bitchat.android.mosh.FindActions.Do.RING_AGAIN -> scope.launch(io) { com.bitchat.android.mosh.MoshFindSession.ringAgain(peerID) }
            com.bitchat.android.mosh.FindActions.Do.MEET -> onMeet?.invoke()
            com.bitchat.android.mosh.FindActions.Do.CALL_112 -> dial112(context)
            // R9: ends the search on their phone too, and says why in the chat.
            com.bitchat.android.mosh.FindActions.Do.MOVED -> {
                com.bitchat.android.mosh.MoshFindSession.stopStaying(context, peerID)
                onSend?.invoke(com.bitchat.android.mosh.FindActions.MOVED_TEXT)
            }
            com.bitchat.android.mosh.FindActions.Do.LOOK_FOR -> onLookFor?.invoke(peerID)
        }
    }
}

private fun findIcon(d: com.bitchat.android.mosh.FindActions.Do): androidx.compose.ui.graphics.vector.ImageVector? = when (d) {
    com.bitchat.android.mosh.FindActions.Do.TELL, com.bitchat.android.mosh.FindActions.Do.ON_MY_WAY -> Icons.AutoMirrored.Filled.DirectionsWalk
    com.bitchat.android.mosh.FindActions.Do.STOP -> null
    com.bitchat.android.mosh.FindActions.Do.MESSAGE -> Icons.Outlined.ChatBubbleOutline
    com.bitchat.android.mosh.FindActions.Do.LIGHT, com.bitchat.android.mosh.FindActions.Do.LIGHT_OFF -> Icons.Outlined.Lightbulb
    com.bitchat.android.mosh.FindActions.Do.ASK_PLACE, com.bitchat.android.mosh.FindActions.Do.MEET -> Icons.Outlined.PinDrop
    com.bitchat.android.mosh.FindActions.Do.USE_MAP, com.bitchat.android.mosh.FindActions.Do.MAP -> Icons.Outlined.Map
    com.bitchat.android.mosh.FindActions.Do.COMPASS -> Icons.Outlined.Explore
    com.bitchat.android.mosh.FindActions.Do.RING, com.bitchat.android.mosh.FindActions.Do.RING_AGAIN -> Icons.Outlined.NotificationsActive
    com.bitchat.android.mosh.FindActions.Do.LOOK_FOR -> Icons.Outlined.NotificationsActive
    com.bitchat.android.mosh.FindActions.Do.CALL_112 -> Icons.Outlined.Phone
    com.bitchat.android.mosh.FindActions.Do.MOVED -> null
}

/**
 * The big button, then the row (boards FindJo, FindMapJo). [stacked]: no place yet, two full-width buttons (FindNoPlace).
 * Once I said I'm on my way there is no big button; the line under their name says it (board HelpGoing).
 */
@Composable
internal fun FindButtons(f: FriendFind, modifier: Modifier = Modifier, stacked: Boolean = false) {
    val a = com.bitchat.android.mosh.FindActions.of(f.state)
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val main = a.main
        if (main != null) {
            val quiet = main.action == com.bitchat.android.mosh.FindActions.Do.STOP || main.action == com.bitchat.android.mosh.FindActions.Do.LIGHT_OFF ||
                main.action == com.bitchat.android.mosh.FindActions.Do.MOVED
            PillButton(main.label, if (quiet) cs.surface else cs.primary, if (quiet) cs.onSurface else cs.onPrimary,
                Modifier.fillMaxWidth(), findIcon(main.action)) { f.onDo(main.action) }
        }
        if (stacked) a.row.forEach { b ->
            PillButton(b.label, cs.surface, cs.onSurface, Modifier.fillMaxWidth(), findIcon(b.action)) { f.onDo(b.action) }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            a.row.forEach { b -> FindRowButton(b.label, findIcon(b.action), Modifier.weight(1f)) { f.onDo(b.action) } }
        }
    }
}

/** A smaller button in the row under the big one: its icon over its word. */
@Composable
private fun FindRowButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(18.dp)).background(cs.surface)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
        if (icon != null) Icon(icon, contentDescription = null, tint = cs.onSurface, modifier = Modifier.size(22.dp))
        Text(label, color = cs.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** Back, their face and name, the line under it, and Help (boards FindJo, FindTelling, FindMapJo). */
@Composable
internal fun FindHeader(name: String, faceKey: String?, line: String?, helpOn: Boolean, onHelp: (() -> Unit)?, flood: Boolean = false,
                        onBack: () -> Unit) {
    val soft = if (flood) androidx.compose.material3.LocalContentColor.current.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
        }
        if (faceKey != null && !flood) { MoshAvatar(name, faceKey, size = 40.dp); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            if (!flood) Text(name, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (line != null && !flood) Text(line, fontSize = 14.sp, color = soft, maxLines = 1)
        }
        if (onHelp != null) HelpButton(helpOn, onColour = flood, onClick = onHelp)
    }
}

/**
 * Finding one person or the meeting point (boards FindJo … FindCompass): a dot-field arrow in their colour, the
 * distance huge, the direction in words, then one big button and a row. Looking tells nobody: "Tell Jo I'm coming" does.
 */
@Composable
private fun FindingView(
    title: String, me: LocationUpdate?, target: LocationUpdate?, now: Long, color: Color,
    locationOn: Boolean, turnOnLocation: () -> Unit, name: String = "", place: Boolean = false,
    onMessage: (() -> Unit)?, peerID: String? = null, helpOn: Boolean = false, onHelp: (() -> Unit)? = null,
    onShowOnMap: (() -> Unit)? = null,
    /** Sends a chat line to them ("Ask Sam", R3). */
    onSend: ((String) -> Unit)? = null,
    /** "Meet me here", offered once they said they can't wait. */
    onMeet: (() -> Unit)? = null,
    /** Meet-up: who set it and until when, under its name. */
    placeHead: String? = null,
    /** Meet-up: within reach of the spot, who is with you (board SpotThere); null while on the way. */
    hereLine: String? = null,
    /** Meet-up: its buttons (End the meet-up, Move it, Map; or Tell Ben I'm coming, Map, Hide for me; or Done). */
    placeButtons: (@Composable (Modifier) -> Unit)? = null,
    /** A quiet friend: "Look for Jo" opens the quiet page (8.1). */
    onLookFor: ((String) -> Unit)? = null,
    onBack: () -> Unit,
) {
    val compass = rememberHeading()
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val context = LocalContext.current
    val stale = !place && target != null && now - target.takenAtMs > com.bitchat.android.mosh.STALE_AFTER_MS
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
    // The compass asks for a figure 8 (board FindCompass): the map is the better way until it's sure.
    val unsure = compass.headingDeg != null && compass.needsCalibration && !close
    val friend = if (peerID != null && !place) rememberFriendFind(peerID, name, target, now,
        close = com.bitchat.android.mosh.FindActions.closeFor(closeRange, close, stale),
        compassUnsure = unsure, onMap = false, onMessage = onMessage, onSend = onSend, onShowOnMap = onShowOnMap, onCompass = null,
        onMeet = onMeet, onStopped = onBack, onLookFor = onLookFor) else null
    // "Next to you": the whole screen turns the friend's colour (approved mockup, 2026-12-03).
    val flood = closeRange && signal?.band == com.bitchat.android.mosh.SignalBand.VERY_CLOSE
    // A short phone can't show the full-size arrow, the distance and the buttons at once: there the buttons scroll
    // up under the distance instead of the arrow shrinking (or the distance hiding below a pinned row).
    val buttonsInScroll = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 600 &&
        !(closeRange && peerID != null) && locationOn && target != null && me != null
    val buttons: @Composable (Modifier) -> Unit = { m ->
        if (friend != null) FindButtons(friend, m)
        else placeButtons?.invoke(m)
    }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides if (flood) onFriendColour(color) else androidx.compose.material3.LocalContentColor.current,
    ) {
    Column(Modifier.fillMaxSize().background(if (flood) color else MaterialTheme.colorScheme.background)) {
        FindHeader(title, if (place) null else peerID, if (place) placeHead else friend?.let { com.bitchat.android.mosh.FindActions.headLine(it.state, it.note, now) },
            helpOn, onHelp, flood, onBack)
        when {
            closeRange && peerID != null -> CloseRangePanel(peerID, name, color, compass, signal, flood, onFound = { found = true; onBack() },
                modifier = Modifier.weight(1f), samePlace = together, distanceM = dist?.takeIf { !together && g is Guidance.Arrow })
            !locationOn -> FindStateCard(Icons.Outlined.PinDrop, MoshColors.Amber, "Your location is off",
                "Turn it on so MoshGrid can point you to ${if (place) "the meeting point" else name}.", Modifier.weight(1f),
                primary = "Turn on location" to turnOnLocation)
            target == null -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                // Board FindNoPlace.
                StateIcon(Icons.Outlined.PinDrop, MoshColors.Amber)
                Text("No place from $name yet", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 18.dp))
                Text("It shows here as soon as $name's phone is reached.", fontSize = 16.sp, color = soft, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp, bottom = 18.dp))
                friend?.let { FindButtons(it, stacked = true) }
            }
            // Board SpotThere: at the spot, no arrow, who is with you.
            place && hereLine != null -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                StateIcon(Icons.Outlined.PinDrop, color)
                Text("You're here", fontSize = 44.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 48.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 18.dp))
                Text(hereLine, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = soft, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp))
            }
            me == null -> Column(Modifier.weight(1f).fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Text("Finding where you are…", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("The arrow appears once your phone has a GPS fix.", fontSize = 16.sp, color = soft, textAlign = TextAlign.Center)
            }
            else -> {
                val bearing = com.bitchat.android.mosh.bearingDeg(me.lat, me.lon, target.lat, target.lon)
                val heading = compass.headingDeg
                val rel = if (heading != null) bearing - heading else bearing
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // One arrow size, never shrunk to fit the height: a short phone scrolls to the distance.
                val arrowSize = minOf(maxWidth - 32.dp, 340.dp)
                // Centred in the space above the buttons; scrolls when it doesn't fit.
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    DotArrow(if (close) null else rel, color, dim = stale || rough, side = arrowSize,
                        description = if (close) "Close by" else "Arrow pointing ${if (rough) "roughly " else ""}${directionWords(rel)}, ${metres(dist ?: 0.0)}")
                    Spacer(Modifier.height(8.dp))
                    if (together) {
                        Text("Here", fontSize = 88.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 88.sp)
                    } else if (g == Guidance.CloseLookAround) {
                        Text("Close", fontSize = 88.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 88.sp)
                    } else BigDistance(dist ?: 0.0)
                    Text(
                        when {
                            stale -> com.bitchat.android.mosh.FindActions.staleLine(name, now - target.takenAtMs)
                            together -> if (place) "You're at the meeting point" else "You're in the same place"
                            close -> if (place) "You're there. Look around" else "$name is close. Look around"
                            unsure -> "Move your phone in a figure 8"
                            rough && heading != null -> "Roughly ${directionWords(rel)}"
                            rough -> "Roughly to the ${compassWords(bearing)}"
                            heading != null -> com.bitchat.android.mosh.FindActions.wayLine(directionWords(rel), friend?.state?.findingMe == true)
                            else -> "To the ${compassWords(bearing)}"
                        },
                        fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
                    )
                    // R14: a friend's low battery shows here (Find's list that showed it is gone).
                    if (com.bitchat.android.mosh.FriendBattery.isLow(target.batteryPct)) com.bitchat.android.mosh.FriendBattery.line(target.batteryPct)?.let {
                        Text(it, fontSize = 15.sp, color = amberText(), textAlign = TextAlign.Center)
                    }
                    if (heading == null && !close) {
                        Text(if (compass.available) "Hold your phone flat to point the arrow the way you face."
                            else "No compass on this phone: the arrow points as if up is north.",
                            fontSize = 14.sp, color = soft, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                    }
                    if (buttonsInScroll) buttons(Modifier.padding(vertical = 12.dp))
                }
                }
            }
        }
        // Right beside them (the whole screen in their colour) the panel has its own two buttons. Close by Bluetooth
        // with no place of theirs (or mine) still gets Light up, Ring and Message.
        if (!flood && !buttonsInScroll && ((closeRange && peerID != null) || (locationOn && target != null)))
            buttons(Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
    }
    }
}

/** A round grey tile with one coloured icon, over a state's title (boards FindNoPlace, FindWait, FindMapNone). */
@Composable
internal fun StateIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color) {
    Box(Modifier.size(92.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(38.dp))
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

/** A friend's name for the meet-up sheet: from all friends, not only the ones this Find page shows. */
private fun friendName(peerID: String): String = MoshRuntime.friends.displayName(peerID) ?: "A friend"


/** Board NearbyIn: "Jo is nearby · Bluetooth", and Find. No distance: Bluetooth alone doesn't give one we trust. */
@Composable
private fun NearbyStrip(name: String, peerID: String, onFind: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(MoshShapes.Tile).background(cs.primaryContainer)
        .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MoshAvatar(name, peerID, 36.dp)
        Column(Modifier.weight(1f)) {
            Text("$name is nearby", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = cs.onPrimaryContainer)
            Text("Bluetooth", fontSize = 13.sp, color = cs.onPrimaryContainer)
        }
        PillButton("Find", cs.primary, cs.onPrimary, Modifier, Icons.Outlined.NearMe, onFind)
    }
}
