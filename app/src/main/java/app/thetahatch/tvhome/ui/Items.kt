package app.thetahatch.tvhome.ui

import app.thetahatch.tvhome.TvHomeApp
import app.thetahatch.tvhome.cam.CamLink
import app.thetahatch.tvhome.data.AppItem
import app.thetahatch.tvhome.nas.Kind
import app.thetahatch.tvhome.nas.NasEntry
import app.thetahatch.tvhome.data.Entry
import app.thetahatch.tvhome.data.Event
import app.thetahatch.tvhome.data.Recording
import app.thetahatch.tvhome.data.Recordings
import app.thetahatch.tvhome.data.Forecast
import app.thetahatch.tvhome.data.Weather
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** どの形（キッズ・クロスバー）でも使う、並べる物 1 つ。 */
data class Item(
    val key: String,
    val label: String,
    val icon: String = "",
    val app: AppItem? = null,
    val sub: String? = null,
    val dim: Boolean = false,
    val badge: String? = null,
    val onClick: () -> Unit = {},
    val onMenu: (() -> Unit)? = null,
)

data class Category(val key: String, val label: String, val icon: String, val items: List<Item>) {
    /** クロスバーの見出しの英字（上に小さく label をふる）。 */
    val en: String get() = EN[key] ?: label

    companion object {
        val EN = mapOf("cal" to "CALENDAR", "tv" to "TV", "rec" to "RECORDED", "video" to "MOVIE", "music" to "MUSIC", "photo" to "PHOTO", "book" to "BOOK",
            "ask" to "ASK", "fav" to "APPS", "apps" to "APPS", "hatch" to "SETTINGS")
    }
}

/** ホームに出すまとまり（テレビ・すき・アプリ・Hatch）。 */
fun buildCategories(
    app: TvHomeApp,
    apps: List<AppItem>,
    entries: List<Entry>,
    updates: Int,
    go: (String) -> Unit,
    menu: (TileMenu) -> Unit,
    guarded: (() -> Unit) -> Unit,
    /** false：ぜんぶのアプリは出さない（クロスバーは右上の「ぜんぶのアプリ」から） */
    withAll: Boolean = true,
    /** NAS の棚（種類ごと）。空でも出す（NAS が未設定なら「せっていする」） */
    nas: Map<Kind, List<NasEntry>> = emptyMap(),
    /** 録画した番組（AQUOS だけ）。テレビの列に、入口のあとに並べる。 */
    recordings: List<Recording> = emptyList(),
    /** 録画を番組ごとにまとめたもの（まとめ方が local・gemini のとき）。 */
    recSeries: List<Recordings.Series> = emptyList(),
    /** カメラの小窓が出ているか。 */
    camOn: Boolean = false,
): List<Category> {
    val s = app.store
    val hidden = s.hidden
    val kids = s.kidsMode
    val tv = entries.filter { it.key !in hidden && (it.intent != null || !kids) }.map { e ->
        Item(
            e.key, e.label, e.icon, sub = if (e.intent == null) "未設定" else null, dim = e.intent == null,
            onClick = { app.state.launch(e.intent) },
            onMenu = { guarded { menu(TileMenu(e.label, listOf("かくす" to { s.hidden = s.hidden + e.key; app.settingsChanged() }))) } },
        )
    }
    // カメラの小窓（RTSP）：出したまま ほかのアプリを開いても残る。止めるのはここか スマホ
    val camItem = if (!CamLink.configured(app)) (if (kids) null else Item("cam", "カメラ", "📷", sub = "せっていで URL を いれる", dim = true, onClick = { guarded { go("settings") } }))
        else Item("cam", if (camOn) "カメラを とめる" else "カメラを みる", "📷", sub = s.get("cam.name")?.ifBlank { null } ?: "小さな まどで うつす",
            badge = if (camOn) "ON" else null, onClick = { CamLink.toggle(app).takeIf { it.isNotEmpty() }?.let { app.toast(it) } })
    fun recItem(r: Recording, isNew: Boolean = false) =
        Item("rec:" + r.id, r.title, "⏺", sub = recSub(r), badge = if (isNew) "新" else null, onClick = { app.state.launch(r.playIntent()) })
    // まとめない（off）＝録画を平らに。まとめる（local・gemini）＝番組のフォルダ（1 本だけの番組はそのまま再生）
    // Gemini でまだ分類していない新しい録画は isNew で先頭に「新」付きで出る（HomeState.groupForGemini）
    // 録画があるときだけ「さがす」を出す（こえ＝番組名を言う、もじ＝入力）
    val recFind = if (recordings.isNotEmpty()) listOf(
        Item("rec-voice", "こえで さがす", "🎤", sub = "番組の名前を言う", onClick = { app.state.openRecFind(true); go("recfind") }),
        Item("rec-find", "ろくがを さがす", "🔍", sub = "名前で さがす", onClick = { app.state.openRecFind(false); go("recfind") }),
    ) else emptyList()
    val rec = if (s.get("rec.grouping") == "off") recordings.map { recItem(it) }
    else recSeries.map { ser ->
        if (ser.items.size == 1) recItem(ser.items.first(), ser.isNew)
        else Item("recs:" + ser.key, ser.title, "⏺", sub = "${ser.items.size}本", badge = if (ser.isNew) "新" else null, onClick = { app.state.openRec(ser.key); go("rec") })
    }
    fun appItem(a: AppItem) = Item(a.pkg, a.label, app = a, onClick = { app.state.launch(a.intent) }, onMenu = { guarded { menu(appMenu(app, a)) } })
    val fav = s.favorites.mapNotNull { f -> apps.firstOrNull { it.pkg == f } }.map(::appItem)
    val rest = apps.filter { it.pkg !in hidden && it.pkg !in s.favorites }.map(::appItem)
    val hatch = buildList {
        if (kids || !withAll) add(Item("all", "ぜんぶのアプリ", "▦", sub = "ホームに だす アプリを えらぶ", onClick = { guarded { go("apps") } }))
        add(Item("updates", "こうしん", "⟳", badge = updates.takeIf { it > 0 }?.toString(), sub = if (updates > 0) "あたらしい版が $updates こ" else null, onClick = { guarded { go("updates") } }))
        add(Item("settings", "せってい", "⚙", onClick = { guarded { go("settings") } }))
    }
    fun nasItems(k: Kind, shelves: List<NasEntry>) = buildList {
        if (!app.state.dsm.configured) add(Item("nas-" + k.key, "NAS を せっていする", "⚙", sub = "NAS の${k.label}を見るには", onClick = { guarded { go("settings") } }))
        else {
            val last = s.last(k.key)
            if (last.isNotBlank()) add(Item(k.key + "-last", "つづきから", "⏯", sub = k.shelfName(last.trimEnd('/').substringAfterLast('/')), onClick = { app.state.openNas(k, last); go("nas") }))
            add(Item(k.key + "-recent", "さいきん ついか", "🆕", sub = "NAS に あたらしく 入った もの", onClick = { app.state.openNas(k, "", "recent"); go("nas") }))
            add(Item(k.key + "-search", "さがす", "🔍", sub = "なまえで さがす（もじ）", onClick = { app.state.openNas(k, "", "search"); go("nas") }))
            add(Item(k.key + "-voice", "こえで さがす", "🎤", sub = "リモコンの マイクで", onClick = { app.state.openNas(k, "", "voice"); go("nas") }))
            shelves.forEach { e -> add(Item(k.key + ":" + e.path, k.shelfName(e.name), k.icon, onClick = { app.state.openNas(k, e.path); go("nas") })) }
            add(Item(k.key + "-all", "ぜんぶの ${k.label}", k.icon, sub = app.state.root(k), onClick = { app.state.openNas(k, ""); go("nas") }))
        }
    }
    return buildList {
        add(Category("tv", "テレビ", "📺", tv + listOfNotNull(camItem)))
        // 録画は独立したジャンルに（テレビの列に混ぜず、一番上の段に「ろくが」を出す）。録画がある機種だけ。
        if (recordings.isNotEmpty()) add(Category("rec", "ろくが", "⏺", recFind + rec))
        for (k in listOf(Kind.VIDEO, Kind.MUSIC, Kind.PHOTO, Kind.BOOK)) add(Category(k.key, k.label, k.icon, nasItems(k, nas[k].orEmpty())))
        // きく：Gemini（Google 検索・Google マップで調べる）、画像検索はブラウザで
        fun ask(mode: String, voice: Boolean) { app.state.askOpen.value = mode to voice; go("ask") }
        add(Category("ask", "きく", "💬", buildList {
            if (!s.hasSecret("gemini.key")) add(Item("gemini-key", "Gemini を せっていする", "⚙", sub = "じぶんの API キーを いれる", onClick = { guarded { go("settings") } }))
            add(Item("ask-voice", "こえで きく", "🎤", sub = "Google で しらべて こたえる", onClick = { ask("search", true) }))
            add(Item("ask-text", "もじで きく", "⌨", sub = "BT キーボード・テレビの もじ入力", onClick = { ask("search", false) }))
            add(Item("maps-voice", "ちずで さがす（こえ）", "🗺", sub = "Google マップで ちかくを しらべる", onClick = { ask("maps", true) }))
            add(Item("maps-text", "ちずで さがす（もじ）", "🗺", onClick = { ask("maps", false) }))
            add(Item("image", "がぞうを さがす", "🖼", sub = "Google 画像検索（ブラウザで ひらく）", onClick = { ask("image", false) }))
        }))
        if (fav.isNotEmpty() || !kids) add(Category("fav", "すき", "⭐", fav))
        if (!kids && withAll) add(Category("apps", "アプリ", "▦", rest))
        add(Category("hatch", "せってい", "⚙", hatch))
    }
}

/** 録画の 1 行の下の字（日時・チャンネル ＋ 長さ）。 */
fun recSub(r: Recording): String {
    val min = (r.durationMs / 60000L).toInt()
    val len = if (min > 0) "${min}分" else ""
    return listOf(r.sub, len).filter { it.isNotBlank() }.joinToString("・")
}

/** 予定の 1 行（「きょう 16:30」）。 */
fun eventWhen(e: Event): String {
    val today = LocalDate.now()
    val d = e.start.toLocalDate()
    val day = when (d) { today -> "きょう"; today.plusDays(1) -> "あした"; today.plusDays(2) -> "あさって"; else -> d.format(DateTimeFormatter.ofPattern("M/d")) }
    return if (e.allDay) day else day + " " + e.start.format(DateTimeFormatter.ofPattern("H:mm"))
}

fun upcoming(events: List<Event>, now: ZonedDateTime = ZonedDateTime.now()) = events.filter { (it.end ?: it.start) >= now }

fun weatherLine(f: Forecast?): Pair<String, String>? {
    f ?: return null
    val (icon, word) = Weather.describe(f.code, f.isDay)
    val d = f.days.firstOrNull()
    return icon to ("%.0f°  $word".format(f.temp) + (d?.let { "  ☂%d%%".format(it.rain) } ?: ""))
}
