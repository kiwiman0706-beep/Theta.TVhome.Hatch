package app.thetahatch.tvhome.link

import app.thetahatch.tvhome.cam.CamLink
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import app.thetahatch.tvhome.MainActivity
import app.thetahatch.tvhome.TvHomeApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * スマホのリモコン：ホームの右上の小さな QR をスマホで読むと、リモコンのページが開く（家の LAN の中だけ）。
 * - 十字・決定・戻る・メニュー・ホーム、文字（Gemini に聞く・入力欄に入れる）、こえで きく、
 *   ★のアプリと入力（HDMI など）を開く、再生・一時停止・次・前、音量
 * - TVhome が前のときは TVhome にキーを渡す。ほかのアプリの上では、ユーザー補助（RemoteAccess）が入っていれば
 *   ホーム・戻る（Android 13 からは十字・決定も）。再生と音量は、どのアプリの上でも
 * - 合言葉は QR に入れる（Store の秘密 remote.token、せっていで作り直せる）。LAN の中の相手だけ受ける。HTTP（暗号化なし）
 * - さがす（NAS・ろくが・はいしん）、ライブラリ、いま再生中（位置を動かす）、URL をテレビで（RemoteApi・Subs）。ページは assets/remote.html
 * - 軽さ：待つだけのスレッド 1 本＋受けた分を 4 本まで（絵を作る間もボタンが止まらないように）。ネットが変わったら開き直す
 */
object Remote {
    const val PORT = 8737
    private val _url = MutableStateFlow<String?>(null)
    /** QR に出す URL（動いていなければ null）。 */
    val url: StateFlow<String?> = _url
    @Volatile private var server: ServerSocket? = null
    @Volatile private var boundIp: Inet4Address? = null
    private val main = Handler(Looper.getMainLooper())
    private val workers by lazy {
        java.util.concurrent.ThreadPoolExecutor(1, 4, 30, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.LinkedBlockingQueue(64)) { r -> Thread(r, "remote-w").apply { isDaemon = true } }
    }

    fun token(app: TvHomeApp): String =
        app.store.secret("remote.token").ifEmpty { newToken(app) }

    fun newToken(app: TvHomeApp): String {
        val t = ByteArray(9).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        app.store.setSecret("remote.token", t)
        boundIp?.let { ip -> server?.let { _url.value = "http://${ip.hostAddress}:${it.localPort}/?t=$t" } }
        return t
    }

    fun setForTest(u: String?) { _url.value = u }

    fun enabled(app: TvHomeApp) = app.store.get("remote.off") != "1"

    /** 動かす（IP が変わったら開き直す）。止めてあれば止める。 */
    @Synchronized fun ensure(app: TvHomeApp) {
        val ip = if (enabled(app)) PhoneInput.lanIp(app) else null
        if (ip == boundIp && (ip == null || server != null)) return
        stop()
        if (ip == null) return
        val ss = ServerSocket().apply { reuseAddress = true }
        val ok = runCatching { ss.bind(InetSocketAddress(ip, PORT)) }.isSuccess || runCatching { ss.bind(InetSocketAddress(ip, 0)) }.isSuccess
        if (!ok) { runCatching { ss.close() }; return }
        server = ss; boundIp = ip
        _url.value = "http://${ip.hostAddress}:${ss.localPort}/?t=${token(app)}"
        thread(name = "remote", isDaemon = true) {
            while (server === ss) {
                val sock = runCatching { ss.accept() }.getOrNull() ?: break
                runCatching { workers.execute { runCatching { handle(app, sock) }; runCatching { sock.close() } } }.onFailure { runCatching { sock.close() } }
            }
        }
    }

    @Synchronized fun stop() {
        runCatching { server?.close() }
        server = null; boundIp = null; _url.value = null
    }

    private fun handle(app: TvHomeApp, sock: Socket) {
        // 家の LAN（プライベートの番地）からだけ
        val from = sock.inetAddress
        if (!(from.isSiteLocalAddress || from.isLoopbackAddress || from.isLinkLocalAddress)) return
        sock.soTimeout = 8_000
        val r = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
        val line = r.readLine() ?: return
        val method = line.substringBefore(' ')
        val target = line.substringAfter(' ').substringBefore(' ')
        var length = 0
        while (true) {
            val h = r.readLine() ?: break
            if (h.isEmpty()) break
            if (h.lowercase().startsWith("content-length:")) length = h.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        val path = target.substringBefore('?')
        val q = PhoneInput.parse(target.substringAfter('?', ""))
        if (q["t"] != token(app)) return reply(sock, 403, "text/html", PAGE_OLD)
        when {
            method == "GET" && path == "/" -> reply(sock, 200, "text/html", page(app))
            method == "GET" && path == "/apps" -> reply(sock, 200, "application/json", apps(app).toString())
            method == "GET" && path == "/find" -> json(sock) { RemoteApi.find(app, q["q"].orEmpty()) }
            method == "GET" && path == "/lib" -> json(sock) { RemoteApi.lib(app, q["k"].orEmpty(), q["d"].orEmpty()) }
            method == "GET" && path == "/now" -> json(sock) { RemoteApi.now(app) }
            method == "GET" && path == "/services" -> json(sock) {
                JSONObject().put("installed", JSONArray(Subs.installed(app).map { it.key }))
                    .put("all", JSONArray().also { a -> Subs.SERVICES.forEach { a.put(JSONObject().put("key", it.key).put("label", it.label)) } })
            }
            method == "GET" && path == "/subs" -> json(sock) {
                val s = app.store
                val (items, source) = Subs.search(q["q"].orEmpty(), q["s"].orEmpty().split(',').filter { it.isNotBlank() }.toSet(),
                    s.secret("tmdb.key"), s.secret("gemini.key"), s.get("gemini.model")?.ifBlank { null } ?: "gemini-2.5-flash")
                JSONObject().put("source", source).put("items", JSONArray().also { a -> items.forEach { t ->
                    a.put(JSONObject().put("title", t.title).put("year", t.year).put("kind", t.kind).put("poster", t.poster)
                        .put("offers", JSONArray().also { o -> t.offers.forEach { o.put(JSONObject().put("service", it.service).put("type", it.type)) } }))
                } })
            }
            method == "GET" && path == "/thumb" -> {
                val b = runCatching { RemoteApi.thumb(app, q["k"].orEmpty(), q["p"].orEmpty(), q["m"]?.toLongOrNull() ?: 0, q["d"] == "1") }.getOrNull()
                if (b == null) reply(sock, 404, "text/plain", "") else replyBytes(sock, 200, "image/jpeg", b, "max-age=86400")
            }
            method == "POST" && path == "/a" && length <= 8 * 1024 -> {
                val buf = CharArray(length)
                var n = 0
                while (n < length) { val k = r.read(buf, n, length - n); if (k < 0) break; n += k }
                val f = PhoneInput.parse(String(buf, 0, n))
                reply(sock, 200, "text/plain", act(app, f["a"].orEmpty(), f["v"].orEmpty()))
            }
            else -> reply(sock, 404, "text/plain", "")
        }
    }

    /** ★のアプリと、テレビの入口（テレビ・HDMI など）。 */
    private fun apps(app: TvHomeApp): JSONArray {
        val a = JSONArray()
        app.state.entries.value.filter { it.intent != null }.forEach { e -> a.put(JSONObject().put("id", "entry:" + e.key).put("label", e.label).put("icon", e.icon)) }
        val all = app.state.apps.value.associateBy { it.pkg }
        app.store.favorites.mapNotNull { all[it] }.forEach { x -> a.put(JSONObject().put("id", "app:" + x.pkg).put("label", x.label).put("icon", "")) }
        return a
    }

    private val KEYS = mapOf(
        "up" to KeyEvent.KEYCODE_DPAD_UP, "down" to KeyEvent.KEYCODE_DPAD_DOWN, "left" to KeyEvent.KEYCODE_DPAD_LEFT,
        "right" to KeyEvent.KEYCODE_DPAD_RIGHT, "ok" to KeyEvent.KEYCODE_DPAD_CENTER, "back" to KeyEvent.KEYCODE_BACK, "menu" to KeyEvent.KEYCODE_MENU,
    )
    private val MEDIA = mapOf("play" to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "next" to KeyEvent.KEYCODE_MEDIA_NEXT, "prev" to KeyEvent.KEYCODE_MEDIA_PREVIOUS)

    /** 1 つの操作。返すのはスマホに出す短い言葉（空ならなにも出さない）。 */
    fun act(app: TvHomeApp, a: String, v: String): String {
        val front = MainActivity.front
        when {
            a in KEYS -> {
                val code = KEYS.getValue(a)
                if (front != null) { main.post { key(front, code) }; return "" }
                val acc = RemoteAccess.instance
                return when {
                    acc == null -> if (a == "back") "ほかの アプリの 上では つかえません（ユーザー補助を いれると つかえます）" else "ほかの アプリの 中は テレビの リモコンで（ユーザー補助を いれると ホーム・もどる が つかえます）"
                    a == "back" -> { acc.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); "" }
                    Build.VERSION.SDK_INT >= 33 && a != "menu" -> { acc.dpad(a); "" }
                    else -> "ほかの アプリの 中の 十字は テレビの リモコンで"
                }
            }
            a == "home" -> {
                RemoteAccess.instance?.let { it.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME); return "" }
                open(app, "home"); return ""
            }
            a in MEDIA -> { media(app, MEDIA.getValue(a)); return "" }
            a == "start" -> return RemoteApi.play(app, v)
            a == "seek" -> return RemoteApi.seek(app, true, v.toDoubleOrNull() ?: return "")
            a == "skip" -> {
                val sec = v.toDoubleOrNull() ?: return ""
                val r = RemoteApi.seek(app, false, sec)
                if (r == "KEY") { media(app, if (sec < 0) KeyEvent.KEYCODE_MEDIA_REWIND else KeyEvent.KEYCODE_MEDIA_FAST_FORWARD); return "" }
                return r
            }
            a == "pause" -> {
                if (PlayLink.currentVideo() != null) PlayLink.command(app, "pause")
                else if (kotlinx.coroutines.runBlocking { app.state.music.snapshot() } != null) kotlinx.coroutines.runBlocking { app.state.music.toggle() }
                else media(app, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                return ""
            }
            a == "vsub" || a == "vaudio" -> { if (PlayLink.currentVideo() == null) return "えいがの ときだけ"; PlayLink.command(app, a.drop(1)); return "" }
            a == "stop" -> {
                if (PlayLink.currentVideo() != null) PlayLink.command(app, "stop")
                else if (kotlinx.coroutines.runBlocking { app.state.music.snapshot() } != null) kotlinx.coroutines.runBlocking { app.state.music.stop() }
                else media(app, KeyEvent.KEYCODE_MEDIA_STOP)
                return ""
            }
            a == "url" -> return RemoteApi.url(app, v)
            a == "cam" -> {
                val cam = CamLink
                val r = when (v) { "on" -> cam.show(app); "off" -> { cam.hide(app); "" }; else -> cam.toggle(app) }
                return r.ifEmpty { if (cam.on.value) "カメラを うつしました" else "カメラを とめました" }
            }
            a == "sopen" -> {
                val key = v.substringBefore('|'); val title = v.substringAfter('|', "")
                val i = Subs.open(app, key, title) ?: return "テレビに その アプリが ありません"
                main.post { app.state.launch(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                return "テレビで ひらきます"
            }
            a == "volup" || a == "voldown" || a == "mute" -> {
                val am = app.getSystemService(AudioManager::class.java) ?: return "おんりょうを かえられません"
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, when (a) { "volup" -> AudioManager.ADJUST_RAISE; "voldown" -> AudioManager.ADJUST_LOWER; else -> AudioManager.ADJUST_TOGGLE_MUTE }, AudioManager.FLAG_SHOW_UI)
                return ""
            }
            a == "ask" -> {
                if (v.isBlank()) return "もじを いれてね"
                app.state.askOpen.value = "search" to false
                app.state.askQuery.value = v.trim()
                open(app, "ask"); return "テレビで きいています"
            }
            a == "voice" -> {
                app.state.askOpen.value = "search" to true
                app.state.voiceTick.value++
                open(app, "ask"); return "テレビに はなしてね"
            }
            a == "type" -> {
                if (front == null) return "テレビの 入力欄が ひらいていません"
                app.state.remoteText.value = v
                return "おくりました"
            }
            a == "open" -> {
                val e = app.state.entries.value.firstOrNull { "entry:" + it.key == v }?.intent
                    ?: app.state.apps.value.firstOrNull { "app:" + it.pkg == v }?.intent
                    ?: return "みつかりません"
                main.post { app.state.launch(e) }
                return ""
            }
        }
        return "？"
    }

    private fun key(act: MainActivity, code: Int) {
        val t = SystemClock.uptimeMillis()
        act.window.callback.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        act.window.callback.dispatchKeyEvent(KeyEvent(t, t + 50, KeyEvent.ACTION_UP, code, 0))
    }

    private fun media(app: TvHomeApp, code: Int) {
        val am = app.getSystemService(AudioManager::class.java) ?: return
        val t = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }

    /** TVhome の画面を前に出す（ホームの先頭・きく）。 */
    private fun open(app: TvHomeApp, screen: String) = main.post {
        runCatching { app.startActivity(Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_SCREEN, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
    }

    private fun reply(sock: Socket, code: Int, type: String, body: String) = replyBytes(sock, code, "$type; charset=utf-8", body.toByteArray(Charsets.UTF_8))

    private fun replyBytes(sock: Socket, code: Int, type: String, b: ByteArray, cache: String = "no-store") {
        val head = "HTTP/1.1 $code ${if (code == 200) "OK" else "Error"}\r\nContent-Type: $type\r\nContent-Length: ${b.size}\r\nCache-Control: $cache\r\nConnection: close\r\n\r\n"
        sock.getOutputStream().apply { write(head.toByteArray()); write(b); flush() }
    }

    /** JSON で返す。NAS に届かないなどは {"error": …}。 */
    private fun json(sock: Socket, f: () -> JSONObject) =
        reply(sock, 200, "application/json", runCatching(f).getOrElse { JSONObject().put("error", it.message ?: "うまく いきません").put("items", JSONArray()) }.toString())

    @Volatile private var pageCache: String? = null
    private fun page(app: TvHomeApp) = pageCache ?: app.assets.open("remote.html").use { String(it.readBytes(), Charsets.UTF_8) }.also { pageCache = it }

    private const val PAGE_OLD = "<!doctype html><meta charset=utf-8><meta name=viewport content=\"width=device-width\"><body style=\"font:16px system-ui;background:#0c0e12;color:#eee;padding:20px\">この リンクは つかえません。テレビの ホームの 右上の QR コードを もういちど 読んでください。"

}
