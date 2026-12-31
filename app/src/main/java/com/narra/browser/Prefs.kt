package com.narra.browser

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** 設定・ブックマーク・履歴・タブの保存 */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        sp = ctx.applicationContext.getSharedPreferences("narra_browser", Context.MODE_PRIVATE)
    }

    /** モバイル通信(従量制の接続)でもダウンロードするか */
    var downloadOnMobile: Boolean
        get() = sp.getBoolean("dl_on_mobile", false)
        set(v) { sp.edit().putBoolean("dl_on_mobile", v).apply() }
    /** 従量制の Wi-Fi(テザリングなど)を、通常の Wi-Fi として扱うか */
    var meteredWifiOk: Boolean
        get() = sp.getBoolean("dl_metered_wifi", false)
        set(v) { sp.edit().putBoolean("dl_metered_wifi", v).apply() }
    var adBlock: Boolean
        get() = sp.getBoolean("adblock", true)
        set(v) { sp.edit().putBoolean("adblock", v).apply() }
    /** アプリのダウンロードを促す表示を隠すか */
    var hideAppPromo: Boolean
        get() = sp.getBoolean("hide_app_promo", true)
        set(v) { sp.edit().putBoolean("hide_app_promo", v).apply() }
    var trackingRemoval: Boolean
        get() = sp.getBoolean("tracking", true)
        set(v) { sp.edit().putBoolean("tracking", v).apply() }
    var deAmp: Boolean
        get() = sp.getBoolean("deamp", true)
        set(v) { sp.edit().putBoolean("deamp", v).apply() }
    var ytRulesUpdated: Long
        get() = sp.getLong("yt_rules_updated", 0L)
        set(v) { sp.edit().putLong("yt_rules_updated", v).apply() }
    /** YouTube の広告対策: 0=オフ / 1=自動スキップ＋広告枠の非表示 / 2=さらに広告データも除去(独自方式) / 3=uBlock Origin / AdGuard のルールを常に実行 / 4=自動切替(ふだんは軽め。待ちの原因を検知したときだけルールを適用) / 5=ネイティブ併用 / 6=内蔵プレーヤー常用 */
    var youtubeMode: Int
        get() = sp.getInt("yt_mode", 1)
        set(v) { sp.edit().putInt("yt_mode", v).apply() }
    /** ブラウザ優先モードで、内蔵プレーヤーに切り替えるまでの読み込み待ち(秒)。0=切り替えない */
    var ytNativeWaitSec: Int
        get() = sp.getInt("yt_native_wait", 8)
        set(v) { sp.edit().putInt("yt_native_wait", v).apply() }
    /** 「広告なし」にする要求の書き換え: 1=uBlock 方式(広告なしの印) / 2=AdGuard 方式(スマホ版: lactMilliseconds) / 3=両方 / 0=使わない */
    var ytNoAdMethod: Int
        get() = sp.getInt("yt_noad_method", 3)
        set(v) { sp.edit().putInt("yt_noad_method", v).apply() }
    /** 曲送りの間、雑音を消すために端末のメディア音量を一時的にミュートするか */
    var skipDeviceMute: Boolean
        get() = sp.getBoolean("skip_device_mute", true)
        set(v) { sp.edit().putBoolean("skip_device_mute", v).apply() }
    /** 端末のミュートをアプリが行って、まだ解除していない目印(解除し損ねの救済用) */
    var skipMuteHeld: Boolean
        get() = sp.getBoolean("skip_mute_held", false)
        set(v) { sp.edit().putBoolean("skip_mute_held", v).apply() }
    /** 広告を黒い画面で隠している間に、「広告をスキップ中…」の文言を表示するか */
    var ytAdText: Boolean
        get() = sp.getBoolean("yt_ad_text", true)
        set(v) { sp.edit().putBoolean("yt_ad_text", v).apply() }
    /** 「軽め+AdGuard方式」で、広告データの除去(軽量)も行うか */
    var ytLitePrune: Boolean
        get() = sp.getBoolean("yt_lite_prune", true)
        set(v) { sp.edit().putBoolean("yt_lite_prune", v).apply() }
    /** YouTube のリスト方式で、AdGuard のルールも使うか */
    var ytAdguard: Boolean
        get() = sp.getBoolean("yt_adguard", true)
        set(v) { sp.edit().putBoolean("yt_adguard", v).apply() }
    /** Spotify の音声広告: 0=オフ / 1=検知したらミュート＋16倍速で早送り / 2=さらに広告の終端へシーク(実験的) / 3=16倍速のみ(ミュートしない) */
    var spotifyAdMode: Int
        get() = sp.getInt("spotify_ad_mode", 1)
        set(v) { sp.edit().putInt("spotify_ad_mode", v).apply() }
    /** Spotify の PC 表示を、スマホ向けのレイアウト(下部タブなど)にする(実験的) */
    var spotifyLayout: Boolean
        get() = sp.getBoolean("spotify_layout", false)
        set(v) { sp.edit().putBoolean("spotify_layout", v).apply() }

    /** Spotify 専用レイアウトの画面の幅(CSS ピクセル)。各部の寸法を 480 で合わせているので固定 */
    const val spotifyLayoutWidth: Int = 480

    /** アプリの名前を伝えるヘッダ(X-Requested-With)を、サイトに送らない */
    var hideRequestedWith: Boolean
        get() = sp.getBoolean("hide_xrw", true)
        set(v) { sp.edit().putBoolean("hide_xrw", v).apply() }
    var blockBeacons: Boolean
        get() = sp.getBoolean("block_beacon", true)
        set(v) { sp.edit().putBoolean("block_beacon", v).apply() }
    var blockWebRtcIp: Boolean
        get() = sp.getBoolean("block_webrtc_ip", false)
        set(v) { sp.edit().putBoolean("block_webrtc_ip", v).apply() }
    var blockThirdPartyCookies: Boolean
        get() = sp.getBoolean("block3pc", false)
        set(v) { sp.edit().putBoolean("block3pc", v).apply() }
    var homepage: String
        get() = sp.getString("home", "https://www.google.com/") ?: "https://www.google.com/"
        set(v) { sp.edit().putString("home", v).apply() }
    var searchEngine: Int
        get() = sp.getInt("engine", 0)
        set(v) { sp.edit().putInt("engine", v).apply() }
    var filtersUpdated: Long
        get() = sp.getLong("filters_updated", 0L)
        set(v) { sp.edit().putLong("filters_updated", v).apply() }

    val engines = listOf(
        "Google" to "https://www.google.com/search?q=%s",
        "DuckDuckGo" to "https://duckduckgo.com/?q=%s",
        "Bing" to "https://www.bing.com/search?q=%s",
        "Yahoo! JAPAN" to "https://search.yahoo.co.jp/search?p=%s"
    )

    fun searchUrl(q: String): String =
        engines[searchEngine.coerceIn(0, engines.size - 1)].second.replace("%s", Uri.encode(q))

    // ---- サイトごとの広告ブロック除外 ----
    fun isSiteAllowed(host: String?): Boolean =
        host != null && (sp.getStringSet("allow_hosts", emptySet()) ?: emptySet()).contains(host)

    fun toggleSiteAllowed(host: String): Boolean {
        val set = HashSet(sp.getStringSet("allow_hosts", emptySet()) ?: emptySet())
        val nowAllowed = if (set.contains(host)) { set.remove(host); false } else { set.add(host); true }
        sp.edit().putStringSet("allow_hosts", set).apply()
        return nowAllowed
    }

    // ---- ブックマーク・履歴 ----
    data class Entry(val title: String, val url: String, val time: Long = 0L)

    private fun readList(key: String): MutableList<Entry> {
        val out = ArrayList<Entry>()
        try {
            val a = JSONArray(sp.getString(key, "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Entry(o.optString("t"), o.optString("u"), o.optLong("d")))
            }
        } catch (_: Exception) { }
        return out
    }

    private fun writeList(key: String, list: List<Entry>) {
        val a = JSONArray()
        for (e in list) a.put(JSONObject().put("t", e.title).put("u", e.url).put("d", e.time))
        sp.edit().putString(key, a.toString()).apply()
    }

    fun bookmarks(): MutableList<Entry> = readList("bookmarks")
    fun isBookmarked(url: String) = bookmarks().any { it.url == url }
    fun addBookmark(title: String, url: String) {
        val l = bookmarks()
        if (l.none { it.url == url }) { l.add(0, Entry(title.ifEmpty { url }, url, System.currentTimeMillis())); writeList("bookmarks", l) }
    }
    fun renameBookmark(url: String, title: String) {
        writeList("bookmarks", bookmarks().map { if (it.url == url) it.copy(title = title) else it })
    }
    fun removeBookmark(url: String) { writeList("bookmarks", bookmarks().filter { it.url != url }) }

    fun history(): MutableList<Entry> = readList("history")
    fun addHistory(title: String, url: String) {
        val l = history()
        val e = Entry(title.ifEmpty { url }, url, System.currentTimeMillis())
        if (l.isNotEmpty() && l[0].url == url) l[0] = e else l.add(0, e)
        while (l.size > 500) l.removeAt(l.size - 1)
        writeList("history", l)
    }
    fun clearHistory() { sp.edit().remove("history").apply() }

    // ---- タブの復元 ----
    fun saveSession(urls: List<String>, cur: Int, desktops: List<Boolean> = emptyList()) {
        val o = JSONObject().put("cur", cur).put("urls", JSONArray(urls))
            .put("desktops", JSONArray(desktops))
        sp.edit().putString("session", o.toString()).apply()
    }

    fun loadSession(): Triple<List<String>, Int, List<Boolean>>? {
        return try {
            val o = JSONObject(sp.getString("session", "") ?: return null)
            val a = o.getJSONArray("urls")
            val l = ArrayList<String>()
            for (i in 0 until a.length()) l.add(a.getString(i))
            val d = o.optJSONArray("desktops")
            val dl = ArrayList<Boolean>()
            for (i in 0 until l.size) dl.add(d?.optBoolean(i, false) ?: false)
            if (l.isEmpty()) null else Triple(l, o.optInt("cur", 0), dl)
        } catch (_: Exception) { null }
    }
}
