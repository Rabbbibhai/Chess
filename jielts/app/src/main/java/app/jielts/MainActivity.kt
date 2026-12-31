package app.jielts

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.webkit.*
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.util.Locale

class MainActivity : Activity() {
  private lateinit var tts: TextToSpeech
  private lateinit var web: WebView
  private var sr: SpeechRecognizer? = null
  private var listening = false
  private var active = false
  private var partial = ""
  private val ui = Handler(Looper.getMainLooper())
  private val timeout = Runnable { finishSpeech("") }

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) tts.language = Locale.UK }
    web = WebView(this)
    val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
    web.settings.javaScriptEnabled = true
    web.settings.domStorageEnabled = true
    web.webViewClient = object : WebViewClient() {
      override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest) = loader.shouldInterceptRequest(r.url)
    }
    web.addJavascriptInterface(object {
      @JavascriptInterface fun speak(s: String) {
        tts.setSpeechRate(0.9f)
        s.split("\n").forEachIndexed { i, line -> tts.speak(line, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "l$i") }
      }
      @JavascriptInterface fun stop() { tts.stop() }
      @JavascriptInterface fun listen() { ui.post { startSpeech() } }
      @JavascriptInterface fun done() { ui.post { if (active) { listening = false; sr?.stopListening(); ui.postDelayed(timeout, 2500) } } }
      @JavascriptInterface fun cancel() { ui.post { active = false; listening = false; ui.removeCallbacksAndMessages(null); sr?.cancel() } }
    }, "Native")
    setContentView(web)
    web.loadUrl("https://appassets.androidplatform.net/assets/index.html")
  }

  private fun js(code: String) = web.evaluateJavascript(code, null)
  private fun heard(s: String) { if (s.isNotBlank()) js("heard(${JSONObject.quote(s)})"); partial = "" }

  private fun finishSpeech(error: String) {
    if (!active) return
    active = false; listening = false
    ui.removeCallbacksAndMessages(null)
    heard(partial)
    sr?.cancel()
    js("spoken(${JSONObject.quote(error)})")
  }

  private fun startSpeech() {
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
    }
    active = true; listening = true; partial = ""
    if (!SpeechRecognizer.isRecognitionAvailable(this)) return finishSpeech("Speech recognition is not available on this phone.")
    sr?.destroy()
    sr = SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(listener) }
    hear()
  }

  private fun hear() {
    sr?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
      .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-GB")
      .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
  }

  private fun again() { if (listening) ui.postDelayed({ if (listening) hear() }, 250) else finishSpeech("") }
  private fun first(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""

  private val listener = object : RecognitionListener {
    override fun onResults(r: Bundle?) { if (!active) return; heard(first(r).ifBlank { partial }); again() }
    override fun onPartialResults(r: Bundle?) { val s = first(r); if (s.isNotBlank()) partial = s }
    override fun onError(e: Int) {
      if (!active) return
      heard(partial)
      if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT || !listening) again()
      else finishSpeech("Speech recognition error $e. Check your internet and microphone.")
    }
    override fun onReadyForSpeech(p: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(v: Float) {}
    override fun onBufferReceived(b: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onEvent(t: Int, p: Bundle?) {}
  }

  override fun onRequestPermissionsResult(c: Int, p: Array<out String>, g: IntArray) {
    if (g.firstOrNull() == PackageManager.PERMISSION_GRANTED) startSpeech()
    else js("spoken('Microphone permission is needed.')")
  }

  override fun onDestroy() { sr?.destroy(); tts.shutdown(); super.onDestroy() }
}
