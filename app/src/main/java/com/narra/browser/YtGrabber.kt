package com.narra.browser

import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.activity.ComponentActivity
import android.widget.Toast
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer

/** YouTube の保存。配信 URL の取得は、内蔵プレイヤーと同じ YtNative.resolve を使う */
object YtGrabber {
    private const val CHUNK = 4L * 1024 * 1024
    @Volatile private var busy = false
    @Volatile private var cancelled = false

    fun cancel() { cancelled = true }

    private fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    fun show(act: ComponentActivity, videoId: String) {
        if (busy) {
            AlertDialog.Builder(act).setMessage("YouTube の動画を保存中です")
                .setPositiveButton("閉じる", null)
                .setNegativeButton("保存を中止") { _, _ -> cancelled = true }.show()
            return
        }
        toast(act, "動画情報を取得しています…")
        Thread {
            val result = runCatching { YtNative.resolve(videoId) }
            act.runOnUiThread {
                if (act.isFinishing) return@runOnUiThread
                val r = result.getOrNull()
                if (r == null) { toast(act, "取得できませんでした: " + result.exceptionOrNull()?.message); return@runOnUiThread }
                if (r.live) { toast(act, "ライブ配信は保存できません"); return@runOnUiThread }
                val choices = choicesOf(r)
                val audio = r.audioUrl
                if (choices.isEmpty()) { toast(act, "保存できる形式がありません"); return@runOnUiThread }
                AlertDialog.Builder(act).setTitle(r.title)
                    .setItems(choices.map { it.first }.toTypedArray()) { _, i ->
                        val (label, urls) = choices[i]
                        val audioOnly = urls.size == 1 && urls[0] == audio
                        val q = Regex("\\d+p").find(label)?.value?.let { "_$it" } ?: ""
                        SaveTarget.ask(act, r.title.take(60) + q, if (audioOnly) "m4a" else "mp4") { name, tree ->
                            start(act, videoId, label, name, urls, audioOnly, tree)
                        }
                    }
                    .setNegativeButton("閉じる", null).show()
            }
        }.start()
    }

    /** 表示名と、取得する URL の組(2本なら映像と音声を結合する) */
    private fun choicesOf(r: YtNative.Resolved): List<Pair<String, List<String>>> {
        val choices = ArrayList<Pair<String, List<String>>>()
        val audio = r.audioUrl
        if (audio != null) {
            for (v in r.videoOpts) choices.add("動画 ${v.height}p (mp4)" to listOf(v.url, audio))
            choices.add("音声のみ (m4a)" to listOf(audio))
        }
        r.muxedUrl?.let { choices.add("動画 一体型・低画質 (mp4)" to listOf(it)) }
        return choices
    }

    private fun start(act: Activity, videoId: String, label: String, name: String, first: List<String>, audioOnly: Boolean, tree: Uri?) {
        if (busy) return
        val ctx = act.applicationContext
        busy = true
        cancelled = false
        DownloadService.begin(act.applicationContext)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("media_dl", "ダウンロード", NotificationManager.IMPORTANCE_LOW))
        fun notice(text: String, done: Boolean) {
            nm.notify(7302, Notification.Builder(ctx, "media_dl")
                .setSmallIcon(if (done) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_sys_download)
                .setContentTitle(name).setContentText(text).setOngoing(!done).setOnlyAlertOnce(true).build())
        }
        toast(act, if (MediaGrabber.blockedByMetered(ctx)) "Wi-Fi 接続後に保存します。画面を閉じても続けます" else "保存を開始しました。終わるまで画面を閉じても続けます")
        Thread {
            val temps = ArrayList<File>()
            var stage = "取得"
            val message = try {
                var urls = first
                for (i in first.indices) {
                    val f = File.createTempFile("ytdl", ".part", ctx.cacheDir)
                    temps.add(f)
                    // 取得先の URL は接続ごとに違うので、待った後は取り直す
                    val source = { renew: Boolean ->
                        if (renew) urls = choicesOf(YtNative.resolve(videoId)).firstOrNull { it.first == label }?.second
                            ?: throw IOException("同じ画質が見つかりません")
                        urls[i]
                    }
                    fetch(ctx, source, f, { notice("Wi-Fi 接続待ち", false) }) { notice("取得中 ${i + 1}/${first.size}: $it%", false) }
                }
                stage = "変換"
                notice("変換中", false)
                val out = File.createTempFile("ytdl", ".out", ctx.cacheDir)
                val inputs = temps.toList()
                temps.add(out)
                mux(inputs, out)
                SaveTarget.write(ctx, tree, name, if (audioOnly) "audio/mp4" else "video/mp4") { o ->
                    out.inputStream().use { it.copyTo(o) }
                }
                "保存しました"
            } catch (e: Exception) {
                "保存できませんでした($stage): " + (e.message ?: e.javaClass.simpleName)
            } finally {
                temps.forEach { it.delete() }
            }
            notice(message, true)
            busy = false
            DownloadService.end()
            act.runOnUiThread { toast(ctx, message) }
        }.start()
    }

    /** 速度を絞られないように、区切って取る */
    private fun fetch(ctx: Context, link: (Boolean) -> String, dest: File, waiting: () -> Unit, progress: (Long) -> Unit) {
        dest.outputStream().use { o ->
            var pos = 0L
            var url = link(false)
            var renew = false
            // 全体の大きさは、プレイヤーと同じく URL の clen か #cl= から読む
            var total = Uri.parse(url).let { u ->
                u.getQueryParameter("clen")?.toLongOrNull() ?: u.fragment?.removePrefix("cl=")?.toLongOrNull()
            } ?: Long.MAX_VALUE
            var rn = 0
            var shown = -5L
            var fails = 0
            while (pos < total) {
                if (cancelled) throw IOException("中止しました")
                if (MediaGrabber.await(ctx, { cancelled }, waiting)) renew = true
                try {
                    if (renew) { url = link(true); renew = false }
                    val source = Uri.parse(url)
                    val clean = url.substringBefore('#')
                    // 内蔵プレイヤーと同じ要求の形: POST(本文 0x78 0x00)と要求番号 rn
                    val playback = source.path?.startsWith("/videoplayback") == true
                    val c = URL(if (playback) "$clean&rn=${rn++}" else clean).openConnection() as HttpURLConnection
                    c.connectTimeout = 20000
                    c.readTimeout = 30000
                    c.setRequestProperty("User-Agent", YtNative.USER_AGENT)
                    c.setRequestProperty("Range", "bytes=$pos-${pos + CHUNK - 1}")
                    c.setRequestProperty("TE", "trailers")
                    c.setRequestProperty("Accept-Encoding", "identity")
                    if (playback) {
                        c.requestMethod = "POST"
                        c.doOutput = true
                        c.outputStream.use { it.write(byteArrayOf(0x78, 0)) }
                    }
                    val code = c.responseCode
                    if (code != 206 && !(code == 200 && pos == 0L)) { c.disconnect(); throw IOException("HTTP $code") }
                    if (total == Long.MAX_VALUE) {
                        total = c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()
                            ?: c.contentLengthLong.takeIf { code == 200 && it > 0 }
                            ?: throw IOException("大きさが分かりません")
                    }
                    val bytes = c.inputStream.use { it.readBytes() }
                    if (bytes.isEmpty()) throw IOException("データがありません")
                    o.write(bytes)
                    pos += bytes.size
                    fails = 0
                    val pct = pos * 100 / total
                    if (pct >= shown + 5) { shown = pct; progress(pct) }
                } catch (e: Exception) {
                    if (cancelled) throw e
                    if (MediaGrabber.blockedByMetered(ctx)) continue
                    if (++fails >= 3) throw e
                    Thread.sleep(1000L * fails)
                }
            }
        }
    }

    /** 再エンコードせずに、1本の mp4 にまとめる(時刻の早い方から順に書く) */
    fun mux(inputs: List<File>, out: File, stop: () -> Boolean = { cancelled }, fromZero: Boolean = false) {
        val extractors = ArrayList<MediaExtractor>()
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val starts = LongArray(inputs.size)
            val tracks = inputs.map { f ->
                val x = MediaExtractor()
                extractors.add(x)
                x.setDataSource(f.path)
                if (x.trackCount == 0) throw IOException("データを読めません")
                x.selectTrack(0)
                if (fromZero) starts[extractors.size - 1] = x.sampleTime
                muxer.addTrack(x.getTrackFormat(0))
            }
            muxer.start()
            val buf = ByteBuffer.allocate(8 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                if (stop()) throw IOException("中止しました")
                val i = extractors.indices.filter { extractors[it].sampleTrackIndex >= 0 }
                    .minByOrNull { extractors[it].sampleTime - starts[it] } ?: break
                val x = extractors[i]
                val size = x.readSampleData(buf, 0)
                if (size < 0) break
                val flags = if (x.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                info.set(0, size, (x.sampleTime - starts[i]).coerceAtLeast(0), flags)
                muxer.writeSampleData(tracks[i], buf, info)
                x.advance()
            }
            muxer.stop()
        } finally {
            extractors.forEach { it.release() }
            runCatching { muxer.release() }
        }
    }
}
