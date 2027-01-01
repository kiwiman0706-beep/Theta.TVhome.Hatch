# ADB でつないだときに一緒に調べること（たまり場）

テレビに ADB でつないだローカルの Claude は、**頼まれた作業のあとに、このファイルも読む**。
そのテレビで調べられるものを利用者に見せて、やるものを選んでもらってから調べる（リモコンを押すなど、利用者の手が要るものがある）。

- 調べた結果は、そのテレビの表（`docs/device/<型番>.md`）に書く。ここには「済」の行だけ残す（日付・テレビ・結果へのリンク）
- 全部済んだ物は「済」の節へ移す。テレビごとに要るものは、テレビの欄を見て
- 新しく調べたいことが出たら、クラウドのスレッドでもローカルのスレッドでも、ここの「まだ」に足す（番号は続きから）
- TVhome を入れて動かして確かめることは別：`TESTING.md` の「未確認」（つないだついでに、そこも見てよい）
- 守ること：純正のホーム・システムのアプリを無効化・削除しない（利用者が決めたときだけ）。設定を変えるときは前の値を控えて表に書く。秘密はコミットしない

テレビ：**自宅**＝AQUOS 4T-C65DQ2（リビング）、**職場**＝R4-SH（2T-C24EF1、私物）、**どれでも**＝どちらでも

## まだ

| # | 何を | テレビ | 利用者の手 | 調べ方 | 何に使う |
| --- | --- | --- | --- | --- | --- |
| 1 | **決定ボタンの長押し**：押し続けたときにキーが何回来るか、TVhome で「こえで きく」が開くか | どれでも | 決定を 1 秒押す | `adb shell getevent -lt`（押している間の DOWN のくり返し）。0.12.1 以降の TVhome のホームで長押し | 0.12.1 の長押し（時間で決めている） |
| 2 | **マイク（音声）ボタン**：どのキーで届くか、何が開くか、TVhome が受け取れるか | どれでも | マイクのボタンを押す | `getevent -lt`、`logcat -b events | grep am_create_activity`、`logcat | grep -i -E "assist|voice|search"`。キーコード（SEARCH・ASSIST・VOICE_ASSIST など） | マイクのボタンで TVhome の「こえで きく」 |
| 3 | **音声入力の有無** | どれでも | － | `adb shell cmd package query-activities -a android.speech.action.RECOGNIZE_SPEECH` | こえで きく・こえで さがす |
| 4 | **USB カメラ**（ウェブカメラ）：Android から使えるか | どれでも（あれば） | USB カメラを差す | `pm has-feature android.hardware.camera.external`、`dumpsys media.camera`（カメラの数・外付け）、`cmd package query-activities -a android.media.action.STILL_IMAGE_CAMERA`、`ls /dev/video*` | 「写真を撮って」・家族の通話 |
| 5 | **2 台目の USB HDD**（録画用でない物）：Android のストレージとして見えるか | 自宅（USB の口が空いていれば） | exFAT で初期化した HDD を差す。テレビに出た画面（録画用に初期化？など）を教える | 先に USB の口の数を見る。`sm list-volumes all`、`df -h`、`ls /storage`、`dumpsys mount`。**テレビの「録画用に登録」は押さない** | 本・動画・音楽のキャッシュ |
| 6 | **ユーザー補助と重ねて表示**：設定の画面があるか、ADB で入れられるか。0.14.0 からは TVhome の「スマホの リモコン」のユーザー補助を入れて、スマホから ほかのアプリの上で ホーム・もどる が効くか | どれでも | スマホで QR を読む | `settings get secure enabled_accessibility_services`（前の値を控える）、`cmd package query-activities -a android.settings.ACCESSIBILITY_SETTINGS`、`appops get app.thetahatch.tvhome SYSTEM_ALERT_WINDOW`。入れ方は docs/ADB.md §5.6 | 重ねるバー・タイマー、スマホのリモコンの「どこでもホーム・戻る」 |
| 7 | **再生と音量をアプリの外から**：Netflix・YouTube の再生中に効くか | どれでも | 動画を流しておく | `cmd media_session dispatch play-pause`、`cmd media_session list-sessions`、`cmd media_session volume --stream 3 --adj raise`（テレビのスピーカーの音量が変わるか。メーカーの音量と別か） | スマホのリモコン |
| 8 | **スマホから TVhome に届くか**（LAN の中の小さなページ） | どれでも | スマホで QR を読む | TVhome の せってい →「スマホで まとめて いれる」。届かないときは `ip addr`、スマホからテレビの IP・ポートに届くか | スマホで入れる・スマホのリモコン |
| 9 | **放送**：チャンネルの一覧の読み方、1 局に切り替える Intent、番組表・裏番組・地上／BS／CS | 自宅 | リモコンを押す | `docs/PROMPT_LOCAL_RECORDINGS.md` の A | 「テレビ」をよく見るチャンネルで |
| 11 | **番組表・予約一覧のボタン**：押したときの Intent | 職場（自宅でも） | ボタンを押す | `logcat -b events` と `ActivityTaskManager` の START の行（R4-SH では途中で切れて取れなかった） | 番組表を TVhome から |
| 12 | **「アプリ」ボタン**：TVhome が `ALL_APPS` を受ければ横取りできるか | どれでも | ボタンを押す | TVhome に ALL_APPS の受け口を入れた版で試す（まだ無い）。先に `dumpsys package r | grep -A3 ALL_APPS` | アプリボタンで TVhome の「ぜんぶのアプリ」 |
| 14 | **リカバリー**：`adb reboot recovery` で入れるか、本体のボタンでの入り方 | 職場 | 画面を見る | **利用者が「今やってよい」と言ったときだけ**。出たら何も選ばず再起動を選ぶ | 最悪のときの戻り道 |
| 15 | **ブラウザと配信アプリの「探す」**：URL を開く先（`resolve-activity -a android.intent.action.VIEW -d https://example.com`）、Netflix・Prime Video・U-NEXT などが `android.intent.action.SEARCH`（`query`）を受けるか | どれでも（R4-SH はブラウザがあるかも） | 配信アプリの画面を見る | `cmd package query-activities -a android.intent.action.SEARCH` で受け口を見て、`am start -a android.intent.action.SEARCH -p <pkg> --es query となりのトトロ` | スマホの「テレビで ひらく」「はいしん」のバッジ |
| 16 | **カメラの小窓と動画の部品**：録画・配信の再生中に、カメラ（RTSP）の小窓も同時に映るか。重ねて表示の許可（`appops get/set app.thetahatch.tvhome SYSTEM_ALERT_WINDOW`、前の値を控える。docs/ADB.md §5.7） | どれでも | カメラを映して、録画・配信を再生する | `dumpsys media.codec`（または `dumpsys media.player`）で使っている部品、`logcat` の mpv・MediaCodec の行、`top` で CPU | カメラの小窓 |
| 17 | **NAS の `_サムネ`**：`info.json` の中身（長さ・trickplay の名前と値）、「320 - 10x10」の 1 枚の縦横と最後の 1 枚の行の数。テレビで一覧のコマ送りが動くか、メモリ（`dumpsys meminfo app.thetahatch.tvhome`） | どれでも | えいがの作品を開いて 1 分ながめる | `logcat`、NAS の File Station で info.json を 1 つ開いて控える（NAS には書かない） | えいがの一覧のコマ送り |

## 済

| # | 何を | テレビ | いつ | 結果 |
| --- | --- | --- | --- | --- |
| － | リモコンの専用ボタン・テレビの入口・既定のホーム | 職場 | 2026-11-20 | [R4-SH.md](R4-SH.md) |
| － | 「戻る」7 回でレスキュー | 職場 | 2026-11-28 | [R4-SH.md](R4-SH.md) |
| 10 | 録画：一覧（exported の検索プロバイダ）・直接再生（`recorded_program/<id>`）。番組ごとのまとめは 0.15.0 で実装 | 自宅 | 2026-12-12 | [4T-C65DQ2.md](4T-C65DQ2.md) |
| 13 | 純正のホームの優先度：自宅の AQUOS は ADB で既定のホームを切り替えられない（純正 tvlauncher が特別扱い） | 自宅 | 2026-12-12 | [4T-C65DQ2.md](4T-C65DQ2.md) |
