package com.narra.browser

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** スイッチの項目は押しても閉じないメニューを出す。他の項目は、閉じてから実行する */
fun showSwitchMenu(ctx: Context, items: List<Pair<String, () -> Unit>>, toggles: Map<String, () -> Boolean>) {
    val rows = MenuRows(ctx, items.map { it.first }, toggles)
    val dialog = android.app.AlertDialog.Builder(ctx).setAdapter(rows, null).setNegativeButton("閉じる", null).show()
    // 標準の動き(押すと閉じる)を差し替える
    dialog.listView.setOnItemClickListener { _, _, i, _ ->
        if (items[i].first !in toggles) dialog.dismiss()
        items[i].second()
        rows.notifyDataSetChanged()
    }
    // 確認の画面を閉じて戻ってきた時も、スイッチの状態を合わせる
    dialog.listView.viewTreeObserver.addOnWindowFocusChangeListener { rows.notifyDataSetChanged() }
}

/** メニューの行。toggles に入っている項目は、右側にスイッチを出す */
class MenuRows(ctx: Context, private val labels: List<String>, private val toggles: Map<String, () -> Boolean>) :
    ArrayAdapter<String>(ctx, android.R.layout.simple_list_item_1, labels) {
    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val c = parent.context
        val label = labels[position]
        return LinearLayout(c).apply {
            gravity = android.view.Gravity.TOP
            minimumHeight = c.dp(48)
            setPadding(c.dp(24), c.dp(8), c.dp(20), c.dp(8))
            val name = TextView(c).apply { text = label; textSize = 16f; setTextColor(Ui.TEXT) }
            // 1行目が高さ32dpの中央に来るようにして、スイッチを1行目の横にそろえる
            val pad = maxOf(0, (c.dp(32) - name.lineHeight) / 2)
            name.setPadding(0, pad, 0, pad)
            addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            toggles[label]?.let { state ->
                // 行全体で切り替えるので、スイッチ自体は押せないようにする
                addView(Switch(c).apply {
                    isChecked = state(); isClickable = false; isFocusable = false
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }, LinearLayout.LayoutParams(-2, c.dp(32)))
            }
        }
    }
}
