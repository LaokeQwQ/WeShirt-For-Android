package com.laoke.weshirt.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicBoardEndpointTest {
    @Test fun acceptsOnlyCloudBaseHttpsGatewaysWithAnExplicitPath() {
        val now = 2_000_000L
        val gateway = "https://example.ap-region.app.tcloudbase.com/board-read"
        assertEquals(gateway, PublicBoardEndpoint.parse(gateway, now)?.url.toString())
        assertNotNull(PublicBoardEndpoint.parse("https://example.service.tcloudbase.com/board/read", now))
        for (invalid in listOf(
            gateway.replace("https:", "http:"),
            gateway.replace("example.", "@example."),
            gateway.replace(".com/", ".com:443/"),
            gateway.replace(".com/", ".com.example.net/"),
            gateway.substringBeforeLast('/'),
            "$gateway?secret=test",
            "$gateway#section",
            "$gateway/../different",
        )) assertNull(invalid, PublicBoardEndpoint.parse(invalid, now))

        val endpoint = PublicBoardEndpoint.parse(gateway, now)!!
        assertTrue(endpoint.isRecent(now + 300_000))
        assertFalse(endpoint.isRecent(now + 300_001))
        assertFalse(endpoint.isRecent(now - 1))
        assertNull(PublicBoardEndpoint.fromSite(JSONObject(), now))
    }

    @Test fun acceptsRecentProviderTimeAndRejectsOldFailedOrForeignSnapshots() {
        val valid = snapshot()
        assertEquals("machine-test", parseFreshPublicBoard(valid, "test")?.machines?.single()?.id)
        assertNull(parseFreshPublicBoard(valid, "another"))
        assertNull(parseFreshPublicBoard(snapshot(dorm = "another"), "test"))
        assertNull(parseFreshPublicBoard(snapshot(dorm = ""), "test"))
        assertNull(parseFreshPublicBoard(snapshot(stale = true), "test"))
        assertNull(parseFreshPublicBoard(snapshot(syncFailed = true), "test"))
        assertNull(parseFreshPublicBoard(snapshot(serverNow = "2030-01-01T00:01:15.001Z"), "test"))
        assertNull(parseFreshPublicBoard(snapshot(serverNow = "2029-12-31T23:59:59Z"), "test"))
        assertNull(parseFreshPublicBoard(snapshot().apply { getJSONObject("freshness").put("ageSeconds", 76) }, "test"))
        assertNull(parseFreshPublicBoard(snapshot().apply { getJSONObject("freshness").remove("syncFailed") }, "test"))
    }

    private fun snapshot(dorm: String = "test", stale: Boolean = false, syncFailed: Boolean = false,
                         serverNow: String = "2030-01-01T00:01:15Z") = JSONObject("""{
      "board":{"dormBuilding":"test","updatedAt":"2030-01-01T00:00:00Z","floors":[{"code":"1","machines":[{"id":"machine-test","dormBuilding":"$dorm"}]}]},
      "freshness":{"serverNow":"$serverNow","ageSeconds":75,"stale":$stale,"syncFailed":$syncFailed}
    }""")
}
