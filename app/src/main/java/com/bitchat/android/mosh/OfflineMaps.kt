package com.bitchat.android.mosh

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

/** A street map saved on the phone. [percent] is null once it is complete. */
data class SavedMap(
    val id: Long,
    val name: String,
    val savedAtMs: Long,
    val box: GeoBox,
    val bytes: Long,
    val percent: Int?,
    val downloading: Boolean,
    /** Its hidden light copy is saved too, so the light map draws here with no signal. */
    val lightReady: Boolean = false,
    /** Saved with planet/latest tiles (1.8). False for older maps: their tiles sit under a dated folder. */
    val latest: Boolean = true,
    /** Part of a city saved in several downloads ("London, part 1 of 3"); null for a plain map. */
    val part: SavedMapPairs.Part? = null,
) {
    /** Saved before 1.8: offline it may draw blank once OpenFreeMap switches data, so it should be saved again. */
    val needsUpdate: Boolean get() = !latest
    /** Stopped at OpenFreeMap's 50 MB per download: can't continue, a smaller area is needed. */
    val atSizeLimit: Boolean get() = percent != null && bytes >= OfflineMapMath.MAX_BYTES
}

/**
 * Street maps saved for offline use (MapLibre offline regions in the app's private storage).
 * Saving one sends the area to OpenFreeMap, like looking at it does; once saved, the map draws
 * from the phone with no signal. With MoshGrid's Internet switch off, maps never touch the network.
 * All calls on the main thread (MapLibre's callbacks arrive there too).
 */
object OfflineMaps {
    const val STREET_STYLE = "https://tiles.openfreemap.org/styles/dark"
    /** Light theme. Saved maps get a hidden light copy (see [SavedMapPairs]). */
    const val STREET_STYLE_LIGHT = "https://tiles.openfreemap.org/styles/positron"

    private val _maps = MutableStateFlow<List<SavedMap>>(emptyList())
    val maps: StateFlow<List<SavedMap>> = _maps.asStateFlow()

    private val regions = LinkedHashMap<Long, OfflineRegion>()
    private val info = LinkedHashMap<Long, SavedMap>()
    /** Hidden light copies: region id to region, and to the id of the saved map it belongs to. */
    private val lights = LinkedHashMap<Long, OfflineRegion>()
    private val lightOf = LinkedHashMap<Long, Long>()
    private var app: Context? = null
    private val ready get() = app != null

    private var clientSet = false

    /** Loads MapLibre and applies the Internet switch. Call before showing any map. */
    fun ensure(context: Context) {
        // Before any map request: 4 at a time, named MoshGrid, tiles pinned to planet/latest (OpenFreeMapHttp).
        // MapLibre must be started first: setting the client reads its context and throws otherwise.
        MapLibre.getInstance(context.applicationContext)
        if (!clientSet) {
            org.maplibre.android.module.http.HttpRequestUtil.setOkHttpClient(OpenFreeMapHttp.client(com.bitchat.android.BuildConfig.VERSION_NAME))
            clientSet = true
        }
        app = context.applicationContext
        applyInternet()
        if (regions.isEmpty()) refresh(context)
    }

    /** Internet off for MoshGrid: maps draw only from what is saved and make no requests. */
    fun applyInternet() {
        if (!ready || !MoshRuntime.isInitialised) return
        MapLibre.setConnected(if (MoshRuntime.prefs.internet) null else false)
    }

    /** True if a saved map covers this point, so the street map can be drawn without signal. */
    fun covers(lat: Double, lon: Double): Boolean = _maps.value.any { (lat to lon) in it.box }

    fun refresh(context: Context) {
        OfflineManager.getInstance(context.applicationContext).listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                regions.clear(); info.clear(); lights.clear(); lightOf.clear()
                val all = offlineRegions.orEmpty()
                all.forEach { r ->
                    val of = SavedMapPairs.decode(r.metadata)?.lightOf
                    if (of == null) track(r, downloading = false, resumeIfStopped = true) else trackLight(r, of)
                }
                // A light copy whose map was deleted (e.g. the app closed mid-delete) goes too.
                SavedMapPairs.orphans(regions.keys, lightOf).forEach { id -> lights[id]?.let { deleteRegion(it) }; lights.remove(id); lightOf.remove(id) }
                publish()
            }
            override fun onError(error: String) { MoshMonitor.event(context, "offline_map_error") }
        })
    }

    /** Starts saving [box] as [name]. False if it is too big or broken (the UI checks first). */
    fun save(context: Context, name: String, box: GeoBox, part: SavedMapPairs.Part? = null, onError: (String) -> Unit): Boolean {
        if (!OfflineMapMath.fits(box)) return false
        val bounds = LatLngBounds.from(box.north, box.east, box.south, box.west)
        val density = context.resources.displayMetrics.density.coerceIn(1f, 3f)
        val def = OfflineTilePyramidRegionDefinition(STREET_STYLE, bounds,
            OfflineMapMath.MIN_ZOOM.toDouble(), OfflineMapMath.MAX_ZOOM.toDouble(), density)
        val meta = SavedMapPairs.encode(name.take(40), System.currentTimeMillis(), part = part)
        OfflineManager.getInstance(context.applicationContext).createOfflineRegion(def, meta, object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) {
                track(offlineRegion, downloading = true)
                publish()
                offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
            }
            override fun onError(error: String) {
                MoshMonitor.event(context, "offline_map_error")
                onError("Couldn't start saving this map.")
            }
        })
        return true
    }

    /**
     * Starts part [index] (from 1) of a city or "Around me" [area] split by [CitySave.parts]: one user-started
     * download within OpenFreeMap's caps. False if the area can't be split or there is no such part.
     */
    fun savePart(context: Context, name: String, area: GeoBox, index: Int, onError: (String) -> Unit): Boolean {
        val parts = CitySave.parts(area) ?: return false
        val box = parts.getOrNull(index - 1) ?: return false
        return save(context, name, box, SavedMapPairs.Part(index, parts.size, area).takeIf { parts.size > 1 }, onError)
    }

    /** Continue a map that stopped part way (the app was closed, or signal dropped). Not past 50 MB. */
    fun resume(id: Long) {
        val r = regions[id] ?: return
        if (info[id]?.atSizeLimit == true) return
        info[id]?.let { info[id] = it.copy(downloading = true) }
        publish()
        r.setDownloadState(OfflineRegion.STATE_ACTIVE)
        lightOf.filterValues { it == id }.keys.forEach { lights[it]?.setDownloadState(OfflineRegion.STATE_ACTIVE) }
    }

    /**
     * Saves a map made before 1.8 again, same area and name, then deletes the old one: its tiles sit
     * under a dated OpenFreeMap folder that offline lookups no longer use. User-started (OpenFreeMap's terms).
     */
    fun saveAgain(context: Context, id: Long, onError: (String) -> Unit): Boolean {
        val old = info[id] ?: return false
        if (!save(context, old.name, old.box, old.part, onError)) return false
        delete(context, id)
        return true
    }

    fun delete(context: Context, id: Long) {
        val r = regions[id] ?: return
        r.setDownloadState(OfflineRegion.STATE_INACTIVE)
        lightOf.filterValues { it == id }.keys.toList().forEach { lid -> lights.remove(lid)?.let { deleteRegion(it) }; lightOf.remove(lid) }
        r.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() { regions.remove(id); info.remove(id); publish() }
            override fun onError(error: String) { MoshMonitor.event(context, "offline_map_error") }
        })
    }

    /** Panic wipe: every saved map and the map cache go, even if no map was opened since the app started. */
    fun wipe(context: Context) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching {
                MapLibre.getInstance(context.applicationContext)
                regions.clear(); info.clear(); lights.clear(); lightOf.clear(); publish()
                OfflineManager.getInstance(context.applicationContext).resetDatabase(object : OfflineManager.FileSourceCallback {
                    override fun onSuccess() = Unit
                    override fun onError(message: String) { MoshMonitor.event(context, "offline_map_error") }
                })
            }
        }
    }

    private fun deleteRegion(r: OfflineRegion) {
        r.setDownloadState(OfflineRegion.STATE_INACTIVE)
        r.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() = Unit
            override fun onError(error: String) { app?.let { MoshMonitor.event(it, "offline_map_error") } }
        })
    }

    /**
     * Saves the light copy of a finished map. Started only once the dark map is complete: the tiles
     * are already on the phone, so only the light style's own file downloads. Skipped with Internet off.
     */
    private fun startLight(mapId: Long) {
        val ctx = app ?: return
        val r = regions[mapId] ?: return
        if (mapId in lightOf.values || !MoshRuntime.isInitialised || !MoshRuntime.prefs.internet) return
        val d = r.definition as? OfflineTilePyramidRegionDefinition ?: return
        val bounds = d.bounds ?: return
        val label = SavedMapPairs.decode(r.metadata)
        val def = OfflineTilePyramidRegionDefinition(STREET_STYLE_LIGHT, bounds, d.minZoom, d.maxZoom, d.pixelRatio)
        lightOf[-mapId] = mapId   // placeholder so a second completion callback doesn't start another copy
        OfflineManager.getInstance(ctx).createOfflineRegion(def,
            SavedMapPairs.encode(label?.name.orEmpty(), label?.at ?: 0L, lightOf = mapId), object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) {
                    lightOf.remove(-mapId)
                    if (mapId !in regions) { deleteRegion(offlineRegion); return }   // the map was deleted meanwhile
                    trackLight(offlineRegion, mapId)
                    offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
                }
                override fun onError(error: String) { lightOf.remove(-mapId); MoshMonitor.event(ctx, "offline_map_error") }
            })
    }

    private fun trackLight(r: OfflineRegion, mapId: Long) {
        lights[r.id] = r
        lightOf[r.id] = mapId
        val done = { s: OfflineRegionStatus ->
            if (s.isComplete) {
                if (s.downloadState == OfflineRegion.STATE_ACTIVE) r.setDownloadState(OfflineRegion.STATE_INACTIVE)
                info[mapId]?.takeIf { !it.lightReady }?.let { info[mapId] = it.copy(lightReady = true); publish() }
            }
        }
        r.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) = done(status)
            override fun onError(error: OfflineRegionError) { app?.let { MoshMonitor.event(it, MapChoice.errorEvent(error.reason)) } }
            override fun mapboxTileCountLimitExceeded(limit: Long) = Unit
        })
        r.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) { status?.let(done) }
            override fun onError(error: String?) = Unit
        })
    }

    /** [resumeIfStopped]: a map found part-saved (the app was closed mid-save) continues by itself with Internet on. */
    private fun track(r: OfflineRegion, downloading: Boolean, resumeIfStopped: Boolean = false) {
        val label = SavedMapPairs.decode(r.metadata)
        val b = r.definition.bounds ?: return
        val box = GeoBox(b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast)
        regions[r.id] = r
        info[r.id] = SavedMap(r.id, label?.name.orEmpty().ifBlank { "Saved map" }, label?.at ?: 0L,
            box, 0L, if (downloading) 0 else null, downloading, latest = label?.latest ?: true, part = label?.part)
        r.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) = update(r.id, status)
            override fun onError(error: OfflineRegionError) { app?.let { MoshMonitor.event(it, MapChoice.errorEvent(error.reason)) } }
            override fun mapboxTileCountLimitExceeded(limit: Long) = Unit
        })
        r.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) {
                status ?: return
                update(r.id, status)
                if (resumeIfStopped && !status.isComplete && status.downloadState == OfflineRegion.STATE_INACTIVE &&
                    !MapChoice.overLimit(status.completedResourceSize, false) && MoshRuntime.isInitialised && MoshRuntime.prefs.internet) resume(r.id)
            }
            override fun onError(error: String?) = Unit
        })
    }

    private fun update(id: Long, s: OfflineRegionStatus) {
        val old = info[id] ?: return
        val pct = when {
            s.isComplete -> null
            s.requiredResourceCount > 0 -> (s.completedResourceCount * 100 / s.requiredResourceCount).toInt().coerceIn(0, 99)
            else -> 0
        }
        // OpenFreeMap's terms: at most 50 MB per download. Stop there; what's saved stays usable.
        val atLimit = MapChoice.overLimit(s.completedResourceSize, s.isComplete)
        if (atLimit && s.downloadState == OfflineRegion.STATE_ACTIVE) {
            regions[id]?.setDownloadState(OfflineRegion.STATE_INACTIVE)
            app?.let { MoshMonitor.event(it, "offline_map_size_limit") }
        }
        val downloading = !s.isComplete && !atLimit && s.downloadState == OfflineRegion.STATE_ACTIVE
        if (s.isComplete && s.downloadState == OfflineRegion.STATE_ACTIVE) regions[id]?.setDownloadState(OfflineRegion.STATE_INACTIVE)
        // Finished maps without a light copy (new ones, and ones saved before 1.7.2) get one.
        if (s.isComplete) startLight(id)
        val next = (info[id] ?: old).copy(bytes = s.completedResourceSize, percent = pct, downloading = downloading)
        // Progress arrives per tile: only publish when something the user sees changes.
        if (next.percent != old.percent || next.downloading != old.downloading || next.bytes / 500_000 != old.bytes / 500_000) {
            info[id] = next
            publish()
        } else info[id] = next
    }

    private fun publish() { _maps.value = info.values.sortedByDescending { it.savedAtMs } }
}
