package com.saucyfy.app

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

/**
 * One call = one WebView running WebRTC (the phone's built-in Chromium engine).
 * Handshake messages go in and out through [Events]; the page does the audio / video.
 */
class CallWebView(ctx: Context, private val events: Events) {
    interface Events {
        fun onSignal(kind: String, payload: String)
        fun onState(state: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private var loaded = false
    private val queue = ArrayList<String>()
    private val bridge = Bridge(events)

    @SuppressLint("SetJavaScriptEnabled")
    val webView: WebView = WebView(ctx).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        setBackgroundColor(0xFF000000.toInt())
        webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request != null) {
                    request.grant(request.resources)
                }
            }
        }
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                loaded = true
                if (view != null) {
                    for (code in queue) view.evaluateJavascript(code, null)
                }
                queue.clear()
            }
        }
        addJavascriptInterface(bridge, "Android")
        loadDataWithBaseURL("https://elog.call/", HTML, "text/html", "utf-8", null)
    }

    /** Public on purpose: WebView reaches @JavascriptInterface methods by reflection. */
    class Bridge(private val events: Events) {
        @JavascriptInterface
        fun signal(kind: String, payload: String) {
            events.onSignal(kind, payload)
        }

        @JavascriptInterface
        fun state(s: String) {
            events.onState(s)
        }
    }

    private fun js(code: String) {
        main.post {
            if (loaded) webView.evaluateJavascript(code, null) else queue.add(code)
        }
    }

    private fun q(s: String): String = JSONObject.quote(s)

    fun start(role: String, video: Boolean, ice: String) {
        js("start(" + q(role) + ", " + video + ", " + q(ice) + ")")
    }

    fun deliver(kind: String, payload: String) {
        js("onSignal(" + q(kind) + ", " + q(payload) + ")")
    }

    fun setMuted(m: Boolean) {
        js("setMuted(" + m + ")")
    }

    fun setCam(on: Boolean) {
        js("setCam(" + on + ")")
    }

    fun flip() {
        js("flip()")
    }

    fun release() {
        js("stopAll()")
        main.postDelayed({
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
        }, 400)
    }

    companion object {
        private const val HTML = """
<!DOCTYPE html><html><head>
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>
html,body{margin:0;height:100%;background:#000;overflow:hidden}
#remote{position:absolute;left:0;top:0;width:100%;height:100%;object-fit:cover;background:#000}
#local{position:absolute;right:12px;top:12px;width:30%;max-width:140px;aspect-ratio:3/4;object-fit:cover;border-radius:14px;background:#222;transform:scaleX(-1);z-index:2}
</style></head><body>
<video id="remote" autoplay playsinline></video>
<video id="local" autoplay playsinline muted></video>
<script>
var pc = null, local = null, role = '', wantVideo = false, haveRemote = false, facing = 'user';
var queuedIce = [], pending = [];
function send(kind, data) { Android.signal(kind, JSON.stringify(data)); }
function flushIce() {
  queuedIce.forEach(function (c) { pc.addIceCandidate(c).catch(function () {}); });
  queuedIce = [];
}
async function handle(kind, data) {
  try {
    if (kind === 'offer') {
      await pc.setRemoteDescription(data); haveRemote = true;
      var ans = await pc.createAnswer(); await pc.setLocalDescription(ans);
      send('answer', pc.localDescription.toJSON()); flushIce();
    } else if (kind === 'answer') {
      await pc.setRemoteDescription(data); haveRemote = true; flushIce();
    } else if (kind === 'ice') {
      if (haveRemote) { await pc.addIceCandidate(data); } else { queuedIce.push(data); }
    }
  } catch (e) { Android.state('error:' + e.name); }
}
function onSignal(kind, payload) {
  var d = JSON.parse(payload);
  if (!pc) { pending.push([kind, d]); } else { handle(kind, d); }
}
async function start(r, video, iceJson) {
  role = r; wantVideo = video;
  try {
    local = await navigator.mediaDevices.getUserMedia({
      audio: { echoCancellation: true, noiseSuppression: true },
      video: video ? { facingMode: facing, width: { ideal: 640 }, height: { ideal: 480 } } : false
    });
  } catch (e) { Android.state('media-error:' + e.name); return; }
  document.getElementById('local').srcObject = local;
  if (!video) { document.getElementById('local').style.display = 'none'; }
  pc = new RTCPeerConnection({ iceServers: JSON.parse(iceJson) });
  local.getTracks().forEach(function (t) { pc.addTrack(t, local); });
  pc.ontrack = function (e) { document.getElementById('remote').srcObject = e.streams[0]; };
  pc.onicecandidate = function (e) { if (e.candidate) { send('ice', e.candidate.toJSON()); } };
  pc.onconnectionstatechange = function () { Android.state(pc.connectionState); };
  pending.splice(0).forEach(function (x) { handle(x[0], x[1]); });
  if (role === 'caller') {
    var offer = await pc.createOffer(); await pc.setLocalDescription(offer);
    send('offer', pc.localDescription.toJSON());
  }
}
function setMuted(m) { if (local) { local.getAudioTracks().forEach(function (t) { t.enabled = !m; }); } }
function setCam(on) { if (local) { local.getVideoTracks().forEach(function (t) { t.enabled = on; }); } }
async function flip() {
  if (!local || !wantVideo || !pc) { return; }
  facing = (facing === 'user') ? 'environment' : 'user';
  try {
    var s = await navigator.mediaDevices.getUserMedia({ video: { facingMode: facing } });
    var nt = s.getVideoTracks()[0];
    var sender = pc.getSenders().find(function (x) { return x.track && x.track.kind === 'video'; });
    if (sender) { await sender.replaceTrack(nt); }
    local.getVideoTracks().forEach(function (t) { t.stop(); local.removeTrack(t); });
    local.addTrack(nt);
    document.getElementById('local').srcObject = local;
  } catch (e) {}
}
function stopAll() {
  try { if (pc) { pc.close(); } } catch (e) {}
  if (local) { local.getTracks().forEach(function (t) { t.stop(); }); }
}
</script></body></html>
"""
    }
}
