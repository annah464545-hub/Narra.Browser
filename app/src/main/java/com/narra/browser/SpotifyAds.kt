package com.narra.browser

/**
 * Spotify(open.spotify.com)の音声広告を、早送りして終わらせるスクリプト(ページの読み込み前に差し込む)。
 *  1. 広告の検知: 「今再生中」の表示(aria-label などの「広告」「Advertisement」)、メディアセッションの曲名、
 *     ページのタイトル、「次へ」ボタンが無効＋曲へのリンクが無い、という複数の手がかりで判定する
 *  2. 広告中は、再生中のメディア要素を ミュート＋16倍速 にする(モード2はさらに終端へシーク)
 *  3. 広告が終わったら、ミュートと再生速度を元に戻す(戻らなくなる事故を避けるため、120秒を超えたら強制的に戻す)
 * Spotify 側の画面仕様が変わると検知できなくなることがあります。経過は、メニューの
 * 「Spotify 広告スキップの記録を見る」で確認できます。
 * 注意: JavaScript 部分は Kotlin の raw 文字列なので、ドル記号(テンプレート記号)を使わないこと。
 */
object SpotifyAds {
    val ORIGINS = setOf("https://open.spotify.com")

    /** mode: 1=ミュート＋16倍速 / 2=さらに広告の終端へシーク(実験的) / 3=16倍速のみ(ミュートしない) */
    fun js(mode: Int): String = JS.replace("@@MODE@@", mode.coerceIn(1, 3).toString())

    private const val JS = """
(function(){
try{
  if(window.__narraAdSkipInstalled) return;
  window.__narraAdSkipInstalled=true;
  var MODE=@@MODE@@;
  var AD_WORDS={'advertisement':1,'advertisements':1,'sponsored':1,'広告':1,'スポンサー':1,'スポンサード':1};
  var logs=window.__narraAdLog=window.__narraAdLog||[];
  var T0=Date.now();
  function log(m){ try{ logs.push('+'+(Math.round((Date.now()-T0)/100)/10)+'s '+m); if(logs.length>150) logs.shift(); }catch(e){} }
  function DOC(){ try{ var t=window.top.document; if(t) return t; }catch(e){} return document; }
  function norm(s){ return String(s==null?'':s).replace(/\s+/g,' ').trim().toLowerCase(); }
  function isWord(s){ return !!AD_WORDS[norm(s)]; }
  function segHit(s){ var a=String(s||'').split(/\s*[•·|–—-]\s*/); for(var i=0;i<a.length;i++){ if(isWord(a[i])) return true; } return false; }

  // ---- メディア要素の収集(DOM 内 + play() された要素) ----
  var els=[];
  function track(el){ try{ if(el && els.indexOf(el)<0){ els.push(el); if(els.length>30) els.shift(); } }catch(e){} return el; }
  try{
    var P=window.HTMLMediaElement && HTMLMediaElement.prototype;
    if(P && P.play){ var op=P.play; P.play=function(){ track(this); return op.apply(this,arguments); }; }
  }catch(e){}
  function allMedia(){
    var out=[];
    try{ var q=document.querySelectorAll('audio,video'); for(var i=0;i<q.length;i++) out.push(q[i]); }catch(e){}
    for(var j=0;j<els.length;j++){ if(out.indexOf(els[j])<0) out.push(els[j]); }
    return out;
  }
  function playingNow(){
    var m=allMedia();
    for(var i=0;i<m.length;i++){ if(!m[i].paused && !m[i].ended) return m[i]; }
    return null;
  }

  // ---- 広告の検知 ----
  function widget(){ var d=DOC(); return d.querySelector('[data-testid="now-playing-widget"]')||d.querySelector('footer')||null; }
  function nextBtn(){ return DOC().querySelector('[data-testid="control-button-skip-forward"]'); }
  function btnDisabled(b){ return !!b && (b.disabled===true || b.getAttribute('aria-disabled')==='true'); }
  function trackLink(w){ try{ return w ? w.querySelector('a[data-testid="context-item-link"]') : null; }catch(e){ return null; } }
  function detect(){
    var w=widget();
    if(w){
      try{ if(w.querySelector('[data-testid*="-ad-"],[data-testid*="ad-title"],[data-testid*="ad-subtitle"]')) return 'dom-testid'; }catch(e){}
      try{
        var n=w.querySelectorAll('[aria-label]');
        for(var i=0;i<n.length && i<60;i++){ if(isWord(n[i].getAttribute('aria-label'))) return 'dom-aria'; }
      }catch(e){}
    }
    var text='';
    try{ var md=navigator.mediaSession && navigator.mediaSession.metadata; if(md && isWord(md.title)) text='ms'; }catch(e){}
    if(!text){ try{ if(segHit(DOC().title)) text='title'; }catch(e){} }
    var dis=btnDisabled(nextBtn());
    var link=trackLink(w);
    var pm=playingNow();
    var dur=(pm && isFinite(pm.duration)) ? pm.duration : 0;
    // 曲名が「広告」の曲を誤検知しないよう、文字の手がかりだけの場合は、もう一つ別の手がかりがあるときだけ広告とみなす
    if(text && (dis || (w && !link) || (dur>0 && dur<=90))) return text+'+corr';
    if(pm && w && dis && !link && dur>0 && dur<=90) return 'struct';
    return '';
  }

  // ---- 早送り / 元に戻す ----
  function applyAd(el){
    var s=el.__nsSaved;
    if(!s){ s=el.__nsSaved={m:el.muted, r:el.playbackRate, seeked:false, t:Date.now()}; }
    try{ if(MODE!==3 && !el.muted) el.muted=true; }catch(e){}
    try{ if(el.playbackRate!==16) el.playbackRate=16; }catch(e){ try{ el.playbackRate=8; }catch(e2){} }
    if(MODE===2 && !s.seeked && Date.now()-s.t>1200){
      var d=el.duration;
      if(isFinite(d) && d>0 && d<=120 && el.currentTime<d-0.4){
        s.seeked=true;
        try{ el.currentTime=Math.max(0,d-0.3); log('広告の終端へシーク '+d.toFixed(1)+'秒'); }catch(e){ log('シーク失敗 '+e); }
      }
    }
  }
  function restoreAll(why){
    var m=allMedia();
    for(var i=0;i<m.length;i++){
      var el=m[i], s=el.__nsSaved;
      if(!s) continue;
      try{ el.playbackRate=(s.r>0 && s.r<=4) ? s.r : 1; }catch(e){}
      try{ if(MODE!==3) el.muted=s.m; }catch(e){}
      el.__nsSaved=null;
    }
    log('通常の再生に戻しました('+why+')');
  }

  // ---- 状態の記録(広告を見逃したとき、原因をたどるため) ----
  var lastSample=0;
  function sample(){
    var now=Date.now();
    if(now-lastSample<30000) return;
    var pm=playingNow();
    if(!pm) return;
    lastSample=now;
    var w=widget(), wt='';
    try{ wt=norm(w ? w.innerText : '').slice(0,60); }catch(e){}
    log('状態 title='+String(DOC().title).slice(0,40)+' / 表示='+wt+' / 次へ無効='+btnDisabled(nextBtn())+' / 曲リンク='+(!!trackLink(w))+' / 長さ='+(isFinite(pm.duration)?pm.duration.toFixed(0):'?')+'秒');
  }

  // ---- 監視ループ ----
  var posN=0, negN=0, active=false, since=0, suppressed=false, count=0;
  function tick(){
    var sig='';
    try{ sig=detect(); }catch(e){}
    if(sig){ posN++; negN=0; } else { negN++; posN=0; }
    var strong=(sig==='dom-testid' || sig==='dom-aria');
    if(!active){
      if(sig && !suppressed && (strong || posN>=2)){
        active=true; since=Date.now(); count++;
        var pm0=playingNow();
        log('広告を検知('+sig+') #'+count+' モード='+MODE+' title='+String(DOC().title).slice(0,30)+' 長さ='+((pm0 && isFinite(pm0.duration))?pm0.duration.toFixed(1):'?')+'秒');
      }
    } else {
      if(!sig && negN>=2){
        active=false;
        restoreAll('広告の終了 '+(Math.round((Date.now()-since)/100)/10)+'秒');
      } else if(Date.now()-since>120000){
        active=false; suppressed=true;
        restoreAll('120秒を超えたため、誤検知とみなして停止');
      }
    }
    if(!sig && suppressed && negN>=2) suppressed=false;
    if(active){
      var m=allMedia();
      for(var i=0;i<m.length;i++){ var el=m[i]; if(!el.paused || el.__nsSaved) applyAd(el); }
    } else {
      sample();
    }
  }
  setInterval(tick,150);
  ['playing','loadedmetadata','durationchange','emptied','ratechange'].forEach(function(ev){
    try{ document.addEventListener(ev,function(){ try{ tick(); }catch(e){} },true); }catch(e){}
  });
  window.__narraAdSkipState=function(){ return {mode:MODE, active:active, count:count, suppressed:suppressed}; };
  log('広告スキップを開始 モード='+MODE+(window===window.top?' (本体フレーム)':' (子フレーム)'));
}catch(e){}
})();
"""
}
