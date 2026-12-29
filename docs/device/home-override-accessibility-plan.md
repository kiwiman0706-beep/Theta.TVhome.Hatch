# ホーム置き換え（アクセシビリティ方式）の実装プラン

> 出典：ChatGPT に調べさせた引き継ぎ資料（2026-12-29、利用者が持ち込み）。
> 目的は、SHARP AQUOS 4T-C65DQ2 のように物理 HOME ボタンがファームで純正ランチャーを
> コンポーネント名指しで起動する機種で、**root なし・純正を無効化せず**に、
> HOME で TVhome を出す方式（純正が前面に来た瞬間にアクセシビリティで割り込む）を実装するための計画。
>
> 現状（2026-12-29）：自宅機 4T-C65DQ2 では、利用者の OK のもと純正ランチャーを `pm disable-user` で止める
> 「職場と同じ手」で物理 HOME → TVhome を実現済み（docs/device/4T-C65DQ2.md）。本資料は、
> 純正を無効化しない代替方式（アクセシビリティ割り込み）を将来実装するための参考。未実装。

---

## 1. 開発目的

既存の自作Android TVランチャー ThetaHatch TVHome に、
メーカー独自のHOMEボタン処理に対応する互換機能を追加する。

パッケージ名: app.thetahatch.tvhome
メインActivity: app.thetahatch.tvhome/.MainActivity

最終目標: SHARP AQUOSの物理リモコンのHOMEボタンを押した際に、ThetaHatch TVHomeが表示されるようにする。
従来のNative HOME方式は維持し、Native HOMEでは対応できない機種向けに Accessibility HOME Override方式を追加する。
既存のランチャー機能やデザインは維持すること。

## 2. 絶対条件（自宅機）

- root取得禁止
- 純正ランチャーの無効化禁止 / 純正アプリの無効化・削除禁止
- pm disable / pm disable-user / pm uninstall 禁止 / Activity単位での純正無効化も禁止
- /system、/vendor等の書き換え禁止 / ファクトリーリセット禁止
- SHARP独自のテレビ機能をできる限り維持する
- ADBによる読み取り調査は可能
- 必要なAccessibilityServiceはユーザーの同意のもと有効化する
- 不明なsettingsキーやpropertyを推測で書き換えない

純正無効化を前提とする既存のLauncher ManagerやCleanYourTVのインストールスクリプトは実行しないこと。

## 3. 対象機種

### A. 自宅機（主対象）
SHARP AQUOS 4T-C65DQ2
- ro.product.model = AQUOS-TVJ21-2 / device = tcve2uj / SoC = MediaTek
- Android TV classic / leanback_only / first_api_level = 29 / ro.build.characteristics = nosdcard,tv
- ネットワークADB利用可能
純正HOME: com.google.android.tvlauncher/.MainActivity（Google TV LauncherXは未インストール）
その他のHOME候補: jp.co.sharp.av.android.shlauncher / jp.co.sharp.av.android.tvlauncher / com.spocky.projengmenu / app.thetahatch.tvhome
Projectivy Launcherは既にインストールされている。

### B. 職場機（従来方式で成功済み）
SHARP AQUOS 2T-C24EF1
- ro.product.model = R4-SH / device = R4 / 製造プラットフォーム = SCBC / SoC = Realtek rtd2851m / 32bit / Android 11 / API 30
純正HOME: com.google.android.tvlauncher/.MainActivity
2026-11-20に利用者の許可のもと、純正Googleランチャーを無効化し、cmd package set-home-activityで自作を指定したところ成功。
物理HOMEボタンおよび再起動後の動作を確認済み。無効化前には純正ランチャーのpriority=2、自作priority=0で、HOMEロールを自作にしても純正が開いていた。
※職場機で許可された純正無効化手順は、自宅機に対しては絶対に実行しないこと。

## 4. 自宅機で既に行った調査

### 4.1 RoleManager
デフォルトHOMEアプリをThetaHatchに変更。dumpsys role: holders=app.thetahatch.tvhome。
dumpsys package preferred: CATEGORY_HOMEのpreferred activityが app.thetahatch.tvhome/.MainActivity。
しかし物理HOMEボタンでは純正Googleランチャーが開く。

### 4.2 ADBによるHOME指定
`adb shell cmd package set-home-activity app.thetahatch.tvhome/.MainActivity` はSuccessを返すが、挙動は変わらない。

### 4.3 再起動
再起動後もHOMEロールはThetaHatchのまま。しかし物理HOMEでは純正が開く。

### 4.4 HOME押下時のlogcat
```
WindowManager: handleHomeButton in display#-1 mHomePressed = true
ActivityTaskManager: START u0 {
  act=android.intent.action.MAIN cat=[android.intent.category.HOME]
  flg=0x10000100 cmp=com.google.android.tvlauncher/.MainActivity (has extras)
} from uid 0
```
SHARP独自のHOME処理が純正Componentを直接指定している可能性が疑われる。
ただしAOSP標準のRootWindowContainerにもHOMEを解決した後Componentを設定する処理が存在するため、
cmp=のログのみを根拠に「完全にハードコードされている」とは断定しないこと（§16.3 のA/B/C比較で切り分ける）。

### 4.5 調査済みで有効ではなかった設定
global: pre_package_name / running_package_name は直前・現在のアプリ情報を記録するもので、HOMEの起動先を設定するキーではない。
jp.co.sharp.av.android.launchercustom: GoogleランチャーにPARTNER_CONFIGURATIONを提供するもの。enabled=0。HOMEの指定先とは無関係。
dumpsys packageのenabled=0は COMPONENT_ENABLED_STATE_DEFAULT を意味し、それだけで無効化状態とは判断できない。

## 5. 調査結果と技術的判断

### 5.1 HOME priority
明示的Component指定の場合、Intent Filterのpriority変更は無意味。一般の非特権アプリでは正のpriorityを指定しても0に制限される。android:priority="999"等は採用しない。

### 5.2 SHARP/MediaTek固有の設定
現時点で、tcve2uj上で有効と確認されたHOME起動先変更用のsettingsキー・property・隠しIntentは見つかっていない。実機ファームウェアの読み取り解析は今後の調査対象。

### 5.3 公開事例
- **SHARP AQUOS 4T-C43DL1**（自宅機と同一プラットフォーム AQUOS-TVJ21-2 / tcve2uj / MediaTek / Android TV 11 / RTT2.220104.001、純正HOME = com.google.android.tvlauncher）: CleanYourTVによるHOME変更成功例があるが**純正ランチャーを無効化**している（自宅機では使えない）。参考: https://git.hrva.cc/karlohrvacic/cleanyourtv/src/branch/main/examples/sharp-4t-c43dl1/debloat.txt
- **iFFALCON 32S45 QLED**（TCL系 / Device C06 / MediaTek mt5867 / Android TV 11 / 純正HOME = com.google.android.tvlauncher/.MainActivity）: 純正ランチャーを保持したまま、TYPE_WINDOW_STATE_CHANGEDを用いたAccessibility Redirectで自作HOMEに復帰する事例。キーフィルタリングなし・画面内容読み取りなし・WRITE_SECURE_SETTINGS付与なし・再起動後の復帰確認あり・ADB HOME入力による各画面からの復帰確認あり。物理リモコンを含む全機能や長期安定性は未検証。参考: https://github.com/Gathin23/cleanyourtv/issues/1031 , https://github.com/Gathin23/cleanyourtv/blob/main/docs/devices/iffalcon-32s45-c06.md
- その他: Acer AR55AR2851UDPRO（SCBC R4 / Realtek rtd2851m、純正保持でRedirect成功、職場機に近い）/ Panasonic 4KTV-3MUP（純正LauncherX維持でRedirect成功）/ BenQ GV32・XGIMI MoGo 4 Laser（MediaTek m7332、Redirect動作報告）。

### 5.4 Projectivy Launcher
ProjectivyのOverride current launcher機能はAccessibilityServiceを利用。公開報告では純正ランチャーが前面に現れてから約100〜150ms後にProjectivyが前面に移動している。実装の参考にする（内部実装の全容・4T-C65DQ2での実動作は未確認）。

## 6. 実装方針

既存のThetaHatch TVHomeプロジェクトを確認し、以下を追加。既存のアーキテクチャ・UI・設定管理・MainActivityの起動方式を尊重。新規プロジェクトとして作り直さない。

### 6.1 HOME動作モード
1. Native HOME（Android標準のHOMEロール、従来の動作、職場機など）
2. Accessibility Redirect（純正HOMEの前面表示を検出→ThetaHatchのMainActivityを明示起動、自宅機向け）
3. Direct Key Interception（AccessibilityService.onKeyEvent()でHOMEキーを捕捉できる場合、純正HOMEが起動する前にキーを消費。非対応ならRedirect方式）
4. AUTO（対応状況に応じて選択。初期は手動選択中心）

### 6.2 実装順序
- Phase 1: 現状構成調査 / Native HOME維持 / HomeRedirectService追加 / 純正HOMEのwindow event監視 / ログ取得モード / 手動Override有効化
- Phase 2: Direct Key Interceptionの実験（キーコード・スキャンコード確認、物理HOMEイベントが到達するか、対応時のみ消費）
- Phase 3: リダイレクトの安定化（遅延・重複起動防止・無限ループ防止・純正HOMEへの一時バイパス）
- Phase 4: 再起動・スタンバイ復帰 / リモコン専用ボタンの互換性 / 機種別プロファイル
- Phase 5: 実機テスト結果に応じた調整

## 7. Accessibility Redirectの処理フロー
```
物理HOME押下 → SHARPファームが純正HOMEを表示 → TYPE_WINDOW_STATE_CHANGED
→ AccessibilityServiceが検出 → 純正パッケージとActivityクラスを照合
→ ThetaHatch MainActivityを明示的にstartActivity → ThetaHatch表示
```
ここで performGlobalAction(GLOBAL_ACTION_HOME) を使ってはならない（純正HOMEを再度呼び無限ループになる）。直接MainActivityを指定して起動する。

## 8. Kotlin参考実装（未コンパイル・実機未検証）

既存プロジェクトの設定保存方式やMainActivityの構造に合わせて調整すること。

### HomeRedirectService.kt
```kotlin
package app.thetahatch.tvhome

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import java.util.ArrayDeque

class HomeRedirectService : AccessibilityService() {

    companion object {
        private const val TAG = "ThetaHomeRedirect"
        private const val STOCK_PACKAGE = "com.google.android.tvlauncher"
        private const val STOCK_ACTIVITY = "com.google.android.tvlauncher.MainActivity"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("home_override", MODE_PRIVATE) }
    private val attempts = ArrayDeque<Long>()
    private var lastLaunch = -1000L
    private var pausedUntil = 0L
    private var pending = false

    private val isOverrideEnabled: Boolean get() = prefs.getBoolean("override_enabled", false)
    private val redirectDelayMs: Long get() = prefs.getInt("redirect_delay_ms", 0).coerceIn(0, 1000).toLong()

    private val redirectTask = Runnable { pending = false; launchThetaHome() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i(TAG, "AccessibilityService connected")
        // 起動時に無条件でMainActivityを開かない（HDMIや地上波の復帰を妨げるため）
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!isOverrideEnabled) { cancelPending(); return }
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString()
        val cls = event.className?.toString()
        val isStockHome = pkg == STOCK_PACKAGE && cls == STOCK_ACTIVITY
        if (!isStockHome) { cancelPending(); return }  // 遅延中に別画面が出たら中止
        if (pending) return
        pending = true
        handler.postDelayed(redirectTask, redirectDelayMs)
    }

    private fun launchThetaHome() {
        if (!isOverrideEnabled) return
        val now = SystemClock.elapsedRealtime()
        if (now < pausedUntil) return
        if (now - lastLaunch < 500L) return  // 重複起動防止
        while (attempts.isNotEmpty() && now - attempts.peekFirst() > 3000L) attempts.removeFirst()
        if (attempts.size >= 3) {  // サーキットブレーカー：3秒以内4回目は抑止
            pausedUntil = now + 30000L; attempts.clear()
            Log.w(TAG, "Redirect loop detected; paused for 30 seconds"); return
        }
        attempts.addLast(now); lastLaunch = now
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                     Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
        try { startActivity(intent); Log.i(TAG, "Redirect requested") }
        catch (e: Exception) { Log.e(TAG, "Redirect failed", e) }
    }

    private fun cancelPending() { handler.removeCallbacks(redirectTask); pending = false }
    override fun onInterrupt() { cancelPending() }
    override fun onDestroy() { cancelPending(); super.onDestroy() }
}
```

### AndroidManifest.xml（application内）
```xml
<service
    android:name=".HomeRedirectService"
    android:label="ThetaHatch Home Override"
    android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"
    android:exported="true">
    <intent-filter>
        <action android:name="android.accessibilityservice.AccessibilityService" />
    </intent-filter>
    <meta-data android:name="android.accessibilityservice" android:resource="@xml/home_redirect_service" />
</service>
```

### res/xml/home_redirect_service.xml
```xml
<?xml version="1.0" encoding="utf-8"?>
<accessibility-service
    xmlns:android="http://schemas.android.com/apk/res/android"
    android:accessibilityEventTypes="typeWindowStateChanged"
    android:accessibilityFeedbackType="feedbackGeneric"
    android:notificationTimeout="0"
    android:canRetrieveWindowContent="false" />
```
全パッケージの window state changed を購読するのは、別ウィンドウへの切替時に予約済みリダイレクトを中止するため。
画面の文字・入力内容・UIノードは読み取らない。TYPE_WINDOW_STATE_CHANGEDは必ずしもActivity切替のみを意味しないので、
実機ログでclassNameが本当に com.google.android.tvlauncher.MainActivity になるか確認し、誤検知防止条件を調整する。

※ TVhome には既に `link/RemoteAccess.kt`（AccessibilityService、remote_access.xml で typeWindowStateChanged・
canRetrieveWindowContent=false 設定済み）があり、onAccessibilityEvent が空。最小実装はここに home-guard を足す案もある。

## 9. Direct Key Interception

AccessibilityServiceの onKeyEvent() で、物理リモコンのHOMEキーが届く場合はこちらで純正画面を表示せず起動できる可能性。
ただしSHARP独自処理が先に消費している場合は取得できない可能性。

### 9.1 XMLへの追加候補
```xml
android:canRequestFilterKeyEvents="true"
android:accessibilityFlags="flagRequestFilterKeyEvents"
```
キーフィルタリングは初期無効。ユーザーがDirect Key Interceptionまたはキー調査モードを選んだ時のみ有効。動的にflagsを変える場合は既存フラグを消さない。

### 9.2 最初はログ調査のみ
```kotlin
override fun onKeyEvent(event: KeyEvent): Boolean {
    Log.d("ThetaHomeKey", "key=${event.keyCode}, scan=${event.scanCode}, action=${event.action}, repeat=${event.repeatCount}")
    return false  // 初期調査ではキーを消費しない
}
```
`adb logcat -s ThetaHomeKey` で、物理HOMEが KEYCODE_HOME / KEYCODE_ALL_APPS / メーカー独自キーコード / 取得できない のどれかを確認。

### 9.3 キー捕捉が可能な場合
実機で確認されたキーのみ捕捉。HOMEを消費する場合はACTION_DOWNとACTION_UPの両方を整合して処理。HOME以外のキーを無条件で消費しない。

### 9.4 注意事項
キー捕捉有効時、一部機種で：音量長押しの連続調整不可 / リモコン遅延 / Bluetoothペアリング画面への影響 / HOME長押し機能の消失 / 他AccessibilityServiceとの競合。Direct Key Interceptionは任意機能とし、画面イベント監視だけでも動く設計にする。

## 10. ちらつき対策

Accessibility Redirectは純正HOME表示後に自作へ移るため、原理的に完全な無ちらつきは保証できない（Projectivyの他機種報告で約100〜150ms、4T-C65DQ2は不明）。
対策: notificationTimeout=0 / FLAG_ACTIVITY_NO_ANIMATION / MainActivityの再利用 / 起動時の重い初期化を遅延 / 最初の描画を高速化 / 不要なActivity再生成防止 / Direct Key Interceptionが可能なら優先 / logcatで切替時間を測定。
FLAG_ACTIVITY_CLEAR_TOP は既存の画面構造によってはThetaHatch内の他画面を閉じるため、既存仕様に合わせて採否を決める。
リダイレクト遅延は設定で変更可能に（初期0ms、0〜500ms程度、詳細で1000msまで）。純正HOMEに続けてプロフィール選択・音声検索結果・設定画面等が出る場合、即リダイレクトするとそれらを閉じる恐れ。CleanYourTVではBenQ GV32で400msの待機と別画面表示時のキャンセルで改善。

## 11. 無限ループ対策
純正HOME表示→ThetaHatch起動→ファームが再び純正HOME→…を避ける。
対策: 純正HOMEの正確なComponentのみ監視 / 自分自身の表示では起動しない / 同一イベントの重複起動防止 / 最小起動間隔500ms / 異常な連続起動を制限（例：3秒に3回まで、超過で30秒Override停止）/ 起動成功をログ記録 / ユーザーがいつでもOverride停止可能に。
startActivity()が例外なく戻っただけで前面になったと判断しない。MainActivity.onResume()等で実際の前面復帰を診断できるように。

## 12. 一時バイパス機能
ユーザーが意図的に純正HOMEへ行きたい場合のため、設定に: Override ON/OFF / 純正ホームを開く / Overrideを一時停止（例60秒）/ 自動停止中の状態表示 / Accessibility設定を開く。
「純正HOMEを開く」: リダイレクト一時停止→純正HOMEを明示起動→指定時間またはユーザー操作で再開。
※ TVhome のレスキュー（Rescue.openStockHome / chooseHome）は、Override のオンオフに関係なく純正を出せる必要があるので、ここで一時停止（pause）を呼ぶ。

## 13. HOMEタスクと通常Activity起動の違い
- A. 通常Activityとして明示起動 `am start -W -n app.thetahatch.tvhome/.MainActivity`（推奨する初期方式。純正HOMEをシステムのHOMEプロセスとして維持しやすい）
- B. HOMEタスクとして明示起動 `am start -W -a android.intent.action.MAIN -c android.intent.category.HOME -n app.thetahatch.tvhome/.MainActivity`（Google TV Streamerでちらつき改善報告あり。ただしSHARPの物理HOMEの起動先を直接変える方法ではない。Android 14の他機種では自作をtype=homeにすると純正がmHomeProcessでなくなり、Netflix・YouTube専用ボタンがBAL制限で拒否される副作用報告あり）
自宅機はAを初期設定、Bは実験モードに限定。dumpsys activity activities等でtype=standard / type=homeを確認。

## 14. 再起動・スタンバイ対策
- 問題1: サービスbind前に純正HOMEが表示済み → TYPE_WINDOW_STATE_CHANGEDを受信できない可能性。対応候補: Direct HOME Key Interception / 起動時に限定した前面状態の確認 / 必要時のみウィンドウイベントを発生 / ユーザーの明示的な再開操作。CleanYourTV Issue #1116 / PR #1121参照。rootInActiveWindowだけでは現在のActivityクラスまで確実に判別できない点に注意。
- 問題2: AccessibilityServiceが停止（設定上は有効でもbindされない場合）。再起動後に enabled_accessibility_services / accessibility_enabled / dumpsys accessibilityのBound services / onServiceConnected()のログを確認。ユーザー向けに未接続状態を表示しAccessibility設定へのリンクを提供。ユーザーが停止したサービスを勝手に再有効化しない。WRITE_SECURE_SETTINGSによる復旧は初期実装では採用しない。
- 問題3: HDMIや地上波の復帰を妨げる。BOOT_COMPLETEDで毎回無条件にThetaHatchを起動しない。「起動時は必ずThetaHatchを開く」は明示的なユーザー設定としてのみ提供。

## 15. 設定画面の提案
HOME動作モード（Native / Accessibility Override / Direct Key Interception / AUTO）/ AccessibilityService状態（無効・有効・接続済み・未接続・一時停止中・ループ防止による停止中）/ Accessibility設定を開く / キーイベント調査モード / リダイレクト遅延（0〜500ms）/ 遷移アニメーション抑制 / 純正HOMEを一時的に開く / 起動時のHOME復帰設定 / デバッグログ / 機種情報。
機種別プロファイル例:
- AQUOS-TVJ21-2 / tcve2uj: Accessibility Redirect、stockPackage=com.google.android.tvlauncher、stockActivity=com.google.android.tvlauncher.MainActivity、Key Interception=初期無効、redirectDelay=0ms
- R4-SH / R4: Native HOME、Accessibility Redirect=無効
同じSHARPブランドでも機種・基板・ファームで動作が異なるため、メーカー名だけで自動判別しない。

## 16. ADBによる追加調査（複数デバイス接続時は adb -s で明示）
### 16.1 端末情報
`adb shell getprop ro.product.model / ro.product.device / ro.build.version.release / ro.build.version.sdk / ro.product.first_api_level / ro.build.fingerprint`
### 16.2 HOME候補と解決結果
`cmd package query-activities --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME` / `cmd package resolve-activity --brief --user 0 -a ... -c ...HOME` / `dumpsys role` / `dumpsys package preferred`
### 16.3 HOME起動経路の切り分け（重要）
- A. 暗黙的HOME Intent `am start -W -a android.intent.action.MAIN -c android.intent.category.HOME`
- B. ADBによるHOMEキー注入 `input keyevent KEYCODE_HOME`
- C. 実際の物理リモコンのHOMEボタン
A/B/Cを比較: Aが自作でB/Cが純正→HOMEキー処理側に独自実装 / A/B/C全て純正→Intent解決や優先度を再確認 / A/Bが自作でCだけ純正→物理リモコン固有処理の可能性が高い。これを行わずcmp=のログだけでハードコードと断定しない。
### 16.4 AccessibilityServiceの状態
`am start -a android.settings.ACCESSIBILITY_SETTINGS`（ユーザーが有効化）/ `settings --user 0 get secure enabled_accessibility_services` / `... accessibility_enabled` / `dumpsys accessibility` / `dumpsys input | grep InputFilterEnabled` / `adb logcat -s ThetaHomeRedirect ThetaHomeKey ActivityTaskManager WindowManager`。他のAccessibilityServiceを一括上書きしない（ProjectivyのOverrideや他のキー捕捉と競合させない）。
### 16.5 現在の前面ActivityとHOMEタスク
`dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity|mFocusedApp|type=home|type=standard'` / `dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'` / `dumpsys activity processes | grep mHomeProcess`
### 16.6 SHARP固有設定の読み取り（読み取りのみ）
`settings list global|secure|system | grep -E 'home|launcher|sharp|mtk'` / `getprop | grep -E 'home|launcher|sharp|mtk'` / `cmd overlay list --user 0`

## 17. Projectivyによる先行動作確認
自宅機にProjectivyが入っているので、自作コード変更前にProjectivyの挙動を確認できる:
Override current launcherを有効化（純正ランチャーは変更しない）→地上波・HDMI・YouTube・設定画面等から物理HOMEを押す→Projectivyへ復帰するか→logcatで前面Activityの遷移と切替所要時間を確認→必要ならProjectivyのOverrideを解除→ThetaHatchの実装へ。

## 18. ファームウェアの読み取り解析（Accessibility方式で実用化できれば必須ではない）
純正HOMEの起動先の直接変更をさらに探る場合に、PhoneWindowManager / RootWindowContainer / ActivityTaskManagerService / services.jar / SHARP独自framework JAR / jp.co.sharp.av.android.rcservice / aquosuiservice / com.mediatek.hotkey.dispatcher の存在を確認し、読み取り可能なものだけ adb pull。JADXで handleHomeButton / launchHomeFromHotKey / startDockOrHome / startHomeOnDisplay / getHomeIntent / com.google.android.tvlauncher / Settings.Global.getString / Settings.Secure.getString / SystemProperties.get などを検索。解析しただけで設定を変更しない。

## 19. 実機テスト項目（抜粋）
HOME: 通常起動 / Native HOME / AccessibilityServiceがbindされる / 純正HOMEのwindow eventを取得 / 物理HOMEで切替 / ADB HOMEで切替 / HOME連打でループしない / HOME長押し / 表示中のHOME押下 / BACKでの終了 / OFFで元の挙動 / 純正HOMEを意図的に表示。
テレビ機能: 地上波 / BS・CS / HDMI入力 / 入力切換 / 番組表 / 録画 / ネット動画ボタン / Netflix・YouTube専用ボタン / 音量・長押し / 音声検索 / クイック設定 / 通常設定。
ライフサイクル: スタンバイ復帰 / reboot後 / 電源断後 / HDMI・地上波視聴中のスタンバイ復帰 / APK更新後のサービス状態 / OFF後の復帰。
計測: 純正HOME起動からThetaHatch復帰までの時間 / MainActivity起動時間 / 再生成回数 / HOME連打時の起動回数 / ちらつき / キーフィルタリングの副作用 / Crash/ANR/BAL_BLOCK。

## 20. 参考資料
- CleanYourTV: https://github.com/Gathin23/cleanyourtv
  - AQUOS同一プラットフォーム: https://git.hrva.cc/karlohrvacic/cleanyourtv/src/branch/main/examples/sharp-4t-c43dl1/debloat.txt
  - MediaTek ATV11 Redirect成功: https://github.com/Gathin23/cleanyourtv/issues/1031
  - コールドブート時のイベント取り逃がし: https://github.com/Gathin23/cleanyourtv/issues/1116 / 修正 https://github.com/Gathin23/cleanyourtv/pull/1121
  - HOMEタスクとNetflix・YouTubeボタン: https://github.com/Gathin23/cleanyourtv/issues/1274
  - 再起動時のAccessibilityService停止: https://github.com/Gathin23/cleanyourtv/issues/1047
  - 誤割り込みとキーフィルタリング: https://github.com/Gathin23/cleanyourtv/issues/2779
  - stock_home_redirect_delay_msの提案: https://github.com/Gathin23/cleanyourtv/pull/2954
- Projectivy: https://github.com/spocky/miproja1 / HOMEタスク起動によるちらつき改善 https://github.com/spocky/miproja1/issues/605
- Shelf Launcher（KotlinのAccessibility Redirect実装例）: https://blog.msdqn.dev/blog/shelf-custom-google-tv-launcher （※記事内の純正アプリ削除手順は採用しない）
- Android公式: AccessibilityService / AccessibilityServiceInfo / Intent Filter priority / Background Activity Launch
- AOSP: Android 11 PhoneWindowManager / RootWindowContainerのHOME解決処理

## 21. 作業指示（要約）
既存プロジェクトを調査→Native HOME実装確認→必要ならブランチ/バックアップ→HomeRedirectService追加→Accessibility設定追加→Override ON/OFF追加→ログ調査機能→無限ループ防止→一時バイパス→Direct Key Interceptionは実験機能として追加→APKビルド→自宅機で実機検証→調整。純正ランチャーとSHARPの各種テレビアプリには一切変更を加えない。無関係なリファクタリングをしない。既存設定の互換性を維持。ユーザーが既存方式と新方式を自由に切り替えられるように。

## 22. 最終的な判断
自宅機4T-C65DQ2では純正HOMEを保持することを最優先。HOMEキーの直接捕捉が成功すれば理想だが、成功しなくてもAccessibility RedirectでHOMEボタンをThetaHatchに割り当てられる可能性が高い。まずは純正ウィンドウ表示検出による最小構成のリダイレクトを成立させ、その後ちらつきを最小化する。完全な無ちらつきや再起動後の自動復帰は実機検証前に保証しない。本資料内の参考Kotlinコードはコンパイル・実機動作未確認のため適宜修正すること。
