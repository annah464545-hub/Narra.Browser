package com.narra.browser

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** メニューの行。toggles に入っている項目は、右側にスイッチを出す */
class MenuRows(ctx: Context, private val labels: List<String>, private val toggles: Map<String, Boolean>) :
    ArrayAdapter<String>(ctx, android.R.layout.simple_list_item_1, labels) {
    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val c = parent.context
        val label = labels[position]
        return LinearLayout(c).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = c.dp(48)
            setPadding(c.dp(24), c.dp(8), c.dp(20), c.dp(8))
            addView(TextView(c).apply { text = label; textSize = 16f }, LinearLayout.LayoutParams(0, -2, 1f))
            toggles[label]?.let { on ->
                // 行全体で切り替えるので、スイッチ自体は押せないようにする
                addView(Switch(c).apply { isChecked = on; isClickable = false; isFocusable = false })
            }
        }
    }
}
