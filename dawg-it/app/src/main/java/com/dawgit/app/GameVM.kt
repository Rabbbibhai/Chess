package com.dawgit.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

enum class Route { Splash, Login, Home, Create, Join, Leaderboard, Profile, Friends, Settings, Admin }

class GameVM(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("dawg_ui", 0)

    var nav by mutableStateOf(listOf(Route.Splash))
        private set
    val route: Route get() = nav.last()

    var room by mutableStateOf<GState?>(null)
        private set
    var offsetMs = 0L
    var toast by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var prof by mutableStateOf<Prof?>(null)
    var stats by mutableStateOf<Stats?>(null)
    var lb by mutableStateOf<List<LbRow>>(emptyList())
    var friends by mutableStateOf<List<Friend>>(emptyList())
    var images by mutableStateOf<List<Img>>(emptyList())
    var themeMode by mutableIntStateOf(prefs.getInt("theme", 0))

    @set:JvmName("assignNotif")
    var notif by mutableStateOf(prefs.getBoolean("notif", true))

    @set:JvmName("assignSaver")
    var saver by mutableStateOf(prefs.getBoolean("saver", false))

    var confirmLeave by mutableStateOf(false)
    var submitting by mutableStateOf(false)

    private var poller: Job? = null

    init {
        Notifier.init(app)
        boot()
    }

    // ---------- navigation ----------
    fun go(r: Route) {
        if (route != r) nav = nav + r
    }

    fun back() {
        if (nav.size > 1) nav = nav.dropLast(1)
    }

    private fun reset(r: Route) {
        nav = listOf(r)
    }

    // ---------- helpers ----------
    private suspend fun <T> io(f: () -> T): T = withContext(Dispatchers.IO) { f() }

    private fun call(showBusy: Boolean = true, quiet: Boolean = false, f: suspend () -> Unit) {
        viewModelScope.launch {
            if (showBusy) busy = true
            try {
                f()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError) {
                if (!quiet) toast = friendly(e.code)
            } catch (e: java.io.IOException) {
                if (!quiet) toast = "No connection. Check your internet."
            } catch (e: Exception) {
                if (!quiet) toast = "Something went wrong."
            }
            if (showBusy) busy = false
        }
    }

    // ---------- boot / auth ----------
    private fun refreshIfExpired() {
        try {
            if (System.currentTimeMillis() > Api.expiresAt) {
                Api.refreshSession()
            }
        } catch (e: Exception) {
            // offline: keep the stored session and try again later
        }
    }

    private fun boot() {
        viewModelScope.launch {
            delay(700)
            if (!Api.signedIn) {
                reset(Route.Login)
                return@launch
            }
            io { refreshIfExpired() }
            if (!Api.signedIn) {
                reset(Route.Login)
                return@launch
            }
            afterLogin()
        }
    }

    private suspend fun afterLogin() {
        try {
            loadProfileNow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // profile will be retried from the Home screen
        }
        val saved = prefs.getString("room", "") ?: ""
        if (saved.isNotEmpty()) {
            try {
                applyState(io { JSONObject(Api.rpc("dg_state", JSONObject().put("p_code", saved))) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                prefs.edit().remove("room").apply()
            }
        }
        reset(Route.Home)
        startPolling()
    }

    fun guest() = call {
        io { Api.guest() }
        afterLogin()
    }

    fun signIn(mail: String, pw: String) = call {
        io { Api.signIn(mail.trim(), pw) }
        afterLogin()
    }

    fun signUp(mail: String, pw: String) = call {
        val ok = io { Api.signUp(mail.trim(), pw) }
        if (ok) {
            afterLogin()
        } else {
            toast = "Check your email to confirm, then sign in."
        }
    }

    fun link(mail: String, pw: String) = call {
        io { Api.linkAccount(mail.trim(), pw) }
        toast = "Account linked. If asked, confirm your email."
        loadProfileNow()
    }

    fun signOut() = call {
        val c = room?.code
        if (c != null) {
            try {
                io { Api.rpc("dg_leave_room", JSONObject().put("p_code", c)) }
            } catch (e: Exception) {
                // ignore: signing out anyway
            }
        }
        Api.signOutLocal()
        dropRoom(null)
        prof = null
        stats = null
        reset(Route.Login)
    }

    // ---------- polling ----------
    private fun startPolling() {
        if (poller?.isActive == true) return
        poller = viewModelScope.launch {
            while (true) {
                val c = room?.code
                if (c != null) {
                    try {
                        applyState(io { JSONObject(Api.rpc("dg_state", JSONObject().put("p_code", c))) })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ApiError) {
                        if (e.code.contains("not_in_room") || e.code.contains("room_not_found")) {
                            dropRoom("You are no longer in that room.")
                        }
                    } catch (e: Exception) {
                        // transient network error: next tick retries
                    }
                }
                delay(pollDelay())
            }
        }
    }

    private fun pollDelay(): Long {
        val base = if (saver) 3500L else 2000L
        return if (Api.foreground) base else base * 2 + 1000L
    }

    private fun applyState(j: JSONObject) {
        val parsed = parseState(j)
        val s = parsed.first
        offsetMs = parsed.second
        val old = room
        if (old == null || old != s) room = s
        prefs.edit().putString("room", s.code).apply()
        if (notif && old != null && !Api.foreground && (old.status != s.status || old.roundNo != s.roundNo)) {
            when (s.status) {
                "drawing" -> Notifier.show(app, "DAWG IT", "Round ${s.roundNo} is starting - go draw!")
                "voting" -> Notifier.show(app, "DAWG IT", "Voting has begun!")
                "results" -> Notifier.show(app, "DAWG IT", "Results are in!")
                else -> {}
            }
        }
    }

    private fun dropRoom(msg: String?) {
        room = null
        prefs.edit().remove("room").apply()
        if (msg != null) toast = msg
    }

    // ---------- room actions ----------
    private fun roomCall(fn: String, args: JSONObject) {
        call {
            applyState(io { JSONObject(Api.rpc(fn, args)) })
        }
    }

    fun createRoom(c: RoomCfg) = call {
        val a = JSONObject().put("p_mode", c.mode).put("p_max_players", c.maxP).put("p_total_rounds", c.rounds)
        if (c.mode == "custom" || c.mode == "quick" || c.mode == "normal") a.put("p_draw_seconds", c.secs)
        applyState(io { JSONObject(Api.rpc("dg_create_room", a)) })
        reset(Route.Home)
        startPolling()
    }

    fun joinRoom(code: String) = call {
        applyState(io { JSONObject(Api.rpc("dg_join_room", JSONObject().put("p_code", code))) })
        reset(Route.Home)
        startPolling()
    }

    fun leave() = call {
        val c = room?.code
        if (c != null) {
            io { Api.rpc("dg_leave_room", JSONObject().put("p_code", c)) }
        }
        dropRoom(null)
    }

    fun kick(userId: String) {
        val code = room?.code ?: return
        roomCall("dg_kick", JSONObject().put("p_code", code).put("p_user", userId))
    }

    fun saveSettings(c: RoomCfg) {
        val code = room?.code ?: return
        roomCall(
            "dg_update_settings",
            JSONObject().put("p_code", code).put("p_mode", c.mode).put("p_draw_seconds", c.secs)
                .put("p_max_players", c.maxP).put("p_total_rounds", c.rounds)
        )
    }

    fun startGame() {
        val code = room?.code ?: return
        roomCall("dg_start_game", JSONObject().put("p_code", code))
    }

    fun nextRound() {
        val code = room?.code ?: return
        roomCall("dg_next_round", JSONObject().put("p_code", code))
    }

    fun resetRoom() {
        val code = room?.code ?: return
        roomCall("dg_reset_room", JSONObject().put("p_code", code))
    }

    fun submitVotes(r: Map<String, Int>) {
        val code = room?.code ?: return
        val arr = JSONArray()
        for ((k, v) in r) arr.put(JSONObject().put("drawing_id", k).put("rating", v))
        roomCall("dg_submit_votes", JSONObject().put("p_code", code).put("p_ratings", arr))
    }

    fun submitDrawing(webp: ByteArray) {
        if (submitting) return
        val code = room?.code ?: return
        submitting = true
        viewModelScope.launch {
            var done = false
            var attempt = 0
            while (!done && attempt < 4) {
                attempt++
                try {
                    val j = io {
                        val b = JSONObject(Api.rpc("dg_begin_upload", JSONObject().put("p_code", code)))
                        Api.upload("dg-drawings", b.getString("path"), webp, "image/webp", false)
                        JSONObject(Api.rpc("dg_submit_drawing", JSONObject().put("p_drawing_id", b.getString("drawing_id"))))
                    }
                    applyState(j)
                    done = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiError) {
                    if (e.code.contains("already_submitted")) {
                        done = true
                    } else if (listOf("drawing_empty", "time_up", "not_drawing", "no_drawing").any { e.code.contains(it) }) {
                        toast = friendly(e.code)
                        attempt = 99
                    } else {
                        delay(1200)
                    }
                } catch (e: Exception) {
                    delay(1200)
                }
            }
            if (!done && attempt == 4) toast = "Upload failed. Tap Submit to retry."
            if (done) clearDrafts(app)
            submitting = false
        }
    }

    // ---------- profile ----------
    private suspend fun loadProfileNow() {
        val p = io { JSONArray(Api.rest("GET", "profiles?id=eq.${Api.uid}&select=username,display_name,avatar_url,is_admin")) }
        if (p.length() > 0) {
            val o = p.getJSONObject(0)
            prof = Prof(o.s("username") ?: "player", o.s("display_name"), o.s("avatar_url"), o.optBoolean("is_admin", false))
        }
        val st = io { JSONObject(Api.rpc("dg_my_stats")) }
        stats = Stats(
            st.optInt("games_played"), st.optInt("wins"), st.optInt("total_points"), st.optInt("best_score"),
            st.getJSONArray("history").mapObjs { Hist(it.getString("room_code"), it.optInt("placement"), it.optInt("players"), it.optInt("points")) }
        )
    }

    fun loadProfile() = call(false, true) { loadProfileNow() }

    fun updateUsername(name: String) = call {
        val n = name.trim().lowercase()
        if (!Regex("^[a-z0-9_]{3,20}$").matches(n)) {
            toast = "3-20 letters, numbers or _"
            return@call
        }
        io { Api.rest("PATCH", "profiles?id=eq.${Api.uid}", JSONObject().put("username", n)) }
        toast = "Username updated"
        loadProfileNow()
    }

    fun setAvatar(url: String) = call {
        io { Api.rest("PATCH", "profiles?id=eq.${Api.uid}", JSONObject().put("avatar_url", url)) }
        loadProfileNow()
    }

    private fun makeAvatarJpeg(uri: Uri): ByteArray {
        val cr = app.contentResolver
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
        val opts = BitmapFactory.Options()
        opts.inSampleSize = sample
        val src = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw ApiError("Could not read that image")
        val side = minOf(src.width, src.height)
        val sq = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val small = Bitmap.createScaledBitmap(sq, 256, 256, true)
        val o = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 82, o)
        return o.toByteArray()
    }

    fun uploadAvatar(uri: Uri) = call {
        val bytes = io { makeAvatarJpeg(uri) }
        io { Api.upload("avatars", "${Api.uid}/avatar.jpg", bytes, "image/jpeg", true) }
        io { Api.rest("PATCH", "profiles?id=eq.${Api.uid}", JSONObject().put("avatar_url", Api.publicAvatarUrl(Api.uid))) }
        loadProfileNow()
    }

    // ---------- leaderboard / friends ----------
    fun loadLb() = call(false, true) {
        val a = io { JSONArray(Api.rpc("dg_leaderboard", JSONObject().put("p_limit", 50))) }
        lb = a.mapObjs {
            LbRow(
                it.optInt("rank"), it.getString("user_id"), it.s("username") ?: "player", it.s("avatar_url"),
                it.optInt("games_played"), it.optInt("wins"), it.optInt("total_points"), it.optInt("best_score")
            )
        }
    }

    fun loadFriends() = call(false, true) {
        val a = io { JSONArray(Api.rpc("dg_friends")) }
        friends = a.mapObjs {
            Friend(
                it.getString("friendship_id"), it.getString("user_id"), it.s("username") ?: "player", it.s("avatar_url"),
                it.getString("relation"), it.optBoolean("online"), it.s("room_code")
            )
        }
    }

    fun addFriend(username: String) = call {
        val u = username.trim().lowercase().removePrefix("@")
        if (!Regex("^[a-z0-9_]{3,20}$").matches(u)) {
            toast = "No player with that username."
            return@call
        }
        val a = io { JSONArray(Api.rest("GET", "profiles?username=eq.$u&select=id")) }
        if (a.length() == 0) {
            toast = "No player with that username."
            return@call
        }
        val id = a.getJSONObject(0).getString("id")
        if (id == Api.uid) {
            toast = "That's you!"
            return@call
        }
        io { Api.rest("POST", "friendships", JSONObject().put("addressee", id)) }
        toast = "Friend request sent"
        loadFriends()
    }

    fun acceptFriend(fid: String) = call {
        io { Api.rest("PATCH", "friendships?id=eq.$fid", JSONObject().put("status", "accepted")) }
        loadFriends()
    }

    fun removeFriend(fid: String) = call {
        io { Api.rest("DELETE", "friendships?id=eq.$fid") }
        loadFriends()
    }

    fun ping() = call(false, true) {
        io { Api.rpc("dg_ping") }
    }

    // ---------- admin: inspiration images ----------
    fun loadImages() = call(false, true) {
        val a = io { JSONArray(Api.rest("GET", "dg_images?select=id,url,category,description,active&order=created_at.desc&limit=100")) }
        images = a.mapObjs { Img(it.getString("id"), it.getString("url"), it.getString("category"), it.s("description"), it.optBoolean("active", true)) }
    }

    fun addImage(url: String, category: String, desc: String) = call {
        val body = JSONObject().put("url", url.trim()).put("category", category.trim().ifEmpty { "funny" }).put("created_by", Api.uid)
        if (desc.isNotBlank()) body.put("description", desc.trim())
        io { Api.rest("POST", "dg_images", body) }
        toast = "Image added"
        loadImages()
    }

    fun toggleImage(i: Img) = call {
        io { Api.rest("PATCH", "dg_images?id=eq.${i.id}", JSONObject().put("active", !i.active)) }
        loadImages()
    }

    fun deleteImage(i: Img) = call {
        io { Api.rest("DELETE", "dg_images?id=eq.${i.id}") }
        loadImages()
    }

    // ---------- settings ----------
    fun setTheme(m: Int) {
        themeMode = m
        prefs.edit().putInt("theme", m).apply()
    }

    fun setNotif(b: Boolean) {
        notif = b
        prefs.edit().putBoolean("notif", b).apply()
    }

    fun setSaver(b: Boolean) {
        saver = b
        prefs.edit().putBoolean("saver", b).apply()
    }
}
