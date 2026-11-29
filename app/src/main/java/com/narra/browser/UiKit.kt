package com.narra.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

object Ui {
    const val BAR = 0xFF202124.toInt()
    const val FIELD = 0xFF35363A.toInt()
    const val TEXT = 0xFFFFFFFF.toInt()
    const val SUB = 0xFFAAAAAA.toInt()
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.toast(msg: String) { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }

fun Context.roundedBg(color: Int, radiusDp: Int): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadius = dp(radiusDp).toFloat() }

/** 文字だけのボタン(押したときの波紋つき) */
fun Context.flatButton(label: String, onClick: () -> Unit): TextView {
    val tv = TextView(this)
    tv.text = label
    tv.setTextColor(Ui.TEXT)
    tv.textSize = 13f
    tv.gravity = Gravity.CENTER
    tv.setPadding(dp(6), dp(12), dp(6), dp(12))
    val out = TypedValue()
    theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)
    tv.setBackgroundResource(out.resourceId)
    tv.isClickable = true
    tv.setOnClickListener { onClick() }
    return tv
}

/** 1行入力のダイアログ */
fun Activity.promptText(title: String, initial: String, hint: String, multiline: Boolean, onOk: (String) -> Unit) {
    val et = EditText(this)
    et.setText(initial)
    et.hint = hint
    if (multiline) {
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        et.minLines = 6
        et.gravity = Gravity.TOP
    } else {
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        et.setSingleLine(true)
    }
    val box = LinearLayout(this)
    box.setPadding(dp(20), dp(8), dp(20), 0)
    box.addView(et, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    AlertDialog.Builder(this).setTitle(title).setView(box)
        .setPositiveButton("OK") { _, _ -> onOk(et.text.toString()) }
        .setNegativeButton("キャンセル", null).show()
}

/** ユーザースクリプトの追加(確認ダイアログつき) */
object UserScriptUi {
    fun installFromUrl(activity: Activity, url: String, onDone: () -> Unit = {}) {
        activity.toast("スクリプトを取得しています…")
        Thread {
            try {
                val code = Http.getText(url, 3_000_000)
                activity.runOnUiThread { confirm(activity, code, url, onDone) }
            } catch (e: Exception) {
                activity.runOnUiThread { activity.toast("取得できませんでした: " + (e.message ?: "")) }
            }
        }.start()
    }

    fun confirm(activity: Activity, code: String, sourceUrl: String?, onDone: () -> Unit = {}) {
        val s = UserScripts.parse(code, sourceUrl)
        if (s == null) {
            activity.toast("ユーザースクリプトとして読めません(==UserScript== のブロックがありません)")
            return
        }
        val exist = UserScripts.existingIdFor(s.name) != null
        val msg = StringBuilder()
        msg.append(s.name)
        if (s.version.isNotEmpty()) msg.append("  v").append(s.version)
        msg.append("\n\n対象: ").append(s.matchLabels.take(5).joinToString("\n      "))
        if (s.matchLabels.size > 5) msg.append("\n      ほか ").append(s.matchLabels.size - 5).append(" 件")
        if (s.grants.isNotEmpty() && s.grants[0] != "none") msg.append("\n\n使う機能: ").append(s.grants.joinToString(", "))
        msg.append("\n\nユーザースクリプトは、開いたページの内容を読み書きできます。信頼できるものだけ入れてください。")
        if (exist) msg.append("\n\n※同じ名前のスクリプトを上書きします")
        AlertDialog.Builder(activity)
            .setTitle(if (exist) "スクリプトを更新" else "スクリプトを追加")
            .setMessage(msg.toString())
            .setPositiveButton(if (exist) "更新" else "追加") { _, _ ->
                UserScripts.install(s)
                activity.toast("追加しました: " + s.name)
                onDone()
            }
            .setNegativeButton("キャンセル", null).show()
    }
}
