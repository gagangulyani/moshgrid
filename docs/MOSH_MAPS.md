# MoshGrid maps

Find's map has three sources, picked in this order:

1. **Built-in venue maps** (`app/src/main/assets/venues/`). Drawn from bundled GeoJSON on a
   background-only style. They never touch the network.
2. **Saved street maps.** OpenFreeMap's dark style saved as a MapLibre offline region, plus a
   hidden light copy of the same area (since 1.7.2) so light mode works offline too. Since 1.8
   any finished saved map turns the street map on, wherever the camera is (before, only when a
   pin fell inside it, so with no GPS fix a saved city never drew). Half-saved maps don't count.
   With nobody located, the map opens on the newest saved map. With Internet off and every pin
   outside the saved maps, a chip says "This area isn't saved". These work with no signal, and
   with MoshGrid's Internet switch off.
3. **Live street map.** The same OpenFreeMap style loaded over the network. Only used when
   Internet is on.

If none of these apply, the map says so and points to the compass and to Offline maps. A street
map that failed to load is tried again when the phone comes back online or Internet is switched. If
the live map fails and a finished saved map covers someone on the map (me, a friend, the meeting
point), or, with nobody located, is the map the view opened on, the map loads again from that saved
map (dark style) instead of saying "No map" (`MapChoice.coversView`, `MapChoice.streetMap`); only if
that fails too does the "No map" card show.

## Tile address (1.8)

OpenFreeMap's TileJSON (`https://tiles.openfreemap.org/planet`) names a dated folder
(`planet/20261122_124456_pt/{z}/{x}/{y}.pbf`) that changes weekly. MapLibre stores and finds
saved tiles by that address, so after a switch a saved map was never looked up again and drew
blank offline. `mosh/OpenFreeMapHttp.kt` (MapLibre's HTTP client, set in `OfflineMaps.ensure`)
rewrites the TileJSON to `planet/latest/{z}/{x}/{y}.pbf` (allowed by the OpenFreeMap README) and
always fetches it whole (a 304 would keep the dated copy). Maps saved before 1.8 are labelled
without `"tiles":"latest"` and show "Needs update" with an Update button, which saves the same
area again and deletes the old one. Not covered: the style's sprite folder (`sprites/ofm_f384`)
is versioned too; a style change online can leave icons missing offline.

## Saving a map

Open You, then Offline maps (or Find's menu, or "Save maps for offline" on the no-map card).
Move and zoom to the area, then tap "Save this area".

- **What gets saved.** The whole style (style JSON, sprites, glyphs) and every tile from zoom
  0 to 14 for the visible box. OpenFreeMap's vector tiles stop at 14, and closer views reuse
  those tiles.
- **Light copy.** Once the dark map finishes, the light style is saved for the same box as a
  second region labelled `light_of` the map's id (`mosh/SavedMapPairs.kt`). Both styles use the
  same tiles, which MapLibre stores once, so the copy adds only the light style's own files. The
  list shows one map; deleting it deletes both; a copy whose map is gone is removed on refresh.
  Until the copy finishes, light mode shows the saved dark map.
- **Size limit.** At most `OfflineMapMath.MAX_TILES` (1,500) tiles (about 65 × 73 km at Delhi's
  latitude). Larger boxes are refused with "Too big to save: zoom in". A save also stops at
  `OfflineMapMath.MAX_BYTES` (50 MB): the row says "Stopped at 50 MB, the most per map" and offers
  no Continue (dense cities pass 50 MB well under 1,500 tiles).
- **Interrupted saves.** If the app closes or signal drops, a save stops part way. It shows as
  "Stopped at N%" with a Continue button; since 1.8 it also continues by itself the next time the
  map list loads with Internet on.
- **Errors.** Download errors are recorded as `offline_map_<reason>_error` (connection, server,
  not_found, other); hitting 50 MB as `offline_map_size_limit`.
- **Storage.** Maps sit in MapLibre's database in the app's private storage. Panic wipe resets
  that database, which removes saved maps and the map cache.

## Saving a city (1.8)

"Save a city" next to "Save this area" opens a picker: a search over the bundled place list
(`assets/world_cities.geojson`, Natural Earth populated places, public domain; the globe uses the
same file), the five places nearest the map, and, with a GPS fix, "Around me" 5 / 10 / 25 km.
Picking one moves the map there and shows its size and "about N MB" before anything downloads.

- **City box.** A square around the place, 6 km each way for a town up to 25 km (a 50 km square)
  for the biggest cities (`CitySave.radiusKm`, by population). Far north, where tiles are small,
  the box shrinks until it fits in 6 parts.
- **Parts.** OpenFreeMap allows 3,000 tiles and 50 MB per download, each started by the user.
  `CitySave.parts` splits the area into the fewest equal grid cells of at most 666 tiles (z0-14),
  estimated at 60 KB a tile = 40 MB, leaving room under the 50 MB stop. Each part is its own saved
  map labelled `part` / `parts` / `area` (the whole city) in its region metadata
  (`SavedMapPairs`), listed as "London · part 1 of 3". When a part is done (or stopped at 50 MB)
  its row offers "Save part 2 of 3"; nothing starts without that tap. Deleting a part offers it
  again from the part before. Example (test, synthetic box): 25 km each way at latitude 51.5 is
  1,583 tiles (about 95 MB), saved as 3 parts of 576, 595 and 586 tiles.
- **No Wi-Fi-only rule.** Saves run on any network the phone has; the size is shown first.

## OpenFreeMap's terms

https://openfreemap.org/tos/ (updated 2026-11-24): each offline download at most 3,000 tiles and
50 MB, at most 4 parallel requests, a User-Agent naming the app, each started by the user.
MoshGrid: 1,500 tiles and 50 MB per map, 666 tiles per city part (above); MapLibre's client is capped at 4 requests at a
time for all map traffic, live viewing included (MapLibre's default was 20); every request's
User-Agent starts with `MoshGrid/<version>`. Saves and updates start from a tap; only a save the
user started and that was cut off continues by itself.

## Privacy

Saving a map, like viewing the live street map, tells OpenFreeMap the phone's internet address
and the area. The screen says this before saving. Once saved, the map draws from the phone.

With the Internet switch off, MoshGrid calls `MapLibre.setConnected(false)`. MapLibre then makes
no network requests and reads only saved maps and its cache.

Code: `mosh/OfflineMaps.kt`, `mosh/OfflineMapMath.kt` (tested in `OfflineMapMathTest`, `MapChoiceTest`),
`mosh/CitySave.kt` (`CitySaveTest`),
`mosh/OpenFreeMapHttp.kt` (`OpenFreeMapHttpTest`),
`ui/mosh/OfflineMapsUi.kt`, and `VenueMap` in `ui/mosh/FindScreen.kt`.
