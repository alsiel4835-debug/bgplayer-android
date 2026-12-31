# デザイン案

アプリを作るときに描いたデザイン案の元データ。**アプリのビルドには使わない。** 案を選んだり、アプリに起こしたりするときの見本。

- 1ファイルが1画面。見た目は `<x-dc>` の中の HTML と SVG に、そのまま書いてある（色・大きさ・配置は style を読めば分かる）。
- `{{名前}}` は差し込みの値で、下の `<script type="text/x-dc">` の中の `renderVals()` か `data-props` の `default` で決まる。
- `./support.js` は元のキャンバス用の部品で、ここには入っていない。そのため、ブラウザで開いても `{{ }}` の部分は出ないことがある。
- 曲名はパブリックドメインの作品、ジャケットは描き下ろし。名機の案は形や操作を参考にしたもので、本物のロゴや製品名は画面に入れない。
- 「アプリ」の欄が空の案は、まだ入れていない。

構造（上流と下流）の図は [structure.md](structure.md)。

## プレーヤー（`player/`）

### 縦向き

| 案 | ファイル | アプリ |
|---|---|---|
| 1 レコード | [Main.dc.html](player/Main.dc.html) | デザイン「1 レコード」 |
| 2 カセット | [Cassette.dc.html](player/Cassette.dc.html) |  |
| 3 スイス・タイポグラフィ | [Swiss.dc.html](player/Swiss.dc.html) |  |
| 4 ジャケット色に染まる | [Glass.dc.html](player/Glass.dc.html) | デザイン「4 ジャケット色」 |
| 5 シティポップ | [CityPop.dc.html](player/CityPop.dc.html) |  |
| 6 ドット絵ゲーム | [Pixel.dc.html](player/Pixel.dc.html) |  |
| 7 コラージュ・ジン | [Zine.dc.html](player/Zine.dc.html) |  |
| 8 オシロスコープ | [Scope.dc.html](player/Scope.dc.html) |  |
| 9 夜の湖（環境音楽） | [Ambient.dc.html](player/Ambient.dc.html) | 風景「夜の湖」の元 |
| 10 ポスター・巨大ジャケット | [Poster.dc.html](player/Poster.dc.html) |  |

### 横向き

| 案 | ファイル | アプリ |
|---|---|---|
| 1 レコード（横） | [YokoRecord.dc.html](player/YokoRecord.dc.html) |  |
| 2 カセット（横） | [YokoCassette.dc.html](player/YokoCassette.dc.html) |  |
| 3 スイス・タイポグラフィ（横） | [YokoSwiss.dc.html](player/YokoSwiss.dc.html) |  |
| 4 ジャケット色に染まる（横） | [YokoGlass.dc.html](player/YokoGlass.dc.html) |  |
| 5 シティポップ（横） | [YokoCityPop.dc.html](player/YokoCityPop.dc.html) |  |
| 6 ドット絵ゲーム（横） | [YokoPixel.dc.html](player/YokoPixel.dc.html) |  |
| 7 コラージュ・ジン（横） | [YokoZine.dc.html](player/YokoZine.dc.html) |  |
| 8 オシロスコープ（横） | [YokoScope.dc.html](player/YokoScope.dc.html) |  |
| 9 夜の湖（横） | [YokoAmbient.dc.html](player/YokoAmbient.dc.html) |  |
| 10 ポスター（横） | [YokoPoster.dc.html](player/YokoPoster.dc.html) |  |

### パーツ

| 案 | ファイル | アプリ |
|---|---|---|
| 再生ボタン | [PartsPlay.dc.html](player/PartsPlay.dc.html) |  |
| シークバー | [PartsSeek.dc.html](player/PartsSeek.dc.html) |  |
| 曲リストの行 | [PartsRow.dc.html](player/PartsRow.dc.html) |  |
| ミニプレーヤー（下のバー） | [PartsMini.dc.html](player/PartsMini.dc.html) |  |
| タブバー | [PartsTab.dc.html](player/PartsTab.dc.html) |  |
| トグル・タイマー・音量 | [PartsExtra.dc.html](player/PartsExtra.dc.html) |  |

### 1 レコード 完成版

| 案 | ファイル | アプリ |
|---|---|---|
| 1 レコード 再生中（標準 390×844） | [RecNow.dc.html](player/RecNow.dc.html) | デザイン「1 レコード」 |
| 1 レコード 再生中（小さいスマホ 360×640） | [RecNowS.dc.html](player/RecNowS.dc.html) |  |
| 1 レコード 再生中（大きいスマホ 412×915） | [RecNowL.dc.html](player/RecNowL.dc.html) |  |
| 1 レコード 再生中（横向き 844×390） | [RecNowYoko.dc.html](player/RecNowYoko.dc.html) |  |
| 1 レコード 曲リスト（標準 390×844） | [RecList.dc.html](player/RecList.dc.html) |  |
| 1 レコード 曲リスト（小さいスマホ 360×640） | [RecListS.dc.html](player/RecListS.dc.html) |  |
| 1 レコード プレイリスト（作成・編集できます） | [RecPlaylist.dc.html](player/RecPlaylist.dc.html) |  |
| 1 レコード プレイリスト：詳細（並べ替え・削除） | [RecPlaylistDetail.dc.html](player/RecPlaylistDetail.dc.html) |  |
| 1 レコード プレイリスト：曲を選ぶ | [RecPlaylistPick.dc.html](player/RecPlaylistPick.dc.html) |  |
| 1 レコード プレイリスト：新規作成シート | [RecPlaylistNew.dc.html](player/RecPlaylistNew.dc.html) |  |

### 4 ジャケット色 完成版

| 案 | ファイル | アプリ |
|---|---|---|
| 4 ジャケット色 再生中（標準 390×844） | [Glass2Now.dc.html](player/Glass2Now.dc.html) | デザイン「4 ジャケット色」 |
| 4 ジャケット色 再生中（小さいスマホ 360×640） | [Glass2NowS.dc.html](player/Glass2NowS.dc.html) |  |
| 4 ジャケット色 再生中（大きいスマホ 412×915） | [Glass2NowL.dc.html](player/Glass2NowL.dc.html) |  |
| 4 ジャケット色 再生中（横向き 844×390） | [Glass2NowYoko.dc.html](player/Glass2NowYoko.dc.html) |  |
| 4 ジャケット色 曲リスト（標準 390×844） | [Glass2List.dc.html](player/Glass2List.dc.html) |  |
| 4 ジャケット色 曲リスト（小さいスマホ 360×640） | [Glass2ListS.dc.html](player/Glass2ListS.dc.html) |  |
| 4 ジャケット色 プレイリスト（作成・編集できます） | [Glass2Playlist.dc.html](player/Glass2Playlist.dc.html) |  |
| 4 ジャケット色 プレイリスト：詳細（並べ替え・削除） | [Glass2PlaylistDetail.dc.html](player/Glass2PlaylistDetail.dc.html) |  |
| 4 ジャケット色 プレイリスト：曲を選ぶ | [Glass2PlaylistPick.dc.html](player/Glass2PlaylistPick.dc.html) |  |
| 4 ジャケット色 プレイリスト：新規作成シート | [Glass2PlaylistNew.dc.html](player/Glass2PlaylistNew.dc.html) |  |

### 曲タブ案

| 案 | ファイル | アプリ |
|---|---|---|
| 改善A 並べ替え・索引・⋯メニュー | [SongsBetter.dc.html](player/SongsBetter.dc.html) |  |
| 改善B 片手で届く | [SongsOneHand.dc.html](player/SongsOneHand.dc.html) |  |
| 新案C ホーム型 | [SongsHome.dc.html](player/SongsHome.dc.html) |  |
| 新案D ジャケット棚 | [SongsGrid.dc.html](player/SongsGrid.dc.html) |  |
| 新案E アーティスト別 | [SongsArtists.dc.html](player/SongsArtists.dc.html) |  |
| 新案F レコード屋のエサ箱 | [SongsCrate.dc.html](player/SongsCrate.dc.html) |  |
| 新案G 背表紙の棚 | [SongsSpines.dc.html](player/SongsSpines.dc.html) |  |

### 再生中案

| 案 | ファイル | アプリ |
|---|---|---|
| 改善A 太いバー＋次の曲をのぞく | [NowQueue.dc.html](player/NowQueue.dc.html) |  |
| 改善B ボタンを減らしてジェスチャー | [NowGesture.dc.html](player/NowGesture.dc.html) |  |
| 新案C 盤を指で回して早送り | [NowScratch.dc.html](player/NowScratch.dc.html) |  |
| 新案D ジャケットから出し入れ | [NowSleeve.dc.html](player/NowSleeve.dc.html) |  |
| 新案E 上下分割（再生＋次の曲） | [NowSplit.dc.html](player/NowSplit.dc.html) |  |
| 新案F ジャケット色のリング | [NowRing.dc.html](player/NowRing.dc.html) |  |
| 新案G 置き時計モード | [NowDesk.dc.html](player/NowDesk.dc.html) |  |

### タイマー×音楽案

| 案 | ファイル | アプリ |
|---|---|---|
| 案A 曲で数えるタイマー | [HarmSongs.dc.html](player/HarmSongs.dc.html) |  |
| 案B 曲の終わりで区切る | [HarmSnap.dc.html](player/HarmSnap.dc.html) |  |
| 案C A面＝作業、B面＝休憩 | [HarmSides.dc.html](player/HarmSides.dc.html) |  |
| 案D 作業と休憩で画面ごと変わる | [HarmMood.dc.html](player/HarmMood.dc.html) |  |
| 案E ベルの代わりに音で知らせる | [HarmFade.dc.html](player/HarmFade.dc.html) |  |
| 案F 今日のセットリスト | [HarmSetlist.dc.html](player/HarmSetlist.dc.html) |  |
| 案G 記録に曲を残す | [HarmLog.dc.html](player/HarmLog.dc.html) |  |

### 融合デザイン案

| 案 | ファイル | アプリ |
|---|---|---|
| 1 ジャケットが文字盤 | [FuseDial.dc.html](player/FuseDial.dc.html) |  |
| 2 レコードの二重リング | [FuseRings.dc.html](player/FuseRings.dc.html) | 再生中画面「リング」 |
| 3 色が抜けていくジャケット | [FuseDrain.dc.html](player/FuseDrain.dc.html) |  |
| 4 曲でできた時計 | [FuseClock.dc.html](player/FuseClock.dc.html) |  |
| 5 数字の中にジャケット | [FuseType.dc.html](player/FuseType.dc.html) | 一度入れたが、CDに置き換えて外した |
| 6 カセットのテープ量 | [FuseCassette.dc.html](player/FuseCassette.dc.html) | 再生中画面「カセット」 |
| 7 25本のイコライザー | [FuseEq.dc.html](player/FuseEq.dc.html) |  |

### 名機に学ぶ案

| 案 | ファイル | アプリ |
|---|---|---|
| 1 クリックホイール（iPod） | [RetroWheel.dc.html](player/RetroWheel.dc.html) |  |
| 2 初代ウォークマン（TPS-L2） | [RetroTPS.dc.html](player/RetroTPS.dc.html) | カセットの銀色のキー |
| 3 色を選べるウォークマンII（WM-2） | [RetroWM2.dc.html](player/RetroWM2.dc.html) | 再生中画面「分割」の板とボタン |
| 4 大きなリングボタン（iPod shuffle） | [RetroShuffle.dc.html](player/RetroShuffle.dc.html) |  |
| 5 文字が主役（Zune） | [RetroZune.dc.html](player/RetroZune.dc.html) |  |
| 6 点の格子（ブラウン T3） | [RetroBraun.dc.html](player/RetroBraun.dc.html) |  |
| 7 ふたの中で回るCD（ディスクマン） | [RetroDiscman.dc.html](player/RetroDiscman.dc.html) | 再生中画面「CD」 |

## ポモドーロタイマー（`pomodoro/`）

| 案 | ファイル | アプリ |
|---|---|---|
| 1 トマト | [Main.dc.html](pomodoro/Main.dc.html) |  |
| 2 減っていく円 | [Disc.dc.html](pomodoro/Disc.dc.html) |  |
| 3 めくり時計 | [Flip.dc.html](pomodoro/Flip.dc.html) | タイマー画面の数字 |
| 4 空の色 | [Sky.dc.html](pomodoro/Sky.dc.html) |  |
| 5 育つ植物 | [Garden.dc.html](pomodoro/Garden.dc.html) |  |
| 6 方眼ノート | [Note.dc.html](pomodoro/Note.dc.html) |  |
