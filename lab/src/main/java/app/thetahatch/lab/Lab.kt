package app.thetahatch.lab

import app.thetahatch.tvhome.video.VideoActivity

/** 再生の設定を実機で比べるための試験（opts は「名前=値;名前=値」）。main には入れない。 */
open class LabActivity : VideoActivity() {
    override fun extraOptions(): Map<String, String> =
        intent.getStringExtra("opts").orEmpty().split(";").filter { "=" in it }.associate { it.substringBefore("=") to it.substringAfter("=") }
}
class LabSwActivity : LabActivity()
