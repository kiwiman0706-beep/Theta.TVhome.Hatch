package app.thetahatch.tvhome.data

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 録画した番組（AQUOS だけ）。
 *
 * 標準の `content://android.media.tv/recorded_program` を直接読むには権限 `ACCESS_ALL_EPG_DATA`
 * （signature|privileged）が要り、ふつうのアプリには付けられない。そこで AQUOS のテレビアプリが
 * 出している「検索の候補」プロバイダ（exported・権限なし）から一覧を読む。
 * 1 件ごとに `recorded_program/<id>` が付いていて、`ACTION_VIEW` で直接再生できる（2026-12-12、実機で確認）。
 *
 * この仕組みは AQUOS 固有。プロバイダが無い機種では [available] が false になり、何も出さない。
 */
data class Recording(
    val id: String,
    val title: String,
    /** 日時・チャンネルなど（検索候補の 2 行目。改行は空白にする）。 */
    val sub: String,
    /** 長さ（ミリ秒。分からなければ 0）。 */
    val durationMs: Long,
) {
    val uri: Uri get() = Uri.parse("$RECORDED_PROGRAM/$id")

    /** 直接再生（テレビアプリが受けて `onTimeShiftPlay`）。 */
    fun playIntent(): Intent =
        Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    companion object {
        const val RECORDED_PROGRAM = "content://android.media.tv/recorded_program"
    }
}

object Recordings {
    /** AQUOS のテレビアプリが出している、録画の検索候補プロバイダ。 */
    private const val AUTHORITY = "jp.co.sharp.av.android.aquostvapp.search.recprog"
    private const val SEARCH = "content://$AUTHORITY/search_suggest_query"

    /** この機種に録画の一覧が取れるか（プロバイダがあるか）。 */
    fun available(context: Context): Boolean =
        runCatching { context.packageManager.resolveContentProvider(AUTHORITY, 0) != null }.getOrDefault(false)

    /**
     * 録画の一覧。新しい順（プロバイダの既定）。空白を 1 文字入れると全件が返る。
     * [limit] までに切る（ホームの帯に出すぶん）。読めなければ空。
     */
    fun list(context: Context, limit: Int = 500): List<Recording> = search(context, " ", limit)

    /** 名前で録画をさがす（検索プロバイダに語を渡す）。空白なら全件。 */
    fun search(context: Context, query: String, limit: Int = 500): List<Recording> {
        if (!available(context)) return emptyList()
        val uri = Uri.parse(SEARCH).buildUpon().appendPath(query.ifBlank { " " }).build()
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val out = ArrayList<Recording>()
                val iData = c.getColumnIndex("suggest_intent_data")
                val iT1 = c.getColumnIndex("suggest_text_1")
                val iT2 = c.getColumnIndex("suggest_text_2")
                val iDur = c.getColumnIndex("suggest_duration")
                while (c.moveToNext() && out.size < limit) {
                    val data = if (iData >= 0) c.getString(iData) else null
                    val id = data?.let { ID.find(it)?.groupValues?.get(1) } ?: continue
                    val title = (if (iT1 >= 0) c.getString(iT1) else null)?.trim().orEmpty().ifBlank { "録画 $id" }
                    val sub = (if (iT2 >= 0) c.getString(iT2) else null)?.replace('\n', ' ')?.trim().orEmpty()
                    val dur = if (iDur >= 0) c.getString(iDur)?.toLongOrNull() ?: 0L else 0L
                    out += Recording(id, title, sub, dur)
                }
                out
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    private val ID = Regex("""recorded_program/(\d+)""")

    /** 番組（シリーズ）＝まとめた 1 つ。isNew：まだ Gemini で分類していない（新しく録れた）もの。 */
    data class Series(val key: String, val title: String, val items: List<Recording>, val isNew: Boolean = false)

    /**
     * 題名から番組名を割り出す（手元でまとめる用）。
     * 先頭の [新][再][字] などと、サブタイトル・話数・日付を外す。
     */
    fun seriesName(title: String): String {
        var t = title.trim()
        // 先頭の [新][字][再][デ]…（1〜4 文字）を、無くなるまで外す
        while (true) {
            val n = t.replaceFirst(Regex("""^\s*[\[(（【][^\]\)）】]{1,4}[\]\)）】]\s*"""), "")
            if (n == t) break; t = n
        }
        // サブタイトルの区切りの前で切る（「『＜<#＃(（【 ▽△▼、全角スペース 　）。
        // テレビの EPG は「番組名　曜日／サブタイトル」の形が多いので、全角スペースで切ると同じ番組がまとまる。
        t = t.split('「', '『', '＜', '<', '#', '＃', '(', '（', '【', '▽', '△', '▼', '　')[0]
        // 末尾の 第N話 / #N /（全角の数字も）/ 曜日 を外す
        t = t.replace(Regex("""(第)?\s*[0-9０-９]+\s*(話|回|夜|章|部|週)?\s*$"""), "")
        t = t.replace(Regex("""(月|火|水|木|金|土|日)曜日?$"""), "")
        t = t.replace(Regex("""\s+"""), " ").trim()
        return t.ifBlank { title.trim() }
    }

    /** 手元でまとめる（新しい順のまま、番組ごと）。 */
    fun groupLocal(recs: List<Recording>): List<Series> = groupBy(recs) { seriesName(it.title) }

    /** Gemini の結果（題名 → 番組名）でまとめる。無い題名は手元の割り出しで補う。 */
    fun groupWith(recs: List<Recording>, mapping: Map<String, String>): List<Series> =
        groupBy(recs) { mapping[it.title]?.trim()?.ifBlank { null } ?: seriesName(it.title) }

    /**
     * Gemini のまとめ表示用。まだ Gemini 表に無い（＝新しく録れた）番組を「新」として先頭に出す。
     * 表が空（初回・まだ取れていない）なら、ぜんぶ新あつかいで手元の順（新しい順）。
     */
    fun groupForGemini(recs: List<Recording>, mapping: Map<String, String>): List<Series> {
        val groups = groupWith(recs, mapping)
        val (fresh, rest) = groups.partition { s -> s.items.none { mapping.containsKey(it.title) } }
        return fresh.map { it.copy(isNew = true) } + rest
    }

    private inline fun groupBy(recs: List<Recording>, name: (Recording) -> String): List<Series> {
        val map = LinkedHashMap<String, MutableList<Recording>>()
        for (r in recs) map.getOrPut(name(r)) { mutableListOf() }.add(r)
        return map.map { (n, items) -> Series(n, n, items) }
    }
}
