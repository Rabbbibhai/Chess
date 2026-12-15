package com.dawgit.app

import android.content.Context
import android.content.SharedPreferences
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ApiError(val code: String) : Exception(code)

/** Thin Supabase client: GoTrue auth, PostgREST (+RPC) and Storage over plain OkHttp. */
object Api {
    private lateinit var prefs: SharedPreferences
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private const val URL = BuildConfig.SUPABASE_URL
    private val JSON = "application/json".toMediaType()

    @Volatile var access = ""
    @Volatile var refresh = ""
    @Volatile var expiresAt = 0L
    @Volatile var foreground = true
    var uid = ""
    var anon = false
    var email = ""

    val signedIn: Boolean get() = access.isNotEmpty() && refresh.isNotEmpty()

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = ctx.applicationContext.getSharedPreferences("dawg_session", 0)
        access = prefs.getString("a", "") ?: ""
        refresh = prefs.getString("r", "") ?: ""
        expiresAt = prefs.getLong("e", 0L)
        uid = prefs.getString("u", "") ?: ""
        anon = prefs.getBoolean("anon", false)
        email = prefs.getString("mail", "") ?: ""
    }

    private fun saveSession(j: JSONObject) {
        access = j.getString("access_token")
        refresh = j.optString("refresh_token", refresh)
        expiresAt = System.currentTimeMillis() + (j.optLong("expires_in", 3600L) - 60L) * 1000L
        val u = j.optJSONObject("user")
        if (u != null) {
            uid = u.getString("id")
            anon = u.optBoolean("is_anonymous", false)
            email = u.optString("email", "")
        }
        prefs.edit().putString("a", access).putString("r", refresh).putLong("e", expiresAt)
            .putString("u", uid).putBoolean("anon", anon).putString("mail", email).apply()
    }

    fun signOutLocal() {
        access = ""; refresh = ""; expiresAt = 0L; uid = ""; anon = false; email = ""
        prefs.edit().clear().apply()
    }

    private fun raw(method: String, url: String, body: RequestBody?, headers: Map<String, String> = emptyMap(), auth: Boolean = true): Pair<Int, ByteArray> {
        val b = Request.Builder().url(url).header("apikey", BuildConfig.SUPABASE_ANON_KEY)
        val token = if (auth && access.isNotEmpty()) access else BuildConfig.SUPABASE_ANON_KEY
        b.header("Authorization", "Bearer $token")
        for ((k, v) in headers) b.header(k, v)
        b.method(method, body)
        client.newCall(b.build()).execute().use { r ->
            return Pair(r.code, r.body?.bytes() ?: ByteArray(0))
        }
    }

    private fun err(code: Int, bytes: ByteArray): ApiError {
        val s = String(bytes)
        val msg = try {
            val j = JSONObject(s)
            j.optString("message", j.optString("msg", j.optString("error_description", j.optString("error", "http_$code"))))
        } catch (e: Exception) {
            "http_$code"
        }
        return ApiError(msg)
    }

    @Synchronized
    fun refreshSession(): Boolean {
        if (refresh.isEmpty()) return false
        val body = JSONObject().put("refresh_token", refresh).toString().toRequestBody(JSON)
        val (c, bytes) = raw("POST", "$URL/auth/v1/token?grant_type=refresh_token", body, auth = false)
        if (c in 200..299) {
            saveSession(JSONObject(String(bytes)))
            return true
        }
        if (c == 400 || c == 401 || c == 403) signOutLocal()
        return false
    }

    private fun ensureFresh() {
        if (refresh.isNotEmpty() && System.currentTimeMillis() > expiresAt) refreshSession()
    }

    private fun authed(method: String, url: String, body: RequestBody?, headers: Map<String, String> = emptyMap()): ByteArray {
        ensureFresh()
        var r = raw(method, url, body, headers)
        if (r.first == 401 && refresh.isNotEmpty() && refreshSession()) r = raw(method, url, body, headers)
        if (r.first !in 200..299) throw err(r.first, r.second)
        return r.second
    }

    // ---- auth ----
    fun guest() {
        val (c, b) = raw("POST", "$URL/auth/v1/signup", "{}".toRequestBody(JSON), auth = false)
        if (c !in 200..299) throw err(c, b)
        saveSession(JSONObject(String(b)))
    }

    /** returns true when signed in immediately (false = email confirmation needed) */
    fun signUp(mail: String, pw: String): Boolean {
        val body = JSONObject().put("email", mail).put("password", pw).toString().toRequestBody(JSON)
        val (c, b) = raw("POST", "$URL/auth/v1/signup", body, auth = false)
        if (c !in 200..299) throw err(c, b)
        val j = JSONObject(String(b))
        return if (j.has("access_token")) { saveSession(j); true } else false
    }

    fun signIn(mail: String, pw: String) {
        val body = JSONObject().put("email", mail).put("password", pw).toString().toRequestBody(JSON)
        val (c, b) = raw("POST", "$URL/auth/v1/token?grant_type=password", body, auth = false)
        if (c !in 200..299) throw err(c, b)
        saveSession(JSONObject(String(b)))
    }

    /** upgrade a guest to a real account; keeps the same user id (and therefore all progress) */
    fun linkAccount(mail: String, pw: String) {
        val body = JSONObject().put("email", mail).put("password", pw).toString().toRequestBody(JSON)
        authed("PUT", "$URL/auth/v1/user", body)
        refreshSession()
    }

    // ---- data ----
    fun rpc(name: String, args: JSONObject = JSONObject()): String =
        String(authed("POST", "$URL/rest/v1/rpc/$name", args.toString().toRequestBody(JSON)))

    fun rest(method: String, path: String, body: JSONObject? = null): String {
        val rb: RequestBody? = when {
            body != null -> body.toString().toRequestBody(JSON)
            method == "GET" || method == "DELETE" -> null
            else -> "{}".toRequestBody(JSON)
        }
        return String(authed(method, "$URL/rest/v1/$path", rb, mapOf("Prefer" to "return=minimal")))
    }

    // ---- storage ----
    fun upload(bucket: String, path: String, bytes: ByteArray, mime: String, upsert: Boolean) {
        ensureFresh()
        val r = raw("POST", "$URL/storage/v1/object/$bucket/$path", bytes.toRequestBody(mime.toMediaType()), mapOf("x-upsert" to upsert.toString()))
        val text = String(r.second)
        if (r.first == 409 || text.contains("Duplicate") || text.contains("already exists")) return
        if (r.first !in 200..299) throw err(r.first, r.second)
    }

    fun drawingUrl(path: String) = "$URL/storage/v1/object/authenticated/dg-drawings/$path"
    fun publicAvatarUrl(userId: String) = "$URL/storage/v1/object/public/avatars/$userId/avatar.jpg?v=${System.currentTimeMillis()}"
}
