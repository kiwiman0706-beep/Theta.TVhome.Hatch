package app.thetahatch.tvhome.link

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
 * - 軽さ：待つだけのスレッド 1 本。ネットが変わったら開き直す
 */
object Remote {
    const val PORT = 8737
    private val _url = MutableStateFlow<String?>(null)
    /** QR に出す URL（動いていなければ null）。 */
    val url: StateFlow<String?> = _url
    @Volatile private var server: ServerSocket? = null
    @Volatile private var boundIp: Inet4Address? = null
    private val main = Handler(Looper.getMainLooper())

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
                runCatching { handle(app, sock) }
                runCatching { sock.close() }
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
            method == "GET" && path == "/" -> reply(sock, 200, "text/html", PAGE)
            method == "GET" && path == "/apps" -> reply(sock, 200, "application/json", apps(app).toString())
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

    private fun reply(sock: Socket, code: Int, type: String, body: String) {
        val b = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code ${if (code == 200) "OK" else "Error"}\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${b.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        sock.getOutputStream().apply { write(head.toByteArray()); write(b); flush() }
    }

    private const val PAGE_OLD = "<!doctype html><meta charset=utf-8><meta name=viewport content=\"width=device-width\"><body style=\"font:16px system-ui;background:#0c0e12;color:#eee;padding:20px\">この リンクは つかえません。テレビの ホームの 右上の QR コードを もういちど 読んでください。"

    /** リモコンのページ（スマホのブラウザ。外の物は読まない）。 */
    private val PAGE = """<!doctype html><html lang=ja><meta charset=utf-8>
<meta name=viewport content="width=device-width,initial-scale=1,user-scalable=no"><meta name=theme-color content="#0c0e12"><title>TVhome リモコン</title>
<style>
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}body{margin:0;padding:16px;font:16px system-ui,sans-serif;background:#0c0e12;color:#eceff3;max-width:480px;margin:auto}
h1{font-size:15px;color:#8a93a0;font-weight:500;letter-spacing:.08em;margin:4px 0 14px}
button{border:0;border-radius:14px;background:#1a1f27;color:#eceff3;font-size:18px;padding:14px 0;touch-action:manipulation}button:active{background:#ff8a1f;color:#1a0f05}
.pad{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin-bottom:10px}.pad button{height:72px;font-size:26px}.ok{background:#ff8a1f;color:#1a0f05;font-weight:700;border-radius:50%}
.row{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin-bottom:10px}.row4{grid-template-columns:repeat(4,1fr)}
.box{display:flex;gap:8px;margin:14px 0 6px}input{flex:1;padding:12px;font-size:16px;border-radius:10px;border:1px solid #333;background:#161a21;color:#eceff3;min-width:0}
.sub{color:#8a93a0;font-size:12px;margin:6px 0 14px}#apps{display:grid;grid-template-columns:repeat(2,1fr);gap:8px}#apps button{font-size:15px;padding:14px 6px}
#msg{position:fixed;left:16px;right:16px;bottom:16px;padding:12px;border-radius:10px;background:#2a303a;font-size:14px;opacity:0;transition:opacity .3s;pointer-events:none}
</style>
<h1>THETA // TVHOME リモコン</h1>
<div class=row><button data-a=back>↩ もどる</button><button data-a=home>⌂ ホーム</button><button data-a=menu>☰ メニュー</button></div>
<div class=pad><span></span><button data-a=up>▲</button><span></span><button data-a=left>◀</button><button class=ok data-a=ok>OK</button><button data-a=right>▶</button><span></span><button data-a=down>▼</button><span></span></div>
<div class="row row4"><button data-a=prev>⏮</button><button data-a=play>⏯</button><button data-a=next>⏭</button><button data-a=voice>🎤</button></div>
<div class=row><button data-a=voldown>🔉 −</button><button data-a=mute>🔇</button><button data-a=volup>🔊 ＋</button></div>
<div class=box><input id=q placeholder="きくこと・いれる もじ" enterkeyhint=send><button id=ask style="padding:0 16px">きく</button></div>
<div class=box style="margin-top:0"><button id=type style="flex:1;font-size:14px;padding:10px">テレビの 入力欄に いれる</button></div>
<p class=sub>きく：Gemini で しらべる・「あした 3じに はいしゃの よてい いれて」なども。🎤：テレビの マイクで きく</p>
<div id=apps></div>
<div id=msg></div>
<script>
const T=new URLSearchParams(location.search).get('t');const M=document.getElementById('msg');let mt;
function say(s){if(!s)return;M.textContent=s;M.style.opacity=1;clearTimeout(mt);mt=setTimeout(()=>M.style.opacity=0,2500)}
function send(a,v){navigator.vibrate&&navigator.vibrate(8);fetch('/a?t='+T,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:'a='+a+(v!=null?'&v='+encodeURIComponent(v):'')}).then(r=>r.text()).then(say).catch(()=>say('テレビに とどきません（家の Wi-Fi？）'))}
document.querySelectorAll('[data-a]').forEach(b=>b.onclick=()=>send(b.dataset.a));
const q=document.getElementById('q');
document.getElementById('ask').onclick=()=>{send('ask',q.value);q.value=''};
document.getElementById('type').onclick=()=>send('type',q.value);
q.onkeydown=e=>{if(e.key==='Enter'){send('ask',q.value);q.value=''}};
fetch('/apps?t='+T).then(r=>r.json()).then(l=>{const d=document.getElementById('apps');l.forEach(x=>{const b=document.createElement('button');b.textContent=(x.icon?x.icon+' ':'')+x.label;b.onclick=()=>send('open',x.id);d.appendChild(b)})}).catch(()=>{});
</script></html>"""
}
