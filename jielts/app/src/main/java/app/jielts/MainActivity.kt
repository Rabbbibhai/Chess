package app.jielts

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.webkit.*
import androidx.webkit.WebViewAssetLoader
import java.util.Locale

class MainActivity : Activity() {
  private lateinit var tts: TextToSpeech
  private var pending: PermissionRequest? = null

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) tts.language = Locale.UK }
    val web = WebView(this)
    val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
    web.settings.javaScriptEnabled = true
    web.settings.domStorageEnabled = true
    web.webViewClient = object : WebViewClient() {
      override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest) = loader.shouldInterceptRequest(r.url)
    }
    web.webChromeClient = object : WebChromeClient() {
      override fun onPermissionRequest(r: PermissionRequest) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) r.grant(r.resources)
        else { pending = r; requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) }
      }
    }
    web.addJavascriptInterface(object {
      @JavascriptInterface fun speak(s: String) {
        tts.setSpeechRate(0.9f)
        s.split("\n").forEachIndexed { i, line -> tts.speak(line, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "l$i") }
      }
      @JavascriptInterface fun stop() { tts.stop() }
    }, "Native")
    setContentView(web)
    web.loadUrl("https://appassets.androidplatform.net/assets/index.html")
  }

  override fun onRequestPermissionsResult(c: Int, p: Array<out String>, g: IntArray) {
    if (g.firstOrNull() == PackageManager.PERMISSION_GRANTED) pending?.grant(pending!!.resources) else pending?.deny()
    pending = null
  }

  override fun onDestroy() { tts.shutdown(); super.onDestroy() }
}
