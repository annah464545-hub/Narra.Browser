package com.narra.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File

/** uBlock Origin の公開フィルターから取り出した、YouTube 向けのスクリプト指定。内蔵の写しと、更新して保存した写しを使う */
object YoutubeRules {
    private const val FILE = "yt_rules.json"
    private const val DAY = 24L * 60 * 60 * 1000
    private val SOURCES = listOf(
        "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/filters.txt",
        "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/quick-fixes.txt"
    )

    @Volatile var json: String = "[]"
        private set
    @Volatile var count: Int = 0
        private set

    private fun countOf(j: String) = j.split("\"n\":").size - 1

    fun load(ctx: Context) {
        val app = ctx.applicationContext
        var text: String? = null
        try {
            val f = File(app.filesDir, FILE)
            if (f.exists()) text = f.readText(Charsets.UTF_8)
        } catch (_: Exception) { }
        if (text.isNullOrBlank()) {
            try { text = app.assets.open("yt_rules.json").bufferedReader(Charsets.UTF_8).use { it.readText() } } catch (_: Exception) { }
        }
        json = if (text.isNullOrBlank()) "[]" else text
        count = countOf(json)
    }

    /** 「リスト方式」のときだけ、1日1回、起動時に自動で更新する */
    fun maybeAutoUpdate(ctx: Context) {
        if (Prefs.youtubeMode >= 3 && System.currentTimeMillis() - Prefs.ytRulesUpdated > DAY) update(ctx) { }
    }

    fun update(ctx: Context, onDone: (String) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            val all = ArrayList<ScriptletRules.Rule>()
            val ng = ArrayList<String>()
            for (u in SOURCES) {
                try {
                    all.addAll(ScriptletRules.parse(Http.getText(u, 12_000_000, 30000)))
                } catch (e: Exception) {
                    ng.add(u.substringAfterLast('/') + "(" + (e.message ?: e.javaClass.simpleName) + ")")
                }
            }
            val msg: String
            if (ng.isNotEmpty()) {
                msg = "更新できませんでした: " + ng.joinToString("、") + "\n(これまでのルールをそのまま使います)"
            } else if (all.isEmpty()) {
                msg = "YouTube 向けのルールが見つかりませんでした。形式が変わった可能性があるため、これまでのルールをそのまま使います"
            } else {
                val j = ScriptletRules.toJson(all)
                try { File(app.filesDir, FILE).writeText(j, Charsets.UTF_8) } catch (_: Exception) { }
                json = j
                count = countOf(j)
                Prefs.ytRulesUpdated = System.currentTimeMillis()
                msg = "更新しました: YouTube 向けルール $count 件\n(YouTube のページを再読み込みすると反映されます)"
            }
            Handler(Looper.getMainLooper()).post { onDone(msg) }
        }.start()
    }
}
