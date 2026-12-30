package app.thetahatch.tvhome.link

import app.thetahatch.tvhome.cam.CamLink
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import app.thetahatch.tvhome.TvHomeApp
import app.thetahatch.tvhome.data.Recordings
import app.thetahatch.tvhome.media.NowPlaying
import app.thetahatch.tvhome.music.MusicLib
import app.thetahatch.tvhome.nas.Kind
import app.thetahatch.tvhome.nas.NasEntry
import app.thetahatch.tvhome.ui.nasLabel
import app.thetahatch.tvhome.video.VideoActivity
import app.thetahatch.tvhome.viewer.BookActivity
import app.thetahatch.tvhome.viewer.PhotoActivity
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * スマホのリモコンの「さがす・ライブラリ・いま」の中身（Remote から呼ぶ。どれも LAN の中・合言葉つき）。
 * NAS の一覧はテレビが覚えた分を先に使う（NAS に負担をかけない）。
 */
object RemoteApi {
    private val main by lazy { Handler(Looper.getMainLooper()) }

    // ---- さがす（うちの中） ----

    /** えいが・おんがく・ほん・しゃしん（索引）と、ろくが（AQUOS）をまとめて。 */
    fun find(app: TvHomeApp, q: String): JSONObject {
        val st = app.state
        val out = JSONArray()
        var building = false
        for (k in listOf(Kind.VIDEO, Kind.MUSIC, Kind.BOOK, Kind.PHOTO)) {
            val ix = st.indexes.getValue(k)
            ix.load()
            if (ix.items.isEmpty() || ix.stale) { building = building || ix.items.isEmpty(); main.post { st.ensureIndex(k) } }
            ix.search(q, 30).forEach { out.put(item(app, k, NasEntry(it.path, it.name, it.dir, 0, it.mtime), search = true)) }
        }
        if (Recordings.available(app)) Recordings.search(app, q, 30).forEach { r ->
            out.put(JSONObject().put("k", "rec").put("p", "rec:" + r.id).put("n", r.title).put("s", r.sub).put("d", false))
        }
        return JSONObject().put("items", out).put("building", building)
    }

    // ---- ライブラリ ----

    /** 棚（dir が空）または、そのフォルダの中身。ろくがは番組ごと → 回ごと。 */
    fun lib(app: TvHomeApp, k: String, dir: String): JSONObject {
        val st = app.state
        if (k == "rec") {
            val series = st.recSeries.value
            if (dir.isBlank()) return JSONObject().put("items", JSONArray().also { a ->
                series.forEach { s -> a.put(JSONObject().put("k", "rec").put("p", "recs:" + s.key).put("n", s.title).put("s", "${s.items.size} かい").put("d", true)) }
            })
            val s = series.firstOrNull { "recs:" + it.key == dir } ?: return JSONObject().put("items", JSONArray())
            return JSONObject().put("items", JSONArray().also { a ->
                s.items.forEach { r -> a.put(JSONObject().put("k", "rec").put("p", "rec:" + r.id).put("n", r.title).put("s", r.sub).put("d", false)) }
            })
        }
        val kind = Kind.byKey(k)
        val root = st.root(kind)
        val o = JSONObject()
        val path = if (dir.isBlank()) {
            val shelves = kind.shelves(st.listing(root))
            o.put("shelves", JSONArray().also { a -> shelves.forEach { a.put(JSONObject().put("p", it.path).put("n", kind.shelfName(it.name))) } })
            shelves.firstOrNull()?.path ?: root
        } else dir
        if (!inside(path, root)) return o.put("items", JSONArray())
        o.put("dir", path)
        val parent = path.substringBeforeLast('/')
        if (dir.isNotBlank() && !path.equals(root, true) && parent.length >= root.length) o.put("up", if (parent.equals(root, true)) "" else parent)
        val a = JSONArray()
        kind.sort(st.listing(path)).forEach { a.put(item(app, kind, it)) }
        return o.put("items", a)
    }

    private fun item(app: TvHomeApp, kind: Kind, e: NasEntry, search: Boolean = false): JSONObject {
        val mark = if (e.dir) 0.0 else app.store.mark(e.path)
        val sub = when {
            kind == Kind.VIDEO && mark > 0 -> "つづきから %d:%02d".format(mark.toInt() / 60, mark.toInt() % 60)
            kind == Kind.BOOK && mark > 0 -> "${mark.toInt() + 1} ページから"
            search -> kind.shelfName(e.path.substringBeforeLast('/').substringAfterLast('/'))
            else -> ""
        }
        return JSONObject().put("k", kind.key).put("p", e.path).put("n", nasLabel(kind, e.name, e.dir)).put("s", sub).put("d", e.dir).put("m", e.mtime)
    }

    /** 一覧の小さな絵（JPEG）。作るのに時間がかかるときは、あきらめて null（スマホは絵なし）。 */
    fun thumb(app: TvHomeApp, k: String, path: String, mtime: Long, dir: Boolean): ByteArray? {
        if (k == "rec") return null
        val kind = Kind.byKey(k)
        if (!inside(path, app.state.root(kind))) return null
        val e = NasEntry(path, path.substringAfterLast('/'), dir, 0, mtime)
        val bmp = runBlocking { withTimeoutOrNull(20_000) { app.state.covers.get(kind, e) } } ?: return null
        return ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    }

    // ---- 開く ----

    /** テレビで始める（v は「種類|場所」）。返りはスマホに出す言葉。 */
    fun play(app: TvHomeApp, v: String): String {
        val k = v.substringBefore('|')
        val path = v.substringAfter('|', "")
        val st = app.state
        if (k == "rec") {
            val id = path.removePrefix("rec:")
            val r = st.recordings.value.firstOrNull { it.id == id } ?: Recordings.search(app, " ").firstOrNull { it.id == id } ?: return "みつかりません"
            main.post { st.launch(r.playIntent()) }
            return "テレビで さいせい します"
        }
        val kind = Kind.byKey(k)
        if (!inside(path, st.root(kind))) return "みつかりません"
        val dir = path.substringBeforeLast('/')
        val inDir = kind.sort(st.listing(dir)).filter { !it.dir }
        var e = inDir.firstOrNull { it.path == path }
        if (e == null) {
            // フォルダ：中のはじめから（えいがは 1 本だけのとき・おんがくはアルバム・しゃしんはスライドショー）
            val inside = kind.sort(st.listing(path)).filter { !it.dir }
            e = when {
                inside.isEmpty() -> return "なかを えらんでね"
                kind == Kind.VIDEO && inside.size > 1 -> return "なかを えらんでね"
                else -> inside.first()
            }
            return open(app, kind, e, inside, path)
        }
        return open(app, kind, e, inDir, dir)
    }

    private fun open(app: TvHomeApp, kind: Kind, e: NasEntry, siblings: List<NasEntry>, dir: String): String {
        val st = app.state
        val dsm = st.dsm
        app.store.setLast(kind.key, dir)
        val new = Intent.FLAG_ACTIVITY_NEW_TASK
        return when (kind) {
            Kind.MUSIC -> {
                runBlocking { st.music.playFolder(dir, nasLabel(kind, dir.substringAfterLast('/'), true), siblings, siblings.indexOf(e).coerceAtLeast(0), MusicLib.cover(st.listing(dir))) }
                "テレビで ながします"
            }
            Kind.VIDEO -> {
                val i = Intent(app, VideoActivity::class.java).addFlags(new).putExtra(VideoActivity.EXTRA_URL, dsm.downloadUrl(e.path))
                    .putExtra(VideoActivity.EXTRA_TITLE, nasLabel(kind, e.name, false)).putExtra(VideoActivity.EXTRA_PATH, e.path).putExtra(VideoActivity.EXTRA_START, app.store.mark(e.path))
                main.post { st.covers.paused = true; st.launch(i) }
                "テレビで さいせい します"
            }
            Kind.BOOK -> {
                val i = Intent(app, BookActivity::class.java).addFlags(new).putExtra(BookActivity.EXTRA_URL, dsm.downloadUrl(e.path)).putExtra(BookActivity.EXTRA_NAME, e.name)
                    .putExtra(BookActivity.EXTRA_PATH, e.path).putExtra(BookActivity.EXTRA_PAGE, app.store.mark(e.path).toInt())
                main.post { st.launch(i) }
                "テレビで ひらきます"
            }
            Kind.PHOTO -> {
                val i = Intent(app, PhotoActivity::class.java).addFlags(new).putStringArrayListExtra(PhotoActivity.EXTRA_URLS, ArrayList(siblings.map { dsm.downloadUrl(it.path) }))
                    .putStringArrayListExtra(PhotoActivity.EXTRA_NAMES, ArrayList(siblings.map { it.name })).putExtra(PhotoActivity.EXTRA_START, siblings.indexOf(e).coerceAtLeast(0))
                main.post { st.launch(i) }
                "テレビで ひらきます"
            }
        }
    }

    // ---- いま ----

    /** いま再生中のもの。seek：スライダーで動かせるか（秒）。 */
    fun now(app: TvHomeApp): JSONObject = nowMedia(app)
        .put("cam", CamLink.on.value).put("camSet", CamLink.configured(app))

    private fun nowMedia(app: TvHomeApp): JSONObject {
        PlayLink.currentVideo()?.let { v ->
            return JSONObject().put("src", "video").put("t", v.title).put("s", "えいが").put("pos", v.pos).put("dur", v.dur).put("playing", !v.paused).put("seek", v.dur > 0)
        }
        runBlocking { withTimeoutOrNull(2_000) { app.state.music.snapshot() } }?.let { m ->
            return JSONObject().put("src", "music").put("t", m.title).put("s", m.sub).put("pos", m.position / 1000.0).put("dur", m.duration / 1000.0).put("playing", m.playing).put("seek", m.duration > 0)
        }
        NowPlaying.state.value?.takeIf { it.pkg != app.packageName }?.let { p ->
            return JSONObject().put("src", "other").put("t", p.title).put("s", listOf(p.appLabel, p.sub).filter { it.isNotBlank() }.joinToString(" ・ "))
                .put("pos", NowPlaying.position(p) / 1000.0).put("dur", p.duration / 1000.0).put("playing", p.playing).put("seek", p.duration > 0)
        }
        return JSONObject().put("src", "")
    }

    /** 位置（a=seek：秒、絶対／a=skip：秒、相対）。 */
    fun seek(app: TvHomeApp, abs: Boolean, sec: Double): String {
        if (PlayLink.currentVideo() != null) { PlayLink.command(app, if (abs) "seek" else "skip", sec); return "" }
        val m = runBlocking { withTimeoutOrNull(2_000) { app.state.music.snapshot() } }
        if (m != null) { runBlocking { if (abs) app.state.music.seekTo((sec * 1000).toLong()) else app.state.music.skip((sec * 1000).toLong()) }; return "" }
        val p = NowPlaying.state.value
        if (p != null && NowPlaying.seekTo(if (abs) (sec * 1000).toLong() else NowPlaying.position(p) + (sec * 1000).toLong())) return ""
        return if (abs) "この アプリは うごかせません" else "KEY" // 相対はキー（早送り・巻き戻し）にまかせる
    }

    // ---- URL ----

    /** URL をテレビで。YouTube は YouTube のアプリ、ほかはブラウザ。 */
    fun url(app: TvHomeApp, raw: String): String {
        val u = normalizeUrl(raw) ?: return "URL（https://…）を いれてね"
        val uri = Uri.parse(u)
        val pm = app.packageManager
        val yt = isYouTube(uri.host.orEmpty())
        val i = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (yt) { i.setPackage(YOUTUBE); if (pm.resolveActivity(i, 0) == null) i.setPackage(null) }
        if (pm.resolveActivity(i, 0) == null) return "テレビに ブラウザが ありません"
        main.post { app.state.launch(i) }
        return if (yt) "YouTube で ひらきます" else "テレビの ブラウザで ひらきます"
    }

    /** 「example.com」だけでも https を付ける。http・https 以外は受けない。 */
    fun normalizeUrl(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty() || s.any { it.isWhitespace() }) return null
        val withScheme = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(s)) s else if ('.' in s) "https://$s" else return null
        val scheme = withScheme.substringBefore("://").lowercase()
        return if (scheme == "http" || scheme == "https") withScheme else null
    }

    /** その種類の共有フォルダの中だけ（.. は受けない）。 */
    fun inside(path: String, root: String) = path.startsWith(root, ignoreCase = true) && path.split('/').none { it == ".." }

    private const val YOUTUBE = "com.google.android.youtube.tv"

    fun isYouTube(host: String) = host.lowercase().let { it == "youtu.be" || it == "youtube.com" || it.endsWith(".youtube.com") }
}
