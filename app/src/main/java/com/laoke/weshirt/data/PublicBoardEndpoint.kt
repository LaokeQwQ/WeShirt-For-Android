package com.laoke.weshirt.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

internal class PublicBoardEndpoint private constructor(val url: HttpUrl, val observedAt: Long) {
    fun isRecent(now: Long = System.currentTimeMillis()) = observedAt > 0 && now - observedAt in 0..300_000L

    companion object {
        private val cloudGateway = Regex("https://(?:[a-z0-9-]+\\.[a-z0-9-]+\\.app|[a-z0-9-]+\\.service)\\.tcloudbase\\.com/[A-Za-z0-9._~/-]+")

        fun fromSite(site: JSONObject, now: Long = System.currentTimeMillis()) = parse(site.str("publicBoardReadUrl"), now)

        fun parse(value: String, observedAt: Long): PublicBoardEndpoint? = value
            .takeIf { it.length <= 512 && cloudGateway.matches(it) }
            ?.toHttpUrlOrNull()
            ?.takeIf { it.toString() == value && it.encodedPath != "/" && !it.encodedPath.contains("//") }
            ?.let { PublicBoardEndpoint(it, observedAt) }
    }
}

/** Accept the public replica only when the provider timestamps and building agree. */
internal fun parseFreshPublicBoard(response: JSONObject, building: String): BoardSnapshot? {
    val board = response.optJSONObject("board") ?: return null
    val freshness = response.optJSONObject("freshness") ?: return null
    if (board.str("dormBuilding") != building || freshness.opt("stale") != false || freshness.opt("syncFailed") != false) return null
    val updated = epoch(board.str("updatedAt")) ?: return null
    val now = epoch(freshness.str("serverNow")) ?: return null
    if (now - updated !in 0..75_000L) return null
    if (freshness.has("ageSeconds")) {
        val age = (freshness.opt("ageSeconds") as? Number)?.toDouble() ?: return null
        if (age !in 0.0..75.0) return null
    }
    val floors = board.optJSONArray("floors") ?: return null
    for (i in 0 until floors.length()) {
        val machines = floors.optJSONObject(i)?.optJSONArray("machines") ?: return null
        for (j in 0 until machines.length()) {
            if (machines.optJSONObject(j)?.str("dormBuilding") != building) return null
        }
    }
    return parseBoardSnapshot(response, building)
}
