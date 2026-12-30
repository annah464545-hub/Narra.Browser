package com.narra.browser

import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import java.io.IOException
import java.io.OutputStream

/** 保存名と保存先。保存先の tree が null のときは、標準の Download フォルダ */
object SaveTarget {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("narra", Context.MODE_PRIVATE)

    fun clean(name: String) = name.replace(Regex("[\\\\/:*?\"<>|\\n]"), "_").trim().trimStart('.').take(80).ifBlank { "media" }

    /** 前回選んだフォルダ(書き込めなくなっていたら標準に戻す) */
    private fun savedTree(ctx: Context): Uri? {
        val s = prefs(ctx).getString("dl_tree", null) ?: return null
        return ctx.contentResolver.persistedUriPermissions.firstOrNull { it.isWritePermission && it.uri.toString() == s }?.uri
    }

    private fun label(tree: Uri?): String =
        if (tree == null) "Download(標準)"
        else DocumentsContract.getTreeDocumentId(tree).replace("primary:", "内部ストレージ/")

    fun ask(act: ComponentActivity, defaultName: String, ext: String, onSave: (String, Uri?) -> Unit) {
        var tree = savedTree(act)
        val name = EditText(act).apply { setText(clean(defaultName)); setSingleLine() }
        val folder = TextView(act).apply { text = "保存先: " + label(tree) }
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(act.dp(24), act.dp(8), act.dp(24), 0)
            addView(TextView(act).apply { text = "ファイル名(.$ext は自動で付きます)" })
            addView(name)
            addView(folder)
        }
        val dialog = AlertDialog.Builder(act).setTitle("保存").setView(box)
            .setPositiveButton("保存") { _, _ ->
                prefs(act).edit().putString("dl_tree", tree?.toString()).apply()
                onSave(clean(name.text.toString()) + "." + ext, tree)
            }
            .setNegativeButton("キャンセル", null)
            .setNeutralButton("保存先を変更", null)
            .show()
        // このボタンでは画面を閉じない
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            AlertDialog.Builder(act).setItems(arrayOf("Download(標準)", "別のフォルダを選ぶ")) { _, i ->
                if (i == 0) { tree = null; folder.text = "保存先: " + label(null) }
                else {
                    var launcher: ActivityResultLauncher<Uri?>? = null
                    launcher = act.activityResultRegistry.register("dl_tree", ActivityResultContracts.OpenDocumentTree()) { uri ->
                        if (uri != null) {
                            act.contentResolver.takePersistableUriPermission(uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                            tree = uri
                            folder.text = "保存先: " + label(uri)
                        }
                        launcher?.unregister()
                    }
                    try { launcher?.launch(null) } catch (_: Exception) { act.toast("フォルダを選べません") }
                }
            }.show()
        }
    }

    /** ファイルを作って write に書かせる。失敗したら消す */
    fun write(ctx: Context, tree: Uri?, name: String, mime: String, write: (OutputStream) -> Unit) {
        val cr = ctx.contentResolver
        val item = (if (tree == null) {
            cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            })
        } else {
            // 拡張子と合わない種類を渡すと名前が変わるので、拡張子から決める
            val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.'))
                ?: "application/octet-stream"
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            DocumentsContract.createDocument(cr, parent, type, name)
        }) ?: throw IOException("保存先にファイルを作れません")
        try {
            (cr.openOutputStream(item) ?: throw IOException("ファイルを開けません")).use(write)
            if (tree == null) cr.update(item, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            DownloadHistory.add(ctx, name, tree)
        } catch (e: Exception) {
            runCatching { if (tree == null) cr.delete(item, null, null) else DocumentsContract.deleteDocument(cr, item) }
            throw e
        }
    }
}
