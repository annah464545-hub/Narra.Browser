package com.narra.browser

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** 設定・ブックマーク・履歴・ユーザースクリプトを、1つの JSON ファイルに書き出す/読み込む */
object Backup {
    private val FILES = listOf("narra_browser", "narra", "narra_userscripts", "narra_gm", "yt_native")

    /** 端末ごとの状態なので、書き出さず、読み込みでも変えない */
    private val SKIP = setOf(
        "session", "dl_tree", "dl_history", "car_speed_asked", "skip_mute_held",
        "filters_updated", "yt_rules_updated", "android_auto_test"
    )
    private const val MAX_CHARS = 20_000_000

    private fun prefs(ctx: Context, name: String) = ctx.getSharedPreferences(name, Context.MODE_PRIVATE)

    fun export(ctx: Context, uri: Uri) {
        val files = JSONObject()
        for (name in FILES) {
            val o = JSONObject()
            for ((key, v) in prefs(ctx, name).all) {
                if (key in SKIP) continue
                val (type, value) = when (v) {
                    is Boolean -> "b" to v
                    is Int -> "i" to v
                    is Long -> "l" to v
                    is Float -> "f" to v.toDouble()
                    is String -> "s" to v
                    is Set<*> -> "S" to JSONArray(v.toList())
                    else -> continue
                }
                o.put(key, JSONObject().put("t", type).put("v", value))
            }
            files.put(name, o)
        }
        val root = JSONObject().put("app", "Narra.Browser").put("version", 1).put("prefs", files)
        val out = ctx.contentResolver.openOutputStream(uri, "wt") ?: error("open failed")
        out.use { it.write(root.toString().toByteArray(Charsets.UTF_8)) }
    }

    /** ファイル全体を確かめてから書き込む。形式が違えば何も変えずに例外を投げる */
    fun import(ctx: Context, uri: Uri) {
        val input = ctx.contentResolver.openInputStream(uri) ?: error("open failed")
        val text = input.bufferedReader(Charsets.UTF_8).use { r ->
            val sb = StringBuilder()
            val buf = CharArray(8192)
            while (true) {
                val n = r.read(buf)
                if (n < 0) break
                sb.append(buf, 0, n)
                require(sb.length <= MAX_CHARS) { "too large" }
            }
            sb.toString()
        }
        val root = JSONObject(text)
        require(root.optString("app") == "Narra.Browser" && root.optInt("version") == 1) { "format" }
        val files = root.getJSONObject("prefs")

        val editors = FILES.filter { files.has(it) }.map { name ->
            val o = files.getJSONObject(name)
            val sp = prefs(ctx, name)
            val e = sp.edit()
            sp.all.keys.filter { it !in SKIP }.forEach { e.remove(it) }
            for (key in o.keys()) {
                if (key in SKIP) continue
                val item = o.getJSONObject(key)
                when (item.getString("t")) {
                    "b" -> e.putBoolean(key, item.getBoolean("v"))
                    "i" -> e.putInt(key, item.getInt("v"))
                    "l" -> e.putLong(key, item.getLong("v"))
                    "f" -> e.putFloat(key, item.getDouble("v").toFloat())
                    "s" -> e.putString(key, item.getString("v"))
                    "S" -> {
                        val a = item.getJSONArray("v")
                        e.putStringSet(key, (0 until a.length()).map { a.getString(it) }.toSet())
                    }
                    else -> error("type")
                }
            }
            e
        }
        editors.forEach { check(it.commit()) }
    }
}
