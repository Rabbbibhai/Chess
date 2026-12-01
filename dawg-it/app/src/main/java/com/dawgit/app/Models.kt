package com.dawgit.app

import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime

data class Player(
    val id: String, val name: String, val avatar: String?, val connected: Boolean,
    val isHost: Boolean, val points: Int, val submitted: Boolean, val voted: Boolean
)

data class GalleryItem(val drawingId: String, val path: String, val mine: Boolean, val rating: Int?)

data class ResultItem(
    val drawingId: String, val path: String, val userId: String, val name: String, val avatar: String?,
    val avg: Double?, val votes: Int, val rank: Int, val points: Int
)

data class GState(
    val code: String, val status: String, val mode: String, val drawSeconds: Int, val maxPlayers: Int,
    val totalRounds: Int, val roundNo: Int, val phaseEndsAt: Long?, val hostId: String, val gameOver: Boolean,
    val imageUrl: String?, val imageDesc: String?, val meSubmitted: Boolean, val meVoted: Boolean,
    val players: List<Player>, val gallery: List<GalleryItem>, val results: List<ResultItem>
) {
    val isHost: Boolean get() = hostId == Api.uid
}

data class RoomCfg(val mode: String = "classic", val secs: Int = 90, val maxP: Int = 10, val rounds: Int = 3)

data class Prof(val username: String, val displayName: String?, val avatar: String?, val isAdmin: Boolean)
data class Hist(val code: String, val placement: Int, val players: Int, val points: Int)
data class Stats(val games: Int, val wins: Int, val points: Int, val best: Int, val history: List<Hist>)
data class LbRow(val rank: Int, val userId: String, val name: String, val avatar: String?, val games: Int, val wins: Int, val points: Int, val best: Int)
data class Friend(val fid: String, val userId: String, val name: String, val avatar: String?, val relation: String, val online: Boolean, val room: String?)
data class Img(val id: String, val url: String, val category: String, val desc: String?, val active: Boolean)

fun JSONObject.s(k: String): String? = if (isNull(k)) null else optString(k)

fun ts(s: String?): Long? = try {
    if (s == null) null else OffsetDateTime.parse(s).toInstant().toEpochMilli()
} catch (e: Exception) {
    null
}

fun <T> JSONArray.mapObjs(f: (JSONObject) -> T): List<T> = (0 until length()).map { f(getJSONObject(it)) }

/** returns the state plus (server clock - local clock) in ms, so timers agree across phones */
fun parseState(j: JSONObject): Pair<GState, Long> {
    val room = j.getJSONObject("room")
    val me = j.getJSONObject("me")
    val img = room.optJSONObject("image")
    val offset = (ts(j.optString("server_now")) ?: System.currentTimeMillis()) - System.currentTimeMillis()
    val st = GState(
        code = room.getString("code"),
        status = room.getString("status"),
        mode = room.getString("mode"),
        drawSeconds = room.getInt("draw_seconds"),
        maxPlayers = room.getInt("max_players"),
        totalRounds = room.getInt("total_rounds"),
        roundNo = room.getInt("round_no"),
        phaseEndsAt = ts(room.s("phase_ends_at")),
        hostId = room.getString("host_id"),
        gameOver = room.optBoolean("game_over", false),
        imageUrl = img?.s("url"),
        imageDesc = img?.s("description"),
        meSubmitted = me.optBoolean("submitted", false),
        meVoted = me.optBoolean("voted", false),
        players = j.getJSONArray("players").mapObjs {
            Player(
                it.getString("id"), it.s("username") ?: "player", it.s("avatar_url"), it.optBoolean("connected"),
                it.optBoolean("is_host"), it.optInt("points"), it.optBoolean("submitted"), it.optBoolean("voted")
            )
        },
        gallery = j.getJSONArray("gallery").mapObjs {
            GalleryItem(it.getString("drawing_id"), it.getString("path"), it.optBoolean("mine"), if (it.isNull("rating")) null else it.getInt("rating"))
        },
        results = j.getJSONArray("results").mapObjs {
            ResultItem(
                it.getString("drawing_id"), it.getString("path"), it.getString("user_id"), it.s("username") ?: "player",
                it.s("avatar_url"), if (it.isNull("avg")) null else it.getDouble("avg"), it.optInt("votes"),
                if (it.isNull("rank")) 99 else it.getInt("rank"), it.optInt("points")
            )
        }
    )
    return Pair(st, offset)
}

fun defaultSecs(mode: String) = when (mode) {
    "quick" -> 45
    "normal" -> 150
    else -> 90
}

fun friendly(code: String): String = when {
    code.contains("room_not_found") -> "Room not found. Check the code."
    code.contains("room_full") -> "That room is full."
    code.contains("game_in_progress") -> "That game already started."
    code.contains("kicked") -> "You were removed from that room."
    code.contains("rate_limited") -> "Slow down a little, then try again."
    code.contains("need_two_players") -> "You need at least 2 players."
    code.contains("no_images") -> "No inspiration images available yet."
    code.contains("drawing_empty") -> "That drawing looks empty."
    code.contains("time_up") -> "Time's up!"
    code.contains("duplicate key") || code.contains("profiles_username") -> "That username is taken."
    code.contains("Invalid login") -> "Wrong email or password."
    code.contains("already registered") -> "That email already has an account."
    code.contains("host_only") -> "Only the host can do that."
    code.contains("Password should") -> "Password must be at least 6 characters."
    else -> code.take(90)
}
