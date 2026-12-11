package com.bitchat.android.mosh

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Robolectric: OkHttp picks its Android platform on this classpath. */
@RunWith(RobolectricTestRunner::class)
class OpenFreeMapHttpTest {
    // Shape of https://tiles.openfreemap.org/planet as served on 2026-12-11 (vector_layers trimmed).
    private val tileJson = """{"tilejson":"3.0.0","tiles":["https://tiles.openfreemap.org/planet/20261122_124456_pt/{z}/{x}/{y}.pbf"],""" +
        """"vector_layers":[{"id":"water"}],"maxzoom":14,"minzoom":0,"name":"OpenFreeMap"}"""

    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.close() }

    @Test
    fun `the dated tile folder becomes planet latest`() {
        val out = OpenFreeMapHttp.pinLatest(tileJson)
        assertTrue(out, out.contains(""""tiles":["https://tiles.openfreemap.org/planet/latest/{z}/{x}/{y}.pbf"]"""))
        assertTrue(out.contains(""""maxzoom":14"""))
        assertEquals(tileJson.replace("20261122_124456_pt", "latest"), out)
    }

    @Test
    fun `a TileJSON it doesn't recognise is left alone`() {
        val other = """{"tiles":["https://example.org/t/{z}/{x}/{y}.pbf"]}"""
        assertEquals(other, OpenFreeMapHttp.pinLatest(other))
        assertEquals(OpenFreeMapHttp.pinLatest(tileJson), OpenFreeMapHttp.pinLatest(OpenFreeMapHttp.pinLatest(tileJson)))
    }

    @Test
    fun `only the planet TileJSON address counts`() {
        fun u(s: String) = okhttp3.HttpUrl.Builder().scheme("https").host("tiles.openfreemap.org").encodedPath(s).build()
        assertTrue(OpenFreeMapHttp.isTileJson(u("/planet")))
        assertTrue(!OpenFreeMapHttp.isTileJson(u("/planet/latest/14/1/2.pbf")))
        assertTrue(!OpenFreeMapHttp.isTileJson(u("/styles/dark")))
    }

    @Test
    fun `the TileJSON is always fetched whole and rewritten, so a 304 can't keep the dated folder`() {
        server.enqueue(MockResponse.Builder().body(tileJson).addHeader("ETag", "\"v1\"").build())
        val client = OpenFreeMapHttp.client("9.9.9", isTileJson = { it.encodedPath == "/planet" })
        val res = client.newCall(Request.Builder().url(server.url("/planet")).header("User-Agent", "pkg/1 MapLibre Android/13.7.1")
            .header("If-None-Match", "\"v0\"").header("If-Modified-Since", "Sat, 21 Nov 2026 00:00:00 GMT").build()).execute()
        val sent = server.takeRequest()
        assertNull(sent.headers["If-None-Match"])
        assertNull(sent.headers["If-Modified-Since"])
        assertTrue(res.body.string().contains("/planet/latest/{z}/{x}/{y}.pbf"))
        assertEquals("\"v1\"", res.header("ETag"))
    }

    @Test
    fun `other requests pass unchanged and every request names MoshGrid`() {
        server.enqueue(MockResponse.Builder().body("tile").build())
        val client = OpenFreeMapHttp.client("9.9.9", isTileJson = { it.encodedPath == "/planet" })
        val res = client.newCall(Request.Builder().url(server.url("/planet/latest/14/1/2.pbf"))
            .header("User-Agent", "pkg/1 MapLibre Android/13.7.1").header("If-None-Match", "\"t1\"").build()).execute()
        val sent = server.takeRequest()
        assertEquals("\"t1\"", sent.headers["If-None-Match"])
        assertEquals("MoshGrid/9.9.9 pkg/1 MapLibre Android/13.7.1", sent.headers["User-Agent"])
        assertEquals("tile", res.body.string())
    }

    @Test
    fun `at most 4 requests at once to OpenFreeMap`() {
        val client = OpenFreeMapHttp.client("9.9.9")
        assertEquals(4, client.dispatcher.maxRequestsPerHost)
        assertTrue(client.dispatcher.maxRequests <= 4)
    }
}
