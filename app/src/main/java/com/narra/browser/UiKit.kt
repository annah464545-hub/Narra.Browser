package com.narra.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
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

/**
 * 1つ選ぶダイアログ。「名前: 説明」の形の項目は、太字の名前と小さい説明に分け、
 * 丸印は名前の行の横にそろえる
 */
fun Activity.chooseOne(title: String, labels: Array<String>, selected: Int, onPick: (Int) -> Unit) {
    val note = title.indexOf("(変更後")
    val b = AlertDialog.Builder(this).setTitle(if (note < 0) title else title.substring(0, note))
        .setNegativeButton("キャンセル", null)
    val ctx = b.context
    val list = LinearLayout(ctx)
    list.orientation = LinearLayout.VERTICAL
    list.setPadding(dp(16), dp(4), dp(20), dp(4))
    if (note >= 0) {
        val n = TextView(ctx)
        n.text = title.substring(note).removeSurrounding("(", ")")
        n.textSize = 12f
        n.setTextColor(Ui.SUB)
        n.setPadding(dp(8), 0, 0, dp(4))
        list.addView(n)
    }
    var dialog: AlertDialog? = null
    val out = TypedValue()
    ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)
    labels.forEachIndexed { i, label ->
        val row = LinearLayout(ctx)
        row.gravity = Gravity.TOP
        row.setPadding(0, dp(10), 0, dp(10))
        row.setBackgroundResource(out.resourceId)
        val radio = RadioButton(ctx)
        radio.isChecked = i == selected
        radio.isClickable = false
        radio.isFocusable = false
        row.addView(radio, LinearLayout.LayoutParams(dp(40), dp(32)))
        val texts = LinearLayout(ctx)
        texts.orientation = LinearLayout.VERTICAL
        val name = TextView(ctx)
        name.text = label.substringBefore(": ")
        name.textSize = 16f
        name.setTextColor(Ui.TEXT)
        name.setTypeface(null, Typeface.BOLD)
        name.setPadding(0, dp(5), 0, 0)
        texts.addView(name)
        val desc = label.substringAfter(": ", "")
        if (desc.isNotEmpty()) {
            val sub = TextView(ctx)
            sub.text = desc
            sub.textSize = 13f
            sub.setTextColor(Ui.SUB)
            sub.setPadding(0, dp(2), 0, 0)
            texts.addView(sub)
        }
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.contentDescription = label + if (i == selected) " (選択中)" else ""
        row.setOnClickListener { dialog?.dismiss(); onPick(i) }
        list.addView(row)
    }
    val scroll = ScrollView(ctx)
    scroll.addView(list)
    dialog = b.setView(scroll).show()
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
