package com.resiz.app

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Claude-inspired palette: warm cream, charcoal ink, clay accent
private val Clay = Color(0xFFD97757)
private val ClayDeep = Color(0xFFC15F3C)
private val Cream = Color(0xFFFAF9F5)
private val Oat = Color(0xFFF0EEE6)
private val Ink = Color(0xFF141413)
private val Stone = Color(0xFF6B6A63)
private val Charcoal = Color(0xFF262624)
private val CharcoalUp = Color(0xFF30302E)
private val Chalk = Color(0xFFB8B6AD)

class ReaderVm(app: Application) : AndroidViewModel(app) {
    var session by mutableStateOf<PdfSession?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun open(uri: Uri) {
        viewModelScope.launch {
            loading = true
            error = null
            try {
                val s = PdfSession.open(getApplication(), uri)
                val old = session
                session = s
                old?.close()
            } catch (e: SecurityException) {
                error = "This PDF is password-protected, so Resiz can't open it yet."
            } catch (e: Exception) {
                error = "Couldn't open that file. Is it a valid PDF?"
            } finally {
                loading = false
            }
        }
    }

    fun close() {
        session?.close()
        session = null
    }

    override fun onCleared() {
        session?.close()
    }
}

class MainActivity : ComponentActivity() {
    private val vm: ReaderVm by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        if (savedInstanceState == null) intent?.data?.let { vm.open(it) }
        setContent {
            ResizTheme { ResizApp(vm) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.let { vm.open(it) }
    }
}

@Composable
fun ResizTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) {
        darkColorScheme(
            primary = Clay, onPrimary = Color.White,
            background = Charcoal, onBackground = Cream,
            surface = CharcoalUp, onSurface = Cream,
            error = Color(0xFFE8806A)
        )
    } else {
        lightColorScheme(
            primary = ClayDeep, onPrimary = Color.White,
            background = Cream, onBackground = Ink,
            surface = Oat, onSurface = Ink,
            error = Color(0xFFB3382C)
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun ResizApp(vm: ReaderVm) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.open(uri)
    }
    val s = vm.session
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (s == null) {
            Home(vm.loading, vm.error) { picker.launch(arrayOf("application/pdf")) }
        } else {
            BackHandler { vm.close() }
            Reader(s) { vm.close() }
        }
    }
}

@Composable
private fun muted(): Color = if (isSystemInDarkTheme()) Chalk else Stone

@Composable
fun Burst(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = center
        val len = size.minDimension / 2
        val rays = 12
        for (i in 0 until rays) {
            val a = Math.toRadians(i * 360.0 / rays).toFloat()
            val inner = len * 0.18f
            val outer = len * (if (i % 2 == 0) 1f else 0.72f)
            drawLine(
                Clay,
                Offset(c.x + cos(a) * inner, c.y + sin(a) * inner),
                Offset(c.x + cos(a) * outer, c.y + sin(a) * outer),
                strokeWidth = size.minDimension * 0.06f,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun Home(loading: Boolean, error: String?, onPick: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Burst(Modifier.size(72.dp))
        Spacer(Modifier.height(24.dp))
        Text(
            "Resiz", fontFamily = FontFamily.Serif, fontSize = 48.sp,
            fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Make any PDF fit your phone.", fontFamily = FontFamily.Serif,
            fontSize = 20.sp, color = muted(), textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(40.dp))
        Button(
            onClick = onPick,
            enabled = !loading,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ClayDeep, contentColor = Color.White),
            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 16.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
            } else {
                Text("Choose a PDF", fontSize = 17.sp)
            }
        }
        if (error != null) {
            Spacer(Modifier.height(20.dp))
            Text(error, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(36.dp))
        Text(
            "Everything happens on your phone.\nNothing is uploaded.",
            fontSize = 13.sp, color = muted(), textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun Seg(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val bg = if (selected) ClayDeep else MaterialTheme.colorScheme.surface
    val fg = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(bg).clickable(onClick = onClick).padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = fg, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun Reader(s: PdfSession, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cfg = LocalConfiguration.current
    val density = LocalDensity.current
    val widthPx = with(density) { cfg.screenWidthDp.dp.roundToPx() }
    val ratio = max(cfg.screenHeightDp, cfg.screenWidthDp).toFloat() /
        min(cfg.screenHeightDp, cfg.screenWidthDp).toFloat()

    var mode by rememberSaveable { mutableStateOf(0) }
    var trim by rememberSaveable { mutableStateOf(true) }
    var night by rememberSaveable { mutableStateOf(false) }
    var textSize by rememberSaveable { mutableStateOf(19f) }
    var exporting by remember { mutableStateOf(false) }

    val baseName = s.name.removeSuffix(".pdf").removeSuffix(".PDF")
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) {
            scope.launch {
                exporting = true
                val ok = s.export(ctx.contentResolver, uri, ratio, trim)
                exporting = false
                Toast.makeText(
                    ctx, if (ok) "Saved your resized PDF" else "Couldn't save the PDF", Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("\u2190 Back", color = ClayDeep) }
            Text(
                s.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontFamily = FontFamily.Serif, fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onBackground
            )
            TextButton(onClick = { saver.launch("$baseName-resiz.pdf") }, enabled = !exporting) {
                if (exporting) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = ClayDeep, strokeWidth = 2.dp)
                } else {
                    Text("Save", color = ClayDeep, fontWeight = FontWeight.Medium)
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Seg("Fit", mode == 0, Modifier.weight(1f)) { mode = 0 }
            Seg("Reflow", mode == 1, Modifier.weight(1f)) { mode = 1 }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val sw = SwitchDefaults.colors(checkedTrackColor = Clay, checkedThumbColor = Color.White)
            if (mode == 0) {
                Text("Trim margins", color = muted(), fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
                Switch(trim, { trim = it }, colors = sw)
                Spacer(Modifier.weight(1f))
                Text("Night", color = muted(), fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
                Switch(night, { night = it }, colors = sw)
            } else {
                Text("A", color = muted(), fontSize = 13.sp)
                Slider(
                    value = textSize, onValueChange = { textSize = it }, valueRange = 14f..32f,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                    colors = SliderDefaults.colors(thumbColor = ClayDeep, activeTrackColor = Clay)
                )
                Text("A", color = muted(), fontSize = 24.sp)
            }
        }

        if (mode == 0) FitView(s, widthPx, trim, night) else ReflowView(s, textSize)
    }
}

private val InvertMatrix = floatArrayOf(
    -1f, 0f, 0f, 0f, 255f,
    0f, -1f, 0f, 0f, 255f,
    0f, 0f, -1f, 0f, 255f,
    0f, 0f, 0f, 1f, 0f
)

@Composable
fun FitView(s: PdfSession, widthPx: Int, trim: Boolean, night: Boolean) {
    val filter = remember(night) { if (night) ColorFilter.colorMatrix(ColorMatrix(InvertMatrix)) else null }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(s.pageCount) { i ->
            val img by produceState<ImageBitmap?>(null, s, i, trim, widthPx) {
                value = s.render(i, widthPx, trim)?.asImageBitmap()
            }
            val b = img
            if (b != null) {
                Image(
                    bitmap = b, contentDescription = "Page ${i + 1}",
                    modifier = Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth,
                    colorFilter = filter
                )
            } else {
                Box(Modifier.fillMaxWidth().aspectRatio(0.72f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = Clay, strokeWidth = 2.dp)
                }
            }
        }
    }
}

@Composable
fun ReflowView(s: PdfSession, sizeSp: Float) {
    val ink = MaterialTheme.colorScheme.onBackground
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp)) {
        items(s.pageCount) { i ->
            val text by produceState<String?>(null, s, i) { value = s.pageText(i) }
            val t = text
            Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
                if (t == null) {
                    Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = Clay, strokeWidth = 2.dp)
                    }
                } else if (t.isBlank()) {
                    Text(
                        "No selectable text on this page. Try Fit mode.",
                        color = muted(), fontStyle = FontStyle.Italic, fontSize = 14.sp
                    )
                } else {
                    t.split("\n\n").forEach { p ->
                        Text(
                            p, fontFamily = FontFamily.Serif, fontSize = sizeSp.sp,
                            lineHeight = (sizeSp * 1.55f).sp, color = ink,
                            modifier = Modifier.padding(bottom = (sizeSp * 0.7f).dp)
                        )
                    }
                }
                Text(
                    "\u00B7 ${i + 1} \u00B7", Modifier.fillMaxWidth().padding(top = 4.dp),
                    color = muted(), fontSize = 12.sp, textAlign = TextAlign.Center
                )
            }
        }
    }
}
