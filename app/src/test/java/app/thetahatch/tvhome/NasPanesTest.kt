package app.thetahatch.tvhome

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.sp
import app.thetahatch.tvhome.nas.Kind
import app.thetahatch.tvhome.nas.NasEntry
import app.thetahatch.tvhome.ui.FocusAsk
import app.thetahatch.tvhome.ui.LocalPalette
import app.thetahatch.tvhome.ui.NasPanes
import app.thetahatch.tvhome.ui.T
import app.thetahatch.tvhome.ui.skinPalette
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** NAS の一覧（左に棚・右にサムネ）：見本の画面と、リモコンの動き。 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = TvHomeApp::class)
class NasPanesTest {
    @get:Rule val compose = createComposeRule()

    private val side = listOf("アニメ", "映画", "ドラマ", "落語").map { NasEntry("/v/▶$it", "▶$it", true, 0, 1) }
    private var selected by mutableStateOf(side[1].path)
    private var focus by mutableStateOf(FocusAsk(1))
    private val entered = ArrayList<String>()

    private fun inside(path: String) = (1..9).map { NasEntry("$path/さくひん $it", "さくひん $it", true, 0, it.toLong()) }

    private fun picture(e: NasEntry): Bitmap? {
        val i = e.mtime.toInt()
        if (i == 4) return null
        val (w, h) = if (i == 3) 200 to 300 else 320 to 180
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.HSVToColor(floatArrayOf(i * 40f % 360, 0.6f, 0.9f)), Color.HSVToColor(floatArrayOf((i * 40f + 60) % 360, 0.7f, 0.4f)), Shader.TileMode.CLAMP) })
        }
    }

    /** テレビと同じ、リモコン（キー）の操作にする。タッチの操作だと枠にフォーカスが付かない。 */
    private fun show() {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            val input = androidx.compose.ui.platform.LocalInputModeManager.current
            androidx.compose.runtime.SideEffect { input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
            CompositionLocalProvider(LocalPalette provides skinPalette("dark", true)) {
                Box(Modifier.fillMaxSize().background(LocalPalette.current.bg)) {
                    NasPanes(
                        Kind.VIDEO, side, selected, inside(selected), focus,
                        title = { T("🎬  " + selected.substringAfter("▶"), size = 26.sp) }, notice = null,
                        label = { it.name.removePrefix("▶") }, sub = { if (it.mtime == 2L) "つづきから 12:34" else null },
                        cached = ::picture, cover = ::picture,
                        onSide = { e, enter -> selected = e.path; if (enter) focus = FocusAsk(focus.at + 1) },
                        onEnter = { entered += it.path }, onMenu = {},
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun press(keys: List<Key>) = keys.forEach { k -> compose.onRoot().performKeyInput { pressKey(k) }; compose.waitForIdle() }

    @Test fun picture() {
        show()
        press(listOf(Key.DirectionRight))
        compose.mainClock.advanceTimeBy(500)
        compose.onRoot().captureRoboImage("../docs/screenshots/nas-video.png")
    }

    @Test fun remote() {
        show()
        press(listOf(Key.DirectionRight, Key.Enter))
        assertEquals(listOf("${side[1].path}/さくひん 2"), entered)
        // 左はしから ← で、いま開いている棚へ（棚は変わらない）
        press(listOf(Key.DirectionLeft, Key.DirectionLeft))
        compose.mainClock.advanceTimeBy(1000)
        assertEquals(side[1].path, selected)
        // ↓ で次の棚。フォーカスは左のまま（続けて ↓ が効く）
        press(listOf(Key.DirectionDown))
        compose.mainClock.advanceTimeBy(1000); compose.waitForIdle()
        assertEquals(side[2].path, selected)
        press(listOf(Key.DirectionDown))
        compose.mainClock.advanceTimeBy(1000); compose.waitForIdle()
        assertEquals(side[3].path, selected)
        // → で右へ
        press(listOf(Key.DirectionRight, Key.Enter))
        assertEquals(side[3].path, entered.last().substringBeforeLast('/'))
    }

    /** 作品の中（シーズンの見出し・KidsHome Hatch と同じタイル・コマ送り）。_サムネ の無い話はいままでのタイル。 */
    @Test fun episodes() {
        val work = "/v/▶アニメ/さくひん"
        val eps = (1..7).map { NasEntry("$work/Season 0${if (it <= 4) 1 else 2}/第${it}話.mkv", "第${it}話.mkv", false, 0, it.toLong()) }
        fun info(e: NasEntry) = if (e.mtime == 6L) null else app.thetahatch.tvhome.nas.Trick.Info(e.mtime * 7 * 60_000 + 20 * 60_000, null)
        val look = app.thetahatch.tvhome.ui.VideoLook({ info(it) }, { info(it) }, { _, _ -> null }, { if (it.mtime == 2L) 600.0 else 0.0 }, false)
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            val input = androidx.compose.ui.platform.LocalInputModeManager.current
            androidx.compose.runtime.SideEffect { input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
            CompositionLocalProvider(LocalPalette provides skinPalette("dark", true)) {
                Box(Modifier.fillMaxSize().background(LocalPalette.current.bg)) {
                    NasPanes(
                        Kind.VIDEO, side, side[0].path, eps, FocusAsk(1),
                        title = { T("🎬  さくひん", size = 26.sp) }, notice = null,
                        label = { it.name.substringBeforeLast('.') }, sub = { null },
                        cached = ::picture, cover = ::picture,
                        onSide = { _, _ -> }, onEnter = { entered += it.path }, onMenu = {},
                        video = look, heads = mapOf(0 to "シーズン 1", 4 to "シーズン 2"),
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        compose.onRoot().captureRoboImage("../docs/screenshots/nas-video-episodes.png")
        // 見出しのあとの段でも、← の左はしで棚へ戻れる（5 話目＝シーズン 2 の左はし）
        press(listOf(Key.DirectionDown, Key.Enter))
        assertEquals(eps[4].path, entered.last())
    }
}

