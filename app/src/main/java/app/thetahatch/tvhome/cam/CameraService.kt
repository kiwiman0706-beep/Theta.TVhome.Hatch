package app.thetahatch.tvhome.cam

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import dev.jdtech.mpv.MPVLib

/**
 * カメラ（RTSP）の小窓。ホームと**別のプロセス**（":cam"）。音は出さない（音声を読まない）。
 * - ほかのアプリの上にも重ねる（「ほかのアプリの上に重ねて表示」の許可。テレビでは ADB で付ける：docs/ADB.md §5.7）
 * - 小窓はリモコンの操作を取らない（下のアプリをそのまま操作できる）。止めるのはホーム（カメラのタイル）かスマホのリモコン
 * - 長く映し続ける：切れたら 5 秒ごとに つなぎ直す。テレビの画面が消えたら止める
 * - 軽く：カメラの低画質の映像（Tapo なら stream2）を使う。動画の部品が取れなければ mpv がソフトで再生する
 */
class CameraService : Service() {
    private var mpv: MPVLib? = null
    private var view: View? = null
    private var label: TextView? = null
    private val main = Handler(Looper.getMainLooper())
    private var url = ""
    private var attached = false
    private var stopping = false

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { stopSelf() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val u = intent?.getStringExtra(EXTRA_URL).orEmpty()
        foreground()
        if (u.isBlank() || !Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
        val name = intent?.getStringExtra(EXTRA_NAME).orEmpty()
        val pos = intent?.getStringExtra(EXTRA_POS) ?: "br"
        val size = intent?.getStringExtra(EXTRA_SIZE) ?: "m"
        if (view == null) {
            url = u
            show(name, pos, size)
            ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        } else {
            // 位置・大きさ・カメラが変わった：出し直す
            hide(); url = u; show(name, pos, size)
        }
        CamLink.state(this, true)
        return START_NOT_STICKY
    }

    private fun foreground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "カメラの小窓", NotificationManager.IMPORTANCE_MIN))
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(android.R.drawable.presence_video_online).setContentTitle("カメラを 映しています").setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(NOTE_ID, n)
    }

    private fun show(name: String, pos: String, size: String) {
        val wm = getSystemService(WindowManager::class.java)
        val dm = resources.displayMetrics
        val d = dm.density
        val w = (dm.widthPixels * widthRatio(size)).toInt()
        val h = w * 9 / 16
        val root = FrameLayout(this).apply {
            background = GradientDrawable().apply { setColor(Color.BLACK); cornerRadius = 12 * d; setStroke((2 * d).toInt(), 0x99FFFFFF.toInt()) }
            clipToOutline = true
            setPadding((2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt())
        }
        val surface = SurfaceView(this)
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        val tag = TextView(this).apply {
            text = "📷 " + name.ifBlank { "カメラ" }
            setTextColor(Color.WHITE); textSize = 13f
            setPadding((8 * d).toInt(), (3 * d).toInt(), (8 * d).toInt(), (3 * d).toInt())
            background = GradientDrawable().apply { setColor(0x99000000.toInt()); cornerRadius = 8 * d }
        }
        label = tag
        root.addView(tag, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins((6 * d).toInt(), (6 * d).toInt(), 0, 0) })
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(w, h, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            gravity = gravity(pos)
            x = (32 * d).toInt(); y = (32 * d).toInt()
        }
        wm.addView(root, lp)
        view = root
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) { start(holder) }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) { mpv?.setPropertyString("android-surface-size", "${w}x$h") }
            override fun surfaceDestroyed(holder: SurfaceHolder) { detach() }
        })
    }

    private fun start(holder: SurfaceHolder) {
        val m = mpv ?: MPVLib.create(this)?.also { m ->
            mapOf(
                "config" to "no", "vo" to "gpu", "gpu-context" to "android", "opengl-es" to "yes",
                "hwdec" to "mediacodec,mediacodec-copy", "hwdec-codecs" to "h264,hevc",
                "aid" to "no", "sid" to "no", // 音は出さない（読まない）
                "rtsp-transport" to "tcp", "network-timeout" to "10",
                "cache" to "no", "demuxer-max-bytes" to "4MiB", "demuxer-max-back-bytes" to "0", "untimed" to "yes",
                "vd-lavc-threads" to "2", "keepaspect" to "yes", "force-window" to "no", "idle" to "yes",
            ).forEach { (k, v) -> m.setOptionString(k, v) }
            if (Build.MODEL in SIMPLE_GPU) m.setOptionString("gpu-dumb-mode", "yes")
            m.init()
            m.observeProperty("idle-active", FORMAT_FLAG)
            m.addObserver(object : MPVLib.EventObserver {
                override fun eventProperty(property: String) {}
                override fun eventProperty(property: String, value: Long) {}
                override fun eventProperty(property: String, value: Double) {}
                // 何も映していない（切れた・つながらない）：つなぎ直す。別の URL に替える途中は idle にならない
                override fun eventProperty(property: String, value: Boolean) { if (property == "idle-active" && value) main.post { retry() } }
                override fun eventProperty(property: String, value: String) {}
                override fun event(eventId: Int) { if (eventId == EVENT_PLAYBACK_RESTART) main.post { label?.alpha = 1f } }
            })
            mpv = m
        } ?: run { stopSelf(); return }
        m.attachSurface(holder.surface)
        m.setOptionString("force-window", "yes")
        m.setPropertyString("vo", "gpu")
        attached = true
        m.command(arrayOf("loadfile", url))
    }

    private fun retry() {
        if (stopping || !attached || view == null) return
        label?.alpha = 0.5f
        main.removeCallbacksAndMessages(RETRY)
        main.postAtTime({ if (!stopping && attached) mpv?.command(arrayOf("loadfile", url)) }, RETRY, android.os.SystemClock.uptimeMillis() + 5_000)
    }

    private fun detach() {
        attached = false
        mpv?.let { it.setPropertyString("vo", "null"); it.setOptionString("force-window", "no"); it.detachSurface() }
    }

    private fun hide() {
        main.removeCallbacksAndMessages(RETRY)
        mpv?.command(arrayOf("stop"))
        view?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }
        view = null; label = null
    }

    override fun onDestroy() {
        stopping = true
        main.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screenOff) }
        hide()
        runCatching { mpv?.destroy() }
        mpv = null
        CamLink.state(this, false)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_NAME = "name"
        const val EXTRA_POS = "pos"
        const val EXTRA_SIZE = "size"
        const val ACTION_STOP = "app.thetahatch.tvhome.CAM_STOP"
        private const val CHANNEL = "cam"
        private const val NOTE_ID = 7301
        private val RETRY = Any()
        private val SIMPLE_GPU = setOf("R4-SH", "AQUOS-TVJ21-2")
        private const val FORMAT_FLAG = 3
        private const val EVENT_PLAYBACK_RESTART = 21

        /** 小・中・大：画面の幅の 22％・30％・40％。 */
        fun widthRatio(size: String) = when (size) { "s" -> 0.22f; "l" -> 0.40f; else -> 0.30f }

        fun gravity(pos: String) = when (pos) {
            "tl" -> Gravity.TOP or Gravity.START
            "tr" -> Gravity.TOP or Gravity.END
            "bl" -> Gravity.BOTTOM or Gravity.START
            else -> Gravity.BOTTOM or Gravity.END
        }
    }
}
