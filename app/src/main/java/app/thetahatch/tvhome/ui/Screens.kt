package app.thetahatch.tvhome.ui

import app.thetahatch.tvhome.cam.CamLink
import app.thetahatch.tvhome.link.Remote
import app.thetahatch.tvhome.link.RemoteAccess
import app.thetahatch.tvhome.nas.Kind
import app.thetahatch.tvhome.link.PhoneInput
import app.thetahatch.tvhome.link.Qr
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import app.thetahatch.tvhome.rescue.Rescue
import app.thetahatch.tvhome.rescue.RescueActivity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.speech.RecognizerIntent
import app.thetahatch.tvhome.data.Recording
import app.thetahatch.tvhome.data.Recordings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.thetahatch.tvhome.TvHomeApp
import app.thetahatch.tvhome.data.Place
import app.thetahatch.tvhome.data.Weather
import app.thetahatch.tvhome.hub.Catalog
import app.thetahatch.tvhome.hub.UpdateHub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val LAYOUTS = listOf("bar", "kids", "simple")
val SKINS = listOf("dark", "system", "light", "pop", "alert", "scifi", "term", "braun", "soft", "window", "lcd", "aurum")

@Composable
fun Page(title: String, first: FocusRequester, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 96.dp, vertical = 27.dp)) {
        item { T(title, size = 44.sp, font = headFont(), weight = FontWeight.Light, modifier = Modifier.padding(bottom = 12.dp)) }
        content()
        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
fun SettingsScreen(app: TvHomeApp, go: (String) -> Unit, askPin: (String, (String) -> Unit) -> Unit) {
    val s = app.store
    val first = remember { FocusRequester() }
    val tick by app.state.tick.collectAsState()
    val entries by app.state.entries.collectAsState()
    var placeQuery by remember { mutableStateOf("") }
    var places by remember { mutableStateOf<List<Place>>(emptyList()) }
    var placeMsg by remember { mutableStateOf<String?>(null) }
    var askPlace by remember { mutableStateOf(false) }
    // 文字を入れる（見出し・キー・伏せ字）
    var textAsk by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    val scope = rememberCoroutineScope()
    val p = LocalPalette.current
    val changed = { app.settingsChanged() }
    // tick を読む（ADB などで変わったら描き直す）
    @Suppress("UNUSED_EXPRESSION") tick

    textAsk?.let { (title, key, secret) ->
        TextPrompt(title, if (secret) "" else s.get(key).orEmpty(), secret, { v ->
            if (secret) s.setSecret(key, v.trim()) else s.put(key, v.trim())
            if (key.startsWith("nas.")) { app.state.dsm.reset(); app.state.refreshShelves(force = true) }
            textAsk = null; changed()
        }, { textAsk = null })
        return
    }
    if (askPlace) {
        TextPrompt("天気の ちいき（地名で さがす）", "", false, { v ->
            askPlace = false
            placeQuery = v.trim()
            if (placeQuery.isNotEmpty()) scope.launch {
                placeMsg = "さがしています…"
                places = runCatching { withContext(Dispatchers.IO) { Weather.search(placeQuery) } }.getOrElse { placeMsg = "さがせません：${it.message}"; emptyList() }
                if (places.isNotEmpty()) placeMsg = null else if (placeMsg == "さがしています…") placeMsg = "見つかりません"
            }
        }, { askPlace = false })
        return
    }
    Page("せってい", first) {
        item { SectionTitle("見た目") }
        item {
            val names = mapOf("kids" to "キッズ", "bar" to "クロスバー", "simple" to "たな")
            RowButton("ホームの形", names[s.layout] ?: s.layout, focusRequester = first, onClick = {
                s.layout = LAYOUTS[(LAYOUTS.indexOf(s.layout) + 1) % LAYOUTS.size]; changed()
            }, note = "クロスバー（右に時計・てんき・よてい）・キッズ（キッズホーム風）・たな（横の棚）")
        }
        item {
            RowButton("キッズの いろ", kidThemeById(s.kidTheme).let { it.mascot + " " + it.name }, onClick = {
                val i = KidThemes.indexOfFirst { it.id == s.kidTheme }
                s.kidTheme = KidThemes[(i + 1) % KidThemes.size].id; changed()
            }, note = "ホームの形が「キッズ」のとき")
        }
        item {
            RowButton("スキン", s.skin, onClick = {
                s.skin = SKINS[(SKINS.indexOf(s.skin) + 1) % SKINS.size]; changed()
            }, note = "クロスバー・たな・設定の画面の色（シリーズ共通のスキン）")
        }

        item {
            val recs by app.state.recordings.collectAsState()
            if (recs.isNotEmpty()) Column {
                SectionTitle("録画")
                val modes = listOf("local", "gemini", "off")
                val names = mapOf("local" to "番組ごと（手元）", "gemini" to "番組ごと（Gemini）", "off" to "まとめない")
                val cur = app.state.recGrouping()
                RowButton("録画のまとめ方", names[cur] ?: cur, onClick = {
                    s.put("rec.grouping", modes[(modes.indexOf(cur) + 1) % modes.size]); app.state.regroupRecordings(); changed()
                }, note = "手元：題名でまとめる（軽い・オフライン）。Gemini：題名を送って賢くまとめる（Gemini のキーが要る）。まとめない：録画を平らに並べる" +
                    (if (cur == "gemini" && !s.hasSecret("gemini.key")) "／Gemini のキーが未設定（手元でまとめます）" else ""))
            }
        }

        item { SectionTitle("子ども") }
        item { RowButton("子どもモード", if (s.kidsMode) "オン" else "オフ", onClick = { s.kidsMode = !s.kidsMode; changed() }, note = "オン：すきなアプリとテレビだけを出し、ほかはおうちの人の番号で") }
        item {
            RowButton("おうちの人の番号", if (s.hasPin()) "設定済み" else "なし", onClick = {
                askPin("新しい番号（4 けた。空で消す）") { pin -> s.setPin(pin); changed(); app.toast(if (pin.isEmpty()) "番号を消しました" else "番号を決めました") }
            }, note = "設定・更新・アプリの並べ替えを守ります")
        }

        item { SectionTitle("天気") }
        item {
            RowButton("天気の ちいき", Place.decode(s.weatherPlace)?.name?.ifEmpty { "設定済み" } ?: "なし", onClick = { askPlace = true },
                note = "ボタンを押すと 地名を 入れられます（例：横浜）。出てきた 候補から えらぶ")
        }
        placeMsg?.let { m -> item { T(m, size = 20.sp, color = p.muted) } }
        items(places) { pl -> RowButton(pl.name, "%.2f, %.2f".format(pl.lat, pl.lon), onClick = { s.weatherPlace = pl.encode(); places = emptyList(); changed() }) }

        item { SectionTitle("スマホで いれる") }
        item { RowButton("📱 スマホで まとめて いれる", null, focusRequester = null, onClick = { app.state.phoneInput("all") }, note = "テレビに QR コードを 出します。スマホで 読んで、NAS・Gemini の せっていを 貼り付けて おくる（家の LAN の中だけ・5 分）") }

        item { SectionTitle("スマホの リモコン") }
        item {
            val rurl by Remote.url.collectAsState()
            val on = Remote.enabled(app).also { tick }
            RowButton("📱 スマホの リモコン", if (on) "つかう" else "とめている", onClick = {
                s.put("remote.off", if (on) "1" else "0"); changed()
                scope.launch(Dispatchers.IO) { Remote.ensure(app) }
            }, note = if (on) (rurl?.substringBefore("?")?.let { "ホームの 右上の QR を スマホで 読む（$it・家の Wi-Fi の中だけ）" } ?: "LAN に つながると うごきます") else "とめている あいだは QR も 出ません")
        }
        item {
            RowButton("🔑 リモコンの あいことばを かえる", null, onClick = {
                Remote.newToken(app); app.toast("かえました。スマホで QR を 読みなおしてね")
            }, note = "いままで 読んだ スマホは つかえなく なります")
        }
        item {
            val acc = RemoteAccess.instance != null
            T(if (acc) "ユーザー補助：はいっています（ほかの アプリの 上でも ホーム・もどる）" else "ユーザー補助：まだ（ほかの アプリの 上で ホーム・もどる を つかうときは ADB で いれる。docs/ADB.md §5.6）", size = 16.sp, color = p.muted, lines = 2)
        }

        item { SectionTitle("えいがの 一覧") }
        item {
            val on = s.get("video.anim") != "0"
            RowButton("🎞 サムネを うごかす", if (on) "うごかす" else "とめる", onClick = { s.put("video.anim", if (on) "0" else "1"); changed() },
                note = "NAS の _サムネ に コマが ある えいがは、一覧で 0.5 びょう ごとに コマ送り（Android の「アニメーションを 減らす」でも とまる）")
        }

        item { SectionTitle("カメラ（小さな まど）") }
        item {
            val camOn by CamLink.on.collectAsState()
            RowButton("📷 カメラを うつす", if (camOn) "うつしている" else "とめている", onClick = {
                CamLink.toggle(app).takeIf { it.isNotEmpty() }?.let { app.toast(it) }
            }, note = "ほかの アプリを ひらいても 小さな まどで のこります（音は 出ません）。とめるのは ここか ホームの カメラか スマホ")
        }
        item { RowButton("カメラの URL（RTSP）", if (s.hasSecret("cam.url")) "設定済み" else "未設定", onClick = { textAsk = Triple("カメラの RTSP の URL（例 rtsp://ユーザー:パスワード@192.168.x.x:554/stream2）", "cam.url", true) }, note = "Tapo は カメラの アカウントで、低画質の stream2 が 軽い。テレビの中で 暗号化して 持ちます") }
        item { RowButton("📱 カメラの せっていを スマホで いれる", null, onClick = { app.state.phoneInput("cam") }) }
        item { RowButton("なまえ", s.get("cam.name")?.ifBlank { null } ?: "カメラ", onClick = { textAsk = Triple("カメラの なまえ（例 こどもべや）", "cam.name", false) }) }
        item {
            val pos = s.get("cam.pos") ?: "br"
            val names = mapOf("br" to "右下", "bl" to "左下", "tr" to "右上", "tl" to "左上")
            RowButton("ばしょ", names[pos] ?: "右下", onClick = {
                val order = listOf("br", "bl", "tl", "tr"); s.put("cam.pos", order[(order.indexOf(pos) + 1) % order.size]); changed()
                CamLink.refresh(app)
            })
        }
        item {
            val size = s.get("cam.size") ?: "m"
            val names = mapOf("s" to "小", "m" to "中", "l" to "大")
            RowButton("おおきさ", names[size] ?: "中", onClick = {
                val order = listOf("s", "m", "l"); s.put("cam.size", order[(order.indexOf(size) + 1) % order.size]); changed()
                CamLink.refresh(app)
            })
        }
        item {
            val ok = CamLink.canOverlay(app).also { tick }
            RowButton("ほかの アプリの 上に 重ねる", if (ok) "許可あり" else "まだ", onClick = {
                val i = android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + app.packageName))
                if (ok || !app.state.launch(i)) app.toast(if (ok) "許可されています" else "テレビの せっていに ありません。ADB で いれてね（docs/ADB.md §5.7）")
            }, note = if (ok) "ほかの アプリの 上にも うつせます" else "テレビの せっていに 無いときは ADB：appops set app.thetahatch.tvhome SYSTEM_ALERT_WINDOW allow")
        }

        item { SectionTitle("NAS（おんがく・えいが・ほん）") }
        item { RowButton("📱 NAS の せっていを スマホで いれる", null, onClick = { app.state.phoneInput("nas") }) }
        item {
            val err by app.state.nasError.collectAsState()
            val otp by app.state.nasNeedsOtp.collectAsState()
            val shelvesNow by app.state.shelves.getValue(Kind.MUSIC).collectAsState()
            RowButton("接続を確かめる", if (shelvesNow.isNotEmpty()) "OK（棚 ${shelvesNow.size}）" else if (app.state.dsm.configured) "未確認" else "未設定",
                onClick = { app.state.dsm.reset(); app.state.refreshShelves(force = true) },
                note = err ?: "DSM の File Station でつなぎます（Theta Movie Hatch・Book Hatch と同じ）。家の外は Tailscale")
            if (otp) RowButton("2 段階認証の確認コードを入れる", null, onClick = {
                askPin("確認コード（6 けた）") { code -> app.state.dsm.setOtp(code); app.state.refreshShelves(force = true) }
            }, note = "1 回入れれば、次から要りません")
        }
        item { RowButton("NAS の URL", s.get("nas.url")?.ifBlank { null } ?: "未設定", onClick = { textAsk = Triple("NAS の URL（例 http://nas.tailXXXX.ts.net:5000 か 192.168.x.x）", "nas.url", false) }) }
        item { RowButton("ユーザー名", s.get("nas.user")?.ifBlank { null } ?: "未設定", onClick = { textAsk = Triple("NAS のユーザー名", "nas.user", false) }) }
        item { RowButton("パスワード", if (s.hasSecret("nas.password")) "設定済み" else "未設定", onClick = { textAsk = Triple("NAS のパスワード", "nas.password", true) }, note = "テレビの中で暗号化して持ちます。ADB の SET_SECRET でも入れられます") }
        items(Kind.entries.toList(), key = { "root-" + it.key }) { k ->
            RowButton("${k.label}の フォルダ", app.state.root(k), onClick = { textAsk = Triple("${k.label}の 共有フォルダ（例 ${k.defaultRoot}）", k.rootKey, false) })
        }

        item { SectionTitle("Gemini（きく）") }
        item { RowButton("📱 Gemini の せっていを スマホで いれる", null, onClick = { app.state.phoneInput("gemini") }) }
        item { RowButton("Gemini の API キー", if (s.hasSecret("gemini.key")) "設定済み" else "未設定", onClick = { textAsk = Triple("Gemini の API キー（Google AI Studio で作る）", "gemini.key", true) }, note = "じぶんの キーで つかいます。テレビの中で 暗号化して 持ちます。ADB の SET_SECRET でも") }
        item { RowButton("モデル", s.get("gemini.model")?.ifBlank { null } ?: "gemini-2.5-flash", onClick = { textAsk = Triple("Gemini のモデル（例 gemini-2.5-flash）", "gemini.model", false) }) }
        item { RowButton("TMDB の API キー", if (s.hasSecret("tmdb.key")) "設定済み" else "未設定", onClick = { textAsk = Triple("TMDB の API キー（themoviedb.org で無料）", "tmdb.key", true) }, note = "スマホの リモコンで「はいしん」を さがす ときに。無ければ Gemini で しらべます") }

        item { SectionTitle("カレンダー") }
        item {
            val err by app.state.calendarError.collectAsState()
            RowButton("Google カレンダー", if (s.googleCalendar) "つないでいる" else "つないでいない", onClick = { app.state.connectGoogle() },
                note = (err?.let { "$it ・ " } ?: "") + "押すと、テレビの Google アカウント（家族の共用アカウント）で許可して読み直します。出すのは Google カレンダーで「表示」にしているカレンダー")
        }
        if (s.googleCalendar) item { RowButton("Google カレンダーを はずす", null, onClick = { s.googleCalendar = false; changed() }) }

        item { SectionTitle("テレビの入口") }
        items(entries, key = { it.key }) { e ->
            val src = when (e.source) { "set" -> "設定済み"; "auto" -> "自動"; else -> "未設定" }
            RowButton(e.label + if (e.key in s.hidden) "（かくし中）" else "", src, onClick = {
                if (e.key in s.hidden) { s.hidden = s.hidden - e.key; changed() } else app.state.launch(e.intent)
            }, note = e.key + if (e.key in s.hidden) " ・押すと出します" else " ・押すと試せます")
        }

        val hiddenApps = app.state.apps.value.filter { it.pkg in s.hidden }
        if (hiddenApps.isNotEmpty()) {
            item { SectionTitle("かくしたアプリ") }
            items(hiddenApps, key = { "h" + it.pkg }) { a -> RowButton(a.label, "出す", onClick = { s.hidden = s.hidden - a.pkg; changed() }) }
        }

        item { SectionTitle("更新") }
        item { RowButton("自動で更新する", if (s.autoUpdate) "オン" else "オフ", onClick = { s.autoUpdate = !s.autoUpdate; changed() }, note = "12 時間ごとに確かめ、このホームと Hatch のアプリを新しい版にします") }
        item { RowButton("更新の画面", null, onClick = { go("updates") }) }

        item { SectionTitle("このアプリ") }
        item {
            val home = UpdateHub.defaultHome(app)
            RowButton("ホームアプリ", if (home == app.packageName) "このアプリ" else (home ?: "未選択"), onClick = {
                val ok = app.state.launch(Intent(Settings.ACTION_HOME_SETTINGS))
                if (!ok) app.toast("ADB で切り替えます（README「ホームにする」）")
            }, note = "リモコンのホームボタンでこの画面を出すには、既定のホームに選びます")
        }
        item { SectionTitle("こまったとき") }
        item { RowButton("いつもの（純正の）ホームを開く", null, onClick = { if (!Rescue.openStockHome(app)) app.toast("見つかりません") }, note = "このホームがおかしいときの逃げ道。既定のホームは変えません") }
        item { RowButton("レスキュー画面", null, onClick = { app.startActivity(android.content.Intent(app, RescueActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }, note = "リモコンの「戻る」を すばやく 7 回でも開けます。テレビのアプリ一覧の「TVhome のレスキュー」からも") }
        item { RowButton("版", app.packageManager.getPackageInfo(app.packageName, 0).versionName, onClick = {}) }
        item { RowButton("テレビの設定を開く", null, onClick = { app.state.launch(Intent(Settings.ACTION_SETTINGS)) }) }
    }
}

@Composable
fun RecScreen(app: TvHomeApp, key: String?) {
    val first = remember { FocusRequester() }
    val series by app.state.recSeries.collectAsState()
    val ser = series.firstOrNull { it.key == key }
    val items = ser?.items ?: emptyList()
    Page(ser?.title ?: "ろくが", first) {
        if (items.isEmpty()) item { T("この番組の録画がありません", size = 22.sp, color = LocalPalette.current.muted) }
        items(items) { r ->
            RowButton(r.title, recSub(r).ifBlank { null },
                focusRequester = if (r === items.first()) first else null,
                onClick = { app.state.launch(r.playIntent()) })
        }
    }
}

@Composable
fun RecFindScreen(app: TvHomeApp) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val first = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Recording>>(emptyList()) }
    var msg by remember { mutableStateOf<String?>("番組の名前を 言うか 入力すると、その録画が 出ます") }
    val voiceIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ja-JP")
    }
    val canVoice = remember { ctx.packageManager.resolveActivity(voiceIntent, 0) != null }
    fun run(q: String) {
        query = q
        scope.launch {
            msg = "さがしています…"
            results = runCatching { withContext(Dispatchers.IO) { Recordings.search(ctx, q) } }.getOrElse { emptyList() }
            msg = if (results.isEmpty()) "「$q」の録画は 見つかりません" else null
        }
    }
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { run(it) }
    }
    LaunchedEffect(Unit) {
        if (app.state.recFindVoice.value && canVoice) runCatching { voice.launch(voiceIntent) }
        else { delay(150); runCatching { first.requestFocus() } }
    }
    Page("ろくがを さがす", first) {
        if (canVoice) item {
            RowButton("🎤 こえで さがす", null, focusRequester = first, onClick = { runCatching { voice.launch(voiceIntent) } },
                note = "番組の名前を言う（例：探偵ナイトスクープ）")
        }
        item {
            BasicTextField(query, { query = it }, singleLine = true,
                textStyle = TextStyle(color = p.fg, fontSize = 24.sp), cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { run(query) }),
                modifier = Modifier.fillMaxWidth().fieldKeys().border(2.dp, p.line).padding(16.dp).let { if (canVoice) it else it.focusRequester(first) },
                decorationBox = { inner -> if (query.isEmpty()) T("番組の名前（もじ）→ 決定で さがす", size = 22.sp, color = p.muted); inner() })
        }
        msg?.let { m -> item { T(m, size = 20.sp, color = p.muted, lines = 2) } }
        items(results) { r ->
            RowButton(r.title, recSub(r).ifBlank { null }, onClick = { app.state.launch(r.playIntent()) })
        }
    }
}

@Composable
fun UpdatesScreen(app: TvHomeApp) {
    val first = remember { FocusRequester() }
    val status by UpdateHub.status.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val p = LocalPalette.current
    LaunchedEffect(Unit) { UpdateHub.foreground = true; busy = true; runCatching { UpdateHub.check(app) }; busy = false }
    val v = UpdateHub.versionOf(app)
    val list = Catalog.android.filter { it.installedPackage(v) != null }
    val canInstall = app.packageManager.canRequestPackageInstalls()

    Page("こうしん", first) {
        item {
            RowButton(if (busy) "確かめています…" else "新しい版を確かめる", null, focusRequester = first, onClick = {
                if (!busy) scope.launch { busy = true; runCatching { UpdateHub.check(app) }; busy = false }
            })
        }
        if (!canInstall) item {
            RowButton("インストールの許可", "未許可", onClick = {
                val ok = app.state.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")))
                if (!ok) app.toast("ADB で許可します（README）")
            }, note = "テレビでは画面から許可できないことがあります。ADB：appops set app.thetahatch.tvhome REQUEST_INSTALL_PACKAGES allow")
        }
        item {
            RowButton("すべて更新", null, onClick = {
                scope.launch { busy = true; runCatching { UpdateHub.runAll(app, install = true, mobile = true, fromWorker = false) }; busy = false }
            })
        }
        items(list, key = { it.id }) { a ->
            val st = status[a.id]
            val newer = st != null && UpdateHub.hasNewer(a, st)
            val value = when {
                st?.installing == true -> "入れています…"
                st?.progress != null -> "取得 ${(st.progress * 100).toInt()}%"
                newer -> "${st!!.installed} → ${st.latest!!.version}"
                else -> st?.installed ?: v(a.installedPackage(v)!!) ?: ""
            }
            RowButton(a.name, value, note = st?.error ?: st?.result ?: if (newer) "押すと更新します" else "最新です", onClick = {
                if (newer) scope.launch { UpdateHub.update(app, a) }
            })
        }
        item { T("ほかの Hatch アプリも、このホームが入れたものは自動で更新します（Theta.Hatch.Series の catalog）。", size = 18.sp, color = p.muted, lines = 2) }
    }
}

@Composable
fun AllAppsScreen(app: TvHomeApp, menu: (TileMenu) -> Unit, guarded: (() -> Unit) -> Unit) {
    val apps by app.state.apps.collectAsState()
    val first = remember { FocusRequester() }
    LaunchedEffect(apps.isNotEmpty()) { delay(150); runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
        T("ぜんぶのアプリ", size = 44.sp, font = headFont(), weight = FontWeight.Light, modifier = Modifier.padding(bottom = 12.dp))
        LazyVerticalGrid(GridCells.Adaptive(220.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(8.dp)) {
            items(apps, key = { it.pkg }) { a ->
                val px = with(LocalDensity.current) { 200.dp.roundToPx() }
                Tile(a.label, 200.dp, 112.dp, image = appArt(a, px), banner = a.hasBanner,
                    focusRequester = if (a == apps.first()) first else null,
                    onClick = { app.state.launch(a.intent) }, onMenu = { guarded { menu(appMenu(app, a)) } })
            }
        }
    }
}

/** スマホで入れる：QR コードと、入れる項目・残り時間。受け取ったら知らせて閉じる。 */
@Composable
fun PhoneInputOverlay() {
    val p = LocalPalette.current
    val sess by PhoneInput.state.collectAsState()
    val s0 = sess ?: return
    val close = remember { FocusRequester() }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(s0.url) { delay(100); runCatching { close.requestFocus() }; while (true) { now = System.currentTimeMillis(); delay(1000) } }
    LaunchedEffect(s0.done) { if (s0.done != null) { delay(4000); PhoneInput.dismiss() } }
    androidx.activity.compose.BackHandler { PhoneInput.dismiss() }
    val qr = remember(s0.url) { if (s0.url.isEmpty()) null else Qr.bitmap(s0.url).asImageBitmap() }
    Box(Modifier.fillMaxSize().background(p.bg.copy(alpha = 0.95f)), contentAlignment = Alignment.Center) {
        Row(Modifier.background(p.panel).border(2.dp, p.accent).padding(28.dp), verticalAlignment = Alignment.CenterVertically) {
            if (qr != null && s0.done == null) {
                androidx.compose.foundation.Image(qr, "QR", Modifier.size(240.dp))
                Spacer(Modifier.width(28.dp))
            }
            Column(Modifier.width(420.dp)) {
                T("📱 " + s0.title, size = 26.sp, modifier = Modifier.padding(bottom = 10.dp))
                when {
                    s0.error != null -> T(s0.error, size = 20.sp, color = p.accent, lines = 3)
                    s0.done != null -> T(if (s0.done.isEmpty()) "うけとりました（かわった ところは ありません）" else "うけとりました ✓\n" + s0.done.joinToString("・"), size = 22.sp, color = p.accent, lines = 6)
                    else -> {
                        T("スマホの カメラで QR コードを 読んで、ひらいた ページに 入れて「テレビに おくる」", size = 18.sp, lines = 3)
                        Spacer(Modifier.height(8.dp))
                        T(s0.url.substringBefore("?"), size = 16.sp, color = p.muted, font = Mono)
                        T("入れられる もの：" + s0.fields.joinToString("・") { it.label }, size = 14.sp, color = p.muted, lines = 4)
                        val left = ((s0.until - now) / 1000).coerceAtLeast(0)
                        T("のこり %d:%02d（家の Wi-Fi の中だけ）".format(left / 60, left % 60), size = 14.sp, color = p.muted)
                    }
                }
                RowButton("とじる", null, focusRequester = close, onClick = { PhoneInput.dismiss() })
            }
        }
    }
}

/** 文字を入れる（テレビの文字入力・BT キーボード）。secret は伏せ字。 */
@Composable
fun TextPrompt(title: String, initial: String, secret: Boolean, onDone: (String) -> Unit, onCancel: () -> Unit) {
    val p = LocalPalette.current
    var text by remember { mutableStateOf(initial) }
    val field = remember { FocusRequester() }
    // スマホのリモコンから送った文字
    val app = LocalContext.current.applicationContext as app.thetahatch.tvhome.TvHomeApp
    val remote by app.state.remoteText.collectAsState()
    LaunchedEffect(remote) { remote?.let { text = it; app.state.remoteText.value = null } }
    LaunchedEffect(Unit) { delay(100); runCatching { field.requestFocus() } }
    Box(Modifier.fillMaxSize().background(p.bg.copy(alpha = 0.92f)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(640.dp).background(p.panel).border(2.dp, p.accent).padding(24.dp)) {
            T(title, size = 26.sp, modifier = Modifier.padding(bottom = 12.dp))
            BasicTextField(
                text, { text = it }, singleLine = true,
                textStyle = TextStyle(color = p.fg, fontSize = 24.sp), cursorBrush = SolidColor(p.accent),
                visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = if (secret) androidx.compose.ui.text.input.KeyboardType.Password else androidx.compose.ui.text.input.KeyboardType.Uri),
                keyboardActions = KeyboardActions(onDone = { onDone(text) }),
                modifier = Modifier.fillMaxWidth().fieldKeys().focusRequester(field).border(2.dp, p.line).padding(16.dp),
            )
            RowButton("OK", null, onClick = { onDone(text) })
            RowButton("やめる", null, onClick = onCancel)
        }
    }
}

/** 番号を入れる（リモコンの数字ボタンでも、画面の数字でも）。 */
@Composable
fun PinPad(title: String, onDone: (String) -> Unit, onCancel: () -> Unit) {
    val p = LocalPalette.current
    var pin by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    var shake by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { delay(100); runCatching { first.requestFocus() } }
    Box(
        Modifier.fillMaxSize().background(p.bg.copy(alpha = 0.92f)).onKeyEvent { e ->
            if (e.type != KeyEventType.KeyUp) return@onKeyEvent false
            val d = when (e.key) {
                Key.Zero, Key.NumPad0 -> "0"; Key.One, Key.NumPad1 -> "1"; Key.Two, Key.NumPad2 -> "2"; Key.Three, Key.NumPad3 -> "3"
                Key.Four, Key.NumPad4 -> "4"; Key.Five, Key.NumPad5 -> "5"; Key.Six, Key.NumPad6 -> "6"; Key.Seven, Key.NumPad7 -> "7"
                Key.Eight, Key.NumPad8 -> "8"; Key.Nine, Key.NumPad9 -> "9"; else -> null
            } ?: return@onKeyEvent false
            pin = (pin + d).take(8); true
        },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(title, size = 30.sp)
            Spacer(Modifier.height(12.dp))
            T(if (pin.isEmpty()) "—" else "●".repeat(pin.length), size = 40.sp, color = p.accent, font = Mono)
            Spacer(Modifier.height(20.dp))
            val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "けす", "0", "OK")
            keys.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(6.dp)) {
                    row.forEach { k ->
                        Focusable(Modifier.size(110.dp, 76.dp), focusRequester = if (k == "1") first else null, onClick = {
                            when (k) { "けす" -> pin = pin.dropLast(1); "OK" -> onDone(pin); else -> pin = (pin + k).take(8) }
                        }) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { T(k, size = 30.sp, font = Mono) } }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Focusable(Modifier.size(354.dp, 64.dp), onClick = onCancel) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { T("やめる", size = 24.sp) } }
            @Suppress("UNUSED_EXPRESSION") shake
        }
    }
}

@Composable
fun MenuOverlay(m: TileMenu, onClose: () -> Unit) {
    val p = LocalPalette.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().background(p.bg.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(560.dp).background(p.panel).border(2.dp, p.accent).padding(24.dp)) {
            T(m.title, size = 30.sp, modifier = Modifier.padding(bottom = 12.dp))
            m.actions.forEachIndexed { i, (label, f) ->
                RowButton(label, null, focusRequester = if (i == 0) first else null, onClick = { f(); onClose() })
            }
            RowButton("とじる", null, onClick = onClose)
        }
    }
}
