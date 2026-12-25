package app.thetahatch.tvhome.nas

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * NAS の一覧と小さな絵を、テレビの中に覚えておく。開いたらまず覚えた分を出し、古くなっていたら裏で読み直す。
 * 一覧は filesDir（1 時間で古い扱い。消さずに使う）、絵は cacheDir（合わせて 100MB まで。古い順に消す）。
 */
class NasCache(context: Context) {
    private val lists = File(context.filesDir, "nas-lists")
    private val thumbs = File(context.cacheDir, "nas-thumbs")

    class Listing(val items: List<NasEntry>, val at: Long) {
        fun stale(now: Long = System.currentTimeMillis()) = now - at !in 0..FRESH_MS
    }

    fun list(base: String, dir: String): Listing? = runCatching {
        val f = File(lists, name("$base|$dir"))
        if (f.exists()) decode(f.readText()) else null
    }.getOrNull()

    fun putList(base: String, dir: String, items: List<NasEntry>) {
        runCatching {
            lists.mkdirs()
            write(File(lists, name("$base|$dir")), encode(Listing(items, System.currentTimeMillis())).toByteArray())
            trim(lists, 2_000, Long.MAX_VALUE)
        }.onFailure { Log.w("NasCache", "一覧を保存できない：$it") }
    }

    /** 覚えた絵。null＝まだ、空＝前に作れなかった（3 日は試さない）。0 バイトは 0.16.0 の印で、wmv・flv を試し直すため「まだ」と見る。 */
    fun thumb(key: String): ByteArray? = runCatching {
        val f = File(thumbs, name(key))
        when {
            !f.exists() -> null
            f.length() == 0L -> null
            f.length() == NONE.size.toLong() -> if (System.currentTimeMillis() - f.lastModified() > 3 * 86_400_000L) null else ByteArray(0)
            else -> f.readBytes()
        }
    }.getOrNull()

    fun putNoThumb(key: String) = putThumb(key, NONE)

    fun putThumb(key: String, jpeg: ByteArray) {
        runCatching {
            thumbs.mkdirs()
            write(File(thumbs, name(key)), jpeg)
            trim(thumbs, 6_000, 100L * 1024 * 1024)
        }.onFailure { Log.w("NasCache", "絵を保存できない：$it") }
    }

    /** 書きかけのファイルを読まないように、別の名前で書いてから置きかえる。 */
    private fun write(f: File, bytes: ByteArray) {
        // 名前の頭は 3 文字以上（短いと例外。0.16.0 は "w" で、一度も保存できていなかった）
        val tmp = File.createTempFile("nas", ".tmp", f.parentFile)
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) tmp.delete()
    }

    private var puts = 0
    @Synchronized
    private fun trim(dir: File, maxCount: Int, maxBytes: Long) {
        if (puts++ % 50 != 0) return
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var bytes = 0L
        files.forEachIndexed { i, f -> bytes += f.length(); if (i >= maxCount || bytes > maxBytes) f.delete() }
    }

    companion object {
        private val NONE = byteArrayOf(0)
        const val FRESH_MS = 3_600_000L

        fun encode(l: Listing): String {
            val a = JSONArray()
            l.items.forEach { a.put(JSONArray().put(it.path).put(it.name).put(if (it.dir) 1 else 0).put(it.size).put(it.mtime)) }
            return JSONObject().put("at", l.at).put("items", a).toString()
        }

        fun decode(text: String): Listing {
            val o = JSONObject(text)
            val a = o.getJSONArray("items")
            return Listing((0 until a.length()).map { a.getJSONArray(it) }.map { NasEntry(it.getString(0), it.getString(1), it.getInt(2) == 1, it.getLong(3), it.getLong(4)) }, o.getLong("at"))
        }

        private fun name(key: String) = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
