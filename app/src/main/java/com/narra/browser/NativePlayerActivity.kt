package com.narra.browser

import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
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
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import java.util.concurrent.atomic.AtomicInteger

/** YouTube のネイティブ再生画面。戻る操作や再生の終了で閉じて、ブラウザに戻る */
@UnstableApi
class NativePlayerActivity : android.app.Activity() {
    private var player: ExoPlayer? = null
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR

        val kind = intent.getStringExtra("kind") ?: ""
        val u1 = intent.getStringExtra("u1") ?: ""
        val u2 = intent.getStringExtra("u2")
        val startMs = intent.getLongExtra("startMs", 0L)
        if (u1.isEmpty()) { finish(); return }

        val view = PlayerView(this)
        view.setBackgroundColor(0xFF000000.toInt())
        view.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        view.controllerShowTimeoutMs = 3000
        setContentView(view)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(YtNative.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)
            .setDefaultRequestProperties(mapOf("TE" to "trailers"))
        // NewPipe と同じ要求の形: 動画データは POST(本文 0x78 0x00)で、要求番号 rn を付ける
        val rn = AtomicInteger(0)
        val postBody = byteArrayOf(0x78, 0)
        val resolving = ResolvingDataSource.Factory(http, ResolvingDataSource.Resolver { spec ->
            if (spec.uri.path?.startsWith("/videoplayback") == true) {
                var s = spec.uri.toString()
                if (!s.contains("&rn=")) s += "&rn=" + rn.getAndIncrement()
                spec.buildUpon().setUri(Uri.parse(s)).setHttpMethod(DataSpec.HTTP_METHOD_POST).setHttpBody(postBody).build()
            } else spec
        })
        val prog = ProgressiveMediaSource.Factory(resolving)
        val source: MediaSource = when (kind) {
            "hls" -> HlsMediaSource.Factory(resolving).createMediaSource(MediaItem.fromUri(u1))
            "merge" -> MergingMediaSource(
                prog.createMediaSource(MediaItem.fromUri(u1)),
                prog.createMediaSource(MediaItem.fromUri(u2 ?: "")))
            else -> prog.createMediaSource(MediaItem.fromUri(u1))
        }

        val p = ExoPlayer.Builder(this).build()
        player = p
        view.player = p
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) started = true
                if (state == Player.STATE_ENDED) finish()
            }
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(this@NativePlayerActivity,
                    (if (started) "再生が止まりました" else "ネイティブ再生を開始できませんでした") + "(" + error.errorCodeName + ")。ブラウザに戻ります",
                    Toast.LENGTH_LONG).show()
                finish()
            }
        })
        p.setMediaSource(source, startMs)
        p.prepare()
        p.playWhenReady = true
    }

    override fun onPause() {
        super.onPause()
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        player?.release()
        player = null
    }
}
