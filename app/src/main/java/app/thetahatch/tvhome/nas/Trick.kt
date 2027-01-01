package app.thetahatch.tvhome.nas

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * NAS の 8Tube 共有に作ってある動画のサムネ（読むだけ。NAS には書かない）。
 *   _サムネ/<8Tube 直下からの動画フォルダのパス>/<動画ファイル名（拡張子つき）>/
 *     thumb.jpg（1 枚もの）、info.json（長さ・画質、コマの並び trickplay）、「320 - 10x10」/0.jpg, 1.jpg …（コマを 10×10 に並べた画像）
 * 一覧のコマ送り（KidsHome Hatch のビデオと同じ）には、並べた画像から 8 コマだけを切り出して、小さな 1 枚（横 1 列）にする。
 * 並べた画像は大きいので、全体は読まず、要るところだけ読む（BitmapRegionDecoder）。
 */
object Trick {
    /** コマ送りのコマの数・1 コマの大きさ（KidsHome Hatch と同じ）。 */
    const val N = 8
    const val FW = 192
    const val FH = 108

    /** サムネの置き場所（root は 8Tube の共有フォルダ）。 */
    fun dir(root: String, video: String): String? {
        if (!video.startsWith("$root/", ignoreCase = true)) return null
        val rel = video.substring(root.length + 1)
        if (rel.isEmpty() || rel.startsWith("_")) return null
        return "$root/_サムネ/$rel"
    }

    /** コマの並び。count が分からなければ 0。 */
    data class Sheet(val folder: String, val width: Int, val height: Int, val cols: Int, val rows: Int, val count: Int, val intervalMs: Long) {
        val per get() = cols * rows
    }

    data class Info(val durationMs: Long, val sheet: Sheet?)

    /**
     * info.json を読む（名前の書き方がいろいろでも読めるように、大文字・小文字と「_」「-」を区別しない）。
     * 長さ：duration・length・runtime など（秒・ミリ秒・100 ナノ秒（RunTimeTicks）を見分ける）。
     * trickplay：幅・横の数（tile width / columns）・縦の数・コマの数・間隔。「320 - 10x10」のような名前からも読む。
     */
    fun parse(text: String): Info? {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        return Info(duration(o), sheet(o))
    }

    private fun norm(k: String) = k.lowercase().replace("_", "").replace("-", "").replace(" ", "")

    private fun find(o: JSONObject, keys: Set<String>): Any? {
        val it = o.keys()
        while (it.hasNext()) { val k = it.next(); if (norm(k) in keys) return o.opt(k) }
        return null
    }

    private fun num(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> v.trim().toDoubleOrNull() ?: clock(v)
        else -> null
    }

    /** 「1:26:00」「01:26:00.5」を秒に。 */
    private fun clock(s: String): Double? {
        val p = s.trim().split(':')
        if (p.size !in 2..3) return null
        val n = p.map { it.toDoubleOrNull() ?: return null }
        return n.fold(0.0) { a, b -> a * 60 + b }
    }

    fun duration(o: JSONObject): Long {
        num(find(o, setOf("runtimeticks")))?.let { return (it / 10_000).toLong() }
        num(find(o, setOf("durationms", "lengthms", "durms")))?.let { return it.toLong() }
        val d = num(find(o, setOf("duration", "length", "runtime", "dur", "durationsec", "durationseconds", "seconds")))
        if (d != null) return if (d > 200_000) d.toLong() else (d * 1000).toLong() // 大きければミリ秒（55 時間より長い動画は無い）
        // format.duration（ffprobe の形）など、1 段下も見る
        for (k in listOf("format", "media", "video", "info")) (find(o, setOf(k)) as? JSONObject)?.let { val x = duration(it); if (x > 0) return x }
        return 0
    }

    fun sheet(o: JSONObject): Sheet? {
        val t = find(o, setOf("trickplay", "trick", "tiles", "sprites", "sprite")) ?: return null
        return sheetOf(t, null)
    }

    private val NAME = Regex("""^\s*(\d+)\s*-\s*(\d+)\s*[x×]\s*(\d+)\s*$""")

    /** 「320 - 10x10」→ 幅 320、横 10、縦 10。 */
    fun fromName(name: String): Triple<Int, Int, Int>? = NAME.find(name)?.let { m -> Triple(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }

    private fun sheetOf(t: Any, key: String?): Sheet? {
        when (t) {
            is JSONArray -> { for (i in 0 until t.length()) sheetOf(t.opt(i) ?: continue, null)?.let { return it }; return null }
            !is JSONObject -> return null
        }
        t as JSONObject
        val width = num(find(t, setOf("width", "w", "thumbwidth", "tilew")))?.toInt()
        val cols = num(find(t, setOf("tilewidth", "columns", "cols", "tilecols", "tilesx", "x")))?.toInt()
        val rows = num(find(t, setOf("tileheight", "rows", "tilerows", "tilesy", "y")))?.toInt()
        val named = (find(t, setOf("folder", "dir", "name", "path")) as? String)?.takeIf { it.isNotBlank() }
        val byName = (named ?: key)?.let { fromName(it.substringAfterLast('/')) }
        if ((cols != null && cols > 0) || byName != null) {
            val w = width?.takeIf { it > 0 } ?: byName?.first ?: 320
            val c = cols?.takeIf { it > 0 } ?: byName!!.second
            val r = rows?.takeIf { it > 0 } ?: byName?.third ?: c
            val folder = named?.substringAfterLast('/') ?: key?.takeIf { fromName(it) != null } ?: "$w - ${c}x$r"
            return Sheet(
                folder, w, num(find(t, setOf("height", "h", "thumbheight", "tileh")))?.toInt() ?: 0, c, r,
                num(find(t, setOf("thumbnailcount", "count", "frames", "total", "n", "thumbcount")))?.toInt() ?: 0,
                num(find(t, setOf("interval", "intervalms", "everyms")))?.toLong()
                    ?: num(find(t, setOf("intervalsec", "intervalseconds", "every")))?.let { (it * 1000).toLong() } ?: 0,
            )
        }
        // 1 段下（Jellyfin：{"320": {...}} や、{"<id>": {"320": {...}}}）
        val it = t.keys()
        val found = ArrayList<Sheet>()
        while (it.hasNext()) { val k = it.next(); sheetOf(t.opt(k) ?: continue, k)?.let { found += it } }
        return found.minByOrNull { kotlin.math.abs(it.width - 320) } // 320 に近いもの
    }

    /**
     * 使う 8 コマ（並べた中の番号）。はじめとおわりの 5% をのぞいて まんべんなく（KidsHome Hatch と同じ）。
     * count が分からなければ、長さと間隔から。それも無ければ 1 枚目（横×縦）の中から。
     */
    fun pick(s: Sheet, durationMs: Long): List<Int> {
        val total = when {
            s.count > 0 -> s.count
            s.intervalMs > 0 && durationMs > 0 -> (durationMs / s.intervalMs).toInt().coerceAtLeast(1)
            else -> s.per
        }
        if (total < 2) return listOf(0)
        val n = minOf(N, total)
        return List(n) { k -> (total * (0.05 + 0.9 * k / (n - 1).coerceAtLeast(1))).toInt().coerceIn(0, total - 1) }.distinct()
    }

    /** そのシートの行の数（最後のシートは途中で終わることがある）。 */
    fun rowsIn(s: Sheet, sheet: Int): Int {
        if (s.count <= 0) return s.rows
        val left = s.count - sheet * s.per
        return ((left + s.cols - 1) / s.cols).coerceIn(1, s.rows)
    }

    // ---- NAS から読む ----

    /** 小さなファイルを読む。無ければ null（File Station は「無い」を {"success":false,…} で返す）。届かなければ例外。 */
    fun get(url: String, timeoutMs: Int = 20_000): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = timeoutMs
        val code = c.responseCode
        if (code == 404) return null
        if (code != 200) throw IOException("HTTP $code")
        val b = c.inputStream.use { it.readBytes() }
        return if (missing(b)) null else b
    }

    /** File Station の「ありません」の返事か。 */
    fun missing(b: ByteArray): Boolean {
        if (b.isEmpty()) return true
        if (b[0] != '{'.code.toByte() || b.size > 4096) return false
        val o = runCatching { JSONObject(String(b, Charsets.UTF_8)) }.getOrNull() ?: return false
        return o.has("success") && !o.optBoolean("success") && o.has("error")
    }

    /**
     * 8 コマを切り出して横 1 列の 1 枚にする（FW×FH）。並べた画像はテレビの一時ファイルに落として、要るところだけ読む。
     * url：シートの番号 → URL。tmp：一時フォルダ。
     */
    fun strip(s: Sheet, picks: List<Int>, url: (Int) -> String, tmp: File): Bitmap? {
        if (picks.isEmpty()) return null
        val out = Bitmap.createBitmap(FW * picks.size, FH, Bitmap.Config.RGB_565)
        val canvas = Canvas(out)
        val dst = Rect()
        var drawn = 0
        picks.groupBy { it / s.per }.forEach { (sheet, cells) ->
            tmp.mkdirs()
            val f = File.createTempFile("trick", ".jpg", tmp)
            try {
                val bytes = get(url(sheet), 30_000) ?: return@forEach
                f.writeBytes(bytes)
                val dec = region(f) ?: return@forEach
                try {
                    val tw = dec.width / s.cols
                    val th = dec.height / rowsIn(s, sheet)
                    if (tw <= 0 || th <= 0) return@forEach
                    val o = BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.RGB_565
                        inSampleSize = if (tw >= FW * 2) 2 else 1
                    }
                    for (idx in cells) {
                        val cell = idx % s.per
                        val x = cell % s.cols; val y = cell / s.cols
                        val part = runCatching { dec.decodeRegion(Rect(x * tw, y * th, (x + 1) * tw, (y + 1) * th), o) }.getOrNull() ?: continue
                        val i = picks.indexOf(idx)
                        dst.set(i * FW, 0, (i + 1) * FW, FH)
                        canvas.drawBitmap(part, null, dst, null)
                        part.recycle()
                        drawn++
                    }
                } finally { dec.recycle() }
            } finally { f.delete() }
        }
        if (drawn < 2) { out.recycle(); return null }
        return out
    }

    @Suppress("DEPRECATION")
    private fun region(f: File): BitmapRegionDecoder? = runCatching {
        if (Build.VERSION.SDK_INT >= 31) BitmapRegionDecoder.newInstance(f.path) else BitmapRegionDecoder.newInstance(f.path, false)
    }.getOrNull()
}
