package com.resiz.app

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.LruCache
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One opened PDF. Rendering, text extraction and export all happen on the phone. */
class PdfSession private constructor(
    private val file: File,
    val name: String,
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer
) {
    val pageCount: Int = renderer.pageCount

    private val renderLock = Mutex()
    private val textLock = Mutex()
    private val textCache = HashMap<Int, String>()
    private var pdDoc: PDDocument? = null

    @Volatile private var closed = false
    @Volatile private var crop = RectF(0f, 0f, 1f, 1f)

    private val cache = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    // ---------- Fit mode ----------

    /** Looks at up to 25 pages and remembers the area that actually holds ink. */
    private suspend fun computeCrop() {
        val n = pageCount
        if (n == 0) return
        val picks = if (n <= 25) (0 until n).toList() else (0 until 25).map { it * (n - 1) / 24 }
        var l = 1f
        var t = 1f
        var r = 0f
        var b = 0f
        var found = false
        for (i in picks) {
            val box: RectF? = renderLock.withLock {
                renderer.openPage(i).use { p ->
                    val w = 360
                    val h = (w.toFloat() * p.height / p.width).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val res = inkBounds(bmp)
                    bmp.recycle()
                    res
                }
            }
            if (box != null) {
                l = min(l, box.left)
                t = min(t, box.top)
                r = max(r, box.right)
                b = max(b, box.bottom)
                found = true
            }
        }
        if (found && (r - l) > 0.2f && (b - t) > 0.2f) {
            val pad = 0.02f
            crop = RectF(max(0f, l - pad), max(0f, t - pad), min(1f, r + pad), min(1f, b + pad))
        }
    }

    private fun inkBounds(bmp: Bitmap): RectF? {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = px[y * w + x]
                val r = (c shr 16) and 255
                val g = (c shr 8) and 255
                val b = c and 255
                if (r < 240 || g < 240 || b < 240) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return null
        return RectF(
            minX.toFloat() / w, minY.toFloat() / h,
            (maxX + 1).toFloat() / w, (maxY + 1).toFloat() / h
        )
    }

    /** A page as a bitmap exactly [targetW] pixels wide, optionally with margins trimmed. */
    suspend fun render(index: Int, targetW: Int, trim: Boolean): Bitmap? = withContext(Dispatchers.Default) {
        val key = "$index-$targetW-$trim"
        cache.get(key)?.let { return@withContext it }
        try {
            val c = if (trim) crop else RectF(0f, 0f, 1f, 1f)
            val out: Bitmap = renderLock.withLock {
                if (closed) return@withLock null
                renderer.openPage(index).use { page ->
                    val fw = (c.right - c.left).coerceAtLeast(0.1f)
                    var bw = (targetW / fw).toInt().coerceAtLeast(1)
                    var bh = (bw.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                    val maxPx = 14_000_000L
                    if (bw.toLong() * bh > maxPx) {
                        val s = sqrt(maxPx.toFloat() / (bw.toFloat() * bh))
                        bw = (bw * s).toInt().coerceAtLeast(1)
                        bh = (bh * s).toInt().coerceAtLeast(1)
                    }
                    val full = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                    full.eraseColor(android.graphics.Color.WHITE)
                    page.render(full, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val x = (c.left * bw).toInt().coerceIn(0, bw - 1)
                    val y = (c.top * bh).toInt().coerceIn(0, bh - 1)
                    val w = ((c.right - c.left) * bw).toInt().coerceIn(1, bw - x)
                    val h = ((c.bottom - c.top) * bh).toInt().coerceIn(1, bh - y)
                    val cropped = Bitmap.createBitmap(full, x, y, w, h)
                    if (cropped !== full) full.recycle()
                    cropped
                }
            } ?: return@withContext null
            val scaled = if (out.width == targetW) {
                out
            } else {
                val nh = (out.height.toFloat() * targetW / out.width).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(out, targetW, nh, true).also { if (it !== out) out.recycle() }
            }
            cache.put(key, scaled)
            scaled
        } catch (e: Exception) {
            null
        }
    }

    /** Writes a new PDF whose pages have your screen's shape (height = width x [ratio]). */
    suspend fun export(
        resolver: ContentResolver,
        uri: Uri,
        ratio: Float,
        trim: Boolean,
        onProgress: (Int) -> Unit = {}
    ): Boolean = withContext(Dispatchers.IO) {
        val pageW = 1080
        val pageH = (pageW * ratio).toInt().coerceAtLeast(pageW)
        val gap = 20
        val pdf = PdfDocument()
        try {
            var num = 0
            var cur: PdfDocument.Page? = null
            var y = 0
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)

            fun newPage() {
                num++
                cur = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, num).create())
                y = 0
            }

            fun endPage() {
                cur?.let { pdf.finishPage(it) }
                cur = null
            }

            for (i in 0 until pageCount) {
                val bmp = render(i, pageW, trim) ?: return@withContext false
                var srcY = 0
                while (srcY < bmp.height) {
                    if (cur == null) newPage()
                    val take = min(pageH - y, bmp.height - srcY)
                    cur!!.canvas.drawBitmap(
                        bmp,
                        Rect(0, srcY, pageW, srcY + take),
                        Rect(0, y, pageW, y + take),
                        paint
                    )
                    srcY += take
                    y += take
                    if (y >= pageH) endPage()
                }
                if (cur != null) {
                    y += gap
                    if (y >= pageH) endPage()
                }
                onProgress(i + 1)
            }
            endPage()
            val stream = resolver.openOutputStream(uri) ?: return@withContext false
            stream.use { pdf.writeTo(it) }
            true
        } catch (e: Exception) {
            false
        } finally {
            pdf.close()
        }
    }

    // ---------- Reflow mode ----------

    suspend fun pageText(index: Int): String = withContext(Dispatchers.IO) {
        textLock.withLock {
            textCache[index]?.let { return@withLock it }
            try {
                if (closed) return@withLock ""
                val doc = pdDoc ?: PDDocument.load(file).also { pdDoc = it }
                val stripper = PDFTextStripper()
                stripper.setSortByPosition(true)
                stripper.setStartPage(index + 1)
                stripper.setEndPage(index + 1)
                val text = tidy(stripper.getText(doc))
                textCache[index] = text
                text
            } catch (e: Exception) {
                ""
            }
        }
    }

    /** Joins hard-wrapped lines back into paragraphs. */
    private fun tidy(raw: String): String {
        val lines = raw.replace("\r", "").split("\n").map { it.trim() }
        val maxLen = lines.maxOfOrNull { it.length } ?: 0
        val sb = StringBuilder()
        var prev = ""
        for (l in lines) {
            if (l.isEmpty()) {
                if (sb.isNotEmpty() && !sb.endsWith("\n\n")) sb.append("\n\n")
                prev = ""
                continue
            }
            if (prev.isNotEmpty()) {
                if (prev.length > 1 && prev.endsWith("-") && prev[prev.length - 2].isLetter()) {
                    sb.setLength(sb.length - 1)
                } else if (prev.length < maxLen * 0.6 && ".?!:\u201D\"".indexOf(prev.last()) >= 0) {
                    sb.append("\n\n")
                } else {
                    sb.append(' ')
                }
            }
            sb.append(l)
            prev = l
        }
        return sb.toString().trim()
    }

    fun close() {
        closed = true
        try { pdDoc?.close() } catch (_: Exception) {}
        try { renderer.close() } catch (_: Exception) {}
        try { pfd.close() } catch (_: Exception) {}
        file.delete()
    }

    companion object {
        suspend fun open(ctx: Context, uri: Uri): PdfSession = withContext(Dispatchers.IO) {
            ctx.cacheDir.listFiles()?.forEach { if (it.name.startsWith("doc-")) it.delete() }
            val f = File(ctx.cacheDir, "doc-${System.nanoTime()}.pdf")
            val input = ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("no stream")
            input.use { i -> f.outputStream().use { o -> i.copyTo(o) } }

            var name = "document.pdf"
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val ix = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (ix >= 0 && c.moveToFirst()) name = c.getString(ix) ?: name
            }

            val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                PdfRenderer(pfd)
            } catch (e: Exception) {
                pfd.close()
                f.delete()
                throw e
            }
            PdfSession(f, name, pfd, renderer).also { it.computeCrop() }
        }
    }
}
