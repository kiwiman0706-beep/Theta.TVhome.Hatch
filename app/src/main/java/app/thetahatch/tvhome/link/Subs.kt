package app.thetahatch.tvhome.link

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.thetahatch.tvhome.data.Gemini
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * はいしん（サブスク）の串刺し検索：作品が、どのサービスで見られるか（日本）。
 * - TMDB の「どこで見られるか」（JustWatch のデータ）。キー（せってい → TMDB）があるとき
 * - キーが無ければ Gemini（Google 検索）で調べる（まちがえることがある）
 * 開くときは、そのサービスのテレビのアプリで題名を探す（アプリが探す指示を受けなければ、アプリを開くだけ）。
 */
object Subs {
    data class Service(val key: String, val label: String, val pkgs: List<String>, val names: List<String>)

    /** よく使うサービス。names は TMDB・Gemini の名前と照らす小文字の手がかり。 */
    val SERVICES = listOf(
        Service("netflix", "Netflix", listOf("com.netflix.ninja"), listOf("netflix")),
        Service("prime", "Prime Video", listOf("com.amazon.amazonvideo.livingroom"), listOf("amazon prime", "prime video", "amazon video")),
        Service("unext", "U-NEXT", listOf("jp.unext.tv.player", "jp.unext.mediaplayer"), listOf("u-next", "unext")),
        Service("disney", "Disney+", listOf("com.disney.disneyplus"), listOf("disney")),
        Service("hulu", "Hulu", listOf("jp.happyon.android", "jp.happyon.android.tv"), listOf("hulu")),
        Service("abema", "ABEMA", listOf("tv.abema"), listOf("abema")),
        Service("tver", "TVer", listOf("jp.co.tver.tvapp"), listOf("tver")),
        Service("fod", "FOD", listOf("air.jp.co.fujitv.fodviewer.tv"), listOf("fod", "fuji tv on demand")),
        Service("nhk", "NHK＋", listOf("jp.nhk.plus.tv"), listOf("nhk")),
        Service("wowow", "WOWOW", listOf("jp.ne.wowow.vod.androidtv"), listOf("wowow")),
        Service("apple", "Apple TV+", listOf("com.apple.atve.androidtv.appletv"), listOf("apple tv")),
        Service("youtube", "YouTube", listOf("com.google.android.youtube.tv"), listOf("youtube")),
    )

    fun byName(name: String): Service? { val n = name.lowercase(); return SERVICES.firstOrNull { s -> s.names.any { n.contains(it) } } }

    /** テレビに入っているもの（チップの既定）。 */
    fun installed(c: Context): List<Service> = SERVICES.filter { s -> s.pkgs.any { runCatching { c.packageManager.getPackageInfo(it, 0) }.isSuccess } }

    data class Offer(val service: String, val type: String) // type：見放題・レンタル・購入・無料
    data class Title(val title: String, val year: String, val kind: String, val poster: String, val offers: List<Offer>)

    /** 探す。want はサービスのキー（空なら全部）。 */
    fun search(q: String, want: Set<String>, tmdbKey: String, geminiKey: String, geminiModel: String): Pair<List<Title>, String> {
        val list = when {
            tmdbKey.isNotBlank() -> tmdb(q, tmdbKey) to "TMDB（JustWatch）"
            geminiKey.isNotBlank() -> gemini(q, geminiKey, geminiModel) to "Gemini（Google 検索。まちがえることがあります）"
            else -> throw IOException("TMDB か Gemini の キーを いれてね（せってい）")
        }
        return list.first.map { t -> t.copy(offers = t.offers.filter { want.isEmpty() || it.service in want }) } to list.second
    }

    // ---- TMDB ----

    private fun tmdb(q: String, key: String): List<Title> {
        val found = get("search/multi?query=${enc(q)}&language=ja-JP&region=JP&include_adult=false", key).optJSONArray("results") ?: JSONArray()
        val out = ArrayList<Title>()
        for (i in 0 until found.length()) {
            val r = found.getJSONObject(i)
            val type = r.optString("media_type")
            if (type != "movie" && type != "tv") continue
            val id = r.optLong("id")
            val prov = runCatching { get("$type/$id/watch/providers", key) }.getOrNull()
            out += Title(
                r.optString(if (type == "movie") "title" else "name"),
                r.optString(if (type == "movie") "release_date" else "first_air_date").take(4),
                if (type == "movie") "えいが" else "ドラマ・アニメ",
                r.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }?.let { "https://image.tmdb.org/t/p/w154$it" }.orEmpty(),
                prov?.let { offersJp(it) }.orEmpty(),
            )
            if (out.size >= 8) break
        }
        return out
    }

    /** TMDB の watch/providers の返りから、日本の分。 */
    fun offersJp(o: JSONObject): List<Offer> {
        val jp = o.optJSONObject("results")?.optJSONObject("JP") ?: return emptyList()
        val out = LinkedHashMap<String, Offer>()
        for ((field, label) in listOf("flatrate" to "見放題", "free" to "無料", "ads" to "無料", "rent" to "レンタル", "buy" to "購入")) {
            val a = jp.optJSONArray(field) ?: continue
            for (i in 0 until a.length()) {
                val s = byName(a.getJSONObject(i).optString("provider_name")) ?: continue
                if (s.key !in out) out[s.key] = Offer(s.key, label)
            }
        }
        return out.values.toList()
    }

    private fun get(path: String, key: String): JSONObject {
        // v3 の短いキーは api_key、v4 の長いトークンは Bearer
        val bearer = key.length > 40
        val u = "https://api.themoviedb.org/3/$path" + if (bearer) "" else (if ('?' in path) "&" else "?") + "api_key=${enc(key)}"
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        if (bearer) c.setRequestProperty("Authorization", "Bearer $key")
        val code = c.responseCode
        val text = (if (code / 100 == 2) c.inputStream else c.errorStream)?.use { String(it.readBytes(), Charsets.UTF_8) }.orEmpty()
        if (code == 401) throw IOException("TMDB の キーが ちがいます")
        if (code / 100 != 2) throw IOException("TMDB：HTTP $code")
        return JSONObject(text)
    }

    // ---- Gemini（キーが無いとき） ----

    private fun gemini(q: String, key: String, model: String): List<Title> {
        val names = SERVICES.joinToString("、") { it.label }
        val a = Gemini.ask(key, model, listOf(Gemini.Turn(true,
            "「$q」に当てはまる映画・ドラマ・アニメを最大 5 つ。それぞれ、いま日本で見られる配信サービス（$names のどれか）と、見放題・レンタル・購入・無料のどれかを調べて。" +
                "答えは JSON の配列だけ：[{\"title\":\"\",\"year\":\"\",\"kind\":\"えいが|ドラマ・アニメ\",\"offers\":[{\"service\":\"Netflix\",\"type\":\"見放題\"}]}]")), "search", null, false)
        return parseGemini(a.text)
    }

    fun parseGemini(text: String): List<Title> {
        val body = text.substringAfter('[', "").substringBeforeLast(']', "")
        val arr = runCatching { JSONArray("[$body]") }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { o ->
            val of = o.optJSONArray("offers") ?: JSONArray()
            Title(o.optString("title"), o.optString("year"), o.optString("kind"), "",
                (0 until of.length()).mapNotNull { of.optJSONObject(it) }.mapNotNull { x -> byName(x.optString("service"))?.let { Offer(it.key, x.optString("type").ifBlank { "見放題" }) } }.distinctBy { it.service })
        }.filter { it.title.isNotBlank() }
    }

    // ---- テレビで開く ----

    /** そのサービスのアプリで題名を探す指示（受けなければアプリを開くだけ）。入っていなければ null。 */
    fun open(c: Context, key: String, title: String): Intent? {
        val s = SERVICES.firstOrNull { it.key == key } ?: return null
        val pkg = s.pkgs.firstOrNull { runCatching { c.packageManager.getPackageInfo(it, 0) }.isSuccess } ?: return null
        val pm = c.packageManager
        val tries = buildList {
            if (key == "youtube") add(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${enc(title)}")))
            add(Intent(Intent.ACTION_SEARCH).putExtra(SearchManager.QUERY, title))
            add(Intent("android.search.action.GLOBAL_SEARCH").putExtra(SearchManager.QUERY, title))
        }.map { it.setPackage(pkg) }
        return tries.firstOrNull { pm.resolveActivity(it, 0) != null }
            ?: pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
