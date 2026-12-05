package com.laoke.weshirt.data

import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.UUID

data class BoardSnapshot(val machines: List<Machine>, val updatedAt: Long?, val warning: String? = null, val stale: Boolean = false)

internal fun formatStaleDuration(minutes: Long): String {
    val bounded = minutes.coerceAtLeast(1L)
    if (bounded < 60L) return "${bounded} 分钟"
    val hours = bounded / 60L
    val rem = bounded % 60L
    return if (rem == 0L) "${hours} 小时" else "${hours} 小时 ${rem} 分钟"
}

/** KV replicas may return an older successful snapshot. Never rewind the current room. */
fun preferLatestBoard(incoming: BoardSnapshot, building: String, previousBuilding: String, machines: List<Machine>, updatedAt: Long?): BoardSnapshot =
    if (building == previousBuilding && updatedAt != null && (incoming.updatedAt == null || incoming.updatedAt < updatedAt))
        incoming.copy(machines = machines, updatedAt = updatedAt, warning = incoming.warning ?: "暂时收到较旧快照，已保留本楼较新的状态；稍后自动刷新。")
    else incoming

internal fun Machine.withPublicOccupancy(row: JSONObject?): Machine {
    val care = row?.optJSONObject("care")
    return copy(note = care?.str("note").orEmpty(), disinfectant = care?.optBoolean("useDisinfectant") == true,
        selfCleaned = care?.optBoolean("selfCleaned") == true, occupantId = row?.str("userId").orEmpty(),
        suspectedUncollected = state == "idle" && row?.optBoolean("suspectedUncollected") == true)
}

fun parseBoardSnapshot(response: JSONObject, building: String): BoardSnapshot {
    val board = response.optJSONObject("board")
    if (board == null || board.str("dormBuilding") != building || board.optJSONArray("floors") == null) throw ApiException(502, "invalid_board", "client_${UUID.randomUUID()}", "楼栋数据不匹配，请重试")
    val freshness = response.optJSONObject("freshness")
    val updatedAt = epoch(board.str("updatedAt"))
    val clockOffset = epoch(freshness?.str("serverNow").orEmpty())?.minus(System.currentTimeMillis()) ?: 0L
    val stale = freshness?.optBoolean("stale") == true || freshness?.optBoolean("syncFailed") == true
    val machines = board.getJSONArray("floors").objects().flatMap { floor ->
        floor.optJSONArray("machines")?.objects().orEmpty().map { value ->
            val machine = Machine.parse(value)
            machine.copy(floorCode = machine.floorCode.ifBlank { floor.str("code") },
                floorName = machine.floorName.ifBlank { floor.str("name", floor.str("code")) }, clockOffsetMs = clockOffset,
                timingSource = value.str("timeSource"), timingObservedAt = epoch(value.str("timeObservedAt")) ?: updatedAt,
                timingStale = stale || value.optBoolean("timeStale") || value.optBoolean("registrationPending") ||
                    value.optJSONObject("health")?.optBoolean("stale") == true)
        }
    }
    if (machines.any { it.id.isBlank() } || machines.map { it.id }.distinct().size != machines.size) throw ApiException(502, "invalid_board", "client_${UUID.randomUUID()}", "机器数据异常，请重试")
    val warning = when {
        freshness?.optBoolean("syncFailed") == true -> "最近一次设备数据同步未成功，当前显示上次成功的数据。\n状态码 503 · 事件 ${freshness.str("eventId").ifBlank { "client_${UUID.randomUUID()}" }}"
        freshness?.optBoolean("stale") == true -> {
            val ageMinutes = freshness.optLong("ageSeconds", -1L).takeIf { it > 0L }?.div(60L)
                ?: updatedAt?.let { ((epoch(freshness.str("serverNow")) ?: System.currentTimeMillis()) - it) / 60_000L }
            if (ageMinutes != null && ageMinutes >= 1L) "设备数据已 ${formatStaleDuration(ageMinutes)} 未更新，请以机器现场为准。"
            else "设备数据更新有延迟，请以机器现场为准。"
        }
        else -> null
    }
    return BoardSnapshot(machines, updatedAt, warning, stale = stale)
}

/** Optional service failures must not cancel a successful board refresh. Account changes still cancel it. */
suspend fun <T> optionalRefresh(block: suspend () -> T): Result<T> = try { Result.success(block()) }
catch (cancel: CancellationException) { throw cancel }
catch (problem: Exception) { Result.failure(problem) }
