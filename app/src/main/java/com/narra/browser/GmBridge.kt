package com.narra.browser

import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/** ユーザースクリプトの GM_* 関数(値の保存・別サイトへの通信・新しいタブ)を、アプリ側で処理する橋渡し */
class GmBridge(private val webView: WebView, private val onOpenTab: (String) -> Unit) {
    private fun ok(token: String) = token == UserScripts.token

    @JavascriptInterface
    fun getValue(token: String, id: String, key: String, def: String?): String? =
        if (ok(token)) UserScripts.getValue(id, key) else null

    @JavascriptInterface
    fun setValue(token: String, id: String, key: String, json: String) { if (ok(token)) UserScripts.setValue(id, key, json) }

    @JavascriptInterface
    fun deleteValue(token: String, id: String, key: String) { if (ok(token)) UserScripts.deleteValue(id, key) }

    @JavascriptInterface
    fun listValues(token: String, id: String): String = if (ok(token)) UserScripts.listValues(id) else "[]"

    @JavascriptInterface
    fun openTab(token: String, url: String) {
        if (ok(token) && (url.startsWith("http://") || url.startsWith("https://"))) webView.post { onOpenTab(url) }
    }

    @JavascriptInterface
    fun xhr(token: String, id: String, rid: String, details: String) {
        if (!ok(token)) return
        val script = UserScripts.find(id)
        if (script == null || script.grants.none { it.lowercase().contains("xmlhttp") }) {
            reply(rid, JSONObject().put("error", "@grant GM_xmlhttpRequest がありません"))
            return
        }
        Thread {
            val res = JSONObject()
            try {
                val d = JSONObject(details)
                val url = d.getString("url")
                if (!url.startsWith("http://") && !url.startsWith("https://")) throw IllegalArgumentException("http(s) 以外は使えません")
                val c = URL(url).openConnection() as HttpURLConnection
                val method = d.optString("method", "GET").uppercase()
                c.requestMethod = method
                c.instanceFollowRedirects = true
                val t = d.optInt("timeout", 0)
                c.connectTimeout = if (t > 0) t else 20000
                c.readTimeout = if (t > 0) t else 20000
                var hasUa = false
                d.optJSONObject("headers")?.let { h ->
                    for (k in h.keys()) {
                        if (k.equals("user-agent", true)) hasUa = true
                        c.setRequestProperty(k, h.optString(k))
                    }
                }
                if (!hasUa) c.setRequestProperty("User-Agent", Http.UA)
                if (!d.isNull("data") && method != "GET" && method != "HEAD") {
                    c.doOutput = true
                    c.outputStream.use { it.write(d.getString("data").toByteArray(Charsets.UTF_8)) }
                }
                val code = c.responseCode
                val stream = if (code >= 400) c.errorStream else c.inputStream
                val text = if (stream == null) "" else stream.use { ins ->
                    val bos = ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    var total = 0
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > 20_000_000) break
                        bos.write(buf, 0, n)
                    }
                    bos.toString("UTF-8")
                }
                val hs = StringBuilder()
                for ((k, v) in c.headerFields) if (k != null) hs.append(k).append(": ").append(v.joinToString(", ")).append("\r\n")
                res.put("status", code).put("statusText", c.responseMessage ?: "")
                res.put("responseText", text).put("response", text).put("responseHeaders", hs.toString())
                res.put("finalUrl", c.url.toString()).put("readyState", 4)
                c.disconnect()
            } catch (e: SocketTimeoutException) {
                res.put("timeout", true).put("error", "timeout")
            } catch (e: Exception) {
                res.put("error", e.message ?: e.javaClass.simpleName)
            }
            reply(rid, res)
        }.start()
    }

    private fun reply(rid: String, res: JSONObject) {
        webView.post {
            webView.evaluateJavascript("window.__narraXhr&&window.__narraXhr(" + JSONObject.quote(rid) + "," + res.toString() + ")", null)
        }
    }
}
