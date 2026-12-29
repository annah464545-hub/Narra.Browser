package com.narra.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.view.View

/** 下のバーの画像アイコン。active = false のときは暗くする */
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
        // 画像は白。ON はそのまま、OFF は薄くして暗く見せる
        paint.alpha = if (active) 255 else 55
        canvas.drawBitmap(bitmap, null, box, paint)
    }
}
