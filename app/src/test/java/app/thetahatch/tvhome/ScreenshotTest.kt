package app.thetahatch.tvhome

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import app.thetahatch.tvhome.data.AppItem
import app.thetahatch.tvhome.data.Day
import app.thetahatch.tvhome.data.NetInfo
import app.thetahatch.tvhome.data.NetStatus
import app.thetahatch.tvhome.media.NowPlaying
import app.thetahatch.tvhome.media.Playing
import app.thetahatch.tvhome.ui.CrossBarLayout
import app.thetahatch.tvhome.ui.KidsLayout
import app.thetahatch.tvhome.data.Entry
import app.thetahatch.tvhome.data.Event
import app.thetahatch.tvhome.data.Forecast
import app.thetahatch.tvhome.ui.skinPalette
import app.thetahatch.tvhome.ui.HomeScreen
import app.thetahatch.tvhome.ui.LocalPalette
import app.thetahatch.tvhome.ui.PinPad
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZonedDateTime

/** 見本の画面（docs/screenshots）。テレビ 1920×1080（xhdpi で 960×540dp）。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = TvHomeApp::class)
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun sample(app: TvHomeApp) {
        val now = ZonedDateTime.now()
        app.state.entries.value = listOf(
            Entry("tv", "テレビ", "📺", android.content.Intent(), "auto", "fixed"),
            Entry("terrestrial", "ちデジ", "📡", null, "none", "fixed"),
            Entry("bs", "BS", "🛰", null, "none", "fixed"),
            Entry("recordings", "ろくが", "⏺", null, "none", "fixed"),
            Entry("input:hdmi2", "ゲーム", "🎮", android.content.Intent(), "set", "input"),
        )
        val fake = listOf("Netflix" to "com.netflix.ninja", "YouTube" to "com.google.android.youtube.tv", "Prime Video" to "com.amazon.amazonvideo.livingroom", "Theta Music" to "app.thetahatch.music", "ブラウザ" to "x.browser", "Tailscale" to "com.tailscale.ipn")
            .map { (l, p) -> AppItem(p, l, android.content.Intent().setClassName(p, "$p.Main"), false) }
        app.state.apps.value = fake
        app.store.favorites = fake.take(4).map { it.pkg }
        NetStatus.setForTest(NetInfo("wifi", true, true, 3, 433))
        val t = System.currentTimeMillis()
        val codes = listOf(1, 61, 0, 3, 0, 80, 2)
        app.state.forecast.value = Forecast(14.0, 1, true, codes.mapIndexed { i, c -> Day(t + i * 86_400_000L, c, 18.0 - i % 3, 9.0, listOf(10, 70, 0, 20, 0, 60, 10)[i]) }, t)
        app.state.events.value = listOf(
            Event("おふろ そうじ", now.minusMinutes(10), now.plusMinutes(20), false),
            Event("ピアノ", now.plusHours(2), now.plusHours(3), false),
            Event("遠足", now.plusDays(1).withHour(0), null, true),
            Event("歯医者", now.plusDays(1).withHour(16).withMinute(30), null, false),
            Event("ピアノ", now.plusDays(7).withHour(17), null, false),
            Event("じいじ たんじょうび", now.plusDays(4).withHour(0), null, true),
            Event("参観日", now.minusDays(5).withHour(10), null, false),
            Event("スイミング", now.plusDays(3).withHour(15), null, false),
            Event("ほいくえん おやすみ", now.plusDays(9).withHour(0), now.plusDays(11).withHour(0), true),
            Event("買い物", now.plusDays(1).withHour(10), null, false),
        )
    }

    private fun shot(skin: String, name: String, layout: String = "simple", kid: String = "usagi") {
        val app = ApplicationProvider.getApplicationContext<TvHomeApp>()
        app.store.skin = skin
        app.store.layout = layout
        app.store.kidTheme = kid
        sample(app)
        compose.setContent {
            CompositionLocalProvider(LocalPalette provides skinPalette(skin, true)) {
                Box(Modifier.fillMaxSize().background(LocalPalette.current.bg)) {
                    val f = remember { FocusRequester() }
                    when (layout) {
                        "kids" -> KidsLayout(app, f, {}, {}, { it() })
                        "bar" -> CrossBarLayout(app, f, {}, {}, { it() })
                        else -> HomeScreen(app, f, {}, {}, { it() })
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.onRoot().captureRoboImage("../docs/screenshots/$name.png")
    }

    @org.junit.Before fun clearPlaying() {
        NowPlaying.setForTest(null)
        app.thetahatch.tvhome.link.Remote.setForTest("http://192.168.1.20:8737/?t=0123456789abcdef01")
    }

    @Test fun homeDark() = shot("dark", "home-dark")
    @Test fun homePop() = shot("pop", "home-pop")
    @Test fun kids() = shot("dark", "kids-usagi", "kids")
    @Test fun kidsNight() = shot("dark", "kids-hoshi", "kids", "hoshi")
    @Test fun bar() = shot("dark", "bar-dark", "bar")
    @Test fun barLight() = shot("braun", "bar-braun", "bar")
    @Test fun barAurum() = shot("aurum", "bar-aurum", "bar")
    @Test fun barAurumPlaying() {
        NowPlaying.setForTest(Playing("そらいろの ふうせん", "こどもの うた ・ そらいろ", null, "app.thetahatch.music", "Theta Music", true, 70_000, 200_000, System.currentTimeMillis()))
        shot("aurum", "bar-aurum-playing", "bar")
    }
    @Test fun barPlaying() {
        NowPlaying.setForTest(Playing("そらいろの ふうせん", "こどもの うた ・ そらいろ", null, "app.thetahatch.music", "Theta Music", true, 70_000, 200_000, System.currentTimeMillis()))
        shot("dark", "bar-playing", "bar")
    }

    @Test fun pin() {
        compose.setContent {
            CompositionLocalProvider(LocalPalette provides skinPalette("dark", true)) { PinPad("おうちの人の番号", {}, {}) }
        }
        compose.onRoot().captureRoboImage("../docs/screenshots/pin.png")
    }
}
