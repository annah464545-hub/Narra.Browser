package com.narra.browser

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.graphics.PathParser
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Spotify の再生画面をアプリ側で作るための部品。
 *  - SpotifyPlayerJs     : Spotify のページ(裏で動かしたまま)から曲の状態を読み取り、アプリからの命令でボタンを押す
 *  - SpotifyPlayerBridge : ページ ⇔ アプリ の橋渡し(JavaScript から呼ばれる)
 *  - SpotifyPlayerView   : アプリ側の再生画面(ジャケット・曲名・シークバー・操作ボタン)
 * Spotify の画面の部品名に頼る部分は、SpotifyPlayerJs の中に全部まとめてある。
 * 注意: JavaScript 部分は Kotlin の raw 文字列なので、ドル記号を使わないこと。
 */
object SpotifyPlayerJs {
    const val JS = """
(function(){
try{
  if(window.__narraSp) return;
  function q(s){ return document.querySelector(s); }
  function T(id){ return q('[data-testid="'+id+'"]'); }
  function txt(e){ return e?String(e.textContent||'').trim():''; }
  function lab(e){ return e?String(e.getAttribute('aria-label')||''):''; }

  // ---- Spotify の画面の部品を探す所(画面仕様が変わったら、ここだけ直す) ----
  function shuffleBtn(){
    var g=T('general-controls'); if(!g) return null;
    var bs=g.querySelectorAll('button');
    for(var i=0;i<bs.length;i++){ if(/シャッフル|shuffle/i.test(lab(bs[i]))) return bs[i]; }
    return null;
  }
  function likeBtn(){
    var w=q('[data-testid^="now-playing-widget"]'); if(!w) return null;
    var c=w.querySelector('button[aria-checked]'); if(c) return c;
    var bs=w.querySelectorAll('button');
    for(var i=0;i<bs.length;i++){ if(/お気に入り|ライブラリ|liked|library|favorite|プレイリストに追加|add to playlist/i.test(lab(bs[i]))) return bs[i]; }
    return null;
  }
  function lyricsBtn(){
    var b=T('lyrics-button'); if(b) return b;
    var bs=document.querySelectorAll('[data-testid="now-playing-bar"] button');
    for(var i=0;i<bs.length;i++){ if(/歌詞|lyrics/i.test(lab(bs[i]))) return bs[i]; }
    return null;
  }
  function queueBtn(){
    var b=T('control-button-queue'); if(b) return b;
    var bs=document.querySelectorAll('[data-testid="now-playing-bar"] button');
    for(var i=0;i<bs.length;i++){ if(/次に再生|キュー|再生待ち|queue/i.test(lab(bs[i]))) return bs[i]; }
    return null;
  }
  // ボタンの絵(svg の path)を、メイン画面のものそのままアプリ側に渡す(見た目を揃えるため)
  function icon(b){
    try{
      var sv=b?b.querySelector('svg'):null; if(!sv) return null;
      var ps=sv.querySelectorAll('path'), d=[], eo=0;
      for(var i=0;i<ps.length;i++){
        var s=ps[i].getAttribute('d'); if(s) d.push(s);
        if(ps[i].getAttribute('fill-rule')==='evenodd' || ps[i].getAttribute('clip-rule')==='evenodd') eo=1;
      }
      if(!d.length) return null;
      return {p:d,v:sv.getAttribute('viewBox')||'0 0 16 16',e:eo};
    }catch(e){ return null; }
  }
  function range(){ return q('[data-testid="playback-progressbar"] input'); }
  function frac(){
    var r=range(); if(!r) return 0;
    var mn=+r.min||0, mx=+r.max||0; if(mx<=mn) return 0;
    return Math.max(0,Math.min(1,((+r.value)-mn)/(mx-mn)));
  }

  // ---- 状態の読み取り ----
  function state(){
    var title=T('context-item-link'), by=T('now-playing-widget-v2-byline'), img=T('cover-art-image');
    var pp=T('control-button-playpause'), rp=T('control-button-repeat'), sh=shuffleBtn(), lk=likeBtn();
    var rc=rp?rp.getAttribute('aria-checked'):'false';
    return {
      ok:!!(title||img), h:(function(){var l=title&&(title.closest('a')||title.querySelector('a'));return l?(l.getAttribute('href')||''):''})(), t:txt(title), a:txt(by), c:img?(img.currentSrc||img.src||''):'', ad:!!window.__narraAdNow,
      pl:/一時停止|pause/i.test(lab(pp)),
      pos:txt(T('playback-position')), dur:txt(T('playback-duration')), f:frac(),
      sh:sh?(sh.getAttribute('aria-checked')==='true' || /無効|disable/i.test(lab(sh))):false,
      rp:rc==='true'?1:(rc==='mixed'?2:0),
      lk:lk?(lk.getAttribute('aria-checked')==='true' || /削除|remove|解除|プレイリストに追加|add to playlist/i.test(lab(lk))):false,
      shI:icon(sh), rpI:icon(rp), lyI:icon(lyricsBtn()), quI:icon(queueBtn())
    };
  }
  var last='';
  function push(force){
    try{
      if(!window.NarraSpPlayer || !window.NarraSpPlayer.state) return;
      var j=JSON.stringify(state());
      if(!force && j===last) return;
      last=j; window.NarraSpPlayer.state(j);
    }catch(e){}
  }

  // ---- 命令 ----
  function click(e){ if(e) e.click(); }
  function setVal(inp,v){
    var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');
    d.set.call(inp,String(v));
    inp.dispatchEvent(new Event('input',{bubbles:true}));
    inp.dispatchEvent(new Event('change',{bubbles:true}));
  }
  function clickBar(f){
    var b=T('progress-bar'); if(!b) return;
    var r=b.getBoundingClientRect(), x=r.left+r.width*f, y=r.top+r.height/2;
    ['pointerdown','mousedown','pointerup','mouseup','click'].forEach(function(n){
      var C=(window.PointerEvent && n.indexOf('pointer')===0)?window.PointerEvent:window.MouseEvent;
      b.dispatchEvent(new C(n,{bubbles:true,cancelable:true,clientX:x,clientY:y,view:window,button:0}));
    });
  }
  function seek(f){
    f=Math.max(0,Math.min(1,+f||0));
    var r=range();
    if(r){ var mn=+r.min||0, mx=+r.max||0; if(mx>mn) setVal(r,Math.round(mn+(mx-mn)*f)); }
    setTimeout(function(){ if(Math.abs(frac()-f)>0.04) clickBar(f); },400);
  }
  window.__narraSp={
    active:false,
    push:function(){ push(true); },
    cmd:function(n,a){
      try{
        if(n==='active'){ window.__narraSp.active=!!a; if(a) push(true); return; }
        if(n==='playpause') click(T('control-button-playpause'));
        else if(n==='next') click(T('control-button-skip-forward'));
        else if(n==='prev') click(T('control-button-skip-back'));
        else if(n==='shuffle') click(shuffleBtn());
        else if(n==='repeat') click(T('control-button-repeat'));
        else if(n==='like'){ if(window.__narraFav) window.__narraFav(); else click(likeBtn()); }
        else if(n==='trackmenu'){ if(window.__narraTrackMenu) window.__narraTrackMenu(); }
        else if(n==='menuitem'){ if(window.__narraMenuPick) window.__narraMenuPick(a); }
        else if(n==='menucancel'){ if(window.__narraMenuCancel) window.__narraMenuCancel(); }
        else if(n==='lyrics'){ if(window.__narraPanel) window.__narraPanel('lyrics'); else click(lyricsBtn()); }
        else if(n==='queue'){ if(window.__narraPanel) window.__narraPanel('queue'); else click(queueBtn()); }
        else if(n==='seek') seek(a);
        setTimeout(function(){ push(true); },300);
      }catch(e){}
    }
  };
  setInterval(function(){ if(window.__narraSp.active) push(false); },500);

  // 再生中の曲の所(ジャケット・曲名)をタップしたら、アプリ側の再生画面を開く
  document.addEventListener('click',function(e){
    try{
      if(window.__narraBypass) return;
      if(!window.NarraSpPlayer || !window.NarraSpPlayer.open) return;
      var t=e.target; if(!t || !t.closest) return;
      var w=t.closest('[data-testid^="now-playing-widget"]'); if(!w) return;
      if(t.closest('button') && !t.closest('[data-testid="cover-art-button"]')) return;
      e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation();
      window.NarraSpPlayer.open();
    }catch(x){}
  },true);
}catch(e){}
})();
"""
}

/**
 * 曲送りの間だけ、端末のメディア音量をミュートする。
 * 解除の指示が届かなくても、指定の時間(最長 4 秒)で必ず解除する。
 * 解除し損ねても元に戻せるように、ミュート中は目印を保存し、アプリが前面に戻ったときに確認して解除する。
 * 利用者が自分でミュートしている場合は、何もしない。
 */
object SkipMute {
    private val handler = Handler(Looper.getMainLooper())
    private var audio: AudioManager? = null
    private var savedVolume = -1
    private val restore = Runnable { off() }

    private fun manager(context: Context): AudioManager? =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    fun on(context: Context, ms: Long) {
        try {
            handler.removeCallbacks(restore)
            if (audio == null) {
                val am = manager(context) ?: return
                if (am.isStreamMute(AudioManager.STREAM_MUSIC)) return
                savedVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                Prefs.skipMuteHeld = true   // 先に目印を残す(解除できなかったときに、後で気づくため)
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
                audio = am
            }
            handler.postDelayed(restore, ms.coerceIn(100L, 4000L))
        } catch (_: Exception) { }
    }

    fun off() {
        handler.removeCallbacks(restore)
        val am = audio ?: return
        audio = null
        release(am, savedVolume)
    }

    /** 前回、解除し損ねていたら解除する(アプリが前面に戻ったときに呼ぶ) */
    fun recover(context: Context) {
        if (audio != null || !Prefs.skipMuteHeld) return
        val am = manager(context) ?: return
        release(am, -1)
    }

    private fun release(am: AudioManager, volume: Int) {
        try { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) { }
        Prefs.skipMuteHeld = false
        // 機種によっては解除が効かないことがあるので、少し後に確かめて、もう一度解除する
        handler.postDelayed({
            try {
                if (am.isStreamMute(AudioManager.STREAM_MUSIC)) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
                if (volume > 0 && am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) am.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
            } catch (_: Exception) { }
        }, 300)
    }
}

/** JavaScript から呼ばれる橋渡し。呼ばれたら、アプリ側の主スレッドに渡す */
class SpotifyPlayerBridge(private val onState: (String) -> Unit, private val onOpen: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())

    @android.webkit.JavascriptInterface
    fun state(json: String) { main.post { onState(json) } }

    @android.webkit.JavascriptInterface
    fun open() { main.post { onOpen() } }
}

/** アプリ側の再生画面。命令は command(名前, 値) でアプリ本体に渡す */
@SuppressLint("ViewConstructor")
class SpotifyPlayerView(
    context: Context,
    private val command: (String, Double) -> Unit,
    private val onClose: () -> Unit,
    /** true: 車の画面向けに、ジャケットを左・操作を右に並べる */
    private val wide: Boolean = false,
) : FrameLayout(context) {

    private val green = 0xFF1DB954.toInt()
    private val grey = 0xFFB3B3B3.toInt()

    private companion object {
        // Spotify 本体のアイコン(16x16)と同じ形。ページから絵が取れなかったときの予備
        val SHUFFLE_PATHS = listOf(
            "M13.151.922a.75.75 0 1 0-1.06 1.06L13.109 3H11.16a3.75 3.75 0 0 0-2.873 1.34l-6.173 7.356A2.25 2.25 0 0 1 .39 12.5H0V14h.391a3.75 3.75 0 0 0 2.873-1.34l6.173-7.356a2.25 2.25 0 0 1 1.724-.804h1.947l-1.017 1.018a.75.75 0 0 0 1.06 1.06L15.98 3.75zM.391 3.5H0V2h.391c1.109 0 2.16.49 2.873 1.34L4.89 5.277l-.979 1.167-1.796-2.14A2.25 2.25 0 0 0 .39 3.5z",
            "m7.5 10.723.98-1.167.957 1.14a2.25 2.25 0 0 0 1.724.804h1.947l-1.017-1.018a.75.75 0 1 1 1.06-1.06l2.829 2.828-2.829 2.828a.75.75 0 1 1-1.06-1.06L13.109 13H11.16a3.75 3.75 0 0 1-2.873-1.34z"
        )
        val REPEAT_PATHS = listOf(
            "M0 4.75A3.75 3.75 0 0 1 3.75 1h8.5A3.75 3.75 0 0 1 16 4.75v5a3.75 3.75 0 0 1-3.75 3.75H9.81l1.018 1.018a.75.75 0 1 1-1.06 1.06L6.939 12.75l2.829-2.828a.75.75 0 1 1 1.06 1.06L9.811 12h2.439a2.25 2.25 0 0 0 2.25-2.25v-5a2.25 2.25 0 0 0-2.25-2.25h-8.5A2.25 2.25 0 0 0 1.5 4.75v5A2.25 2.25 0 0 0 3.75 12H5v1.5H3.75A3.75 3.75 0 0 1 0 9.75z"
        )
    }
    private val main = Handler(Looper.getMainLooper())

    private val cover = ImageView(context)
    private val titleTv = ScrollingTitle(context)
    private val artistTv = TextView(context)
    private val seek = SeekBar(context)
    private val posTv = TextView(context)
    private val durTv = TextView(context)
    private val shuffleBtn = PathIconView(context, 24, SHUFFLE_PATHS)
    private val prevBtn = symbolButton("⏮\uFE0E", 28f)
    private val playBtn = TextView(context)
    private val nextBtn = symbolButton("⏭\uFE0E", 28f)
    private val repeatBtn = PathIconView(context, 24, REPEAT_PATHS)
    private val likeBtn = LikeMark(context)
    private val lyricsIcon = PathIconView(context, 24, emptyList())
    private val queueIcon = PathIconView(context, 24, emptyList())
    private val lyricsFb = TextView(context)
    private val queueFb = TextView(context)
    private var dragging = false
    private var coverUrl = ""

    init {
        isForceDarkAllowed = false
        setBackgroundColor(0xFF121212.toInt())
        val col = LinearLayout(context)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(context.dp(24), context.dp(8), context.dp(24), context.dp(16))

        val close = TextView(context)
        close.text = "⌄  閉じる"
        close.setTextColor(Color.WHITE)
        close.textSize = 15f
        close.setPadding(0, context.dp(10), context.dp(16), context.dp(10))
        close.setOnClickListener { onClose() }
        // 右上の「･･･」: 再生中の曲のメニュー(Spotify 本体の、曲の右端の「･･･」と同じもの)を開く
        val more = TextView(context)
        more.text = "･･･"
        more.setTextColor(Color.WHITE)
        more.textSize = 22f
        more.setTypeface(null, Typeface.BOLD)
        more.contentDescription = "その他のオプション"
        more.setPadding(context.dp(16), context.dp(6), 0, context.dp(6))
        more.setOnClickListener { command("trackmenu", Double.NaN) }
        val topRow = LinearLayout(context)
        topRow.orientation = LinearLayout.HORIZONTAL
        topRow.gravity = Gravity.CENTER_VERTICAL
        topRow.addView(close, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topRow.addView(more, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(topRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        cover.scaleType = ImageView.ScaleType.CENTER_CROP
        cover.background = context.roundedBg(0xFF282828.toInt(), 10)
        cover.clipToOutline = true
        // 横長の時は「ジャケット | 曲名・シーク・操作」の2列にする
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val panel = if (wide) LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        } else col
        fun gap(n: Int) = context.dp(if (wide) n / 4 else n)
        if (wide) {
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            row.addView(cover, LinearLayout.LayoutParams(context.dp(200), context.dp(200)).apply { rightMargin = context.dp(24) })
            row.addView(panel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        } else {
            col.addView(cover, LinearLayout.LayoutParams(context.dp(260), context.dp(260)).apply { topMargin = context.dp(8) })
        }

        titleTv.tv.setTextColor(Color.WHITE)
        titleTv.tv.textSize = 21f
        titleTv.tv.setTypeface(null, Typeface.BOLD)
        artistTv.setTextColor(grey)
        artistTv.textSize = 15f
        artistTv.setSingleLine(true)
        artistTv.ellipsize = android.text.TextUtils.TruncateAt.END

        val info = LinearLayout(context)
        info.orientation = LinearLayout.HORIZONTAL
        info.gravity = Gravity.CENTER_VERTICAL
        val names = LinearLayout(context)
        names.orientation = LinearLayout.VERTICAL
        names.addView(titleTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        names.addView(artistTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        info.addView(names, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        info.addView(likeBtn, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
        panel.addView(info, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = gap(20) })

        seek.max = 1000
        seek.progressTintList = ColorStateList.valueOf(Color.WHITE)
        seek.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        seek.progressBackgroundTintList = ColorStateList.valueOf(0xFF535353.toInt())
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {}
            override fun onStartTrackingTouch(s: SeekBar?) { dragging = true }
            override fun onStopTrackingTouch(s: SeekBar?) {
                dragging = false
                command("seek", (s?.progress ?: 0) / 1000.0)
            }
        })
        panel.addView(seek, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = gap(12) })

        val times = LinearLayout(context)
        times.orientation = LinearLayout.HORIZONTAL
        for (tv in listOf(posTv, durTv)) { tv.setTextColor(grey); tv.textSize = 12f }
        times.addView(posTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        durTv.gravity = Gravity.END
        times.addView(durTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(times, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = context.dp(4); rightMargin = context.dp(4) })

        playBtn.text = "▶\uFE0E"
        playBtn.setTextColor(Color.BLACK)
        playBtn.textSize = 26f
        playBtn.gravity = Gravity.CENTER
        playBtn.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
        val controls = LinearLayout(context)
        controls.orientation = LinearLayout.HORIZONTAL
        controls.gravity = Gravity.CENTER_VERTICAL
        for (b in listOf(shuffleBtn, prevBtn)) controls.addView(b, LinearLayout.LayoutParams(0, context.dp(56), 1f))
        controls.addView(playBtn, LinearLayout.LayoutParams(context.dp(64), context.dp(64)).apply { leftMargin = context.dp(4); rightMargin = context.dp(4) })
        for (b in listOf(nextBtn, repeatBtn)) controls.addView(b, LinearLayout.LayoutParams(0, context.dp(56), 1f))
        panel.addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = gap(12) })

        // 歌詞・プレイリスト(次に再生)のボタン。絵だけを表示する。押すと再生画面を閉じて、裏のページ側で表示する
        fun roundBtn(icon: PathIconView, fb: TextView, fbText: String, desc: String, cmd: String): FrameLayout {
            val box = FrameLayout(context)
            box.background = context.roundedBg(0xFF2A2A2A.toInt(), 28)
            box.isClickable = true
            box.contentDescription = desc
            icon.isClickable = false
            icon.setColor(Color.WHITE)
            box.addView(icon, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            fb.text = fbText
            fb.setTextColor(Color.WHITE)
            fb.textSize = 20f
            fb.gravity = Gravity.CENTER
            box.addView(fb, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            box.setOnClickListener { command(cmd, Double.NaN); onClose() }
            return box
        }
        val extra = LinearLayout(context)
        extra.orientation = LinearLayout.HORIZONTAL
        extra.gravity = Gravity.CENTER
        extra.addView(roundBtn(lyricsIcon, lyricsFb, "♪", "歌詞", "lyrics"), LinearLayout.LayoutParams(context.dp(56), context.dp(56)).apply { rightMargin = context.dp(18) })
        extra.addView(roundBtn(queueIcon, queueFb, "≡", "プレイリスト", "queue"), LinearLayout.LayoutParams(context.dp(56), context.dp(56)).apply { leftMargin = context.dp(18) })
        panel.addView(extra, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = gap(24) })

        shuffleBtn.setOnClickListener { command("shuffle", Double.NaN) }
        prevBtn.setOnClickListener { command("prev", Double.NaN) }
        playBtn.setOnClickListener { command("playpause", Double.NaN) }
        nextBtn.setOnClickListener { command("next", Double.NaN) }
        repeatBtn.setOnClickListener { command("repeat", Double.NaN) }
        likeBtn.setOnClickListener { command("like", Double.NaN) }

        val scroll = android.widget.ScrollView(context)
        scroll.isFillViewport = true
        scroll.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** 画面の幅に合わせて、ジャケットの大きさを決める */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val side = (if (wide) minOf((w * 0.4f).toInt(), h - context.dp(80)) else minOf(w - context.dp(48), (h * 0.42f).toInt()))
            .coerceAtLeast(context.dp(120))
        val lp = cover.layoutParams
        if (lp != null && (lp.width != side || lp.height != side)) {
            lp.width = side
            lp.height = side
            cover.layoutParams = lp
        }
    }

    /** 車載用: タップした位置がシークバーなら、その位置へ移動する(車の画面はドラッグできない) */
    fun seekAt(x: Float, y: Float): Boolean {
        val at = IntArray(2)
        seek.getLocationInWindow(at)
        val slack = context.dp(12)
        val left = at[0] + seek.paddingLeft
        val width = seek.width - seek.paddingLeft - seek.paddingRight
        if (width <= 0 || y < at[1] - slack || y > at[1] + seek.height + slack || x < at[0] || x > at[0] + seek.width) return false
        val f = ((x - left) / width).coerceIn(0f, 1f)
        seek.progress = (f * 1000).toInt()
        command("seek", f.toDouble())
        return true
    }

    private fun symbolButton(label: String, size: Float): TextView {
        val tv = TextView(context)
        tv.text = label
        tv.setTextColor(grey)
        tv.textSize = size
        tv.gravity = Gravity.CENTER
        tv.isClickable = true
        return tv
    }

    private var menuDialog: android.app.AlertDialog? = null
    private var menuSwitching = false

    private fun dismissMenu() {
        menuSwitching = true
        try { menuDialog?.dismiss() } catch (_: Exception) { }
        menuDialog = null
        menuSwitching = false
    }

    /** 再生中の曲のメニュー(Spotify 本体のメニューの項目)を、この画面の上に一覧で出す */
    private fun showMenu(m: JSONObject) {
        if (m.optBoolean("fail", false)) { dismissMenu(); onClose(); return }   // 読み取れなかったときは、裏の画面でメニューを見せる
        if (m.optBoolean("done", false)) {
            dismissMenu()
            if (m.optBoolean("nav", false)) onClose()   // 別のページへ移動する項目のときは、再生画面を閉じる
            return
        }
        val arr = m.optJSONArray("items") ?: return
        if (arr.length() == 0) { dismissMenu(); onClose(); return }
        val labels = Array(arr.length()) { i ->
            val o = arr.optJSONObject(i)
            (o?.optString("t") ?: "") + (if ((o?.optInt("s", 0) ?: 0) == 1) "   ›" else "")
        }
        dismissMenu()
        val b = android.app.AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        b.setItems(labels) { _, which -> command("menuitem", which.toDouble()) }
        b.setOnCancelListener { if (!menuSwitching) command("menucancel", Double.NaN) }
        val d = b.create()
        menuDialog = d
        try { d.show() } catch (_: Exception) { menuDialog = null }
    }

    /** ページから届いた状態(JSON)で、画面を更新する */
    fun update(json: String) {
        val o = try { JSONObject(json) } catch (_: Exception) { return }
        o.optJSONObject("menu")?.let { showMenu(it); return }
        if (!o.optBoolean("ok", false)) {
            titleTv.text = "再生中の曲がありません"
            artistTv.text = ""
            return
        }
        titleTv.text = o.optString("t")
        artistTv.text = o.optString("a")
        posTv.text = o.optString("pos")
        durTv.text = o.optString("dur")
        if (!dragging) seek.progress = (o.optDouble("f", 0.0) * 1000).toInt().coerceIn(0, 1000)
        playBtn.text = if (o.optBoolean("pl", false)) "❚❚" else "▶\uFE0E"
        // 絵は、メイン画面(Spotify 本体)のボタンのものをそのまま使う。取れなかったときは内蔵の絵
        o.optJSONObject("shI")?.let { applyIcon(shuffleBtn, it) }
        o.optJSONObject("rpI")?.let { applyIcon(repeatBtn, it) }
        // 本体の絵が取れたら、それを表示する。取れていないあいだは、代わりの文字を出す
        o.optJSONObject("lyI")?.let { lyricsFb.visibility = if (applyIcon(lyricsIcon, it)) View.GONE else View.VISIBLE }
        o.optJSONObject("quI")?.let { queueFb.visibility = if (applyIcon(queueIcon, it)) View.GONE else View.VISIBLE }
        shuffleBtn.setActive(o.optBoolean("sh", false))
        repeatBtn.setActive(o.optInt("rp", 0) != 0)
        val liked = o.optBoolean("lk", false)
        likeBtn.liked = liked
        val c = o.optString("c")
        val link = o.optString("h")
        if (o.optBoolean("ad", false)) {
            // 広告のあいだは、広告の画像を出さずに、黒くしておく
            if (coverUrl != "ad") { coverUrl = "ad"; cover.setImageDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK)) }
        } else if (c.isNotEmpty() && c != coverUrl) {
            coverUrl = c
            loadCover(c, link)
        }
    }

    private fun applyIcon(v: PathIconView, o: JSONObject): Boolean {
        val arr = o.optJSONArray("p") ?: return false
        val list = ArrayList<String>()
        for (i in 0 until arr.length()) list.add(arr.optString(i))
        return v.setIcon(list, o.optString("v", "0 0 16 16"), o.optInt("e", 0) == 1)
    }

    /**
     * 下のバーの画像は小さい(64px など)ので、大きい版を読む。
     * URL の置き換えで大きくならない時は、曲やアルバムのリンクから画像を問い合わせる。
     */
    private fun loadCover(url: String, link: String) {
        Thread {
            var bmp = fetchImage(largeImageUrl(url))
            if (bmp == null || bmp.width < 250) {
                val found = lookupThumbnail(link)?.let { fetchImage(largeImageUrl(it)) ?: fetchImage(it) }
                if (found != null && found.width > (bmp?.width ?: 0)) bmp = found
            }
            val result = bmp ?: fetchImage(url)
            android.util.Log.i("NarraMedia", "cover ${url.substringAfter("//").take(60)} -> ${result?.width}x${result?.height}")
            if (result != null) main.post { if (url == coverUrl) cover.setImageBitmap(result) }
        }.start()
    }

    /** Spotify の画像URLは、途中の8文字が大きさを表す(…b273=640px) */
    private fun largeImageUrl(url: String): String =
        url.replace(Regex("(/image/ab67616d)[0-9a-f]{8}"), "$1" + "0000b273")
            .replace(Regex("(/image/ab676161)[0-9a-f]{8}"), "$1" + "0000e5eb")

    private fun download(url: String): ByteArray? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 10000
        conn.setRequestProperty("User-Agent", Http.UA)
        try {
            if (conn.responseCode == 200) conn.inputStream.use { it.readBytes() } else null
        } finally { conn.disconnect() }
    } catch (_: Exception) { null }

    private fun fetchImage(url: String) =
        download(url)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }

    private fun lookupThumbnail(link: String): String? {
        val path = Regex("/(track|album|episode|show|playlist|artist)/[A-Za-z0-9]+").find(link)?.value ?: return null
        val body = download("https://open.spotify.com/oembed?url=https://open.spotify.com$path") ?: return null
        return runCatching { JSONObject(String(body)).optString("thumbnail_url") }.getOrNull()?.takeIf { it.startsWith("https://") }
    }
}


/** お気に入りの印(丸の中にチェック)。登録済みは緑の塗りつぶし、未登録は灰色の枠 */
class LikeMark(context: Context) : View(context) {
    var liked = false
        set(v) {
            if (field == v) return
            field = v
            invalidate()
        }
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

    init { isClickable = true }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val d = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f
        val r = 12f * d
        paint.style = if (liked) android.graphics.Paint.Style.FILL else android.graphics.Paint.Style.STROKE
        paint.strokeWidth = 2f * d
        paint.color = if (liked) 0xFF1ED760.toInt() else 0xFFB3B3B3.toInt()
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = 2.4f * d
        if (liked) {
            paint.color = 0xFF000000.toInt()
            canvas.drawLine(cx - 5.5f * d, cy + 0.5f * d, cx - 1.5f * d, cy + 4.5f * d, paint)
            canvas.drawLine(cx - 1.5f * d, cy + 4.5f * d, cx + 6f * d, cy - 3.5f * d, paint)
        } else {
            canvas.drawLine(cx - 6f * d, cy, cx + 6f * d, cy, paint)
            canvas.drawLine(cx, cy - 6f * d, cx, cy + 6f * d, paint)
        }
    }
}

/**
 * SVG の path(Spotify 本体のボタンの絵)をそのまま描く部品。
 * 選択中は緑色になり、メイン画面と同じように絵の下に小さな点を出す。
 */
class PathIconView(context: Context, private val sizeDp: Int, fallback: List<String>) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var paths: List<Path> = emptyList()
    private var vbX = 0f
    private var vbY = 0f
    private var vbW = 16f
    private var vbH = 16f
    private var sig = ""
    private var active = false
    private var color = 0xFFB3B3B3.toInt()
    private var fixedColor = false

    init {
        isClickable = true
        if (fallback.isNotEmpty()) setIcon(fallback, "0 0 16 16", false)
        applyColor()
    }

    /** 絵を差し替える。同じ絵なら何もしない。描ける絵が無いときは false */
    fun setIcon(ds: List<String>, viewBox: String, evenOdd: Boolean): Boolean {
        val key = ds.joinToString("|") + "#" + viewBox + "#" + evenOdd
        if (key == sig) return paths.isNotEmpty()
        val list = ArrayList<Path>()
        for (d in ds) {
            try {
                val p = PathParser.createPathFromPathData(d) ?: continue
                p.fillType = if (evenOdd) Path.FillType.EVEN_ODD else Path.FillType.WINDING
                list.add(p)
            } catch (_: Exception) { }
        }
        if (list.isEmpty()) return paths.isNotEmpty()
        val nums = viewBox.trim().split(Regex("[ ,]+")).mapNotNull { it.toFloatOrNull() }
        if (nums.size == 4 && nums[2] > 0f && nums[3] > 0f) {
            vbX = nums[0]; vbY = nums[1]; vbW = nums[2]; vbH = nums[3]
        }
        sig = key
        paths = list
        invalidate()
        return true
    }

    fun setActive(on: Boolean) {
        if (active == on) return
        active = on
        applyColor()
    }

    /** 選択状態に関係なく、色を固定する(歌詞・プレイリストの小さな絵用) */
    fun setColor(c: Int) {
        fixedColor = true
        color = c
        applyColor()
    }

    private fun applyColor() {
        if (!fixedColor) color = if (active) 0xFF1DB954.toInt() else 0xFFB3B3B3.toInt()
        paint.color = color
        dotPaint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (paths.isEmpty()) return
        val size = context.dp(sizeDp).toFloat()
        val scale = size / maxOf(vbW, vbH)
        val cx = width / 2f
        val cy = height / 2f - (if (fixedColor) 0f else context.dp(3).toFloat())
        canvas.save()
        canvas.translate(cx - vbW * scale / 2f, cy - vbH * scale / 2f)
        canvas.scale(scale, scale)
        canvas.translate(-vbX, -vbY)
        for (p in paths) canvas.drawPath(p, paint)
        canvas.restore()
        if (active && !fixedColor) canvas.drawCircle(cx, cy + size / 2f + context.dp(5), context.dp(2).toFloat(), dotPaint)
    }
}


/**
 * 曲名の表示。長くて入りきらないときは、左へ流す。
 * 最後の文字が左端まで流れきって見えなくなってから、少し待って、最初から表示し直す(チラつきを減らすため)。
 */
class ScrollingTitle(context: Context) : FrameLayout(context) {
    val tv = TextView(context)
    private val handler = Handler(Looper.getMainLooper())
    private var anim: android.animation.ObjectAnimator? = null
    private var fade: android.animation.ObjectAnimator? = null
    private val step = Runnable { startScroll() }

    var text: String = ""
        set(v) {
            if (field == v) return
            field = v
            tv.text = v
            requestLayout()
            restart()
        }

    init {
        clipChildren = true
        tv.setSingleLine(true)
        tv.ellipsize = null
        addView(tv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // 文字は、枠の幅に関係なく、全部の長さで測る
        tv.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(resolveSize(tv.measuredWidth, widthMeasureSpec), resolveSize(tv.measuredHeight, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        tv.layout(0, 0, tv.measuredWidth, tv.measuredHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        restart()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restart()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private fun stop() {
        handler.removeCallbacks(step)
        anim?.cancel(); anim = null
        fade?.cancel(); fade = null
        tv.translationX = 0f
        tv.alpha = 1f
    }

    private fun restart() {
        stop()
        // 入りきらないときだけ、少し待ってから流し始める
        if (width > 0 && tv.measuredWidth > width) handler.postDelayed(step, 1500)
    }

    private fun startScroll() {
        if (!isAttachedToWindow || width <= 0) return
        val dist = tv.measuredWidth.toFloat()          // 最後の文字が左端から出きるまでの距離
        if (dist <= width) return
        val speed = resources.displayMetrics.density * 55f   // 1秒あたりの移動(dp相当)
        val a = android.animation.ObjectAnimator.ofFloat(tv, "translationX", 0f, -dist)
        a.duration = (dist / speed * 1000f).toLong()
        a.interpolator = android.view.animation.LinearInterpolator()
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (cancelled) return
                // 完全に見えなくなったので、少し間をおいて、最初の位置から、ふわっと表示し直す
                handler.postDelayed({
                    if (!isAttachedToWindow) return@postDelayed
                    tv.translationX = 0f
                    tv.alpha = 0f
                    val f = android.animation.ObjectAnimator.ofFloat(tv, "alpha", 0f, 1f)
                    f.duration = 350
                    fade = f
                    f.start()
                    handler.postDelayed(step, 1800)
                }, 400)
            }
        })
        anim = a
        a.start()
    }
}
