package com.narra.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File

/**
 * YouTube 向けのスクリプト指定(広告データの除去など)。次の2系統を持つ。
 *  - uBlock Origin の公開フィルター
 *  - AdGuard の公開フィルター(AdGuard 形式 #%#//scriptlet(…) も uBlock 形式 ##+js(…) も読める)
 * 内蔵の写しと、更新して保存した写しを使う。AdGuard 側は設定でオフにできる。
 */
object YoutubeRules {
    private const val FILE_UBO = "yt_rules.json"
    private const val FILE_AG = "yt_rules_ag.json"
    private const val DAY = 24L * 60 * 60 * 1000
    private val UBO_SOURCES = listOf(
        "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/filters.txt",
        "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/quick-fixes.txt"
    )
    private val AG_SOURCES = listOf(
        "https://filters.adtidy.org/extension/ublock/filters/2_without_easylist.txt"
    )

    /**
     * AdGuard の YouTube 向けルールのうち、uBlock 側に無いもの(SABR/SSAI の無効化)。
     * 更新で取れなくても、いつも使えるよう内蔵する。
     * SABR(YouTube 独自の配信方式)を使わせないことで、広告の長さの約8割ぶん動画の開始を遅らせる「見せかけの読み込み待ち」も避けられる。
     */
    private val AG_BUILTIN = """
youtube.com#%#//scriptlet('set-constant', 'ytInitialPlayerResponse.playerConfig.ssapConfig', 'undefined')
youtube.com#%#//scriptlet('set-constant', 'ytInitialPlayerResponse.streamingData.serverAbrStreamingUrl', 'undefined')
youtube.com#%#//scriptlet('json-prune', 'playerResponse.playerConfig.ssapConfig playerResponse.streamingData.serverAbrStreamingUrl playerConfig.ssapConfig streamingData.serverAbrStreamingUrl')
"""

    @Volatile private var ubo: String = "[]"
    @Volatile private var ag: String = "[]"

    /** 実行に使う指定の全体(JSON)。AdGuard 側は設定がオンのときだけ含める */
    val json: String
        get() = merge(ubo, if (Prefs.ytAdguard) ag else "[]")

    val count: Int
        get() = countOf(json)

    private fun countOf(j: String) = j.split("\"n\":").size - 1

    private fun merge(a: String, b: String): String = when {
        a.length <= 2 -> b
        b.length <= 2 -> a
        else -> a.dropLast(1) + "," + b.drop(1)
    }

    private fun readFile(app: Context, name: String): String? = try {
        val f = File(app.filesDir, name)
        if (f.exists()) f.readText(Charsets.UTF_8) else null
    } catch (_: Exception) { null }

    fun load(ctx: Context) {
        val app = ctx.applicationContext
        var u = readFile(app, FILE_UBO)
        if (u.isNullOrBlank()) {
            try { u = app.assets.open("yt_rules.json").bufferedReader(Charsets.UTF_8).use { it.readText() } } catch (_: Exception) { }
        }
        ubo = if (u.isNullOrBlank()) "[]" else u
        val builtin = ScriptletRules.toJson(ScriptletRules.parse(AG_BUILTIN))
        val saved = readFile(app, FILE_AG)
        ag = if (saved.isNullOrBlank()) builtin else merge(builtin, saved)
    }

    /** 「リスト方式」「自動切替」のときだけ、1日1回、起動時に自動で更新する */
    fun maybeAutoUpdate(ctx: Context) {
        if (Prefs.youtubeMode >= 3 && System.currentTimeMillis() - Prefs.ytRulesUpdated > DAY) update(ctx) { }
    }

    private fun fetch(sources: List<String>, ng: MutableList<String>): List<ScriptletRules.Rule> {
        val all = ArrayList<ScriptletRules.Rule>()
        for (u in sources) {
            try {
                all.addAll(ScriptletRules.parse(Http.getText(u, 24_000_000, 40000)))
            } catch (e: Exception) {
                ng.add(u.substringAfterLast('/') + "(" + (e.message ?: e.javaClass.simpleName) + ")")
            }
        }
        return all
    }

    fun update(ctx: Context, onDone: (String) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            val lines = ArrayList<String>()
            var anyOk = false

            val ngU = ArrayList<String>()
            val uRules = fetch(UBO_SOURCES, ngU)
            if (ngU.isNotEmpty()) {
                lines.add("uBlock Origin: 更新できませんでした(" + ngU.joinToString("、") + ")。これまでのルールを使います")
            } else if (uRules.isEmpty()) {
                lines.add("uBlock Origin: YouTube 向けのルールが見つかりませんでした。これまでのルールを使います")
            } else {
                val j = ScriptletRules.toJson(uRules)
                try { File(app.filesDir, FILE_UBO).writeText(j, Charsets.UTF_8) } catch (_: Exception) { }
                ubo = j
                anyOk = true
                lines.add("uBlock Origin: " + countOf(j) + " 件")
            }

            val ngA = ArrayList<String>()
            val aRules = fetch(AG_SOURCES, ngA)
            if (ngA.isNotEmpty()) {
                lines.add("AdGuard: 更新できませんでした(" + ngA.joinToString("、") + ")。内蔵のルールを使います")
            } else {
                val j = ScriptletRules.toJson(aRules + ScriptletRules.parse(AG_BUILTIN))
                try { File(app.filesDir, FILE_AG).writeText(j, Charsets.UTF_8) } catch (_: Exception) { }
                ag = j
                anyOk = true
                lines.add("AdGuard: " + countOf(j) + " 件" + (if (aRules.isEmpty()) "(ダウンロードしたリストに YouTube 向けは無く、内蔵分のみ)" else ""))
            }

            if (anyOk) Prefs.ytRulesUpdated = System.currentTimeMillis()
            val msg = "YouTube 向けルールの更新結果\n" + lines.joinToString("\n") +
                (if (anyOk) "\n(YouTube のページを再読み込みすると反映されます)" else "")
            Handler(Looper.getMainLooper()).post { onDone(msg) }
        }.start()
    }
}
