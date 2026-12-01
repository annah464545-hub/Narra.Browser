package com.narra.browser

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import java.util.concurrent.atomic.AtomicInteger

/**
 * YouTube のネイティブ再生画面。戻る操作や再生の終了で閉じて、ブラウザに戻る。
 * 候補(映像+音声 → 一体 → HLS)を順に試し、10秒たっても始まらない/エラーなら次へ進む。
 * 経過は画面の左上に出し、戻ったときに診断ログへも出す。
 */
@UnstableApi
class NativePlayerActivity : android.app.Activity() {
    private var player: ExoPlayer? = null
    private val ui = Handler(Looper.getMainLooper())
    private val t0 = SystemClock.elapsedRealtime()
    private val trace = StringBuilder()
    private lateinit var status: TextView
    private lateinit var http: DefaultHttpDataSource.Factory
    private lateinit var resolving: ResolvingDataSource.Factory
    private var vUrl: String? = null
    private var aUrl: String? = null
    private var mUrl: String? = null
    private var hUrl: String? = null
    private var startMs = 0L
    private var attempts: List<String> = emptyList()
    private var idx = -1
    private var everReady = false
    private var finished = false
    private val timeout = Runnable { next("10秒たっても始まらない") }

    private fun note(msg: String) {
        val sec = (SystemClock.elapsedRealtime() - t0) / 100 / 10.0
        trace.append(sec).append("s ").append(msg).append(" | ")
    }

    private fun show(msg: String) {
        status.text = msg
        status.visibility = android.view.View.VISIBLE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR

        vUrl = intent.getStringExtra("v"); aUrl = intent.getStringExtra("a")
        mUrl = intent.getStringExtra("m"); hUrl = intent.getStringExtra("h")
        val live = intent.getBooleanExtra("live", false)
        startMs = intent.getLongExtra("startMs", 0L)
        attempts = if (live) listOf("hls") else listOf("merge", "muxed", "hls").filter {
            when (it) { "merge" -> vUrl != null && aUrl != null; "muxed" -> mUrl != null; else -> hUrl != null }
        }
        if (attempts.isEmpty()) { finish(); return }

        val root = FrameLayout(this)
        val view = PlayerView(this)
        view.setBackgroundColor(0xFF000000.toInt())
        view.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        view.controllerShowTimeoutMs = 3000
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        status = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt()); setBackgroundColor(0x99000000.toInt()); textSize = 12f
            setPadding(24, 16, 24, 16)
        }
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(24, 64, 24, 0) })
        setContentView(root)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        http = DefaultHttpDataSource.Factory()
            .setUserAgent(YtNative.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)
            .setDefaultRequestProperties(mapOf("TE" to "trailers"))
        // NewPipe と同じ要求の形: 動画データは POST(本文 0x78 0x00)で、要求番号 rn を付ける
        val rn = AtomicInteger(0)
        val postBody = byteArrayOf(0x78, 0)
        resolving = ResolvingDataSource.Factory(http, ResolvingDataSource.Resolver { spec ->
            if (spec.uri.path?.startsWith("/videoplayback") == true) {
                var s = spec.uri.toString()
                if (!s.contains("&rn=")) s += "&rn=" + rn.getAndIncrement()
                spec.buildUpon().setUri(Uri.parse(s)).setHttpMethod(DataSpec.HTTP_METHOD_POST).setHttpBody(postBody).build()
            } else spec
        })

        val p = ExoPlayer.Builder(this).build()
        player = p
        view.player = p
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                note("state=" + (when (state) { Player.STATE_IDLE -> "IDLE"; Player.STATE_BUFFERING -> "BUFFERING"; Player.STATE_READY -> "READY"; else -> "ENDED" }))
                if (state == Player.STATE_READY) {
                    everReady = true
                    ui.removeCallbacks(timeout)
                    ui.postDelayed({ if (!finished) status.visibility = android.view.View.GONE }, 1500)
                }
                if (state == Player.STATE_ENDED) finishNow()
            }
            override fun onPlayerError(error: PlaybackException) {
                val d = describe(error)
                note("error " + d)
                ui.removeCallbacks(timeout)
                if (everReady) {
                    Toast.makeText(this@NativePlayerActivity, "再生が止まりました($d)。ブラウザに戻ります", Toast.LENGTH_LONG).show()
                    finishNow()
                } else next(d)
            }
        })
        next(null)
    }

    private fun describe(e: PlaybackException): String {
        var c: Throwable? = e.cause
        var depth = 0
        while (c != null && depth < 6) {
            if (c is HttpDataSource.InvalidResponseCodeException) return e.errorCodeName + " HTTP " + c.responseCode
            c = c.cause; depth++
        }
        val cause = e.cause
        return e.errorCodeName + (if (cause != null) " " + cause.javaClass.simpleName + ":" + (cause.message ?: "").take(80) else "")
    }

    private fun build(kind: String): MediaSource {
        val prog = ProgressiveMediaSource.Factory(resolving)
        return when (kind) {
            "merge" -> MergingMediaSource(prog.createMediaSource(MediaItem.fromUri(vUrl!!)), prog.createMediaSource(MediaItem.fromUri(aUrl!!)))
            "muxed" -> prog.createMediaSource(MediaItem.fromUri(mUrl!!))
            else -> HlsMediaSource.Factory(http).createMediaSource(MediaItem.fromUri(hUrl!!))   // HLS は普通の GET で取る
        }
    }

    /** 次の候補を試す(最初の呼び出しでは最初の候補)。もう無ければ、ブラウザに戻る */
    private fun next(why: String?) {
        if (finished) return
        if (why != null) note("fail[" + attempts[idx] + "] " + why)
        idx++
        if (idx >= attempts.size) {
            Toast.makeText(this, "ネイティブ再生を開始できませんでした(" + (why ?: "") + ")。ブラウザに戻ります", Toast.LENGTH_LONG).show()
            finishNow()
            return
        }
        val kind = attempts[idx]
        note("try " + kind)
        show("ネイティブ再生: " + (when (kind) { "merge" -> "映像+音声"; "muxed" -> "一体"; else -> "HLS" }) + " (" + (idx + 1) + "/" + attempts.size + ") 読み込み中…" +
            (if (why != null) "\n前: " + why.take(60) else ""))
        try {
            val p = player ?: return
            p.stop()
            p.setMediaSource(build(kind), startMs)
            p.prepare()
            p.playWhenReady = true
            ui.removeCallbacks(timeout)
            ui.postDelayed(timeout, 10000)
        } catch (e: Exception) {
            next("準備に失敗 " + e.javaClass.simpleName + ":" + (e.message ?: "").take(60))
        }
    }

    private fun finishNow() {
        if (finished) return
        finished = true
        ui.removeCallbacks(timeout)
        YtNative.lastTrace = trace.toString().trimEnd(' ', '|')
        finish()
    }

    override fun onPause() {
        super.onPause()
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!finished) { finished = true; YtNative.lastTrace = trace.toString().trimEnd(' ', '|') }
        ui.removeCallbacks(timeout)
        player?.release()
        player = null
    }
}
