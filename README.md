# Theta TVhome Hatch

Android TV 用の、**広告もおすすめも出ない**軽いホーム画面。子どもでもリモコンで迷わず選べることを目指します。
Theta Hatch シリーズの 1 つ（シリーズの決まりは [Theta.Hatch.Series](https://github.com/kiwiman0706-beep/Theta.Hatch.Series)）。

対象：SHARP AQUOS 4T-C65DQ2（2021 年、Android TV）。ほかの Android TV でも動く作り。

![クロスバー](docs/screenshots/bar-playing.png)

| キッズ | クロスバー（braun） |
| --- | --- |
| ![キッズ](docs/screenshots/kids-usagi.png) | ![クロスバー](docs/screenshots/bar-braun.png) |
| AURUM（紺と金） | |
| ![AURUM](docs/screenshots/bar-aurum.png) | |

## できること（0.8.0）

| | |
| --- | --- |
| ホームの形 | クロスバー（はじめはこれ。上端に横の帯、下に 2 週間の帯→カレンダーで 4 週、左上に再生中、右上に時計・てんき・ぜんぶのアプリ・ネット。操作しないと消える。デザインは mock/home.html）・キッズ（キッズホーム風、いろ 7 種）・たな |
| NAS（内蔵） | えいが（mpv）・おんがく・しゃしん・ほん（PDF・漫画）。File Station でつなぐ、家の外は Tailscale（docs/SIBLINGS.md） |
| 時計・天気・予定 | 天気は Open-Meteo（キー不要）。予定は Google カレンダーの「iCal 形式の非公開 URL」（秘密として暗号化して保存） |
| テレビの入口 | テレビ・地デジ・BS・録画・HDMI。HDMI は Android TV の決まった方法で切り替え。地デジ・BS・録画は機種ごとに違うので ADB で設定（[docs/ADB.md](docs/ADB.md)） |
| きく（Gemini） | 決定ボタンの長押しで、どの画面からでも こえで きく。Google 検索・マップで調べる、予定・やることを入れる（確認してから） |
| スマホの リモコン | ホームの右上の QR をスマホで読む（家の LAN の中だけ）。リモコン（十字・再生・音量・文字・★のアプリ・URL をテレビで）、さがす（NAS・ろくが・はいしん）、ライブラリ、いま（位置を動かす） |
| カメラの小窓 | RTSP のカメラ（Tapo など）を小さな窓で。ほかのアプリの上にも残る（音なし）。止めるのはホームかスマホ |
| アプリ | すきなアプリ（★）を大きく、ほかは下に。メニューボタンで ★・並べ替え・かくす |
| 子どもモード | すきなアプリとテレビだけを出す。設定・更新・ぜんぶのアプリは「おうちの人の番号」で |
| 自動更新（ハブ） | このホームと、テレビに入れた Hatch のアプリを 12 時間ごとに確かめ、共通の鍵・SHA-256 を照合して更新 |
| 設定のハブ | `content://app.thetahatch.tvhome.theta`（スキン・NAS の接続先など。シリーズのアプリだけが読める） |
| ADB の窓口 | 状態（dumpsys）、テレビの入口を調べる（PROBE）、設定（SET・SET_SECRET）、試しに開く（LAUNCH） |

## 文鎮にしない仕組み

レスキュー画面（リモコンの「戻る」を すばやく 7 回、落ち続けたら自動、アプリ一覧の「TVhome のレスキュー」）から、いつもの（純正の）ホームへすぐ戻れます。詳しくは docs/release-notes/v0.5.0.md・docs/ADB.md §6。

## 入れ方

1. 最初の 1 本は ADB で入れる：[docs/ADB.md](docs/ADB.md)
2. その後は自動で更新（Releases の最新版。リモコンで「こうしん」からも）
3. 様子を見て、既定のホームに切り替える（同じく docs/ADB.md。元に戻す手順つき）

## Google アカウント

自宅のテレビは家族の共用アカウントで使う。テレビへのログイン・予定（iCal）の入れ方・これから使う Google の許可の下準備：[docs/GOOGLE_ACCOUNT.md](docs/GOOGLE_ACCOUNT.md)

## ほかのテレビ

職場などの別の Android TV を調べる・アプリを入れる：[docs/PROMPT_LOCAL_DEVICE.md](docs/PROMPT_LOCAL_DEVICE.md)（読むだけの調査は `tools/tv_survey.py`、結果は [docs/device/](docs/device/README.md)）

## これから

[docs/ROADMAP.md](docs/ROADMAP.md)（NAS・USB HDD・Hatch アプリとの連携・家族のビデオ通話・SwitchBot・Tapo カメラ）

## 開発

- Kotlin・Jetpack Compose（foundation だけ）・WorkManager。minSdk 28
- `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
- 版を上げて main に push → Actions がタグと Release を作る（共通の鍵で署名、`ThetaTVhomeHatch-<版>.apk`）
