package app.thetahatch.tvhome

import app.thetahatch.tvhome.data.Event
import app.thetahatch.tvhome.data.Ics
import app.thetahatch.tvhome.nas.Kind
import app.thetahatch.tvhome.data.Place
import app.thetahatch.tvhome.hub.ApkFacts
import app.thetahatch.tvhome.hub.Catalog
import app.thetahatch.tvhome.hub.InstallKind
import app.thetahatch.tvhome.hub.UpdateHub
import app.thetahatch.tvhome.hub.Verdict
import app.thetahatch.tvhome.hub.Verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class LogicTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val from = ZonedDateTime.of(2026, 11, 15, 0, 0, 0, 0, tokyo)

    private fun cal(vararg ev: String) = "BEGIN:VCALENDAR\r\n" + ev.joinToString("") { "BEGIN:VEVENT\r\n$it\r\nEND:VEVENT\r\n" } + "END:VCALENDAR\r\n"

    @Test fun icsSimpleAndAllDay() {
        val text = cal(
            "DTSTART:20261115T010000Z\r\nDTEND:20261115T020000Z\r\nSUMMARY:歯医者\\, 駅前",
            "DTSTART;VALUE=DATE:20261116\r\nDTEND;VALUE=DATE:20261117\r\nSUMMARY:遠足",
            "DTSTART:20261201T010000Z\r\nSUMMARY:先の予定",
        )
        val e = Ics.events(text, from, 3)
        assertEquals(listOf("歯医者, 駅前", "遠足"), e.map { it.title })
        assertEquals(10, e[0].start.hour) // UTC 1 時 → 東京 10 時
        assertTrue(e[1].allDay)
    }

    @Test fun icsFoldedAndTzid() {
        val text = cal("DTSTART;TZID=Asia/Tokyo:20261115T183000\r\nSUMMARY:長い\r\n 題名")
        val e = Ics.events(text, from, 1)
        assertEquals("長い題名", e.single().title)
        assertEquals(18, e.single().start.hour)
    }

    @Test fun icsWeeklyRule() {
        // 毎週 月・水（2026-11-02 から）。11/15（日）から 3 日 → 11/16（月）だけ
        val text = cal("DTSTART;TZID=Asia/Tokyo:20261102T170000\r\nDTEND;TZID=Asia/Tokyo:20261102T180000\r\nRRULE:FREQ=WEEKLY;BYDAY=MO,WE\r\nSUMMARY:習い事")
        val e = Ics.events(text, from, 3)
        assertEquals(listOf(16), e.map { it.start.dayOfMonth })
    }

    @Test fun icsDailyCountAndExdate() {
        val text = cal("DTSTART;TZID=Asia/Tokyo:20261114T070000\r\nRRULE:FREQ=DAILY;COUNT=3\r\nEXDATE;TZID=Asia/Tokyo:20261115T070000\r\nSUMMARY:朝")
        val e = Ics.events(text, from, 5)
        assertEquals(listOf(16), e.map { it.start.dayOfMonth })
    }

    @Test fun icsCancelledIsSkipped() {
        val text = cal("DTSTART:20261115T010000Z\r\nSTATUS:CANCELLED\r\nSUMMARY:中止")
        assertTrue(Ics.events(text, from, 3).isEmpty())
    }

    @Test fun place() {
        val p = Place.decode("35.4437,139.6380,横浜, 神奈川")!!
        assertEquals("横浜, 神奈川", p.name)
        assertEquals(p, Place.decode(p.encode()))
        assertEquals(null, Place.decode("abc"))
    }

    @Test fun versions() {
        assertTrue(UpdateHub.isNewer("0.10.0", "0.9.9"))
        assertFalse(UpdateHub.isNewer("0.1.0", "0.1.0"))
        assertTrue(UpdateHub.isNewer("1.0", "0.9.9"))
    }

    @Test fun hubOwner() {
        val me = "app.thetahatch.tvhome"
        assertTrue(UpdateHub.ownerFor(me, me, setOf("app.thetahatch.home")))
        assertFalse(UpdateHub.ownerFor(me, "app.thetahatch.home", emptySet()))
        assertTrue(UpdateHub.ownerFor(me, "com.google.android.tvlauncher", emptySet()))
        assertFalse(UpdateHub.ownerFor(me, "com.google.android.tvlauncher", setOf("app.thetahatch.kidshome")))
        assertTrue(UpdateHub.ownerFor(me, null, emptySet()))
    }

    @Test fun selfIsAlwaysInCatalog() {
        Catalog.setForTest(emptyList())
        assertEquals("tvhome", Catalog.byPackage("app.thetahatch.tvhome")?.id)
    }

    @Test fun verifyOnlySeriesKey() {
        val self = Catalog.SELF
        val good = ApkFacts("app.thetahatch.tvhome", "0.2.0", 2, setOf(Verify.SERIES_KEY))
        val installed = ApkFacts("app.thetahatch.tvhome", "0.1.0", 1, setOf(Verify.SERIES_KEY))
        assertEquals(Verdict.Ok(InstallKind.UPDATE), Verify.judge(self, good) { installed })
        assertTrue(Verify.judge(self, good.copy(signers = setOf("x"))) { installed } is Verdict.Bad)
        assertTrue(Verify.judge(self, good.copy(versionCode = 1)) { installed } is Verdict.Bad)
        assertTrue(Verify.judge(self, good.copy(packageName = "evil")) { installed } is Verdict.Bad)
    }

    @Test fun monthGridAndMultiDay() {
        val g = app.thetahatch.tvhome.ui.monthGrid(java.time.LocalDate.of(2026, 11, 15))
        assertEquals(java.time.LocalDate.of(2026, 11, 1), g.first()) // 2026-11-01 は日曜
        assertEquals(42, g.size)
        val e = Event("連休", ZonedDateTime.of(2026, 11, 21, 0, 0, 0, 0, tokyo), ZonedDateTime.of(2026, 11, 24, 0, 0, 0, 0, tokyo), true)
        val on = (20..24).filter { app.thetahatch.tvhome.ui.eventsOn(java.time.LocalDate.of(2026, 11, it), listOf(e)).isNotEmpty() }
        assertEquals(listOf(21, 22, 23), on)
    }

    @Test fun backSevenTimes() {
        val b = app.thetahatch.tvhome.rescue.BackCounter()
        val t = 1_000_000L
        assertFalse((0 until 6).any { b.hit(t + it * 300) })
        assertTrue(b.hit(t + 6 * 300))
        // ゆっくり押した分は数えない
        val c = app.thetahatch.tvhome.rescue.BackCounter()
        assertFalse((0 until 7).any { c.hit(t + it * 1000L) })
    }

    @Test fun googleCalendarEvent() {
        val timed = org.json.JSONObject("""{"summary":"歯医者","location":"駅前","start":{"dateTime":"2026-11-16T07:30:00Z"},"end":{"dateTime":"2026-11-16T08:00:00Z"}}""")
        val e = app.thetahatch.tvhome.data.GCal.parse(timed, tokyo, "#7986cb")!!
        assertEquals(16, e.start.hour)
        assertFalse(e.allDay)
        assertEquals("#7986cb", e.color)
        val day = org.json.JSONObject("""{"summary":"遠足","start":{"date":"2026-11-18"},"end":{"date":"2026-11-19"}}""")
        assertTrue(app.thetahatch.tvhome.data.GCal.parse(day, tokyo)!!.allDay)
        assertEquals(null, app.thetahatch.tvhome.data.GCal.parse(org.json.JSONObject("""{"status":"cancelled","start":{"date":"2026-11-18"}}"""), tokyo))
    }

    @Test fun musicFolders() {
        val ml = app.thetahatch.tvhome.music.MusicLib
        fun d(n: String) = app.thetahatch.tvhome.nas.NasEntry("/music/$n", n, true, 0, 0)
        fun f(n: String) = app.thetahatch.tvhome.nas.NasEntry("/music/x/$n", n, false, 1, 0)
        assertEquals(listOf("▶洋楽", "▶邦楽"), ml.shelves(listOf(d("▶洋楽"), d("Artist"), d("▶邦楽"), d("_整理の記録"), d("▶ミュージックビデオ"))).map { it.name })
        assertEquals(listOf("A", "B"), ml.shelves(listOf(d("B"), d("A"), d("@eaDir"))).map { it.name })
        assertEquals("Hello", ml.title("01 Hello.flac"))
        assertEquals("Hello World", ml.title("1-03. Hello World.mp3"))
        assertEquals("2001", ml.title("2001.mp3"))
        assertEquals(listOf("2 b.mp3", "10 a.mp3"), ml.sort(listOf(f("10 a.mp3"), f("2 b.mp3"), f("cover.jpg"))).map { it.name })
        assertEquals("cover.jpg", ml.cover(listOf(f("01 a.mp3"), f("Cover.JPG").copy(name = "cover.jpg")))?.name)
    }

    @Test fun nasUrl() {
        val n = app.thetahatch.tvhome.nas.Dsm
        assertEquals("http://192.168.1.5:5000", n.normalize("192.168.1.5"))
        assertEquals("http://nas.ts.net:5001/x", n.normalize("nas.ts.net:5001/x/"))
        assertEquals("https://nas:5001", n.normalize("https://nas:5001"))
        for (u in listOf("http://192.168.1.5:5000", "http://10.0.0.2:5000", "http://172.16.0.1", "http://100.64.0.1:5000", "http://100.127.1.1", "http://nas.tail1.ts.net:5000", "http://nas:5000", "https://example.com"))
            assertTrue(u, n.plainHttpAllowed(u))
        for (u in listOf("http://example.com:5000", "http://8.8.8.8", "http://100.128.0.1", "http://172.32.0.1", "http://ts.net.example.com", "http://user@example.com"))
            assertFalse(u, n.plainHttpAllowed(u))
    }

    @Test fun nasKinds() {

        fun d(n: String) = app.thetahatch.tvhome.nas.NasEntry("/v/$n", n, true, 0, 0)
        fun f(n: String) = app.thetahatch.tvhome.nas.NasEntry("/v/$n", n, false, 1, 0)
        assertEquals(listOf("⑧アニメ", "⑧映画"), Kind.VIDEO.shelves(listOf(d("⑧映画"), d("その他"), d("⑧アニメ"), d("#recycle"))).map { it.name })
        assertEquals("映画", Kind.VIDEO.shelfName("⑧映画"))
        assertTrue(Kind.VIDEO.isItem(f("君の名は。 (2016).mkv")))
        assertFalse(Kind.VIDEO.isItem(f("poster.jpg")))
        assertTrue(Kind.BOOK.isItem(f("第01巻.pdf")))
        // 写真は新しい年が先
        assertEquals(listOf("2025", "2024"), Kind.PHOTO.sort(listOf(d("2024"), d("2025"), d("_未整理"))).map { it.name })
    }

    @Test fun namesAndIndex() {
        val N = app.thetahatch.tvhome.nas.Names
        assertEquals("きみのなは2016", N.norm("キミノナハ (２０１６)"))
        assertEquals("君の名は。" to "2016", N.work("君の名は。 (2016)"))
        assertEquals("3 話 サブタイトル", N.episode("〇〇 S01E03「サブタイトル」 [2019-04-21 TBS].ts"))
        assertEquals("4/7 今回の内容", N.episode("〇〇の番組 2019-04-07「今回の内容」 [テレ朝].ts"))
        assertEquals("シーズン 1", N.season("Season 01"))
        assertEquals("2019 年", N.season("Season 2019"))
        val I = app.thetahatch.tvhome.nas.Index
        fun it(p: String, dir: Boolean, t: Long) = app.thetahatch.tvhome.nas.Index.Item(p, p.substringAfterLast('/'), dir, t)
        val items = listOf(
            it("/8Tube/▶アニメ/トトロ (1988)", true, 1), it("/8Tube/▶アニメ/トトロ (1988)/トトロ (1988).mkv", false, 5),
            it("/8Tube/▶ドラマ/〇〇 (2019)/Season 01/〇〇 S01E01.ts", false, 9), it("/8Tube/▶ドラマ/〇〇 (2019)/Season 01/〇〇 S01E02.ts", false, 8),
        )
        assertEquals(listOf("/8Tube/▶ドラマ/〇〇 (2019)", "/8Tube/▶アニメ/トトロ (1988)"), I.recentOf(items, Kind.VIDEO).map { it.path })
        assertEquals("/8Tube/▶アニメ/トトロ (1988)", I.searchOf(items, "ととろ").first().path)
    }

    @Test fun geminiAnswer() {
        val o = org.json.JSONObject("""{"candidates":[{"content":{"parts":[{"text":"**公園**を 3 つ\n* 元町公園"}]},
          "groundingMetadata":{"groundingChunks":[{"maps":{"uri":"https://maps.google.com/maps?cid=1","title":"Motomachi Park - Google Maps"}},{"web":{"uri":"https://example.com","title":"example.com"}}]}}]}""")
        val a = app.thetahatch.tvhome.data.Gemini.parse(o)
        assertEquals("公園を 3 つ\n・元町公園", a.text)
        assertEquals("Motomachi Park", a.sources[0].title)
        assertTrue(a.sources[0].place)
        assertFalse(a.sources[1].place)
    }

    @Test fun phoneFormParse() {
        val m = app.thetahatch.tvhome.link.PhoneInput.parse("nas.url=http%3A%2F%2F192.168.1.5%3A5000&gemini.key=AIza+x%2By&empty=")
        assertEquals("http://192.168.1.5:5000", m["nas.url"])
        assertEquals("AIza x+y", m["gemini.key"])
        assertEquals("", m["empty"])
    }

    @Test fun geminiActions() {
        val G = app.thetahatch.tvhome.data.Gemini
        assertTrue(G.wantsAction("あしたの3時に歯医者の予定を入れて"))
        assertTrue(G.wantsAction("ぎゅうにゅうを かう を やることに ついか"))
        assertFalse(G.wantsAction("あしたの天気は？"))
        val o = org.json.JSONObject("""{"candidates":[{"content":{"parts":[{"functionCall":{"name":"add_event","args":{"title":"歯医者","date":"2026-11-28","start":"15:00"}}}]}}]}""")
        val call = o.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getJSONObject("functionCall")
        val a = G.action(call.getString("name"), call.getJSONObject("args"))!!
        assertEquals(java.time.LocalTime.of(15, 0), a.start)
        assertTrue(a.describe().contains("11/28"))
        val zone = ZoneId.of("Asia/Tokyo")
        val e = app.thetahatch.tvhome.data.GCal.eventBody(a, zone)
        assertEquals("2026-11-28T15:00:00", e.getJSONObject("start").getString("dateTime"))
        assertEquals("2026-11-28T16:00:00", e.getJSONObject("end").getString("dateTime"))
        val all = app.thetahatch.tvhome.data.GCal.eventBody(a.copy(start = null), zone)
        assertEquals("2026-11-29", all.getJSONObject("end").getString("date"))
        val late = app.thetahatch.tvhome.data.GCal.eventBody(a.copy(start = java.time.LocalTime.of(23, 30), end = java.time.LocalTime.of(1, 0)), zone)
        assertEquals("2026-11-29T01:00:00", late.getJSONObject("end").getString("dateTime"))
        val t = G.action("add_task", org.json.JSONObject("""{"title":"ぎゅうにゅう"}"""))!!
        assertTrue(t.task && t.date == null)
        assertFalse(app.thetahatch.tvhome.data.GCal.taskBody(t).has("due"))
        assertEquals(null, G.action("add_event", org.json.JSONObject("""{"title":"x"}""")))
    }

    @Test fun nasListingRoundTrip() {
        val C = app.thetahatch.tvhome.nas.NasCache
        val items = listOf(app.thetahatch.tvhome.nas.NasEntry("/8tube/▶映画/A \"x\"", "A \"x\"", true, 0, 1_700_000_000_000), app.thetahatch.tvhome.nas.NasEntry("/8tube/b.mp4", "b.mp4", false, 5_000_000_000, 2))
        val back = C.decode(C.encode(app.thetahatch.tvhome.nas.NasCache.Listing(items, 1000)))
        assertEquals(items, back.items)
        assertFalse(back.stale(1000 + C.FRESH_MS))
        assertTrue(back.stale(1001 + C.FRESH_MS))
        assertTrue(back.stale(0)) // 時計が戻ったとき
    }

    @Test fun covers() {
        val C = app.thetahatch.tvhome.nas.Covers
        fun f(n: String) = app.thetahatch.tvhome.nas.NasEntry("/x/$n", n, false, 1, 1)
        assertEquals("Poster.JPG", C.coverIn(listOf(f("a.mp4"), f("fanart.jpg"), f("Poster.JPG"), f("memo.jpg")))?.name)
        assertEquals(null, C.coverIn(listOf(f("a.mp4"), f("memo.jpg"))))
        assertEquals(300_000L, C.frameAt(7_200_000))
        assertEquals(6_000L, C.frameAt(60_000))
    }

    @Test fun phoneRemoteUrlAndSubs() {
        val R = app.thetahatch.tvhome.link.RemoteApi
        assertEquals("https://example.com/a", R.normalizeUrl(" example.com/a "))
        assertEquals("http://192.168.1.2:8080/", R.normalizeUrl("http://192.168.1.2:8080/"))
        assertEquals(null, R.normalizeUrl("javascript:alert(1)"))
        assertEquals(null, R.normalizeUrl("file:///sdcard/x"))
        assertEquals(null, R.normalizeUrl("ことば"))
        assertEquals(true, R.isYouTube("youtu.be"))
        assertEquals(true, R.isYouTube("m.youtube.com"))
        assertEquals(false, R.isYouTube("notyoutube.com"))

        val S = app.thetahatch.tvhome.link.Subs
        assertEquals("prime", S.byName("Amazon Prime Video")?.key)
        assertEquals("unext", S.byName("U-NEXT")?.key)
        assertEquals("netflix", S.byName("Netflix basic with Ads")?.key)
        val prov = org.json.JSONObject("""{"results":{"JP":{"flatrate":[{"provider_name":"Netflix"}],"rent":[{"provider_name":"U-NEXT"},{"provider_name":"Netflix"}],"buy":[{"provider_name":"Amazon Video"}]},"US":{"flatrate":[{"provider_name":"Hulu"}]}}}""")
        assertEquals(listOf("netflix" to "見放題", "unext" to "レンタル", "prime" to "購入"), S.offersJp(prov).map { it.service to it.type })
        val g = S.parseGemini("""はい。
```json
[{"title":"となりのトトロ","year":"1988","kind":"えいが","offers":[{"service":"U-NEXT","type":"レンタル"},{"service":"ふしぎ","type":"見放題"}]}]
```""")
        assertEquals(1, g.size)
        assertEquals(listOf("unext"), g[0].offers.map { it.service })
        assertEquals(emptyList<Any>(), S.parseGemini("わかりません"))
    }

    @Test fun cameraWindow() {
        val C = app.thetahatch.tvhome.cam.CameraService
        assertEquals(0.30f, C.widthRatio("m"))
        assertEquals(0.22f, C.widthRatio("s"))
        assertEquals(0.40f, C.widthRatio("l"))
        assertEquals(0.30f, C.widthRatio("?"))
        assertEquals(android.view.Gravity.BOTTOM or android.view.Gravity.END, C.gravity("br"))
        assertEquals(android.view.Gravity.TOP or android.view.Gravity.START, C.gravity("tl"))
    }

    @Test fun nasTrickplay() {
        val T = app.thetahatch.tvhome.nas.Trick
        assertEquals("/8Tube/_サムネ/▶アニメ/作品/第1話.mkv", T.dir("/8Tube", "/8Tube/▶アニメ/作品/第1話.mkv"))
        assertEquals(null, T.dir("/8Tube", "/music/a.mp3"))
        assertEquals(null, T.dir("/8Tube", "/8Tube/_サムネ/x.mkv"))
        // Jellyfin の形
        val j = T.parse("""{"RunTimeTicks":51600000000,"Trickplay":{"320":{"Width":320,"Height":180,"TileWidth":10,"TileHeight":10,"ThumbnailCount":516,"Interval":10000}}}""")!!
        assertEquals(5_160_000L, j.durationMs)
        assertEquals(app.thetahatch.tvhome.nas.Trick.Sheet("320 - 10x10", 320, 180, 10, 10, 516, 10_000), j.sheet)
        // 平らな形・秒の長さ
        val f = T.parse("""{"duration":1290.5,"width":1920,"trickplay":{"width":320,"columns":10,"rows":10,"count":130,"interval_ms":10000}}""")!!
        assertEquals(1_290_500L, f.durationMs)
        assertEquals(130, f.sheet!!.count)
        // 名前だけ
        val n = T.parse("""{"format":{"duration":"600.0"},"trickplay":{"folder":"320 - 10x10"}}""")!!
        assertEquals(600_000L, n.durationMs)
        assertEquals(10, n.sheet!!.cols)
        assertEquals(null, T.parse("こわれた"))
        assertEquals(null, T.parse("""{"duration":60}""")!!.sheet)
        // 8 コマ：はじめとおわりの 5% をのぞく
        val p = T.pick(j.sheet!!, j.durationMs)
        assertEquals(8, p.size); assertEquals(25, p.first()); assertEquals(490, p.last())
        assertEquals(listOf(0), T.pick(app.thetahatch.tvhome.nas.Trick.Sheet("x", 320, 180, 10, 10, 1, 0), 0))
        // 最後のシートは途中まで（516 コマ → 6 枚目は 2 行）
        assertEquals(10, T.rowsIn(j.sheet!!, 0)); assertEquals(2, T.rowsIn(j.sheet!!, 5))
        assertEquals(true, T.missing("""{"error":{"code":408},"success":false}""".toByteArray()))
        assertEquals(false, T.missing("""{"duration":60}""".toByteArray()))
        assertEquals("1じかん26ふん", app.thetahatch.tvhome.ui.minutes(5_160_000))
    }
}

