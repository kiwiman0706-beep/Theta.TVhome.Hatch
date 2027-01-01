package app.thetahatch.tvhome.ui

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.thetahatch.tvhome.TvHomeApp
import app.thetahatch.tvhome.data.NetStatus
import app.thetahatch.tvhome.music.MusicLib
import app.thetahatch.tvhome.nas.Kind
import app.thetahatch.tvhome.nas.Names
import androidx.compose.ui.input.key.key
import android.content.Intent
import app.thetahatch.tvhome.video.VideoActivity
import app.thetahatch.tvhome.viewer.BookActivity
import app.thetahatch.tvhome.viewer.PhotoActivity
import app.thetahatch.tvhome.nas.NasEntry
import app.thetahatch.tvhome.nas.Unreachable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * NAS のライブラリ（えいが・おんがく・しゃしん・ほん）の一覧の画面。
 * - たどる：決定でフォルダの中へ、戻るで 1 つ上。えいが・おんがく・しゃしんは絵の並び（ポスター・ジャケット・写真）
 * - さいきん ついか：索引の新しい順（えいがは作品、ほかはフォルダ）
 * - さがす：名前で（もじ・こえ）。索引から
 * 開くと：おんがくは裏で再生、えいがは mpv（続きから）、ほんはページ送り（読んだページ）、しゃしんはスライドショー
 */
@Composable
fun NasScreen(app: TvHomeApp, view: app.thetahatch.tvhome.HomeState.NasView) {
    val st = app.state
    val kind = view.kind
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val root = st.root(kind)
    var stack by remember(view) { mutableStateOf(if (view.mode == "browse") listOf(view.path.ifBlank { root }) else emptyList()) }
    var mode by remember(view) { mutableStateOf(view.mode) }
    var query by remember(view) { mutableStateOf(view.query) }
    var loaded by remember { mutableStateOf<Pair<String, List<NasEntry>>?>(null) }
    var side by remember { mutableStateOf<List<NasEntry>>(emptyList()) }
    var focus by remember(view) { mutableStateOf(FocusAsk(1)) }
    var marks by remember { mutableStateOf(0) }
    var opening by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var tick by remember { mutableStateOf(0) }
    var asking by remember { mutableStateOf(false) }
    val indexing by st.indexing.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val path = stack.lastOrNull()
    val entries = loaded?.takeIf { it.first == path }?.second

    androidx.compose.runtime.DisposableEffect(Unit) { st.covers.paused = false; onDispose { st.covers.paused = false } }
    val viewer = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        st.covers.paused = false
        val d = r.data ?: return@rememberLauncherForActivityResult
        val fp = d.getStringExtra("path") ?: return@rememberLauncherForActivityResult
        if (d.hasExtra(VideoActivity.EXTRA_POS)) app.store.setMark(fp, d.getDoubleExtra(VideoActivity.EXTRA_POS, 0.0))
        if (d.hasExtra(BookActivity.EXTRA_PAGE)) app.store.setMark(fp, d.getIntExtra(BookActivity.EXTRA_PAGE, 0).toDouble())
        marks++
    }
    // こえで さがす（テレビに音声入力があれば）
    val voiceIntent = remember { Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "ja-JP") }
    val canVoice = remember { ctx.packageManager.resolveActivity(voiceIntent, 0) != null }
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { query = it; mode = "search"; stack = emptyList() }
    }

    // まず覚えてある一覧を出す。古いとき（1 時間）・「よみなおす」のときだけ NAS を見る
    var seen by remember { mutableStateOf(0) }
    LaunchedEffect(path, tick) {
        if (path == null) return@LaunchedEffect
        val forced = tick != seen; seen = tick
        error = null
        val saved = withContext(Dispatchers.IO) { st.savedListing(path) }
        if (saved != null) loaded = path to saved.items
        if (saved == null || forced || saved.stale()) runCatching { withContext(Dispatchers.IO) { st.freshListing(path) } }
            .onSuccess { if (loaded != path to it) loaded = path to it }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; if (saved == null) error = it; st.nasProblem(it) }
    }
    // いちばん上を開いたら、最初の棚を右に出す
    LaunchedEffect(path, entries) {
        if (path == root && entries != null) kind.shelves(entries).firstOrNull()?.let { stack = listOf(it.path); focus = FocusAsk(focus.at + 1) }
    }
    // 左：棚、または同じ段のフォルダ
    val parent = path?.takeIf { it.startsWith("$root/", ignoreCase = true) }?.substringBeforeLast('/')
    LaunchedEffect(parent) {
        val all = parent?.let { d -> withContext(Dispatchers.IO) { runCatching { st.listing(d) }.getOrNull() } }.orEmpty()
        side = if (parent.equals(root, ignoreCase = true)) kind.shelves(all) else kind.sort(all).filter { it.dir }
    }
    // さいきん・さがす：索引を読む（古ければ裏で作り直す）
    var indexVersion by remember { mutableStateOf(0) }
    LaunchedEffect(mode, kind) { if (mode != "browse") st.ensureIndex(kind) { indexVersion++ } }
    LaunchedEffect(mode, query, indexVersion) { if (mode != "browse" && stack.isEmpty()) focus = FocusAsk(focus.at + 1) }
    LaunchedEffect(mode) {
        if (mode == "search" && query.isBlank()) asking = true
        if (mode == "voice") { mode = "search"; if (canVoice) runCatching { voice.launch(voiceIntent) } else { app.toast("このテレビには こえの入力が ありません"); asking = true } }
    }

    androidx.activity.compose.BackHandler(enabled = stack.size > 1 || (stack.isNotEmpty() && mode != "browse")) {
        focus = FocusAsk(focus.at + 1, stack.last())
        stack = stack.dropLast(1)
    }

    if (asking) {
        TextPrompt("${kind.label}を さがす（なまえ）", query, false, { q -> query = q.trim(); asking = false; stack = emptyList(); mode = "search" }, { asking = false })
        return
    }

    val all = entries.orEmpty()
    // えいがの作品の中：シーズンのフォルダを開いて、全部の話を 1 画面に（見出し「シーズン 1」。KidsHome Hatch のビデオと同じ）
    var seasons by remember(path) { mutableStateOf<List<Pair<NasEntry, List<NasEntry>>>>(emptyList()) }
    LaunchedEffect(path, entries) {
        seasons = if (kind != Kind.VIDEO || path == null || path == root || entries == null) emptyList() else {
            val dirs = kind.sort(all).filter { it.dir && Names.season(it.name) != null }
            if (dirs.isEmpty()) emptyList() else withContext(Dispatchers.IO) {
                dirs.map { d -> d to runCatching { kind.sort(st.listing(d.path)).filter { !it.dir } }.getOrDefault(emptyList()) }
            }
        }
    }
    val heads = HashMap<Int, String>()
    val flat: List<NasEntry>? = if (seasons.isEmpty()) null else buildList {
        val top = kind.sort(all).filter { !(it.dir && seasons.any { s -> s.first.path == it.path }) }
        if (top.any { !it.dir }) heads[0] = nasLabel(kind, path!!.substringAfterLast('/'), true)
        addAll(top)
        seasons.forEach { (d, eps) -> if (eps.isNotEmpty()) { heads[size] = nasLabel(kind, d.name, true); addAll(eps) } }
    }
    val list = if (flat != null) flat else if (path != null) kind.sort(all) else {
        val ix = st.indexes.getValue(kind)
        val found = if (mode == "recent") ix.recent() else ix.search(query)
        @Suppress("UNUSED_EXPRESSION") indexVersion
        found.map { NasEntry(it.path, it.name, it.dir, 0, it.mtime) }
    }
    val items = list.filter { !it.dir }
    val title = when {
        path == null && mode == "recent" -> "さいきん ついか"
        path == null -> "さがす：$query"
        path == root -> kind.label
        else -> nasLabel(kind, path.trimEnd('/').substringAfterLast('/'), true)
    }

    fun open(e: NasEntry) {
        val dir = e.path.substringBeforeLast('/')
        val siblings = if (e in items) items else listOf(e)
        app.store.setLast(kind.key, dir)
        scope.launch {
            runCatching {
                when (kind) {
                    Kind.MUSIC -> st.music.playFolder(dir, nasLabel(kind, dir.substringAfterLast('/'), true), siblings, siblings.indexOf(e).coerceAtLeast(0), if (path != null) MusicLib.cover(all) else null)
                    Kind.VIDEO -> {
                        // 同じ作品（棚）の話を続けて再生する（KidsHome Hatch と同じ）。終わった話は次は最初から
                        val plays = if (e in items) items.filter { Kind.VIDEO.isItem(it) } else listOf(e)
                        val urls = withContext(Dispatchers.IO) { plays.map { st.dsm.downloadUrl(it.path) } }
                        val at = plays.indexOf(e).coerceAtLeast(0)
                        st.covers.paused = true
                        viewer.launch(Intent(ctx, VideoActivity::class.java).putExtra(VideoActivity.EXTRA_URL, urls[at]).putExtra(VideoActivity.EXTRA_TITLE, nasLabel(kind, e.name, false))
                            .putExtra(VideoActivity.EXTRA_PATH, e.path).putExtra(VideoActivity.EXTRA_START, app.store.mark(e.path))
                            .putStringArrayListExtra(VideoActivity.EXTRA_URLS, ArrayList(urls))
                            .putStringArrayListExtra(VideoActivity.EXTRA_TITLES, ArrayList(plays.map { nasLabel(kind, it.name, false) }))
                            .putStringArrayListExtra(VideoActivity.EXTRA_PATHS, ArrayList(plays.map { it.path }))
                            .putExtra(VideoActivity.EXTRA_STARTS, plays.map { app.store.mark(it.path) }.toDoubleArray())
                            .putExtra(VideoActivity.EXTRA_INDEX, at))
                    }
                    Kind.BOOK -> {
                        val url = withContext(Dispatchers.IO) { st.dsm.downloadUrl(e.path) }
                        viewer.launch(Intent(ctx, BookActivity::class.java).putExtra(BookActivity.EXTRA_URL, url).putExtra(BookActivity.EXTRA_NAME, e.name)
                            .putExtra(BookActivity.EXTRA_PATH, e.path).putExtra(BookActivity.EXTRA_PAGE, app.store.mark(e.path).toInt()))
                    }
                    Kind.PHOTO -> {
                        val urls = withContext(Dispatchers.IO) { siblings.map { st.dsm.downloadUrl(it.path) } }
                        ctx.startActivity(Intent(ctx, PhotoActivity::class.java).putStringArrayListExtra(PhotoActivity.EXTRA_URLS, ArrayList(urls))
                            .putStringArrayListExtra(PhotoActivity.EXTRA_NAMES, ArrayList(siblings.map { it.name })).putExtra(PhotoActivity.EXTRA_START, siblings.indexOf(e).coerceAtLeast(0)))
                    }
                }
            }.onFailure { app.toast("ひらけません：${it.message}"); st.nasProblem(it) }
        }
    }
    fun push(e: NasEntry) { focus = FocusAsk(focus.at + 1); stack = stack + e.path }
    // えいが：中が動画 1 本だけの作品は、そのまま再生する
    fun enter(e: NasEntry) {
        if (!e.dir) return open(e)
        if (kind != Kind.VIDEO) return push(e)
        if (opening) return
        opening = true
        scope.launch {
            try {
                val inside = withContext(Dispatchers.IO) { runCatching { kind.sort(st.listing(e.path)) }.getOrNull() }
                val only = inside?.singleOrNull()?.takeIf { !it.dir }
                if (only != null) open(only) else push(e)
            } finally { opening = false }
        }
    }

    fun menuActions(): List<Pair<String, () -> Unit>> = buildList {
        add("🔍 さがす" to { asking = true })
        if (canVoice) add("🎤 こえで さがす" to { runCatching { voice.launch(voiceIntent) } })
        add("🆕 さいきん ついか" to { stack = emptyList(); mode = "recent" })
        if (mode != "browse" || stack.size > 1) add("📁 ぜんぶ（いちばん上）" to { mode = "browse"; stack = listOf(root) })
        if (path != null) add("⟳ よみなおす（NAS を見る）" to { tick++ })
        if (mode != "browse") add("⟳ しらべなおす" to { st.ensureIndex(kind, force = true) { indexVersion++ } })
        if (kind == Kind.MUSIC && items.isNotEmpty() && path != null) add("▶ ぜんぶ さいせい" to { open(items.first()) })
        if (kind == Kind.MUSIC) add("⏯ いちじていし／さいかい" to { scope.launch { runCatching { st.music.toggle() } } })
        if (kind == Kind.PHOTO && items.isNotEmpty() && path != null) add("▶ スライドショー" to { open(items.first()) })
    }

    // コマ送り：せってい「サムネを うごかす」と、Android の「アニメーションを減らす」
    val anim = remember { app.store.get("video.anim") != "0" &&
        runCatching { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) > 0f }
    var menuOpen by remember { mutableStateOf(false) }
    if (menuOpen) { MenuOverlay(TileMenu(kind.label, menuActions())) { menuOpen = false }; return }
    val twoPane = path != null
    NasPanes(
        kind, if (twoPane) side else emptyList(), path, list, focus,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T(kind.icon, size = 26.sp)
                Spacer(Modifier.width(10.dp))
                T(title, Modifier.weight(1f, fill = false), size = 26.sp, font = headFont(), weight = FontWeight.Light)
                Spacer(Modifier.width(14.dp))
                if (list.isNotEmpty()) T("${list.size} こ", size = 14.sp, color = p.muted)
                Spacer(Modifier.width(14.dp))
                val n = indexing[kind]
                if (n != null) T("しらべています… $n こ", size = 14.sp, color = p.accent)
                else T("メニュー：さがす・よみなおす など", size = 13.sp, color = p.muted)
            }
        },
        notice = when {
            error != null -> { { NasTrouble(app, error!!) { tick++ } } }
            path != null && entries == null -> { { T("よみこみ中…", size = 18.sp, color = p.muted) } }
            list.isEmpty() -> { { T(if (path != null) "まだ ありません" else if (indexing[kind] != null) "しらべおわるまで まってね" else if (mode == "search") "みつかりません" else "まだ ありません", size = 18.sp, color = p.muted) } }
            else -> null
        },
        label = { nasLabel(kind, it.name, it.dir) },
        sub = { e ->
            marks // 見たところが変わったら書き直す
            val mark = if (e.dir) 0.0 else app.store.mark(e.path)
            when {
                kind == Kind.VIDEO && mark > 0 -> "つづきから %d:%02d".format(mark.toInt() / 60, mark.toInt() % 60)
                kind == Kind.BOOK && mark > 0 -> "${mark.toInt() + 1} ページから"
                kind == Kind.BOOK && !e.dir -> e.name.substringAfterLast('.').uppercase()
                path == null -> kind.shelfName(e.path.substringBeforeLast('/').substringAfterLast('/'))
                kind == Kind.VIDEO && e.dir -> Names.work(e.name).second
                else -> null
            }
        },
        cached = { st.covers.cached(kind, it) },
        cover = { st.covers.get(kind, it) },
        onSide = { e, enter -> stack = stack.dropLast(1) + e.path; if (enter) focus = FocusAsk(focus.at + 1) },
        onEnter = ::enter,
        onMenu = { menuOpen = true },
        video = if (kind == Kind.VIDEO) remember(marks, anim) {
            VideoLook({ st.covers.info(it) }, { st.covers.infoCached(it) }, { e, i -> st.covers.strip(e, i) }, { app.store.mark(it.path) }, anim)
        } else null,
        heads = heads,
    )
}

/** 見せる名前：えいがは「題名 (年)」→ 題名、「Season 01」→「シーズン 1」、話は「3 話 サブタイトル」。 */
internal fun nasLabel(kind: Kind, name: String, dir: Boolean): String = when {
    kind == Kind.VIDEO && dir -> Names.season(name) ?: Names.work(kind.shelfName(name)).first
    kind == Kind.VIDEO -> Names.episode(name)
    dir -> kind.shelfName(name)
    else -> kind.title(name)
}

/** NAS に届かないとき：Tailscale をつなぐ・入れる案内。2 段階認証ならせっていへ。 */
@Composable
fun NasTrouble(app: TvHomeApp, e: Throwable, retry: () -> Unit) {
    val p = LocalPalette.current
    val net by NetStatus.state.collectAsState()
    Column(Modifier.padding(vertical = 8.dp)) {
        T(e.message ?: "NAS につながりません", size = 20.sp, color = p.accent, lines = 2)
        if (e is Unreachable && !net.vpn) {
            val installed = runCatching { app.packageManager.getPackageInfo(TAILSCALE, 0) }.isSuccess
            if (installed) RowButton("Tailscale を ひらいて つなぐ", null, onClick = { app.state.launch(app.packageManager.getLeanbackLaunchIntentForPackage(TAILSCALE) ?: app.packageManager.getLaunchIntentForPackage(TAILSCALE)) },
                note = "家の外・別のネットワークのときは、Tailscale をつなぐと NAS に届きます")
            else RowButton("Tailscale を いれる（Google Play）", null, onClick = {
                if (!app.state.launch(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$TAILSCALE")))) app.state.launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$TAILSCALE")))
            }, note = "家の外から NAS を見るには Tailscale が要ります（Android TV 版あり）")
        }
        RowButton("もういちど", null, onClick = { app.state.dsm.reset(); retry() })
    }
}

const val TAILSCALE = "com.tailscale.ipn"
