package com.narra.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections

/**
 * サイトのマーク(アイコン)。ページを開いた時に受け取ったものをサイトごとに保存する。
 * まだ無いサイトは、そのサイト自身の favicon を取りに行く(外部のアイコン配信サービスは使わない)。
 */
object Favicons {
    private val main = Handler(Looper.getMainLooper())
    private val tried = Collections.synchronizedSet(HashSet<String>())

    private fun host(url: String): String? =
        runCatching { URL(url).host.lowercase() }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun file(context: Context, host: String) =
        File(File(context.filesDir, "favicons"), host.replace(Regex("[^a-z0-9.-]"), "_") + ".png")

    fun save(context: Context, url: String, icon: Bitmap) {
        val h = host(url) ?: return
        val f = file(context, h)
        runCatching {
            f.parentFile?.mkdirs()
            // 小さいアイコンで、大きいアイコンを上書きしない
            val old = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (f.exists()) BitmapFactory.decodeFile(f.path, old)
            if (f.exists() && old.outWidth > icon.width) return
            f.outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    fun into(view: ImageView, url: String) {
        val h = host(url)
        view.tag = h
        val context = view.context.applicationContext
        val saved = h?.let { file(context, it) }?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        if (saved != null) { view.setImageBitmap(saved); return }
        view.setImageBitmap(letter(h))
        if (h == null || !url.startsWith("http") || !tried.add(h)) return
        Thread {
            val base = url.substringBefore("://") + "://" + h
            val icon = fetch("$base/apple-touch-icon.png") ?: fetch("$base/favicon.ico") ?: return@Thread
            save(context, url, icon)
            main.post { if (view.tag == h) view.setImageBitmap(icon) }
        }.start()
    }

    private fun fetch(address: String): Bitmap? = try {
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 6000
        try {
            if (c.responseCode != 200) null else {
                val bytes = c.inputStream.use { it.readBytes() }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } finally { c.disconnect() }
    } catch (_: Exception) { null }

    /** アイコンが無い時は、サイト名の頭文字を丸の中に描く */
    private fun letter(host: String?): Bitmap {
        val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF5F6368.toInt()
        canvas.drawCircle(48f, 48f, 46f, p)
        p.color = 0xFFFFFFFF.toInt()
        p.textSize = 52f
        p.textAlign = Paint.Align.CENTER
        val c = (host?.removePrefix("www.")?.firstOrNull() ?: '・').uppercase()
        canvas.drawText(c, 48f, 48f - (p.ascent() + p.descent()) / 2, p)
        return b
    }
}
