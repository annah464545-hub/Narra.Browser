package com.narra.browser

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.UUID

data class UserScript(
    val id: String,
    val name: String,
    val code: String,
    val enabled: Boolean,
    val matches: List<String>,      // JavaScript の正規表現(ソース)
    val excludes: List<String>,
    val matchLabels: List<String>,  // 表示用に、@match / @include の元の文字列
    val runAt: String,
    val grants: List<String>,
    val noframes: Boolean,
    val sourceUrl: String?,
    val version: String
)

/** アドオン機能: ユーザースクリプト(Tampermonkey 形式の .user.js)の保存と、ページへ差し込む JavaScript の組み立て */
object UserScripts {
    const val BRIDGE_NAME = "NarraGM"
    private lateinit var sp: SharedPreferences
    private lateinit var gm: SharedPreferences

    /** 実行のたびに作る合言葉。スクリプトの中にだけ埋め込み、ページ側の JavaScript が橋渡し(GmBridge)を勝手に呼べないようにする */
    val token: String = run {
        val b = ByteArray(16)
        SecureRandom().nextBytes(b)
        b.joinToString("") { "%02x".format(it) }
    }

    fun init(ctx: Context) {
        sp = ctx.applicationContext.getSharedPreferences("narra_userscripts", Context.MODE_PRIVATE)
        gm = ctx.applicationContext.getSharedPreferences("narra_gm", Context.MODE_PRIVATE)
    }

    // ---- 保存 ----
    fun all(): List<UserScript> {
        val out = ArrayList<UserScript>()
        try {
            val a = JSONArray(sp.getString("scripts", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(UserScript(
                    o.getString("id"), o.optString("name"), o.optString("code"), o.optBoolean("enabled", true),
                    strList(o.optJSONArray("matches")), strList(o.optJSONArray("excludes")), strList(o.optJSONArray("labels")),
                    o.optString("runAt", "document-idle"), strList(o.optJSONArray("grants")), o.optBoolean("noframes"),
                    if (o.has("url")) o.optString("url") else null, o.optString("version")
                ))
            }
        } catch (_: Exception) { }
        return out
    }

    private fun strList(a: JSONArray?): List<String> {
        val l = ArrayList<String>()
        if (a != null) for (i in 0 until a.length()) l.add(a.optString(i))
        return l
    }

    private fun save(list: List<UserScript>) {
        val a = JSONArray()
        for (s in list) {
            val o = JSONObject()
            o.put("id", s.id).put("name", s.name).put("code", s.code).put("enabled", s.enabled)
            o.put("matches", JSONArray(s.matches)).put("excludes", JSONArray(s.excludes)).put("labels", JSONArray(s.matchLabels))
            o.put("runAt", s.runAt).put("grants", JSONArray(s.grants)).put("noframes", s.noframes).put("version", s.version)
            if (s.sourceUrl != null) o.put("url", s.sourceUrl)
            a.put(o)
        }
        sp.edit().putString("scripts", a.toString()).apply()
    }

    fun find(id: String): UserScript? = all().firstOrNull { it.id == id }

    /** 同じ名前のスクリプトがあれば上書き(保存した値は引き継ぐ)、なければ追加 */
    fun install(s: UserScript) {
        val list = all().toMutableList()
        val i = list.indexOfFirst { it.name == s.name }
        if (i >= 0) list[i] = s.copy(id = list[i].id, enabled = list[i].enabled) else list.add(s)
        save(list)
    }

    fun existingIdFor(name: String): String? = all().firstOrNull { it.name == name }?.id

    fun setEnabled(id: String, enabled: Boolean) { save(all().map { if (it.id == id) it.copy(enabled = enabled) else it }) }

    fun remove(id: String) {
        save(all().filter { it.id != id })
        val e = gm.edit()
        for (k in gm.all.keys) if (k.startsWith("$id|")) e.remove(k)
        e.apply()
    }

    // ---- GM_getValue / GM_setValue の保存先 ----
    fun getValue(id: String, key: String): String? = gm.getString("$id|$key", null)
    fun setValue(id: String, key: String, json: String) { gm.edit().putString("$id|$key", json).apply() }
    fun deleteValue(id: String, key: String) { gm.edit().remove("$id|$key").apply() }
    fun listValues(id: String): String {
        val a = JSONArray()
        for (k in gm.all.keys) if (k.startsWith("$id|")) a.put(k.substring(id.length + 1))
        return a.toString()
    }

    // ---- メタ情報の解析 ----
    private fun escapeRe(s: String): String {
        val sb = StringBuilder()
        for (c in s) {
            if ("\\.[]{}()+-^$|?".indexOf(c) >= 0) sb.append('\\')
            sb.append(c)
        }
        return sb.toString()
    }

    private fun globToRegex(g: String): String {
        if (g.length > 2 && g.startsWith("/") && g.endsWith("/")) return g.substring(1, g.length - 1)
        val sb = StringBuilder("^")
        for (c in g) {
            when (c) {
                '*' -> sb.append(".*")
                '?' -> sb.append(".")
                else -> { if ("\\.[]{}()+-^$|".indexOf(c) >= 0) sb.append('\\'); sb.append(c) }
            }
        }
        return sb.append("$").toString()
    }

    private fun matchToRegex(m: String): String? {
        if (m == "<all_urls>" || m == "*") return "^https?://.*"
        val r = Regex("^(\\*|https?|file|ftp)://([^/]*)(/.*)$").find(m) ?: return null
        val scheme = r.groupValues[1]
        val host = r.groupValues[2]
        val path = r.groupValues[3]
        val schemeRe = if (scheme == "*") "https?" else scheme
        val hostRe = when {
            host == "*" -> "[^/]+"
            host.startsWith("*.") -> "(?:[^/]+\\.)?" + escapeRe(host.substring(2))
            else -> escapeRe(host)
        }
        val pathRe = path.split('*').joinToString(".*") { escapeRe(it) }
        return "^$schemeRe://$hostRe$pathRe$"
    }

    /** .user.js の本文を読み取る。メタ情報のブロック(==UserScript==)が無ければ null */
    fun parse(code: String, sourceUrl: String?): UserScript? {
        val s = code.indexOf("==UserScript==")
        val e = code.indexOf("==/UserScript==")
        if (s < 0 || e < 0 || e < s) return null
        val block = code.substring(s + 14, e)
        val meta = HashMap<String, MutableList<String>>()
        val re = Regex("^\\s*//\\s*@([\\w:-]+)\\s*(.*)")
        for (raw in block.lines()) {
            val m = re.find(raw) ?: continue
            meta.getOrPut(m.groupValues[1].lowercase()) { ArrayList() }.add(m.groupValues[2].trim())
        }
        val name = meta["name"]?.firstOrNull()?.ifEmpty { null } ?: "名称なし"
        val labels = ArrayList<String>()
        val matches = ArrayList<String>()
        for (m in meta["match"].orEmpty()) { matchToRegex(m)?.let { matches.add(it); labels.add(m) } }
        for (m in meta["include"].orEmpty()) { matches.add(globToRegex(m)); labels.add(m) }
        if (matches.isEmpty()) { matches.add("^https?://.*"); labels.add("すべてのページ") }
        val excludes = ArrayList<String>()
        for (m in meta["exclude"].orEmpty()) excludes.add(globToRegex(m))
        for (m in meta["exclude-match"].orEmpty()) matchToRegex(m)?.let { excludes.add(it) }
        val runAt = when (meta["run-at"]?.firstOrNull()) {
            "document-start" -> "document-start"
            "document-end", "document-body" -> "document-end"
            else -> "document-idle"
        }
        val grants = meta["grant"].orEmpty().filter { it.isNotEmpty() }
        return UserScript(
            UUID.randomUUID().toString(), name, code, true, matches, excludes, labels, runAt, grants,
            meta.containsKey("noframes"), sourceUrl, meta["version"]?.firstOrNull() ?: ""
        )
    }

    // ---- ページへ差し込む JavaScript ----
    private const val TEMPLATE = """
(function(){
try{
var S = @@CFG@@;
var href = location.href.split('#')[0];
function anyOf(list){ for(var i=0;i<list.length;i++){ try{ if(new RegExp(list[i],'i').test(href)) return true; }catch(e){} } return false; }
if(!anyOf(S.matches)) return;
if(S.excludes.length && anyOf(S.excludes)) return;
if(S.noframes && window.top!==window) return;
var ran = window.__narraRan || (window.__narraRan = {});
if(ran[S.id]) return; ran[S.id] = 1;
var N = window.NarraGM;
function jget(k,d){ try{ var s = N.getValue(S.token, S.id, String(k), null); return (s===null||s===undefined) ? d : JSON.parse(s); }catch(e){ return d; } }
function jset(k,v){ try{ N.setValue(S.token, S.id, String(k), JSON.stringify(v)); }catch(e){} }
function jdel(k){ try{ N.deleteValue(S.token, S.id, String(k)); }catch(e){} }
function jlist(){ try{ return JSON.parse(N.listValues(S.token, S.id)); }catch(e){ return []; } }
var xm = window.__narraXhrMap || (window.__narraXhrMap = {});
if(!window.__narraXhr){ window.__narraXhr = function(rid, res){
  var h = xm[rid]; if(!h) return; delete xm[rid];
  try{
    if(res.error){ (h.onerror||function(){})(res); }
    else if(res.timeout){ (h.ontimeout||h.onerror||function(){})(res); }
    else { (h.onload||function(){})(res); }
    if(h.onloadend) h.onloadend(res);
  }catch(e){ console.error(e); }
}; }
function xhr(d){
  var rid = S.id + ':' + Math.random().toString(36).slice(2);
  var det = {method:d.method||'GET', url:new URL(String(d.url), location.href).href, headers:d.headers||{}, data:(d.data==null?null:String(d.data)), timeout:d.timeout||0};
  xm[rid] = d;
  try{ N.xhr(S.token, S.id, rid, JSON.stringify(det)); }catch(e){ delete xm[rid]; if(d.onerror) d.onerror({error:String(e)}); }
  return {abort:function(){ delete xm[rid]; }};
}
function addStyle(css){ var s=document.createElement('style'); s.textContent=css; (document.head||document.documentElement).appendChild(s); return s; }
function log(){ console.log.apply(console, arguments); }
function openTab(u){ try{ N.openTab(S.token, new URL(String(u), location.href).href); }catch(e){} }
function noop(){}
function clip(t){ try{ navigator.clipboard.writeText(String(t)); }catch(e){} }
var GMobj = {
  getValue:function(k,d){ return Promise.resolve(jget(k,d)); },
  setValue:function(k,v){ jset(k,v); return Promise.resolve(); },
  deleteValue:function(k){ jdel(k); return Promise.resolve(); },
  listValues:function(){ return Promise.resolve(jlist()); },
  xmlHttpRequest:xhr, openInTab:openTab, addStyle:function(c){ return Promise.resolve(addStyle(c)); },
  log:log, registerMenuCommand:noop, setClipboard:clip, info:S.info
};
function start(){
  try{
    (function(GM_getValue,GM_setValue,GM_deleteValue,GM_listValues,GM_addStyle,GM_log,GM_xmlhttpRequest,GM_openInTab,GM_registerMenuCommand,GM_setClipboard,GM_info,GM,unsafeWindow){
@@CODE@@
    }).call(window,jget,jset,jdel,jlist,addStyle,log,xhr,openTab,noop,clip,S.info,GMobj,window);
  }catch(e){ console.error('[Narra userscript] '+S.name, e); }
}
if(S.runAt==='document-start'){ start(); }
else if(S.runAt==='document-end'){ if(document.readyState==='loading') document.addEventListener('DOMContentLoaded', start, {once:true}); else start(); }
else { if(document.readyState==='complete') setTimeout(start,0); else window.addEventListener('load', function(){ setTimeout(start,0); }, {once:true}); }
}catch(e){ console.error(e); }
})();
"""

    fun wrapper(s: UserScript): String {
        val info = JSONObject().put("scriptHandler", "Narra Browser").put("version", "1.0")
            .put("script", JSONObject().put("name", s.name).put("version", s.version))
        val cfg = JSONObject()
        cfg.put("id", s.id).put("name", s.name).put("token", token)
        cfg.put("matches", JSONArray(s.matches)).put("excludes", JSONArray(s.excludes))
        cfg.put("runAt", s.runAt).put("noframes", s.noframes).put("info", info)
        return TEMPLATE.replace("@@CFG@@", cfg.toString()).replace("@@CODE@@", s.code + "\n")
    }

    /** ページを開いたときに、いつも差し込む小さなスクリプト(Global Privacy Control の送信) */
    const val PRIVACY_JS = "try{Object.defineProperty(navigator,'globalPrivacyControl',{get:function(){return true;},configurable:true});}catch(e){}"
}
