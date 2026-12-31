package com.narra.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsActivity : Activity() {
    private val REQ_EXPORT = 9201
    private val REQ_IMPORT = 9202
    private lateinit var list: LinearLayout
    private lateinit var filterInfo: TextView
    private lateinit var ytRulesInfo: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Ui.BAR)
        val title = TextView(this)
        title.text = "設定"
        // 題名を続けて5回タップすると、メニューの隠し項目の表示/非表示が切り替わる
        var taps = 0
        var lastTap = 0L
        title.setOnClickListener {
            val now = android.os.SystemClock.elapsedRealtime()
            taps = if (now - lastTap < 1500) taps + 1 else 1
            lastTap = now
            if (taps >= 5) {
                taps = 0
                val sp = getSharedPreferences("narra", MODE_PRIVATE)
                val show = !sp.getBoolean("show_hidden_menu", false)
                sp.edit().putBoolean("show_hidden_menu", show).apply()
                val message = when {
                    show -> "テストモードと診断の項目を表示します"
                    sp.getBoolean("android_auto_test", false) -> "項目を隠しました(テストモードは ON のままです)"
                    else -> "テストモードと診断の項目を隠しました"
                }
                android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
            }
        }
        title.textSize = 20f
        title.setTextColor(Ui.TEXT)
        title.setPadding(dp(20), dp(16), dp(20), dp(12))
        root.addView(title)
        val sv = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        sv.addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
        build()
    }

    /** 端末の設定から戻った時に、状態の表示を更新する */
    override fun onResume() {
        super.onResume()
        build()
    }

    private fun header(text: String) {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 13f
        tv.setTextColor(0xFF8AB4F8.toInt())
        tv.setPadding(dp(20), dp(20), dp(20), dp(4))
        list.addView(tv)
    }

    private fun switchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(dp(20), dp(10), dp(20), dp(10))
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val t = TextView(this); t.text = title; t.setTextColor(Ui.TEXT); t.textSize = 16f
        val d = TextView(this); d.text = desc; d.setTextColor(Ui.SUB); d.textSize = 12f
        col.addView(t); col.addView(d)
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(this)
        sw.isChecked = checked
        sw.setOnCheckedChangeListener { _, v -> onChange(v) }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        list.addView(row)
    }

    private fun actionRow(title: String, desc: String, onClick: () -> Unit): TextView {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(12), dp(20), dp(12))
        val t = TextView(this); t.text = title; t.setTextColor(Ui.TEXT); t.textSize = 16f
        val d = TextView(this); d.text = desc; d.setTextColor(Ui.SUB); d.textSize = 12f
        col.addView(t); col.addView(d)
        col.setOnClickListener { onClick() }
        list.addView(col)
        return d
    }

    /** パスワードはこのブラウザでは保存せず、Bitwarden などの管理アプリに任せる */
    private fun passwordSection() {
        header("ID・パスワード・パスキー")
        val note = TextView(this)
        note.text = "このブラウザには、ログインの ID やパスワードを保存する機能はありません。" +
            "安全に保存して自動入力するために、パスワード管理アプリ「Bitwarden」(無料)の利用をおすすめします。"
        note.setTextColor(Ui.TEXT)
        note.textSize = 14f
        note.setPadding(dp(20), dp(8), dp(20), dp(4))
        list.addView(note)

        val bitwarden = "com.x8bit.bitwarden"
        val launch = packageManager.getLaunchIntentForPackage(bitwarden)
        if (launch == null) {
            actionRow("① Bitwarden をインストール", "タップすると Google Play が開きます") {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=$bitwarden")))
                } catch (_: Exception) {
                    startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/apps/details?id=$bitwarden")))
                }
            }
        } else {
            actionRow("① Bitwarden を開く", "インストール済みです。ログインして、保存先を準備してください") { startActivity(launch) }
        }

        val autofill = getSystemService(android.view.autofill.AutofillManager::class.java)
        val current = runCatching { autofill?.autofillServiceComponentName?.packageName }.getOrNull()
        val state = when {
            current == bitwarden -> "現在: Bitwarden(設定できています)"
            current != null -> "現在: 別の自動入力アプリが選ばれています"
            else -> "現在: 未設定、または確認できません"
        }
        actionRow("② 自動入力サービスに Bitwarden を選ぶ", state) {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(
                    Intent(android.provider.Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, android.net.Uri.parse("package:$packageName")),
                    9105
                )
            } catch (_: Exception) {
                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
            }
        }
        actionRow("③ パスキーも使う場合", "タップすると手順を表示します") {
            android.app.AlertDialog.Builder(this)
                .setTitle("パスキーの設定(Android 14 以降)")
                .setMessage(
                    "1. Bitwarden の「設定」→「自動入力」→「パスキー管理」で、Bitwarden を選びます。\n\n" +
                        "2. サイトで初めてパスキーを使う時に、Narra Browser を信頼するか聞かれたら許可します。" +
                        "(Bitwarden の「自動入力」にある「特権アプリ」で確認できます)\n\n" +
                        "パスキーに対応していないサイトや端末では使えません。"
                )
                .setPositiveButton("閉じる", null).show()
        }
    }

    private fun pickFile(action: String, request: Int, name: String?) {
        // 読み込み側は、端末によって JSON の種類の判定が違うので、すべての種類を選べるようにする
        val intent = Intent(action).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(if (name == null) "*/*" else "application/json")
        if (name != null) intent.putExtra(Intent.EXTRA_TITLE, name)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, request)
        } catch (_: Exception) {
            toast("ファイルを選ぶアプリがありません")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        if (requestCode == REQ_EXPORT) {
            val ok = runCatching { Backup.export(this, uri) }.isSuccess
            toast(if (ok) "書き出しました" else "書き出しに失敗しました")
        } else if (requestCode == REQ_IMPORT) {
            if (runCatching { Backup.import(this, uri) }.isFailure) {
                toast("読み込めませんでした。書き出したファイルか確認してください")
                return
            }
            android.app.AlertDialog.Builder(this)
                .setTitle("読み込みました")
                .setMessage("反映するためにアプリを再起動します。")
                .setCancelable(false)
                .setPositiveButton("再起動") { _, _ ->
                    startActivity(Intent.makeRestartActivityTask(android.content.ComponentName(this, MainActivity::class.java)))
                    Runtime.getRuntime().exit(0)
                }
                .show()
        }
    }

    private fun filterText(): String {
        val t = Prefs.filtersUpdated
        val last = if (t == 0L) "未更新(内蔵リストのみ)" else "最終更新 " + SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.JAPAN).format(Date(t))
        return "$last ／ 有効なルール ${AdBlocker.ruleCount()} 件・非表示 ${AdBlocker.cosmeticCount()} 件"
    }

    private var ytDetail = false

    private fun build() {
        list.removeAllViews()
        header("広告対策")
        switchRow("広告ブロック(YouTube 以外も含む全サイト)", "広告・トラッカーの通信を止め、広告枠を隠します", Prefs.adBlock) { Prefs.adBlock = it }
        actionRow("フィルターを更新", filterText()) { updateFilters() }.also { filterInfo = it }

        // YouTube: ふだん使う方式だけを並べる。以前の方式を使用中の場合は、勝手に変えずにその項目も出す
        val cur = Prefs.youtubeMode.coerceIn(0, 8)
        val main = listOf(
            0 to "オフ",
            1 to "軽め: 広告を自動スキップ・広告枠を隠す",
            8 to "軽め+書き換え方式(おすすめ): 自動スキップに、広告を出させない要求の書き換え(AdGuard・uBlock の方式を併用)を追加"
        )
        val old = mapOf(2 to "強め", 3 to "リスト方式", 4 to "自動切替", 5 to "ネイティブ併用", 6 to "内蔵プレーヤー常用", 7 to "ブラウザ優先")
        val choices = if (old.containsKey(cur)) main + (cur to "以前の方式を使用中: ${old[cur]}") else main
        val labels = choices.map { it.second }.toTypedArray()
        val sel = choices.indexOfFirst { it.first == cur }.coerceAtLeast(0)
        actionRow("YouTube の広告対策", labels[sel]) {
            chooseOne("YouTube の広告対策(変更後はページを再読み込み)", labels, sel) { i -> Prefs.youtubeMode = choices[i].first; build() }
        }
        if (cur != 0) {
            switchRow("広告中のメッセージを表示", "広告を黒い画面で隠している間、「広告をスキップ中…」と表示します。オフにすると、黒いだけの画面になります。変更後はページを再読み込みしてください", Prefs.ytAdText) { Prefs.ytAdText = it }
        }
        // 細かい設定は、今の方式で効くものだけを、開いたときに出す
        if (cur == 3 || cur == 4 || cur == 7 || cur == 8) {
            actionRow("YouTube の詳細設定", if (ytDetail) "タップで閉じる" else "通常は変更不要です(タップで開く)") { ytDetail = !ytDetail; build() }
            if (ytDetail) {
                if (cur == 7) {
                val waitVals = intArrayOf(5, 8, 12, 0)
                val waitNames = arrayOf("5秒", "8秒", "12秒", "切り替えない(ブラウザ内だけで再生)")
                actionRow("ブラウザ優先: 内蔵プレイヤーに切り替えるまでの待ち", waitNames[waitVals.indexOf(Prefs.ytNativeWaitSec).let { if (it < 0) 1 else it }]) {
                    chooseOne("読み込み待ちが続いたら、内蔵プレイヤーに切り替える(変更後はページを再読み込み)", waitNames, waitVals.indexOf(Prefs.ytNativeWaitSec).let { if (it < 0) 1 else it }) { i -> Prefs.ytNativeWaitSec = waitVals[i]; build() }
                }
                }
                val noadVals = intArrayOf(3, 2, 1, 0)
                val noadNames = arrayOf("両方(おすすめ)", "AdGuard 方式(スマホ版向け)", "uBlock 方式(広告なしの印)", "使わない")
                actionRow("広告を出させない要求の書き換え", noadNames[noadVals.indexOf(Prefs.ytNoAdMethod).let { if (it < 0) 0 else it }]) {
                    chooseOne("広告を出させない書き換え(変更後はページを再読み込み)", noadNames, noadVals.indexOf(Prefs.ytNoAdMethod).let { if (it < 0) 0 else it }) { i -> Prefs.ytNoAdMethod = noadVals[i]; build() }
                }
                if (cur == 8) {
                switchRow("広告データの除去(軽量)", "動画情報から広告のデータを取り除き、広告が表示されないようにします(早送りされる広告を減らします)。通信の書き換えなどの重い処理はしません。変更後はページを再読み込みしてください", Prefs.ytLitePrune) { Prefs.ytLitePrune = it }
                }
                if (cur != 8) {
                ytRulesInfo = actionRow("YouTube ルールを今すぐ更新", ytRulesText()) { updateYtRules() }
                switchRow("AdGuard のルールも使う", "リスト方式・自動切替・ブラウザ優先のとき、uBlock Origin に加えて AdGuard の YouTube 向けルールも使います。動画が読み込まれない場合はオフにしてください", Prefs.ytAdguard) { Prefs.ytAdguard = it; ytRulesInfo.text = ytRulesText() }
                }
            }
        }

        val spLabels = arrayOf(
            "オフ",
            "おすすめ: 広告の音声を無音に差し替え、取りこぼした広告は音を消して16倍速で早送り",
            "実験的: 無音への差し替え＋早送り＋広告の最後の位置へ移動",
            "音を消さない: 無音への差し替え＋16倍速のみ(ミュートで不具合が出るとき用)"
        )
        actionRow("Spotify の広告のスキップ(実験的)", spLabels[Prefs.spotifyAdMode.coerceIn(0, 3)]) {
            chooseOne("Spotify の広告のスキップ(変更後は Spotify のページを再読み込み)", spLabels, Prefs.spotifyAdMode.coerceIn(0, 3)) { i -> Prefs.spotifyAdMode = i; build() }
        }

        switchRow("曲送り中の端末ミュート(雑音対策)", "曲や動画の切り替えの間だけ、端末のメディア音量を一時的にミュートして、出だしの雑音を消します。音が出なくなる場合はオフにしてください。変更後はページを再読み込みしてください", Prefs.skipDeviceMute) { Prefs.skipDeviceMute = it; if (!it) SkipMute.off() }

        header("バックアップ")
        actionRow("設定を書き出す(エクスポート)", "設定・ブックマーク・履歴・ユーザースクリプトをファイルに保存します。ログイン情報(Cookie)は含みません。暗号化しないので、人に渡さないでください") {
            val date = SimpleDateFormat("yyyyMMdd", Locale.JAPAN).format(Date())
            pickFile(Intent.ACTION_CREATE_DOCUMENT, REQ_EXPORT, "narra-backup-$date.json")
        }
        actionRow("設定を読み込む(インポート)", "書き出したファイルの内容に置き換えます") {
            android.app.AlertDialog.Builder(this)
                .setTitle("設定を読み込みますか?")
                .setMessage("今の設定・ブックマーク・履歴・ユーザースクリプトは置き換わります。ファイル内のスクリプトはサイト上で動くため、自分で書き出したファイルだけを読み込んでください。")
                .setPositiveButton("ファイルを選ぶ") { _, _ -> pickFile(Intent.ACTION_OPEN_DOCUMENT, REQ_IMPORT, null) }
                .setNegativeButton("キャンセル", null)
                .show()
        }

        header("ダウンロード")
        switchRow("モバイル通信でもダウンロードする", "オフの間のダウンロードは、Wi-Fi などの接続を待って始めます", Prefs.downloadOnMobile) { Prefs.downloadOnMobile = it }

        switchRow("テザリングの Wi-Fi も通常の Wi-Fi 扱いにする", "Android が従量制と判断した Wi-Fi でもダウンロードします。テザリング元のスマートフォンの通信量を使います", Prefs.meteredWifiOk) { Prefs.meteredWifiOk = it }

        header("プライバシー")
        switchRow("アプリの案内を隠す", "「アプリをダウンロード」「アプリで開く」などのポップアップやバナーを隠します。必要な画面まで消える場合はオフにしてください。変更は、新しいタブかアプリの再起動後から有効です", Prefs.hideAppPromo) { Prefs.hideAppPromo = it }
        switchRow("トラッキング用パラメータを除去", "utm_ や fbclid など、ページ移動時の追跡用の印を URL から取り除きます", Prefs.trackingRemoval) { Prefs.trackingRemoval = it }
        switchRow("AMP を通常ページへ", "AMP のキャッシュ表示を、元のサイトに戻します", Prefs.deAmp) { Prefs.deAmp = it }
        switchRow("アプリ名のヘッダ(X-Requested-With)を送らない", "サイトに「アプリ内ブラウザ」と判断されにくくなります。Spotify の PC 表示で、アプリのインストールを促されるときなどに有効です。変更後はページを再読み込みしてください", Prefs.hideRequestedWith) { Prefs.hideRequestedWith = it }
        switchRow("サードパーティ Cookie をブロック", "オンにすると、ログインや一部の動画サイトが動かないことがあります", Prefs.blockThirdPartyCookies) { Prefs.blockThirdPartyCookies = it }

        switchRow("追跡用の送信をブロック", "閲覧や操作を裏で通知する仕組み(sendBeacon と ping)を止めます。変更は、新しいタブかアプリの再起動後から有効です", Prefs.blockBeacons) { Prefs.blockBeacons = it }
        switchRow("WebRTC の IP アドレス漏れを防ぐ", "通話やP2Pの仕組みから、端末の IP アドレスが伝わるのを抑えます。ビデオ通話などが使えなくなることがあります。変更は、新しいタブかアプリの再起動後から有効です", Prefs.blockWebRtcIp) { Prefs.blockWebRtcIp = it }

        header("Spotify(open.spotify.com)")
        switchRow("Spotify 専用レイアウト(実験的)", "PC 表示の Spotify を、スマホ向けの見た目にします(左のサイドバーを隠し、画面下にタブとスリープタイマーを置きます)。PC 表示のときだけ働きます。変更後はページを再読み込みしてください", Prefs.spotifyLayout) { Prefs.spotifyLayout = it }

        header("アドオン")
        actionRow("ユーザースクリプトの管理", "Tampermonkey 形式の .user.js を追加・有効化・削除します") {
            startActivity(Intent(this, UserScriptsActivity::class.java))
        }

        passwordSection()
        header("ブラウザ")
        actionRow("検索エンジン", Prefs.engines[Prefs.searchEngine.coerceIn(0, Prefs.engines.size - 1)].first) {
            val names = Prefs.engines.map { it.first }.toTypedArray()
            chooseOne("検索エンジン", names, Prefs.searchEngine) { i -> Prefs.searchEngine = i; build() }
        }
        actionRow("ホームページ", Prefs.homepage) {
            promptText("ホームページ", Prefs.homepage, "https://", false) { v ->
                val t = v.trim()
                if (t.isNotEmpty()) { Prefs.homepage = if (t.contains("://")) t else "https://$t"; build() }
            }
        }
        actionRow("閲覧データを消去", "Cookie・キャッシュ・サイトの保存データ・履歴を消します") {
            AlertDialog.Builder(this).setMessage("Cookie・サイトの保存データ・履歴を消去します。よろしいですか?")
                .setPositiveButton("消去") { _, _ ->
                    CookieManager.getInstance().removeAllCookies(null)
                    CookieManager.getInstance().flush()
                    WebStorage.getInstance().deleteAllData()
                    Prefs.clearHistory()
                    toast("消去しました(開いているタブは再読み込みしてください)")
                }
                .setNegativeButton("キャンセル", null).show()
        }

        header("このアプリについて")
        // 版数はビルド設定(versionName)から読む。先頭の "v" は表示しない
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()?.removePrefix("v") ?: "不明"
        actionRow("Narra Browser", "バージョン $version ／ 表示エンジンは端末の Android System WebView(Chromium)です") { }
    }

    private fun ytRulesText(): String {
        val t = Prefs.ytRulesUpdated
        val last = if (t == 0L) "内蔵のルール" else "最終更新 " + SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.JAPAN).format(Date(t))
        return "$last ／ ルール ${YoutubeRules.count} 件(「リスト方式」「自動切替」のとき使われます)"
    }

    private fun updateYtRules() {
        toast("YouTube ルールを更新しています…")
        YoutubeRules.update(this) { msg ->
            if (!isFinishing) {
                AlertDialog.Builder(this).setTitle("YouTube ルールの更新").setMessage(msg).setPositiveButton("OK", null).show()
                ytRulesInfo.text = ytRulesText()
            }
        }
    }

    private fun updateFilters() {
        toast("フィルターを更新しています…")
        AdBlocker.update(this) { msg ->
            if (!isFinishing) {
                AlertDialog.Builder(this).setTitle("フィルターの更新").setMessage(msg).setPositiveButton("OK", null).show()
                filterInfo.text = filterText()
            }
        }
    }
}
