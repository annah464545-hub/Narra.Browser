package com.narra.browser

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.net.Uri
import android.os.Environment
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

    /** 項目の先頭に赤い「-」を付け、折り返した行は字下げする */
    private class DashSpan(private val unit: Int) : LeadingMarginSpan {
        override fun getLeadingMargin(first: Boolean) = unit * 18
        override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
                                       text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?) {
            if ((text as Spanned).getSpanStart(this) != start) return
            val color = p.color
            val style = p.style
            p.color = Color.RED
            p.style = Paint.Style.FILL
            val y = baseline + p.ascent() * 0.4f
            val a = x.toFloat()
            val b = a + dir * unit * 10
            c.drawRect(minOf(a, b), y - unit * 1.5f, maxOf(a, b), y + unit * 1.5f, p)
            p.color = color
            p.style = style
        }
    }

    /** ファイル名は太字、日時と保存先は小さい灰色の文字にする */
    private fun entry(act: Activity, name: String, info: String): CharSequence {
        val s = SpannableString(name + "\n" + info)
        val flag = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        s.setSpan(DashSpan(act.dp(1)), 0, s.length, flag)
        s.setSpan(StyleSpan(Typeface.BOLD), 0, name.length, flag)
        s.setSpan(RelativeSizeSpan(0.8f), name.length + 1, s.length, flag)
        s.setSpan(ForegroundColorSpan(Ui.SUB), name.length + 1, s.length, flag)
        return s
    }

    fun show(act: Activity) {
        val list = load(act)
        val items = (0 until list.length()).map { list.getJSONObject(it) }
        val date = SimpleDateFormat("M/d HH:mm", Locale.JAPAN)
        val b = AlertDialog.Builder(act).setTitle("ダウンロード履歴").setNegativeButton("閉じる", null)
        if (items.isEmpty()) b.setMessage("まだ履歴がありません。")
        else {
            b.setItems(items.map {
                entry(act, it.getString("name"), date.format(Date(it.getLong("time"))) + " ・" +
                    folderName(it.getString("tree")) + status(act, it.getLong("id")))
            }.toTypedArray()) { _, i -> openFolder(act, items[i].getString("tree")) }
            // 消すのは履歴だけで、ファイルは残る
            b.setNeutralButton("履歴を消去") { _, _ -> prefs(act).edit().remove(KEY).apply() }
        }
        val dialog = b.show()
        // 項目の境目が分かるように区切り線を入れる
        dialog.listView?.let {
            it.divider = ColorDrawable(0x44FFFFFF)
            it.dividerHeight = act.dp(1)
        }
    }

    /** 端末内のフォルダなら実際の場所を返す(クラウドなどは null) */
    private fun folderPath(tree: String): String? {
        if (tree.isEmpty())
            return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
        val uri = Uri.parse(tree)
        if (uri.authority != "com.android.externalstorage.documents") return null
        val id = DocumentsContract.getTreeDocumentId(uri)
        val volume = id.substringBefore(':')
        val root = if (volume == "primary") Environment.getExternalStorageDirectory().absolutePath else "/storage/$volume"
        val rest = id.substringAfter(':', "")
        return if (rest.isEmpty()) root else "$root/$rest"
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

        // Narra.Files には、開くフォルダの実際の場所を "open_dir" で渡す
        val path = folderPath(tree)
        // 入っていない場合は、何も表示せずに端末のファイルアプリで開く
        val installed = act.packageManager.getLaunchIntentForPackage("com.narra.files") != null
        if (path != null && installed) {
            // Android 13 以降は、相手の intent-filter に合わない呼び出しが届かないため、MAIN と LAUNCHER を付ける
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName("com.narra.files", "com.narra.files.MainActivity")
                .putExtra("open_dir", path)
                // 起動中の Narra.Files にも指定が届くように、上に開いた画面は閉じて一覧へ戻す
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val result = runCatching { act.startActivity(i) }
            if (result.isSuccess) { act.toast("Narra.Files で開きます: $path"); return }
            // 原因が分かるように、失敗は画面に出す
            act.toast("Narra.Files を呼び出せません: " + result.exceptionOrNull()?.javaClass?.simpleName)
        }
        if (view(null, DocumentsContract.Document.MIME_TYPE_DIR)) return
        runCatching { act.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
            .onFailure { act.toast("フォルダを開けませんでした: " + folderName(tree)) }
    }
}
