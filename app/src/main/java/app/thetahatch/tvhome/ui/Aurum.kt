package app.thetahatch.tvhome.ui

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.thetahatch.tvhome.skin.Palette
import app.thetahatch.tvhome.skin.paletteFor

/**
 * AURUM：紺と金の操作卓（Home.Hatch の AURUM と同じ配色。Theta OS の SECURED に合わせたもの）。
 * シリーズの skins.json にまだ無いので、ここに置く（入ったら生成ファイル ThetaSkins.kt の物に置き換える）。
 * 紺のベルベットの地、角を切った台に金のグラデーションの縁、金の細長い英字の見出し、外へ広がる青い光。
 */
val AurumPalette = Palette(
    bg = Color(0xFF071330),
    panel = Color(0xFF0B1A3D),
    raised = Color(0xFF12264F),
    fg = Color(0xFFEEE6CF),
    muted = Color(0xFFAEB7CC),
    faint = Color(0xFF7884A3),
    line = Color(0xFF6E5A2E),
    accent = Color(0xFFD9B45A),
    onAccent = Color(0xFF071330),
    widget = Color(0xFF4FA8E8),
    launch = Color(0xFFE06A4F),
    zebra = Color(0x0DD9B45A),
    accent2 = Color(0xFF4FA8E8),
    accent3 = Color(0xFFB8923A),
    pop = true,
    backdrop = "velvet",
    hazard = 0.dp,
    style = "soft",
    radius = 3.dp,
    font = "hud",
    shadow = "agency",
    iconShape = "round",
)

/** せっていのスキンの名前から配色（シリーズの物＋AURUM）。 */
fun skinPalette(skin: String, systemDark: Boolean): Palette = if (skin == "aurum") AurumPalette else paletteFor(skin, systemDark)

val Palette.agency get() = shadow == "agency"

/** 台の形：AURUM は角を切る、ほかは角丸。 */
fun cardShape(p: Palette, round: Dp): Shape = if (p.agency) CutCornerShape(round * 0.6f) else RoundedCornerShape(round)

private val GOLD = Brush.verticalGradient(listOf(Color(0xFFF6E3A1), Color(0xFFD9B45A), Color(0xFF8A6A2A)))

/** AURUM の縁：外へ広がる青い光（glow）、金のグラデーションの線と内側の細い金の線。ほかでは何もしない。 */
fun Modifier.agencyFrame(p: Palette, shape: Shape, glow: Boolean = true, strong: Boolean = true): Modifier =
    if (!p.agency) this else this.drawBehind {
        val outline = shape.createOutline(size, layoutDirection, this)
        if (glow) for (i in 5 downTo 1) drawOutline(outline, Color(0xFF1E64B4).copy(alpha = 0.07f), style = Stroke(width = i * 4.dp.toPx()))
        if (strong) {
            drawOutline(outline, GOLD, style = Stroke(width = 2.dp.toPx()))
            val inset = 3.5.dp.toPx()
            translate(inset, inset) {
                val inner = shape.createOutline(androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2), layoutDirection, this)
                drawOutline(inner, Color(0xFFD9B45A).copy(alpha = 0.35f), style = Stroke(width = 1.dp.toPx()))
            }
        } else drawOutline(outline, Color(0xFFD9B45A).copy(alpha = 0.45f), style = Stroke(width = 1.dp.toPx()))
    }
