package app.thetahatch.tvhome.nas

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.LruCache
import app.thetahatch.tvhome.HomeState
import app.thetahatch.tvhome.viewer.Pictures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * 一覧に出す小さな絵。
 * えいが：作品のフォルダの poster.jpg など → NAS が作った縮小版 → 無ければ動画の途中の 1 コマ（テレビで作る。Android の部品が読めない wmv・flv などは mpv で）。
 * 作った絵はテレビに覚える。コマを作るのは一度に 1 つ、再生中は休む（テレビの動画の部品を取り合わないように）。
 */
class Covers(private val st: HomeState, private val cache: NasCache) {
    private val memory = object : LruCache<String, Bitmap>(24 * 1024) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount / 1024 }
    private val images = Semaphore(3)
    private val frames = Semaphore(1)
    @Volatile var paused = false

    fun cached(kind: Kind, e: NasEntry): Bitmap? = memory.get(key(kind, e))

    private fun key(kind: Kind, e: NasEntry) = "${kind.key}|${e.path}|${e.mtime}"

    suspend fun get(kind: Kind, e: NasEntry): Bitmap? {
        val key = key(kind, e)
        memory.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            cache.thumb(key)?.let { b ->
                return@withContext if (b.isEmpty()) null else Pictures.decode(b, W, W)?.also { memory.put(key, it) }
            }
            delay(150) // すばやく送っている間の分は読まない
            val src = runCatching { source(kind, e) }.getOrElse { return@withContext null } // 届かないとき：次にまた
            val bmp = src?.let { s ->
                images.withPermit { image(s) } ?: if (isVideo(s)) frames.withPermit { waitTurn(); frame(s) ?: run { waitTurn(); mpvFrame(s) } } else null
            }
            // 作れなかったことも覚える（毎回試さない）。ただし NAS に届いているときだけ
            if (bmp != null) cache.putThumb(key, jpeg(bmp))
            else if (src == null || runCatching { st.dsm.list(src.substringBeforeLast('/')) }.isSuccess) cache.putNoThumb(key)
            bmp?.also { memory.put(key, it) }
        }
    }

    private suspend fun waitTurn() { while (paused) delay(1000) }

    /** 絵のもとになるファイル：フォルダなら、絵 → 最初の動画 → 1 つ下のフォルダ（シーズン）。 */
    private fun source(kind: Kind, e: NasEntry, depth: Int = 0): String? {
        if (!e.dir) return if (kind == Kind.VIDEO || kind == Kind.PHOTO) e.path else null
        if (kind != Kind.VIDEO && kind != Kind.MUSIC) return null
        val all = st.listing(e.path)
        coverIn(all)?.let { return it.path }
        if (kind != Kind.VIDEO) return null
        val sorted = kind.sort(all)
        sorted.firstOrNull { !it.dir }?.let { return it.path }
        return if (depth < 2) sorted.firstOrNull { it.dir }?.let { source(kind, it, depth + 1) } else null
    }

    private fun isVideo(path: String) = path.substringAfterLast('.', "").lowercase() in Kind.VIDEO_EXT

    private fun image(path: String): Bitmap? = runCatching { Pictures.decode(Pictures.fetch(st.dsm.thumbUrl(path, "small"), 15_000), W, W) }.getOrNull()

    /** 動画の途中の 1 コマ（冒頭は黒やロゴが多いので、1 割のところ。長くても 5 分）。 */
    private fun frame(path: String): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(st.dsm.downloadUrl(path), emptyMap())
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            r.getScaledFrameAtTime(frameAt(ms) * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, W, W * 9 / 16)
        } catch (_: Exception) { null } finally { runCatching { r.release() } }
    }

    /** mpv で取る（別のプロセス。落ちたら null）。 */
    private fun mpvFrame(path: String): Bitmap? = runCatching {
        st.videoFrame(st.dsm.downloadUrl(path))?.let { Pictures.decode(it, W, W) }
    }.getOrNull()

    private fun jpeg(b: Bitmap) = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()

    companion object {
        private const val W = 320
        private val NAMES = listOf("poster", "folder", "cover", "thumb", "fanart")

        fun frameAt(durationMs: Long): Long = (durationMs / 10).coerceIn(0, 300_000)

        /** フォルダの中の表紙の絵（決まった名前だけ）。 */
        fun coverIn(entries: List<NasEntry>): NasEntry? {
            val pics = entries.filter { !it.dir && it.name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp") }
            return NAMES.firstNotNullOfOrNull { n -> pics.firstOrNull { it.name.substringBeforeLast('.').equals(n, true) } }
        }
    }
}
