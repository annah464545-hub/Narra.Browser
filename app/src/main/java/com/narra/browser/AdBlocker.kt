package com.narra.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

/** フィルターの読み込み・更新と、FilterEngine への窓口 */
object AdBlocker {
    @Volatile private var engine = FilterEngine()

    val lists = listOf(
        Triple("easylist", "EasyList(広告)", "https://easylist.to/easylist/easylist.txt"),
        Triple("easyprivacy", "EasyPrivacy(トラッカー)", "https://easylist.to/easylist/easyprivacy.txt"),
        Triple("adguard_jp", "AdGuard 日本向けフィルター", "https://filters.adtidy.org/extension/ublock/filters/7.txt")
    )

    fun ruleCount() = engine.ruleCount
    fun cosmeticCount() = engine.cosmeticCount

    private fun dir(ctx: Context): File = File(ctx.filesDir, "filters").apply { mkdirs() }

    /** 内蔵のフィルター＋更新済みのフィルターを、別スレッドで読み込む */
    fun load(ctx: Context, done: (() -> Unit)? = null) {
        val app = ctx.applicationContext
        Thread {
            val e = FilterEngine()
            try {
                app.assets.open("filters/default.txt").use { e.addLines(BufferedReader(InputStreamReader(it, "UTF-8"))) }
            } catch (_: Exception) { }
            for ((id, _, _) in lists) {
                val f = File(dir(app), "$id.txt")
                if (f.exists()) {
                    try { f.bufferedReader(Charsets.UTF_8).use { e.addLines(it) } } catch (_: Exception) { }
                }
            }
            engine = e
            if (done != null) Handler(Looper.getMainLooper()).post { done() }
        }.start()
    }

    /** フィルターをダウンロードして読み込み直す。結果の文章を onDone に渡す */
    fun update(ctx: Context, onDone: (String) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            val ok = ArrayList<String>()
            val ng = ArrayList<String>()
            for ((id, name, url) in lists) {
                try {
                    Http.downloadTo(url, File(dir(app), "$id.txt"))
                    ok.add(name)
                } catch (e: Exception) {
                    ng.add(name + "(" + (e.message ?: e.javaClass.simpleName) + ")")
                }
            }
            if (ok.isNotEmpty()) Prefs.filtersUpdated = System.currentTimeMillis()
            load(app) {
                val msg = StringBuilder()
                if (ok.isNotEmpty()) msg.append("更新しました: ").append(ok.joinToString("、")).append("\n")
                if (ng.isNotEmpty()) msg.append("失敗: ").append(ng.joinToString("、")).append("\n")
                msg.append("有効なルール: ").append(engine.ruleCount).append(" 件")
                onDone(msg.toString())
            }
        }.start()
    }

    fun shouldBlock(url: String, pageHost: String?, type: Int) = engine.shouldBlock(url, pageHost, type)
    fun cosmeticJs(host: String) = engine.cosmeticJs(host)
}
