package app.thetahatch.tvhome.video

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import dev.jdtech.mpv.MPVLib
import java.io.ByteArrayOutputStream

/**
 * 動画の途中の 1 コマを mpv で取る（一覧のサムネ用）。Android の部品が読めない wmv・flv などのため。
 * mpv の部品には画像を書く機能が無いので、画面の外の小さな面（ImageReader）に描かせて読む。
 * **別のプロセス**（":frames"）で動く。古い動画で mpv が落ちてもホームは落ちない（[grab] は落ちたら null）。
 */
class FrameProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        if (method != METHOD || arg == null) return null
        val jpeg = synchronized(LOCK) { runCatching { frame(ctx, arg) }.onFailure { Log.w("FrameProvider", "コマを取れない：$it") }.getOrNull() } ?: return null
        return Bundle().apply { putByteArray(KEY, jpeg) }
    }

    private fun frame(ctx: Context, url: String): ByteArray? {
        val reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 3)
        val m = MPVLib.create(ctx) ?: run { reader.close(); return null }
        var ready = false
        var ended = false
        val lock = Object()
        try {
            mapOf(
                "config" to "no", "vo" to "gpu", "gpu-context" to "android", "opengl-es" to "yes",
                "gpu-dumb-mode" to "yes", // 真っ黒になる機種がある（VideoActivity と同じ）。小さな絵なので、どの機種でも簡単な描き方でよい
                "egl-output-format" to "rgba8", // 面と同じ 8 ビット。まかせると 10 ビットを選ぶ機種（R4-SH）があり、読めない
                "hwdec" to "no", // テレビの動画の部品を取らない
                "aid" to "no", "sid" to "no", "pause" to "yes",
                "start" to "10%", "hr-seek" to "no", // 冒頭は黒やロゴが多い
                "panscan" to "1.0", // 帯をつけずに 16:9 に切る
                "cache" to "yes", "demuxer-max-bytes" to "8MiB", "demuxer-max-back-bytes" to "1MiB",
                "network-timeout" to "15", "vd-lavc-threads" to "2", "force-window" to "no", "idle" to "once",
            ).forEach { (k, v) -> m.setOptionString(k, v) }
            m.init()
            m.addObserver(object : MPVLib.EventObserver {
                override fun eventProperty(property: String) {}
                override fun eventProperty(property: String, value: Long) {}
                override fun eventProperty(property: String, value: Double) {}
                override fun eventProperty(property: String, value: Boolean) {}
                override fun eventProperty(property: String, value: String) {}
                override fun event(eventId: Int) = synchronized(lock) {
                    if (eventId == EVENT_PLAYBACK_RESTART) ready = true
                    if (eventId == EVENT_END_FILE || eventId == EVENT_SHUTDOWN) ended = true
                    lock.notifyAll()
                }
            })
            m.attachSurface(reader.surface)
            m.setPropertyString("android-surface-size", "${W}x$H")
            m.command(arrayOf("loadfile", url))

            val limit = SystemClock.elapsedRealtime() + TIMEOUT_MS
            var last: Bitmap? = null
            var settled = 0L
            while (SystemClock.elapsedRealtime() < limit) {
                // たまった絵を受け取り続ける（受け取らないと mpv の描画が止まる）。目的の場所に着いてからの、最後の 1 枚を使う
                reader.acquireLatestImage()?.use { last = bitmap(it) }
                synchronized(lock) {
                    if (ended) return null
                    if (ready && last != null) {
                        if (settled == 0L) settled = SystemClock.elapsedRealtime()
                        if (SystemClock.elapsedRealtime() - settled > SETTLE_MS) return last?.let(::jpeg)
                    }
                    lock.wait(50)
                }
            }
            return null
        } finally {
            runCatching { m.setPropertyString("vo", "null") }
            runCatching { m.detachSurface() }
            runCatching { m.destroy() }
            reader.close()
        }
    }

    private fun bitmap(img: Image): Bitmap {
        val p = img.planes[0]
        val wide = Bitmap.createBitmap(p.rowStride / p.pixelStride, img.height, Bitmap.Config.ARGB_8888)
        wide.copyPixelsFromBuffer(p.buffer)
        return if (wide.width == img.width) wide else Bitmap.createBitmap(wide, 0, 0, img.width, img.height)
    }

    private fun jpeg(b: Bitmap) = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        private val LOCK = Any()
        private const val METHOD = "frame"
        private const val KEY = "jpeg"
        private const val W = 320
        private const val H = 180
        private const val TIMEOUT_MS = 30_000L
        private const val SETTLE_MS = 250L
        private const val EVENT_SHUTDOWN = 1
        private const val EVENT_END_FILE = 7
        private const val EVENT_PLAYBACK_RESTART = 21

        /** 1 コマの JPEG。取れなければ null。最大 30 秒ほど待つので、裏のスレッドから呼ぶ。 */
        fun grab(ctx: Context, url: String): ByteArray? = runCatching {
            // unstable：相手のプロセスが落ちても、こちらは巻き込まれない
            ctx.contentResolver.acquireUnstableContentProviderClient("${ctx.packageName}.frames")?.use { it.call(METHOD, url, null)?.getByteArray(KEY) }
        }.getOrNull()
    }
}
