package com.saucyfy.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant

@Serializable
data class CallRow(val id: String, val caller: String, val callee: String, val kind: String, val status: String)

@Serializable
data class SignalRow(
    val id: String,
    @SerialName("call_id") val callId: String,
    val sender: String,
    val kind: String,
    val payload: String
)

/** Calls + WebRTC handshake messages. The database deletes everything again by itself. */
class CallApi(private val http: Http, private val store: SessionStore) {
    private val base = Cfg.supabaseUrl
    private val jsonMt = "application/json".toMediaType()

    fun myId(): String? = store.get()?.userId

    private suspend fun token(): String {
        var s = store.get() ?: throw AuthExpired()
        if (s.expiresAt - 60 < System.currentTimeMillis() / 1000) {
            val payload = buildJsonObject { put("refresh_token", s.refreshToken) }.toString()
            val (code, resp) = http.call(
                Request.Builder().url("$base/auth/v1/token?grant_type=refresh_token")
                    .header("apikey", Cfg.anonKey)
                    .post(payload.toRequestBody(jsonMt))
                    .build()
            )
            if (code !in 200..299) {
                if (code in 400..403) throw AuthExpired() else throw IOException("Auth refresh failed ($code)")
            }
            val o = JSON.parseToJsonElement(resp).jsonObject
            s = s.copy(
                accessToken = o.str("access_token") ?: throw AuthExpired(),
                refreshToken = o.str("refresh_token") ?: s.refreshToken,
                expiresAt = System.currentTimeMillis() / 1000 + (o.str("expires_in")?.toLongOrNull() ?: 3600L)
            )
            store.save(s)
        }
        return s.accessToken
    }

    private suspend fun rest(path: String, build: (Request.Builder) -> Request.Builder = { it }): Pair<Int, String> {
        val t = token()
        val b = Request.Builder().url("$base/rest/v1/$path")
            .header("apikey", Cfg.anonKey)
            .header("Authorization", "Bearer $t")
        return http.call(build(b).build())
    }

    private fun check(code: Int, body: String) {
        if (code !in 200..299) {
            val msg = runCatching { JSON.parseToJsonElement(body).jsonObject.str("message") }.getOrNull()
            throw IOException(msg ?: "Request failed ($code)")
        }
    }

    private fun calls(body: String): List<CallRow> = JSON.decodeFromString(ListSerializer(CallRow.serializer()), body)

    /** Calls to me that are still ringing (younger than a minute). */
    suspend fun pendingIncoming(): List<CallRow> {
        val me = myId() ?: return emptyList()
        val since = Instant.now().minusSeconds(60).toString()
        val (c, b) = rest("calls?select=*&callee=eq.$me&status=eq.ringing&created_at=gt.$since&order=created_at.desc")
        check(c, b)
        return calls(b)
    }

    suspend fun getCall(id: String): CallRow? {
        val (c, b) = rest("calls?select=*&id=eq.$id&limit=1")
        check(c, b)
        return calls(b).firstOrNull()
    }

    suspend fun startCall(calleeId: String, kind: String): CallRow {
        val payload = buildJsonObject {
            put("callee", calleeId)
            put("kind", kind)
        }.toString()
        val (c, b) = rest("calls") { it.header("Prefer", "return=representation").post(payload.toRequestBody(jsonMt)) }
        check(c, b)
        return calls(b).first()
    }

    suspend fun setStatus(id: String, status: String) {
        val payload = buildJsonObject { put("status", status) }.toString()
        val (c, b) = rest("calls?id=eq.$id") { it.header("Prefer", "return=minimal").patch(payload.toRequestBody(jsonMt)) }
        check(c, b)
    }

    suspend fun sendSignal(callId: String, kind: String, data: String) {
        val payload = buildJsonObject {
            put("call_id", callId)
            put("kind", kind)
            put("payload", data)
        }.toString()
        val (c, b) = rest("call_signals") { it.header("Prefer", "return=minimal").post(payload.toRequestBody(jsonMt)) }
        check(c, b)
    }

    suspend fun fetchSignals(callId: String, me: String): List<SignalRow> {
        val (c, b) = rest("call_signals?select=*&call_id=eq.$callId&sender=neq.$me&order=created_at.asc")
        check(c, b)
        return JSON.decodeFromString(ListSerializer(SignalRow.serializer()), b)
    }

    suspend fun deleteSignals(ids: List<String>) {
        if (ids.isEmpty()) return
        val (c, b) = rest("call_signals?id=in.(${ids.joinToString(",")})") { it.delete() }
        check(c, b)
    }

    suspend fun profile(id: String): Profile? {
        val (c, b) = rest("profiles?select=id,username,display_name,avatar_url&id=eq.$id&limit=1")
        check(c, b)
        return JSON.decodeFromString(ListSerializer(Profile.serializer()), b).firstOrNull()
    }
}
