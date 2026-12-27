package com.narra.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class UserScriptsActivity : Activity() {
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Ui.BAR)
        val title = TextView(this)
        title.text = "アドオン(ユーザースクリプト)"
        // 題名を続けて5回タップすると、メニューの隠し項目の表示/非表示が切り替わる
        var taps = 0
        var lastTap = 0L
        title.setOnClickListener {
            val now = android.os.SystemClock.elapsedRealtime()
            taps = if (now - lastTap < 1500) taps + 1 else 1
            lastTap = now
            if (taps >= 5) {
                taps = 0
                val sp = getSharedPreferences("narra", MODE_PRIVATE)
                val show = !sp.getBoolean("show_hidden_menu", false)
                sp.edit().putBoolean("show_hidden_menu", show).apply()
                val message = when {
                    show -> "テストモードと診断の項目を表示します"
                    sp.getBoolean("android_auto_test", false) -> "項目を隠しました(テストモードは ON のままです)"
                    else -> "テストモードと診断の項目を隠しました"
                }
                android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
            }
        }
        title.textSize = 20f
        title.setTextColor(Ui.TEXT)
        title.setPadding(dp(20), dp(16), dp(20), dp(4))
        root.addView(title)
        val note = TextView(this)
        note.text = "Tampermonkey 形式の .user.js を使えます。ブラウザで .user.js のリンクを開くと、追加の確認が出ます。Chrome 拡張機能(CRX)は使えません。"
        note.textSize = 12f
        note.setTextColor(Ui.SUB)
        note.setPadding(dp(20), 0, dp(20), dp(8))
        root.addView(note)

        val buttons = LinearLayout(this)
        buttons.orientation = LinearLayout.HORIZONTAL
        val b1 = flatButton("URLから追加") { promptText("スクリプトの URL", "", "https://…/xxx.user.js", false) { u -> UserScriptUi.installFromUrl(this, u.trim()) { refresh() } } }
        val b2 = flatButton("貼り付けて追加") { promptText("スクリプトのコード", "", "// ==UserScript== …", true) { c -> UserScriptUi.confirm(this, c, null) { refresh() } } }
        val b3 = flatButton("ファイルから追加") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            @Suppress("DEPRECATION")
            startActivityForResult(i, 1)
        }
        for (b in listOf(b1, b2, b3)) buttons.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(buttons)

        val sv = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        sv.addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
        refresh()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1 && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            try {
                val code = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                UserScriptUi.confirm(this, code, null) { refresh() }
            } catch (e: Exception) {
                toast("読み込めませんでした")
            }
        }
    }

    private fun refresh() {
        list.removeAllViews()
        val scripts = UserScripts.all()
        if (scripts.isEmpty()) {
            val tv = TextView(this)
            tv.text = "まだ追加されていません"
            tv.setTextColor(Ui.SUB)
            tv.gravity = Gravity.CENTER
            tv.setPadding(dp(20), dp(40), dp(20), dp(40))
            list.addView(tv)
            return
        }
        for (s in scripts) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(20), dp(10), dp(12), dp(10))
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            val t = TextView(this)
            t.text = s.name + (if (s.version.isNotEmpty()) "  v" + s.version else "")
            t.setTextColor(Ui.TEXT)
            t.textSize = 16f
            val d = TextView(this)
            d.text = "対象: " + s.matchLabels.take(2).joinToString(", ") + (if (s.matchLabels.size > 2) " ほか" else "")
            d.setTextColor(Ui.SUB)
            d.textSize = 12f
            d.maxLines = 2
            col.addView(t); col.addView(d)
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val sw = Switch(this)
            sw.isChecked = s.enabled
            sw.setOnCheckedChangeListener { _, v -> UserScripts.setEnabled(s.id, v) }
            row.addView(sw)
            val del = flatButton("削除") {
                AlertDialog.Builder(this).setMessage("「" + s.name + "」を削除しますか?")
                    .setPositiveButton("削除") { _, _ -> UserScripts.remove(s.id); refresh() }
                    .setNegativeButton("キャンセル", null).show()
            }
            row.addView(del)
            list.addView(row)
        }
    }
}
