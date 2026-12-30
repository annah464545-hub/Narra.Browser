package com.narra.browser

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** ダウンロードの履歴。タップで保存先のフォルダを開く */
object DownloadHistory {
    private const val KEY = "dl_history"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("narra", Context.MODE_PRIVATE)
    private fun load(ctx: Context) = runCatching { JSONArray(prefs(ctx).getString(KEY, "[]")) }.getOrDefault(JSONArray())

    /** tree が null なら標準の Download。id は DownloadManager に頼んだ場合の番号 */
    @Synchronized
    fun add(ctx: Context, name: String, tree: Uri?, id: Long = -1) {
        val list = JSONArray().put(JSONObject().put("name", name).put("tree", tree?.toString() ?: "")
            .put("id", id).put("time", System.currentTimeMillis()))
        val old = load(ctx)
        for (i in 0 until minOf(old.length(), 199)) list.put(old.get(i))
        prefs(ctx).edit().putString(KEY, list.toString()).apply()
    }

    private fun folderName(tree: String): String =
        if (tree.isEmpty()) "Download"
        else DocumentsContract.getTreeDocumentId(Uri.parse(tree)).substringAfter(':').ifEmpty { "内部ストレージ" }

    private fun status(ctx: Context, id: Long): String {
        if (id < 0) return ""
        val dm = ctx.getSystemService(DownloadManager::class.java)
        dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
            if (c.moveToFirst()) return when (c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                DownloadManager.STATUS_SUCCESSFUL -> ""
                DownloadManager.STATUS_FAILED -> " ・失敗"
                DownloadManager.STATUS_RUNNING -> " ・ダウンロード中"
                else -> " ・待機中"
            }
        }
        return ""
    }

    fun show(act: Activity) {
        val list = load(act)
        val items = (0 until list.length()).map { list.getJSONObject(it) }
        val date = SimpleDateFormat("M/d HH:mm", Locale.JAPAN)
        val b = AlertDialog.Builder(act).setTitle("ダウンロード履歴").setNegativeButton("閉じる", null)
        if (items.isEmpty()) b.setMessage("まだ履歴がありません。")
        else {
            b.setItems(items.map {
                it.getString("name") + "\n" + date.format(Date(it.getLong("time"))) + " ・" +
                    folderName(it.getString("tree")) + status(act, it.getLong("id"))
            }.toTypedArray()) { _, i -> openFolder(act, items[i].getString("tree")) }
            // 消すのは履歴だけで、ファイルは残る
            b.setNeutralButton("履歴を消去") { _, _ -> prefs(act).edit().remove(KEY).apply() }
        }
        b.show()
    }

    /** 名前が Narra.Files のアプリを探す */
    private fun narraFiles(ctx: Context): String? {
        val pm = ctx.packageManager
        val launchers = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launchers, 0).firstOrNull {
            it.loadLabel(pm).toString().replace(Regex("[ ._]"), "").equals("narrafiles", true)
        }?.activityInfo?.packageName
    }

    private fun openFolder(act: Activity, tree: String) {
        val uri = if (tree.isEmpty())
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")
        else Uri.parse(tree).let { DocumentsContract.buildDocumentUriUsingTree(it, DocumentsContract.getTreeDocumentId(it)) }
        fun view(pkg: String?, type: String): Boolean = runCatching {
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (tree.isNotEmpty()) i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (pkg != null) i.setPackage(pkg)
            act.startActivity(i)
        }.isSuccess

        val files = narraFiles(act)
        if (files != null) {
            if (view(files, DocumentsContract.Document.MIME_TYPE_DIR) || view(files, "resource/folder")) return
            // フォルダの指定を受け付けない場合は、Narra.Files を開いて場所を知らせる
            val launch = act.packageManager.getLaunchIntentForPackage(files)
            if (launch != null && runCatching { act.startActivity(launch) }.isSuccess) {
                act.toast("保存先: " + folderName(tree))
                return
            }
        }
        if (view(null, DocumentsContract.Document.MIME_TYPE_DIR)) return
        runCatching { act.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
            .onFailure { act.toast("フォルダを開けませんでした: " + folderName(tree)) }
    }
}
