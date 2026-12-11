package com.bitchat.android.mosh

import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * The HTTP client MapLibre uses for street maps (W7.2), following OpenFreeMap's terms
 * (https://openfreemap.org/tos/, offline downloads: at most 4 parallel requests, a User-Agent naming the app).
 *
 * It also pins the tile address. OpenFreeMap's TileJSON names a dated folder
 * (planet/20261122_124456_pt/...) that changes every week, and MapLibre finds saved tiles by that
 * address: after a switch a saved map was never looked up again and drew blank offline. Rewritten to
 * planet/latest (the OpenFreeMap README allows it), saved tiles keep one address for good.
 */
object OpenFreeMapHttp {
    const val HOST = "tiles.openfreemap.org"
    const val MAX_PARALLEL = 4
    const val LATEST_TILES = "https://tiles.openfreemap.org/planet/latest/{z}/{x}/{y}.pbf"
    private val DATED = Regex("""https://tiles\.openfreemap\.org/planet/[^/"\\]+/\{z\}/\{x\}/\{y\}\.pbf""")

    /** The TileJSON with its tile address set to planet/latest; anything else is returned as is. */
    fun pinLatest(tileJson: String): String = DATED.replace(tileJson) { LATEST_TILES }

    fun isTileJson(url: HttpUrl): Boolean = url.host == HOST && url.encodedPath == "/planet"

    fun client(appVersion: String, isTileJson: (HttpUrl) -> Boolean = ::isTileJson): OkHttpClient =
        OkHttpClient.Builder()
            .dispatcher(Dispatcher().apply { maxRequests = MAX_PARALLEL; maxRequestsPerHost = MAX_PARALLEL })
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val ua = "MoshGrid/$appVersion" + (req.header("User-Agent")?.let { " $it" } ?: "")
                val b = req.newBuilder().header("User-Agent", ua)
                val tileJson = isTileJson(req.url)
                // A 304 would keep the stored TileJSON, dated folder and all: always fetch it whole (small, hourly).
                if (tileJson) b.removeHeader("If-None-Match").removeHeader("If-Modified-Since")
                val res = chain.proceed(b.build())
                if (!tileJson || !res.isSuccessful) return@Interceptor res
                val body = res.body
                val text = pinLatest(body.string())
                res.newBuilder().removeHeader("Content-Length").body(text.toResponseBody(body.contentType())).build()
            })
            .build()
}
