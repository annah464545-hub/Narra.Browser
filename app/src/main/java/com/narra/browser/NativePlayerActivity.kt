package com.narra.browser

import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import java.util.concurrent.atomic.AtomicInteger

/**
 * YouTube のネイティブ再生画面。戻る操作で閉じて、ブラウザに戻る。
 *  - 配信形式の候補(映像+音声 → 一体 → HLS)を順に試し、10秒たっても始まらない/エラーなら次へ進む
 *  - 字幕(動画に付いているもの)、画質、再生速度を選べる
 *  - 再生リスト/ミックス/自動再生の「次の動画」へ、終了時に自動で進む。「前へ」「次へ」ボタンもある
 * 経過は画面の左上に出し、戻ったときに診断ログへも出す。
 */
@UnstableApi
class NativePlayerActivity : android.app.Activity() {
    private var player: ExoPlayer? = null
    private val ui = Handler(Looper.getMainLooper())
    private val t0 = SystemClock.elapsedRealtime()
    private val trace = StringBuilder()
    private lateinit var status: TextView
    private lateinit var bar: LinearLayout
    private lateinit var btnQ: TextView
    private lateinit var btnSub: TextView
    private lateinit var subtitleText: TextView
    private lateinit var btnPrev: TextView
    private lateinit var btnNext: TextView
    private lateinit var http: DefaultHttpDataSource.Factory
    private lateinit var resolving: ResolvingDataSource.Factory
    private lateinit var chunked: DataSource.Factory
    private val sp by lazy { getSharedPreferences("yt_native", Context.MODE_PRIVATE) }

    private var listId: String? = null
    private var curId = ""
    private var res: YtNative.Resolved? = null
    private var startMs = 0L
    private var nextId: String? = null
    private var prevId: String? = null
    private val history = ArrayList<String>()   // 再生リスト以外での「前へ」用
    private val queue = ArrayList<String>()     // 再生リスト/ミックスの並び(自分で位置を管理する)
    private var qIdx = -1
    private val visited = HashSet<String>()      // 再生した動画(自動再生で同じ動画に戻らないため)
    private var gen = 0
    private var attempts: List<String> = emptyList()
    private var idx = -1
    private var ready = false        // いまの動画が再生可能になったか
    private var anyPlayed = false    // 1度でも再生が始まったか
    private var skipCount = 0        // 再生できない動画を飛ばした回数(再生が始まるたびに0へ戻す)
    private var curHeight = 0
    private var finished = false
    private val timeout = Runnable { next("10秒たっても始まらない") }
    private val stallRun = Runnable { onStall() }

    private fun note(msg: String) {
        val sec = (SystemClock.elapsedRealtime() - t0) / 100 / 10.0
        trace.append(sec).append("s ").append(msg).append(" | ")
    }

    private fun show(msg: String) {
        status.text = msg
        status.visibility = View.VISIBLE
    }

    private fun maxH() = sp.getInt("maxH", 1080)

    /** 縦画面では、カメラの穴にかからないように下げる */
    private fun placeTop() {
        val portrait = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        val top = if (portrait) dp(52) else 64
        (bar.layoutParams as FrameLayout.LayoutParams).topMargin = top
        (status.layoutParams as FrameLayout.LayoutParams).topMargin = if (portrait) top + dp(48) else top
        bar.requestLayout(); status.requestLayout()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        placeTop()
    }

    private fun updateSubLabel(tracks: Tracks) {
        val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        btnSub.text = if (text.isEmpty()) "字幕なし" else if (text.any { it.isSelected }) "字幕 ON" else "字幕 OFF"
    }

    private fun toggleSubtitles() {
        val p = player ?: return
        val text = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        if (text.isEmpty()) { Toast.makeText(this, "この動画には字幕がありません", Toast.LENGTH_SHORT).show(); return }
        val b = p.trackSelectionParameters.buildUpon()
        if (text.any { it.isSelected }) b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        else {
            // 日本語があれば日本語、なければ最初の字幕を出す
            val langs = text.mapNotNull { it.mediaTrackGroup.getFormat(0).language }
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            b.setPreferredTextLanguage(langs.firstOrNull { it.startsWith("ja") } ?: langs.firstOrNull())
        }
        p.trackSelectionParameters = b.build()
    }

    private fun label(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(0xFFFFFFFF.toInt()); setBackgroundColor(0x99000000.toInt()); textSize = 13f
        setPadding(24, 16, 24, 16)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR

        val id = intent.getStringExtra("id") ?: ""
        listId = (intent.getStringExtra("list") ?: "").ifEmpty { null }
        val start = intent.getLongExtra("startMs", 0L)
        if (!YtNative.isId(id)) { finish(); return }

        val root = FrameLayout(this)
        val view = PlayerView(this)
        view.setBackgroundColor(0xFF000000.toInt())
        view.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        view.setShowSubtitleButton(false)   // 代わりに、上のバーに「字幕」ボタンを置く
        // 字幕は標準の表示を使わず、黒い下地の文字として自分で描く(下地の色を確実にするため)
        val subText = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt()); setBackgroundColor(0xFF000000.toInt()); textSize = 16f
            gravity = Gravity.CENTER; setPadding(dp(8), dp(3), dp(8), dp(3))
            isForceDarkAllowed = false
            visibility = View.GONE
        }
        view.subtitleView?.let { standard ->
            standard.visibility = View.GONE
            (standard.parent as android.view.ViewGroup).addView(subText, FrameLayout.LayoutParams(-2, -2,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { setMargins(dp(8), 0, dp(8), dp(14)) })
        }
        subtitleText = subText
        view.setShowPreviousButton(false)
        view.setShowNextButton(false)
        view.controllerShowTimeoutMs = 3500
        root.addView(view, FrameLayout.LayoutParams(-1, -1))

        status = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt()); setBackgroundColor(0x99000000.toInt()); textSize = 12f
            setPadding(24, 16, 24, 16)
        }
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(24, 64, 24, 0) })

        bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; visibility = View.GONE }
        btnPrev = label("◀ 前へ").apply { setOnClickListener { playPrev() } }
        btnQ = label("画質").apply { setOnClickListener { chooseQuality() } }
        btnNext = label("次へ ▶").apply { setOnClickListener { playNext() } }
        btnSub = label("字幕").apply { setOnClickListener { toggleSubtitles() } }
        for (b in listOf(btnPrev, btnQ, btnSub, btnNext)) bar.addView(b, LinearLayout.LayoutParams(-2, -2).apply { setMargins(8, 0, 8, 0) })
        root.addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(24, 64, 120, 0) })
        placeTop()
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v ->
            bar.visibility = if (v == View.VISIBLE) View.VISIBLE else View.GONE
        })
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

        // 動画データは区切って取る(1本の長い要求だと、YouTube に絞られて途中で止まることがあるため)
        chunked = DataSource.Factory { ChunkedDataSource(resolving, 4L * 1024 * 1024) }

        // 始まりを早くするため、再生に必要な最小の読み込み量を小さくする
        val lc = DefaultLoadControl.Builder().setBufferDurationsMs(15000, 60000, 1000, 2000).build()
        val p = ExoPlayer.Builder(this).setLoadControl(lc).setHandleAudioBecomingNoisy(true).build()
        player = p
        view.player = p
        val lang = sp.getString("subLang", "") ?: ""
        if (lang.isNotEmpty()) p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setPreferredTextLanguage(lang).build()
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                note("state=" + (when (state) { Player.STATE_IDLE -> "IDLE"; Player.STATE_BUFFERING -> "BUFFERING"; Player.STATE_READY -> "READY"; else -> "ENDED" }))
                ui.removeCallbacks(stallRun)
                if (state == Player.STATE_BUFFERING && ready) ui.postDelayed(stallRun, 12000)   // 再生中に12秒読み込みが止まったら、別の方式に切り替える
                if (state == Player.STATE_READY && !ready) {
                    ready = true; anyPlayed = true; skipCount = 0
                    ui.removeCallbacks(timeout)
                    ui.postDelayed({ if (!finished && ready) status.visibility = View.GONE }, 1500)
                }
                if (state == Player.STATE_ENDED) { if (nextId != null) playNext() else finishNow() }
            }
            override fun onPlayerError(error: PlaybackException) {
                val d = describe(error)
                note("error " + d)
                ui.removeCallbacks(timeout)
                if (ready) {
                    Toast.makeText(this@NativePlayerActivity, "再生が止まりました($d)", Toast.LENGTH_LONG).show()
                    finishNow()
                } else next(d)
            }
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
                val t = cueGroup.cues.mapNotNull { it.text?.toString()?.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
                subtitleText.text = t
                subtitleText.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE
            }
            override fun onTracksChanged(tracks: Tracks) {
                updateSubLabel(tracks)
                val sel = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
                val l = sel.firstOrNull()?.mediaTrackGroup?.getFormat(0)?.language
                if (!l.isNullOrEmpty()) sp.edit().putString("subLang", l).apply()
            }
            override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
                if (parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) sp.edit().putString("subLang", "").apply()
            }
        })
        loadVideo(id, start)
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

    /** 動画 ID の取得(別スレッド)から再生開始まで */
    private fun loadVideo(id: String, startAtMs: Long) {
        curId = id; startMs = startAtMs; res = null; ready = false
        visited.add(id)
        nextId = null; prevId = null; updateBar()
        val g = ++gen
        ui.removeCallbacks(timeout)
        player?.stop()
        show("読み込み中…")
        note("load " + id)
        Thread {
            try {
                val r = YtNative.resolve(id)
                ui.post { if (g == gen && !finished) onResolved(r) }
            } catch (e: Exception) {
                val msg = "取得失敗: " + (e.message ?: e.javaClass.simpleName)
                // 次の候補も一緒に調べて、再生できない動画を飛ばせるようにする
                val info = try { YtNative.nextInfo(id, listId) } catch (_: Exception) { null }
                ui.post { if (g == gen && !finished) onLoadFail(id, msg, info) }
            }
        }.start()
        Thread {
            try {
                val n = YtNative.nextInfo(id, listId)
                ui.post { if (g == gen && !finished) onInfo(id, n) }
            } catch (e: Exception) {
                ui.post { if (g == gen) note("nextInfo失敗 " + (e.message ?: "").take(60)) }
            }
        }.start()
    }

    /** 次の動画の決定。再生リスト/ミックスは、並びを自分で持って位置を進める(同じ2本を行き来しないように) */
    private fun onInfo(id: String, n: YtNative.Info) {
        if (listId != null && n.items.isNotEmpty()) {
            if (queue.isEmpty()) {
                queue.addAll(n.items); qIdx = if (n.sel >= 0) n.sel else 0
            } else if (n.sel >= 0) {
                for (x in n.items.drop(n.sel + 1)) if (x !in queue) queue.add(x)   // ミックスの続きを足す(すでにあるものは足さない)
            }
        }
        nextId = if (listId != null && qIdx >= 0 && qIdx + 1 < queue.size) queue[qIdx + 1] else n.candidates.firstOrNull { it !in visited }
        prevId = if (listId != null && qIdx > 0) queue[qIdx - 1] else null
        updateBar()
        note("queue=" + queue.size + " idx=" + qIdx + " next=" + nextId)
    }

    private fun onResolved(r: YtNative.Resolved) {
        res = r
        note("resolved " + r.label)
        val kinds = if (r.live) listOf("hls") else listOf("merge", "muxed", "hls").filter {
            when (it) { "merge" -> r.videoOpts.isNotEmpty() && r.audioUrl != null; "muxed" -> r.muxedUrl != null; else -> r.hlsUrl != null }
        }
        // 字幕つき → 字幕なし の順に試す(字幕で失敗しても、動画は再生できるように)
        attempts = kinds.flatMap { k -> if (r.subs.isNotEmpty()) listOf(k + "+s", k) else listOf(k) }
        idx = -1
        next(null)
    }

    /** 2本目以降で再生できない動画に当たったときは、閉じずに次の候補へ進む(限定公開・年齢制限・ライブなどで起こる) */
    private fun onLoadFail(id: String, msg: String, info: YtNative.Info?) {
        note("fail " + id + " " + msg)
        visited.add(id)
        if (!anyPlayed || skipCount >= 3) { failAll(msg); return }
        var alt: String? = null
        if (listId != null && qIdx >= 0 && qIdx + 1 < queue.size) { qIdx++; alt = queue[qIdx] }
        if (alt == null) alt = info?.candidates?.firstOrNull { it !in visited }
        if (alt == null) alt = nextId?.takeIf { it !in visited }
        if (alt == null) { failAll(msg); return }
        skipCount++
        Toast.makeText(this, "この動画は再生できません($msg)。次へ進みます", Toast.LENGTH_LONG).show()
        loadVideo(alt, 0)
    }

    private fun failAll(msg: String) {
        Toast.makeText(this, "ネイティブ再生を開始できませんでした($msg)。ブラウザに戻ります", Toast.LENGTH_LONG).show()
        finishNow()
    }

    private fun pickVideo(r: YtNative.Resolved): YtNative.VideoOpt {
        val m = maxH()
        return (if (m > 0) r.videoOpts.firstOrNull { it.height <= m } else null) ?: r.videoOpts.first()
    }

    private fun build(attempt: String, r: YtNative.Resolved): MediaSource {
        val kind = attempt.removeSuffix("+s")
        val withSubs = attempt.endsWith("+s")
        val confs = if (withSubs) r.subs.take(12).map { sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(MimeTypes.APPLICATION_TTML)
                .setLanguage(sub.lang)
                .setLabel(sub.name + (if (sub.auto) "(自動生成)" else ""))
                .setSelectionFlags(0)
                .build()
        } else emptyList()
        // 字幕は、プレイヤー標準の組み立て(DefaultMediaSourceFactory)に任せる
        val dmf = DefaultMediaSourceFactory(chunked)
        return when (kind) {
            "merge" -> {
                val v = pickVideo(r); curHeight = v.height
                val video = dmf.createMediaSource(MediaItem.Builder().setUri(v.url).setSubtitleConfigurations(confs).build())
                val audio = ProgressiveMediaSource.Factory(chunked).createMediaSource(MediaItem.fromUri(r.audioUrl!!))
                MergingMediaSource(video, audio)
            }
            "muxed" -> { curHeight = 0; dmf.createMediaSource(MediaItem.Builder().setUri(r.muxedUrl!!).setSubtitleConfigurations(confs).build()) }
            else -> {   // HLS は普通の GET で取る
                curHeight = 0
                DefaultMediaSourceFactory(http).createMediaSource(MediaItem.Builder().setUri(r.hlsUrl!!)
                    .setMimeType(MimeTypes.APPLICATION_M3U8).setSubtitleConfigurations(confs).build())
            }
        }
    }

    /** 次の候補を試す(最初の呼び出しでは最初の候補)。もう無ければ、ブラウザに戻る */
    private fun next(why: String?) {
        if (finished) return
        val r = res ?: return
        if (why != null) note("fail[" + attempts.getOrNull(idx) + "] " + why)
        idx++
        if (idx >= attempts.size) { onLoadFail(curId, why ?: "", null); return }
        val kind = attempts[idx]
        note("try " + kind)
        show("ネイティブ再生: " + (when (kind.removeSuffix("+s")) { "merge" -> "映像+音声"; "muxed" -> "一体"; else -> "HLS" }) + (if (kind.endsWith("+s")) "+字幕" else "") + " (" + (idx + 1) + "/" + attempts.size + ") 読み込み中…" +
            (if (why != null) "\n前: " + why.take(60) else ""))
        try {
            val p = player ?: return
            p.stop()
            p.setMediaSource(build(kind, r), startMs)
            p.prepare()
            p.playWhenReady = true
            updateBar()
            ui.removeCallbacks(timeout)
            ui.postDelayed(timeout, 10000)
        } catch (e: Exception) {
            next("準備に失敗 " + e.javaClass.simpleName + ":" + (e.message ?: "").take(60))
        }
    }

    /** 再生が始まったあと、読み込みが止まったまま戻らないとき: 位置を保ったまま、別の方式(HLS など)に切り替える */
    private fun onStall() {
        val p = player ?: return
        if (finished || p.playbackState != Player.STATE_BUFFERING || idx < 0 || idx >= attempts.size) return
        val cur = attempts[idx].removeSuffix("+s")
        var j = idx
        while (j + 1 < attempts.size && attempts[j + 1].removeSuffix("+s") == cur) j++
        if (j + 1 >= attempts.size) { note("stall(切替先なし)"); return }
        note("stall @" + p.currentPosition)
        startMs = p.currentPosition
        ready = false
        idx = j
        next("途中で止まった")
    }

    private fun updateBar() {
        btnQ.text = if (curHeight > 0) "画質 " + curHeight + "p" else "画質"
        btnQ.visibility = if ((res?.videoOpts?.size ?: 0) > 1) View.VISIBLE else View.GONE
        btnNext.visibility = if (nextId != null) View.VISIBLE else View.GONE
        btnPrev.visibility = if (history.isNotEmpty() || prevId != null) View.VISIBLE else View.GONE   // 再生リスト中は prevId、それ以外は履歴
    }

    private fun playNext() {
        val n = nextId ?: return
        if (listId != null && queue.isNotEmpty()) {
            if (qIdx + 1 >= queue.size) queue.add(n)
            qIdx++
        } else history.add(curId)
        loadVideo(n, 0)
    }

    private fun playPrev() {
        if (listId != null && queue.isNotEmpty()) {
            if (qIdx > 0) { qIdx--; loadVideo(queue[qIdx], 0) }
        } else if (history.isNotEmpty()) loadVideo(history.removeAt(history.size - 1), 0)
    }

    private fun chooseQuality() {
        val r = res ?: return
        val opts = r.videoOpts
        if (opts.size < 2) return
        val names = ArrayList<String>()
        names.add("自動(最高画質)")
        for (o in opts) names.add(o.height.toString() + "p")
        AlertDialog.Builder(this).setTitle("画質").setItems(names.toTypedArray()) { _, which ->
            sp.edit().putInt("maxH", if (which == 0) 0 else opts[which - 1].height).apply()
            val pos = player?.currentPosition ?: 0L
            note("quality=" + names[which])
            startMs = pos; idx = -1; ready = false
            attempts = listOf("merge")
            next(null)
        }.show()
    }

    private fun publishTrace() {
        YtNative.lastTrace = (if (anyPlayed) "" else "NOPLAY ") + trace.toString().trimEnd(' ', '|')
    }

    private fun finishNow() {
        if (finished) return
        finished = true
        ui.removeCallbacks(timeout)
        finish()
    }

    /** 戻る操作などで閉じるときも、ブラウザに戻る前に経過メモを渡す(onDestroy は戻った後に呼ばれるため) */
    override fun finish() {
        publishTrace()
        super.finish()
    }

    override fun onPause() {
        super.onPause()
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        finished = true
        ui.removeCallbacks(timeout)
        ui.removeCallbacks(stallRun)
        player?.release()
        player = null
    }
}
