# Narra Browser

端末の Android System WebView(Chromium)を使った、広告ブロックとアドオン対応の軽量ブラウザです。
Narra.TV for Android の「サイトで見る」(WebView)の設定(DRM許可・UA調整・全画面動画)を引き継いでいます。

## 機能
- タブ(最後の状態を復元)、ブックマーク、履歴、ダウンロード、PC版表示、リンク/画像の長押しメニュー
- 既定のブラウザとして選択可能
- 広告ブロック: 通信の遮断＋広告枠の非表示(EasyList / EasyPrivacy / AdGuard 日本向けを「設定」から更新)、サイトごとにオフ可
- トラッキング除去: utm_ や fbclid などを URL から除去、AMP を通常ページへ、Global Privacy Control を送信
- アドオン: Tampermonkey 形式の .user.js(@match/@include/@exclude/@run-at、GM_getValue/GM_setValue/GM_addStyle/GM_xmlhttpRequest/GM_openInTab など)
  - 追加方法: .user.js のリンクを開く / URL を入力 / コードを貼り付け / ファイルから
- YouTube の広告対策(設定で選択): 軽め(自動スキップ) / 強め(独自方式で広告データを除去) / リスト方式(uBlock Origin と AdGuard の公開ルールのうち YouTube 向けを常に実行。毎日自動更新) / 自動切替(ふだんは軽め。再生待ちの原因を見つけたときだけリスト方式のルールを適用して、その動画を読み込み直す)
  - ネイティブ併用: ふだんは軽め。広告が配信されたときだけ、NewPipe と同じ方法(アプリ用の内部 API で動画の URL を直接取得)で、アプリ内蔵のプレイヤー(Media3)で再生します。メニューの「この動画をネイティブで再生」で、いつでも手動で試せます
  - 内蔵プレーヤー常用: 動画(watch / youtu.be / live)を選んだら、すべて内蔵プレイヤーで再生します。字幕(動画に付いているもの)・画質・再生速度の選択、再生リスト/ミックス/自動再生の「次の動画」への移動(「前へ」「次へ」ボタンあり)に対応。ショート動画はページのままです
  - ブラウザ優先: ブラウザ内で再生します(リスト方式のルールと、広告を出させない「広告なしの印」を常に適用)。4.5秒以上の読み込み待ちが出たときだけ、その動画を内蔵プレイヤーに切り替えます
  - リスト方式・自動切替・ブラウザ優先では、広告を出させないための要求の書き換えとして、uBlock 方式(広告なしの印)と AdGuard 方式(スマホ版: lactMilliseconds)を選べます(初期は両方)。PC 版のページでは、YouTube の改変検知の処理も無効化します
  - 動作の経過は、メニューの「YouTube の診断ログを見る」で確認できます
  - AdGuard のルールは、設定でオフにできます
- Spotify の広告の早送り(設定の「Spotify」で選択): open.spotify.com で音声広告を検知したら、音を消して16倍速で再生し、すぐ終わらせます(広告が終わったら元に戻します)。「早送り+終端へ」(広告の最後の位置へ移動)と「16倍速のみ」(ミュートしない)も選べます。広告を見逃したり誤検知したりしたときは、メニューの「Spotify 広告スキップの記録を見る」で経過を確認できます。Spotify の利用規約は広告の回避を制限しているため、自己責任でお使いください
- Widevine(DRM)の権限は https のサイトに許可(Rチャンネルなどの視聴用)

## できないこと
- Chrome ウェブストアの拡張機能(CRX)は使えません(Android の Chromium は拡張機能に非対応)
- プライベートタブはありません(WebView は Cookie をタブごとに分けられないため)

## ビルド
Narra.TV for Android と同じ方法です。このフォルダの中身を GitHub のリポジトリに置いて push すると、
Actions が `Narra.Browser-<名前>.apk` を作ります(`v1.0.0` のようなタグを付けるとリリースにも載ります)。

### 署名キー(GitHub Secrets)
署名キーのファイルはリポジトリに置きません。リポジトリの Settings → Secrets and variables → Actions に、次の4つを登録します。
- `KEYSTORE_B64`: キーストアファイル(.keystore / .jks)を Base64 にした文字列
- `KEYSTORE_PASSWORD`: キーストアのパスワード
- `KEY_ALIAS`: キーの別名(alias)
- `KEY_PASSWORD`: キーのパスワード
