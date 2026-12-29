# Movie・Music・Book の機能の取り込み

テレビでは、Theta Movie・Music・Book Hatch の機能を **TVhome に内蔵**する（2026-11-20 決定。TV 用の別アプリは作らない）。
コードは写さず、**NAS の並べ方の決まり**（Theta.Hatch.Series の `spec/THETA_LIBRARY_SPEC.md`）と**つなぎ方**（DSM の File Station）をそろえて、画面はテレビ用に作る。

- **版を上げる前に** `python tools/sibling_updates.py` を動かし、元のアプリの新しい Release を見る。取り込むかを下の表に書いたら `--mark`
- 再生は別のプロセス（`:player`）。再生で落ちてもホームは落ちない
- NAS は File Station（2 段階認証は初回だけ。デバイストークン）。家の外は Tailscale（入っていなければ案内）

## 方針

| | 元のアプリ | TVhome での作り | 版 |
| --- | --- | --- | --- |
| おんがく | Music.Hatch（WebDAV か Audio Station、Flutter・just_audio） | File Station でフォルダをたどる、ExoPlayer（media3）で裏で再生 | 0.7.0〜 |
| えいが | Movie.Hatch（File Station か WebDAV、mpv で何でも再生、`.nfo`・ポスター） | mpv（libmpv 1.0.0）を内蔵。棚・フォルダ・続きから（見た秒）。`.nfo`・ポスター・話数の読み取りはあと | 0.8.0〜 |
| ほん | Book.Hatch（File Station、EPUB・PDF・CBZ・CBR・M4B） | PDF・CBZ・ZIP をページ送り（落としてから読む）。読んだページ。EPUB・CBR・M4B はあと | 0.8.0〜 |
| しゃしん | Photo.Hatch（写真の整理・XMP）、NAS の `photo` | 年・イベントのフォルダをたどってスライドショー。ホームの背景の写真はあと | 0.8.0〜 |

## 取り込みの表

| アプリ | 版 | 機能 | 取り込む？ | メモ |
| --- | --- | --- | --- | --- |
| Music | （0.7.0 の時点） | 棚（▶ のフォルダ）・`_` のフォルダを読まない | 済み | THETA_LIBRARY_SPEC §4 |
| Music | | タグ（ID3・Vorbis・iTunes）を Range で読む | あとで | いまはファイル名から曲名 |
| Music | | お気に入り（Audio Station の★と同期） | あとで | |
| Music | | 整理の記録（`_整理の記録/*.csv`）でお気に入りを付け替え | あとで | |
| Movie | | 名前の読み取り（`S02E10`・放送日）・ポスター | 済み（0.9.0） | `.nfo` はあと。`第5話`・`#12` などの整理前の名前もあと |
| Movie | | 続きから・最近追加・棚（▶ の目印）・探す | 済み（0.8〜0.9） | 出演者・監督で探すのは `.nfo` を読んでから |
| Book | | 読むフォルダの目印（⑧）・表紙 | ほんで | |

### 2026-12-12 に確認（0.15.0）

`sibling_updates.py` で確認：Music は 1.10.2（File Station・棚 ▶・整理の記録・Linux 版）、Movie は 0.3.x、まで進んでいる。
0.15.0 は**テレビの録画**（AQUOS の一覧・直接再生・番組フォルダ）が中心で、元アプリからの新しい取り込みは無し。File Station・棚 ▶ は TVhome に既に入っている。タグ読み・お気に入り同期・整理の記録は引き続き「あとで」。

### 2026-12-24 に確認（0.16.0）

Music は 1.10.2、Movie は 0.3.3、Book は 0.9.x。0.16.0 は TVhome の一覧（2 ペイン・サムネ・一覧の保存）と R4-SH の再生の直しで、新しい取り込みは無し。
Movie 0.3 のチャプター・字幕の 2 つ同時・画像の字幕は「あとで」。

### 2026-12-29 に確認（0.16.2）

0.16.2 は TVhome 内の使い勝手の直し（録画を独立ジャンルに）で、元アプリからの新しい取り込みは無し。
Movie Hatch の `docs/naming-convention.md` v1.1 §1 と突き合わせ、TVhome の映画の棚（`/8Tube` 直下の `▶` で始まるフォルダ）が規約に準拠していることを確認。Music（`▶` 棚）・Book（LIBRARY_SPEC §6 の素フォルダ、目印が無ければ全フォルダ）も規約どおり。棚が出るのは NAS に届いているときだけ（自宅は Tailscale 接続が前提）。

### 2026-12-29 に確認（0.16.3）

0.16.3 は TVhome 内の直し（一覧・サムネの保存、wmv・flv のサムネを mpv で）。新しい取り込みは無し。

### 2026-12-29 に確認（0.17.0）

0.17.0 は TVhome のスマホのリモコン（さがす・ライブラリ・いま・URL・はいしん）。元のアプリからの取り込みは無し。`tools/sibling_updates.py` はこの環境から元のリポジトリを読めなかった（HTTP 403。非公開のため）。次は読める所で確かめる。

