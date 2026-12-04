package com.saucyfy.app

import android.content.Context
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.webkit.WebView
import com.saucyfy.app.data.CallApi
import com.saucyfy.app.data.Http
import com.saucyfy.app.data.Profile
import com.saucyfy.app.data.SessionStore
import com.saucyfy.app.data.shownName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Call brain, shared by the app screen and the background service.
 * Idle: checks for ringing calls. In a call: exchanges the WebRTC handshake through Supabase and
 * watches the call status. Nothing is stored afterwards (the database removes it).
 */
object CallCenter {
    data class Info(val callId: String, val peerId: String, val name: String, val avatar: String?, val video: Boolean)

    data class State(
        val incoming: Info? = null,
        val active: Info? = null,
        val outgoing: Boolean = false,
        val phase: String = "",
        val mediaReady: Boolean = false,
        val muted: Boolean = false,
        val camOff: Boolean = false,
        val speaker: Boolean = false,
        val acceptRequested: String? = null,
        val endReason: String? = null
    )

    // Google's public STUN, plus a free public TURN relay for phones behind strict networks.
    private const val ICE_JSON =
        """[{"urls":["stun:stun.l.google.com:19302","stun:stun1.l.google.com:19302"]},{"urls":["turn:openrelay.metered.ca:80","turn:openrelay.metered.ca:443","turn:openrelay.metered.ca:443?transport=tcp"],"username":"openrelayproject","credential":"openrelayproject"}]"""

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var app: Context? = null
    private var api: CallApi? = null
    private var listenJob: Job? = null
    private var pumpJob: Job? = null
    private var ringTimeout: Job? = null
    private var web: CallWebView? = null
    private var ringtone: Ringtone? = null
    private val handled = HashSet<String>()
    private val profiles = HashMap<String, Profile>()

    @Volatile
    var appVisible = false

    @Volatile
    var serviceRunning = false

    fun init(ctx: Context) {
        if (app != null) return
        val a = ctx.applicationContext
        app = a
        api = CallApi(Http(null), SessionStore(a))
    }

    fun webView(): WebView? = web?.webView

    fun clearEnd() {
        _state.update { it.copy(endReason = null) }
    }

    fun setVisible(v: Boolean) {
        appVisible = v
        if (!v && !serviceRunning && _state.value.active == null) stopListening()
    }

    /** Sign-out: forget everything. */
    fun reset() {
        stopListening()
        endLocal(null, notifyPeer = true)
        clearIncoming()
    }

    // ---------------- incoming ----------------
    fun startListening() {
        if (listenJob?.isActive == true) return
        listenJob = scope.launch {
            while (true) {
                try {
                    pollIncoming()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // offline: try again next round
                }
                delay(if (_state.value.incoming != null) 2000L else 4000L)
            }
        }
    }

    fun stopListening() {
        listenJob?.cancel()
        listenJob = null
    }

    private suspend fun pollIncoming() {
        val a = api ?: return
        val ctx = app ?: return
        if (a.myId() == null) return
        val st = _state.value
        if (st.active != null) return
        val ringing = st.incoming
        if (ringing != null) {
            val c = a.getCall(ringing.callId)
            if (c == null || c.status != "ringing") clearIncoming()
            return
        }
        val call = a.pendingIncoming().firstOrNull { it.id !in handled } ?: return
        handled += call.id
        val p = profiles[call.caller] ?: a.profile(call.caller)?.also { profiles[call.caller] = it }
        val info = Info(call.id, call.caller, p?.shownName ?: "Someone", p?.avatarUrl, call.kind == "video")
        _state.update { it.copy(incoming = info) }
        if (appVisible) startRinging() else CallNotifications.showIncoming(ctx, info)
    }

    private fun clearIncoming() {
        stopRinging()
        app?.let { CallNotifications.cancelIncoming(it) }
        _state.update { it.copy(incoming = null) }
    }

    /** Asked by the notification's Accept button; the screen finishes the job once permissions are granted. */
    fun requestAccept(callId: String) {
        _state.update { it.copy(acceptRequested = callId) }
    }

    fun acceptIncoming() {
        val info = _state.value.incoming ?: return
        val a = api ?: return
        stopRinging()
        app?.let { CallNotifications.cancelIncoming(it) }
        _state.update {
            it.copy(
                incoming = null, active = info, outgoing = false, phase = "Connecting...",
                muted = false, camOff = false, acceptRequested = null, endReason = null
            )
        }
        scope.launch {
            try {
                a.setStatus(info.callId, "accepted")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                endLocal("Couldn't answer: ${e.message}", notifyPeer = false)
                return@launch
            }
            beginMedia(info, caller = false)
        }
    }

    fun declineIncoming() {
        val info = _state.value.incoming ?: return
        clearIncoming()
        _state.update { it.copy(acceptRequested = null) }
        scope.launch { runCatching { api?.setStatus(info.callId, "declined") } }
    }

    fun declineById(callId: String) {
        if (_state.value.incoming?.callId == callId) {
            declineIncoming()
        } else {
            app?.let { CallNotifications.cancelIncoming(it) }
            scope.launch { runCatching { api?.setStatus(callId, "declined") } }
        }
    }

    // ---------------- outgoing ----------------
    fun startOutgoing(peerId: String, name: String, avatar: String?, video: Boolean) {
        val a = api ?: return
        val st = _state.value
        if (st.active != null || st.incoming != null) return
        _state.update {
            it.copy(
                active = Info("", peerId, name, avatar, video), outgoing = true, phase = "Calling...",
                mediaReady = false, muted = false, camOff = false, endReason = null
            )
        }
        scope.launch {
            try {
                val row = a.startCall(peerId, if (video) "video" else "audio")
                handled += row.id
                val info = Info(row.id, peerId, name, avatar, video)
                _state.update { it.copy(active = info) }
                beginMedia(info, caller = true)
                ringTimeout?.cancel()
                ringTimeout = launch {
                    delay(45_000)
                    if (_state.value.phase == "Calling...") {
                        runCatching { a.setStatus(row.id, "missed") }
                        endLocal("No answer", notifyPeer = false)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                endLocal(e.message ?: "Couldn't start the call", notifyPeer = false)
            }
        }
    }

    // ---------------- media + handshake ----------------
    private fun beginMedia(info: Info, caller: Boolean) {
        val ctx = app ?: return
        setAudio(true, info.video)
        val w = CallWebView(ctx, object : CallWebView.Events {
            override fun onSignal(kind: String, payload: String) {
                scope.launch { runCatching { api?.sendSignal(info.callId, kind, payload) } }
            }

            override fun onState(state: String) {
                scope.launch { onRtcState(state) }
            }
        })
        web = w
        _state.update { it.copy(mediaReady = true) }
        w.start(if (caller) "caller" else "callee", info.video, ICE_JSON)
        pumpJob?.cancel()
        pumpJob = scope.launch { pump(info) }
    }

    private fun onRtcState(s: String) {
        if (_state.value.active == null) return
        when {
            s == "connected" -> {
                ringTimeout?.cancel()
                _state.update { it.copy(phase = "Connected") }
            }
            s == "connecting" -> if (_state.value.phase != "Calling..." && _state.value.phase != "Connected") {
                _state.update { it.copy(phase = "Connecting...") }
            }
            s == "disconnected" -> _state.update { it.copy(phase = "Reconnecting...") }
            s == "failed" -> endLocal("Couldn't connect the call. Try again.")
            s.startsWith("media-error") -> endLocal("Allow microphone / camera access for Elog")
        }
    }

    private suspend fun pump(info: Info) {
        val a = api ?: return
        val me = a.myId() ?: return
        var tick = 0
        while (true) {
            try {
                val sigs = a.fetchSignals(info.callId, me)
                if (sigs.isNotEmpty()) {
                    sigs.forEach { web?.deliver(it.kind, it.payload) }
                    a.deleteSignals(sigs.map { it.id })
                }
                if (tick % 3 == 0) {
                    val c = a.getCall(info.callId)
                    if (c == null || c.status == "ended" || c.status == "declined" || c.status == "missed") {
                        val why = when (c?.status) {
                            "declined" -> "Call declined"
                            "missed" -> "Missed call"
                            else -> "Call ended"
                        }
                        endLocal(why, notifyPeer = false)
                        return
                    }
                    if (c.status == "accepted" && _state.value.phase == "Calling...") {
                        _state.update { it.copy(phase = "Connecting...") }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // network blip, keep going
            }
            tick++
            delay(700)
        }
    }

    fun hangUp() {
        endLocal("Call ended")
    }

    private fun endLocal(reason: String?, notifyPeer: Boolean = true) {
        val info = _state.value.active
        pumpJob?.cancel()
        ringTimeout?.cancel()
        web?.release()
        web = null
        setAudio(false, false)
        if (info != null && info.callId.isNotEmpty() && notifyPeer) {
            scope.launch { runCatching { api?.setStatus(info.callId, "ended") } }
        }
        _state.update {
            it.copy(active = null, outgoing = false, phase = "", mediaReady = false, endReason = reason)
        }
        if (!appVisible && !serviceRunning) stopListening()
    }

    // ---------------- controls ----------------
    fun setMuted(m: Boolean) {
        web?.setMuted(m)
        _state.update { it.copy(muted = m) }
    }

    fun setCamOff(off: Boolean) {
        web?.setCam(!off)
        _state.update { it.copy(camOff = off) }
    }

    fun flip() {
        web?.flip()
    }

    fun setSpeaker(on: Boolean) {
        val ctx = app ?: return
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = on
        _state.update { it.copy(speaker = on) }
    }

    private fun setAudio(on: Boolean, speaker: Boolean) {
        val ctx = app ?: return
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (on) {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = speaker
            _state.update { it.copy(speaker = speaker) }
        } else {
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
            am.mode = AudioManager.MODE_NORMAL
        }
    }

    // ---------------- ringing (while the app is open) ----------------
    private fun startRinging() {
        val ctx = app ?: return
        if (ringtone?.isPlaying == true) return
        val r = RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
        if (r != null) {
            if (Build.VERSION.SDK_INT >= 28) r.isLooping = true
            r.play()
            ringtone = r
        }
        @Suppress("DEPRECATION")
        val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 800), 0))
    }

    private fun stopRinging() {
        ringtone?.stop()
        ringtone = null
        val ctx = app ?: return
        @Suppress("DEPRECATION")
        (ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.cancel()
    }
}
