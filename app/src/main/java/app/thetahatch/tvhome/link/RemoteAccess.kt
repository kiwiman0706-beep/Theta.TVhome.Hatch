package app.thetahatch.tvhome.link

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.view.accessibility.AccessibilityEvent

/**
 * スマホのリモコン用のユーザー補助：ほかのアプリの上でも「ホーム」「もどる」（Android 13 からは十字・決定も）。
 * 画面の中身は読まない（イベントは受けない）。テレビに設定の画面が無いことがあるので、ADB で入れる（docs/ADB.md §5.6）。
 */
class RemoteAccess : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { if (instance === this) instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun global(action: Int) = performGlobalAction(action)

    fun dpad(a: String) {
        if (Build.VERSION.SDK_INT < 33) return
        performGlobalAction(when (a) {
            "up" -> GLOBAL_ACTION_DPAD_UP
            "down" -> GLOBAL_ACTION_DPAD_DOWN
            "left" -> GLOBAL_ACTION_DPAD_LEFT
            "right" -> GLOBAL_ACTION_DPAD_RIGHT
            else -> GLOBAL_ACTION_DPAD_CENTER
        })
    }

    companion object {
        @Volatile var instance: RemoteAccess? = null
    }
}
