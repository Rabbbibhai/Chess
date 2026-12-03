package com.dawgit.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import androidx.compose.ui.graphics.Color as CColor

const val WHITE = 0xFFFFFFFF.toInt()

sealed class Op
class StrokeOp(val color: Int, val width: Float, val eraser: Boolean, val pts: List<Float>) : Op()
class FillOp(val color: Int) : Op()
object ClearOp : Op()

/** All drawing state. Coordinates are normalised (0..1) so every phone renders/exports the same 1:1 canvas. */
class DrawState {
    val ops = mutableStateListOf<Op>()
    val redoStack = mutableStateListOf<Op>()
    var color by mutableIntStateOf(0xFF000000.toInt())
    var width by mutableFloatStateOf(10f)
    var eraser by mutableStateOf(false)
    var liveVersion by mutableIntStateOf(0)
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    private var live: ArrayList<Float>? = null

    fun begin(x: Float, y: Float) {
        live = arrayListOf(x, y)
        liveVersion++
    }

    fun add(x: Float, y: Float) {
        val l = live
        if (l != null) {
            l.add(x)
            l.add(y)
        }
        liveVersion++
    }

    fun end() {
        val l = live
        if (l != null) {
            ops.add(StrokeOp(color, width / 1000f, eraser, l.toList()))
            redoStack.clear()
        }
        live = null
        liveVersion++
    }

    fun cancel() {
        live = null
        liveVersion++
    }

    fun undo() {
        if (ops.isNotEmpty()) redoStack.add(ops.removeAt(ops.lastIndex))
    }

    fun redo() {
        if (redoStack.isNotEmpty()) ops.add(redoStack.removeAt(redoStack.lastIndex))
    }

    fun fill(c: Int) {
        ops.add(FillOp(c))
        redoStack.clear()
    }

    fun clear() {
        ops.add(ClearOp)
        redoStack.clear()
    }

    fun resetView() {
        scale = 1f
        offset = Offset.Zero
    }

    fun liveSnapshot(): List<Float>? = live?.toList()

    fun visible(): List<Op> {
        val all = ops.toList()
        val i = all.indexOfLast { it is ClearOp }
        return if (i >= 0) all.subList(i + 1, all.size) else all
    }

    fun background(): Int {
        val f = visible().lastOrNull { it is FillOp }
        return if (f is FillOp) f.color else WHITE
    }

    fun toJson(): String {
        val arr = JSONArray()
        for (op in ops.toList()) {
            when (op) {
                is StrokeOp -> {
                    val p = JSONArray()
                    op.pts.forEach { p.put(it.toDouble()) }
                    arr.put(JSONObject().put("t", "s").put("c", op.color).put("w", op.width.toDouble()).put("e", op.eraser).put("p", p))
                }
                is FillOp -> arr.put(JSONObject().put("t", "f").put("c", op.color))
                is ClearOp -> arr.put(JSONObject().put("t", "c"))
            }
        }
        return arr.toString()
    }

    fun load(json: String) {
        try {
            val arr = JSONArray(json)
            ops.clear()
            redoStack.clear()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                when (o.getString("t")) {
                    "s" -> {
                        val p = o.getJSONArray("p")
                        ops.add(StrokeOp(o.getInt("c"), o.getDouble("w").toFloat(), o.getBoolean("e"), (0 until p.length()).map { p.getDouble(it).toFloat() }))
                    }
                    "f" -> ops.add(FillOp(o.getInt("c")))
                    "c" -> ops.add(ClearOp)
                }
            }
        } catch (e: Exception) {
            // corrupt draft: start fresh
        }
    }
}

// ---------- local draft autosave ----------
fun draftFile(ctx: Context, code: String, round: Int) = File(ctx.filesDir, "draft_${code}_$round.json")

fun loadDraft(ctx: Context, ds: DrawState, code: String, round: Int) {
    val f = draftFile(ctx, code, round)
    if (f.exists()) ds.load(f.readText())
}

fun clearDrafts(ctx: Context) {
    ctx.filesDir.listFiles()?.filter { it.name.startsWith("draft_") }?.forEach { it.delete() }
}

// ---------- rendering ----------
private fun DrawScope.drawStroke(pts: List<Float>, color: Int, w: Float, eraser: Boolean, s: Float) {
    if (pts.size < 2) return
    val c = CColor(color)
    val blend = if (eraser) BlendMode.Clear else BlendMode.SrcOver
    if (pts.size <= 4 && (pts.size == 2 || (pts[0] == pts[2] && pts[1] == pts[3]))) {
        drawCircle(c, w / 2f, Offset(pts[0] * s, pts[1] * s), blendMode = blend)
        return
    }
    val p = Path()
    p.moveTo(pts[0] * s, pts[1] * s)
    var i = 2
    while (i + 1 < pts.size) {
        val x = pts[i] * s
        val y = pts[i + 1] * s
        val px = pts[i - 2] * s
        val py = pts[i - 1] * s
        p.quadraticBezierTo(px, py, (px + x) / 2f, (py + y) / 2f)
        i += 2
    }
    p.lineTo(pts[pts.size - 2] * s, pts[pts.size - 1] * s)
    drawPath(p, c, style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = blend)
}

@Composable
fun DrawingBoard(ds: DrawState, modifier: Modifier = Modifier) {
    var sizePx by remember { mutableFloatStateOf(1f) }
    Box(
        modifier
            .clipToBounds()
            .onSizeChanged { sizePx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    fun norm(p: Offset): Pair<Float, Float> {
                        val c = sizePx / 2f
                        val lx = (p.x - c - ds.offset.x) / ds.scale + c
                        val ly = (p.y - c - ds.offset.y) / ds.scale + c
                        return Pair((lx / sizePx).coerceIn(0f, 1f), (ly / sizePx).coerceIn(0f, 1f))
                    }
                    val down = awaitFirstDown()
                    var multi = false
                    val start = norm(down.position)
                    ds.begin(start.first, start.second)
                    down.consume()
                    do {
                        val ev = awaitPointerEvent()
                        val pressed = ev.changes.count { it.pressed }
                        if (pressed >= 2) {
                            if (!multi) {
                                multi = true
                                ds.cancel()
                            }
                            val z = ev.calculateZoom()
                            val pan = ev.calculatePan()
                            ds.scale = (ds.scale * z).coerceIn(1f, 6f)
                            val m = (ds.scale - 1f) * sizePx / 2f
                            ds.offset = Offset((ds.offset.x + pan.x).coerceIn(-m, m), (ds.offset.y + pan.y).coerceIn(-m, m))
                            ev.changes.forEach { it.consume() }
                        } else if (!multi) {
                            val c = ev.changes.firstOrNull { it.pressed }
                            if (c != null) {
                                val n = norm(c.position)
                                ds.add(n.first, n.second)
                                c.consume()
                            }
                        }
                    } while (ev.changes.any { it.pressed })
                    if (multi) ds.cancel() else ds.end()
                }
            }
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = ds.scale
                    scaleY = ds.scale
                    translationX = ds.offset.x
                    translationY = ds.offset.y
                }
                .background(CColor(ds.background()))
        ) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                val tick = ds.liveVersion
                if (tick >= 0) {
                    for (op in ds.visible()) {
                        if (op is StrokeOp) drawStroke(op.pts, op.color, op.width * size.width, op.eraser, size.width)
                    }
                    val lv = ds.liveSnapshot()
                    if (lv != null) drawStroke(lv, ds.color, ds.width / 1000f * size.width, ds.eraser, size.width)
                }
            }
        }
    }
}

// ---------- export ----------
fun exportBitmap(ds: DrawState, px: Int): Bitmap {
    val layer = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(layer)
    val line = Paint(Paint.ANTI_ALIAS_FLAG)
    line.style = Paint.Style.STROKE
    line.strokeCap = Paint.Cap.ROUND
    line.strokeJoin = Paint.Join.ROUND
    val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    dot.style = Paint.Style.FILL
    for (op in ds.visible()) {
        if (op !is StrokeOp || op.pts.size < 2) continue
        val w = op.width * px
        val xfer = if (op.eraser) PorterDuffXfermode(PorterDuff.Mode.CLEAR) else null
        val p = op.pts
        if (p.size <= 4 && (p.size == 2 || (p[0] == p[2] && p[1] == p[3]))) {
            dot.color = op.color
            dot.xfermode = xfer
            c.drawCircle(p[0] * px, p[1] * px, w / 2f, dot)
        } else {
            val path = android.graphics.Path()
            path.moveTo(p[0] * px, p[1] * px)
            var i = 2
            while (i + 1 < p.size) {
                val x = p[i] * px
                val y = p[i + 1] * px
                val qx = p[i - 2] * px
                val qy = p[i - 1] * px
                path.quadTo(qx, qy, (qx + x) / 2f, (qy + y) / 2f)
                i += 2
            }
            path.lineTo(p[p.size - 2] * px, p[p.size - 1] * px)
            line.color = op.color
            line.strokeWidth = w
            line.xfermode = xfer
            c.drawPath(path, line)
        }
    }
    val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val oc = android.graphics.Canvas(out)
    oc.drawColor(ds.background())
    oc.drawBitmap(layer, 0f, 0f, null)
    layer.recycle()
    return out
}

private fun chDiff(a: Int, b: Int, sh: Int): Int = Math.abs(((a shr sh) and 0xFF) - ((b shr sh) and 0xFF))

/** true when the picture has (almost) nothing on it -> blocks empty submissions */
fun isBlank(bmp: Bitmap, bg: Int): Boolean {
    val s = Bitmap.createScaledBitmap(bmp, 96, 96, true)
    val px = IntArray(96 * 96)
    s.getPixels(px, 0, 96, 0, 0, 96, 96)
    s.recycle()
    var diff = 0
    for (p in px) {
        if (chDiff(p, bg, 16) > 30 || chDiff(p, bg, 8) > 30 || chDiff(p, bg, 0) > 30) diff++
    }
    return diff < 8
}

@Suppress("DEPRECATION")
fun toWebp(bmp: Bitmap): ByteArray {
    val fmt = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
    var q = 72
    var bytes: ByteArray
    do {
        val o = ByteArrayOutputStream()
        bmp.compress(fmt, q, o)
        bytes = o.toByteArray()
        q -= 15
    } while (bytes.size > 180_000 && q > 10)
    return bytes
}

fun savePng(ctx: Context, bmp: Bitmap): Boolean {
    return try {
        val name = "dawgit_${System.currentTimeMillis()}.png"
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues()
            v.put(MediaStore.Images.Media.DISPLAY_NAME, name)
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DawgIt")
            val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
            if (uri == null) {
                false
            } else {
                ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                true
            }
        } else {
            val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            true
        }
    } catch (e: Exception) {
        false
    }
}
