package app.thetahatch.tvhome.cam

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.core.content.ContextCompat
import app.thetahatch.tvhome.TvHomeApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * カメラの小窓を出す・止める（ホームの本体から）。小窓は ":cam" のプロセスの CameraService。
 * 設定：cam.url（秘密：RTSP の URL。パスワード入り）、cam.name、cam.pos（tl・tr・bl・br）、cam.size（s・m・l）。
 */
object CamLink {
    private const val STATE = "app.thetahatch.tvhome.CAM_STATE"
    private val _on = MutableStateFlow(false)
    /** 小窓が出ているか（":cam" からの知らせ）。 */
    val on: StateFlow<Boolean> = _on

    fun start(app: TvHomeApp) {
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { _on.value = i.getBooleanExtra("on", false) }
        }, IntentFilter(STATE), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** ":cam" から。 */
    fun state(c: Context, on: Boolean) = c.sendBroadcast(Intent(STATE).setPackage(c.packageName).putExtra("on", on))

    fun configured(app: TvHomeApp) = app.store.hasSecret("cam.url")
    fun canOverlay(c: Context) = Settings.canDrawOverlays(c)

    /** 出す（出ていれば、位置・大きさを替えて出し直す）。返りは画面に出す言葉（空なら出せた）。 */
    fun show(app: TvHomeApp): String {
        if (!configured(app)) return "カメラの URL が まだです（せってい → カメラ）"
        if (!canOverlay(app)) return "「ほかの アプリの 上に 重ねて 表示」の 許可が いります（せってい → カメラ）"
        val s = app.store
        val i = Intent(app, CameraService::class.java)
            .putExtra(CameraService.EXTRA_URL, s.secret("cam.url"))
            .putExtra(CameraService.EXTRA_NAME, s.get("cam.name").orEmpty())
            .putExtra(CameraService.EXTRA_POS, s.get("cam.pos") ?: "br")
            .putExtra(CameraService.EXTRA_SIZE, s.get("cam.size") ?: "m")
        return runCatching { ContextCompat.startForegroundService(app, i); _on.value = true; "" }.getOrElse { "カメラを 出せません：${it.message}" }
    }

    fun hide(app: TvHomeApp) {
        runCatching { app.stopService(Intent(app, CameraService::class.java)) }
        _on.value = false
    }

    fun toggle(app: TvHomeApp): String = if (_on.value) { hide(app); "" } else show(app)

    /** 位置・大きさを替えたとき：出ていれば出し直す。 */
    fun refresh(app: TvHomeApp) { if (_on.value) show(app) }
}
