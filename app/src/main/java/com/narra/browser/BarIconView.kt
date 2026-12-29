package com.narra.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.view.View

/** 下のバーの画像アイコン。active = false のときはグレーにする */
class BarIconView(ctx: Context, res: Int, label: String) : View(ctx) {
    private val bitmap = (ctx.getDrawable(res) as BitmapDrawable).bitmap
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = Rect()
    var active = true
        set(v) { field = v; invalidate() }

    init { isClickable = true; contentDescription = label }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = (minOf(width, height) * 0.44f).toInt()
        box.set((width - size) / 2, (height - size) / 2, (width + size) / 2, (height + size) / 2)
        paint.colorFilter = PorterDuffColorFilter(if (active) Color.WHITE else Color.rgb(117, 117, 117), PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(bitmap, null, box, paint)
    }
}
