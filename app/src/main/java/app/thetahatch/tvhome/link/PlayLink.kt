package app.thetahatch.tvhome.link

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import app.thetahatch.tvhome.TvHomeApp

/**
 * 別のプロセスの再生・表示（えいが ":video"、ほん ":viewer"）と、ホームの本体をつなぐ。
 * - えいがは 1 秒ごとに今の位置を知らせる（スマホの「いま」に出す）。ホームからは位置・一時停止・字幕などを送る
 * - えいが・ほんを閉じたら、見たところを知らせる（スマホから始めたときも「続きから」が残るように）
 * どれもこのアプリの中だけ（setPackage と、外から受けない受け口）。
 */
object PlayLink {
    const val STATE = "app.thetahatch.tvhome.PLAY_STATE"
    const val CMD = "app.thetahatch.tvhome.PLAY_CMD"
    const val MARK = "app.thetahatch.tvhome.PLAY_MARK"

    data class Video(val title: String, val path: String, val pos: Double, val dur: Double, val paused: Boolean, val at: Long)

    /** いま再生中のえいが（3 秒より古い知らせは「終わった」と見る）。 */
    @Volatile var video: Video? = null; private set
    fun currentVideo(now: Long = System.currentTimeMillis()) = video?.takeIf { now - it.at < 3_000 }

    /** 本体のプロセスで受け始める。 */
    fun start(app: TvHomeApp) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    STATE -> video = if (i.getBooleanExtra("closed", false)) null else Video(
                        i.getStringExtra("title").orEmpty(), i.getStringExtra("path").orEmpty(),
                        i.getDoubleExtra("pos", 0.0), i.getDoubleExtra("dur", 0.0), i.getBooleanExtra("paused", false), System.currentTimeMillis(),
                    )
                    MARK -> i.getStringExtra("path")?.takeIf { it.isNotBlank() }?.let { app.store.setMark(it, i.getDoubleExtra("pos", 0.0)) }
                }
            }
        }
        ContextCompat.registerReceiver(app, r, IntentFilter().apply { addAction(STATE); addAction(MARK) }, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** えいがへ：seek（秒、絶対）・skip（秒、相対）・pause・audio・sub・stop。 */
    fun command(c: Context, what: String, value: Double = 0.0) =
        c.sendBroadcast(Intent(CMD).setPackage(c.packageName).putExtra("what", what).putExtra("value", value))

    /** 子のプロセスから：見たところ（0 で「見おわった」）。 */
    fun mark(c: Context, path: String?, pos: Double) {
        if (path.isNullOrBlank()) return
        c.sendBroadcast(Intent(MARK).setPackage(c.packageName).putExtra("path", path).putExtra("pos", pos))
    }

    fun state(c: Context, title: String, path: String?, pos: Double, dur: Double, paused: Boolean, closed: Boolean = false) =
        c.sendBroadcast(Intent(STATE).setPackage(c.packageName).putExtra("title", title).putExtra("path", path)
            .putExtra("pos", pos).putExtra("dur", dur).putExtra("paused", paused).putExtra("closed", closed))
}
