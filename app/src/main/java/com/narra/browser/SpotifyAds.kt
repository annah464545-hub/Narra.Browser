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
  // アプリ側が、広告の音声の通信を無音に差し替えたときに呼ばれる(ページの表示では見分けられない広告の目印)
  var nativeHitT=0;
  window.__narraAdHit=function(){ nativeHitT=Date.now(); try{ tick(); }catch(e){} };
  function nativeSig(){
    if(!nativeHitT) return false;
    var age=Date.now()-nativeHitT;
    // 普通の曲(長さ30秒以上)が再生中になったら、差し替えから1秒以上たっていれば、広告は終わったとみなす
    var el=null; try{ el=playingNow(); }catch(e){}
    var d=el?el.duration:0;
    if(el && isFinite(d) && d>=30 && age>1000){ nativeHitT=0; return false; }
    return age<15000;   // 念のため、15秒で打ち切る
  }
  // ページの表示で見分けられる広告を優先する。見分けられないときだけ、アプリ側の知らせ(native)を使う。
  // native のときは、画像を隠すだけで、再生(音量・速度・位置)には一切触れない
  // (画像付きの広告は、早送りなどをすると、広告が終わらなくなることがあるため)
  function detect(){
    var s0=detectPage();
    if(s0) return s0;
    if(nativeSig()) return 'native';
    return '';
  }
  function detectPage(){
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

  // ---- 広告のジャケット画像を、黒く隠す ----
  // 注意: ページの中(DOM)の表示は、一切変えない。隠したり、上に重ねたりすると、Spotify が
  //       「広告が見えていない」と判断して、広告が終わらなくなるため。
  //       代わりに、アプリ側の黒い四角を、ミニプレーヤーのジャケット画像の位置に重ねる(ページからは見えない)。
  var maskHoldUntil=0;
  function postMask(on){
    try{
      if(!window.NarraSpPlayer || !window.NarraSpPlayer.state) return;
      var o=null;
      if(on){
        var c=document.querySelector('[data-testid="cover-art-container"]');
        if(c){ var r=c.getBoundingClientRect(); if(r.width>0 && r.height>0) o={x:r.left,y:r.top,w:r.width,h:r.height,vw:window.innerWidth||480}; }
      }
      window.NarraSpPlayer.state(JSON.stringify({adMask:o}));
    }catch(e){}
  }
  function setMask(on){
    try{ window.__narraAdNow=!!on; }catch(e){}
    try{ window.top.__narraAdNow=!!on; }catch(e){}
    postMask(on);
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

  // ---- 広告の音声ファイルIDの収集(アプリ側が、その音声の通信を無音に差し替えるために使う) ----
  var adIds=[], adKnown={}, adPending=false, adMsgs=0, adHits=0;
  function remember(v){
    if(typeof v!=='string' || v.length<16 || v.length>128 || /[^A-Za-z0-9_-]/.test(v) || adKnown[v]) return;
    adKnown[v]=1; adIds.push(v); adPending=true; adHits++;
    while(adIds.length>32){ delete adKnown[adIds.shift()]; }
    log('広告のファイルIDを取得 '+v.slice(0,8)+'…('+v.length+'文字)');
  }
  function flushIds(){
    if(!adPending) return;
    adPending=false;
    try{ if(typeof NarraSpotAd!=='undefined') NarraSpotAd.recAdIds(JSON.stringify(adIds)); }catch(e){}
  }
  function adFlag(v){
    if(v===true) return true;
    if(typeof v==='string'){ var u=v.toUpperCase(); return u==='AD' || u==='ADVERTISEMENT' || u==='TRUE'; }
    return false;
  }
  function isAdObj(o){
    var m=o.metadata;
    var c=[o.content_type,o.contentType,o.type,o.is_ad,o.isAd];
    if(m && typeof m==='object'){ c.push(m.content_type,m.contentType,m.is_ad,m.isAd,m.is_advertisement); }
    for(var i=0;i<c.length;i++){ if(adFlag(c[i])) return true; }
    return false;
  }
  var budget=0;
  function walk(o,depth,inAd){
    if(!o || typeof o!=='object' || depth>9 || budget--<=0) return;
    if(Array.isArray(o)){ for(var i=0;i<o.length;i++) walk(o[i],depth+1,inAd); return; }
    var ad=inAd || isAdObj(o);
    for(var k in o){
      var v=o[k];
      if(ad && /file_?ids?(?![a-z])/i.test(k)){
        if(typeof v==='string') remember(v);
        else if(Array.isArray(v)){
          for(var j=0;j<v.length;j++){
            var e=v[j];
            if(typeof e==='string') remember(e);
            else if(e && typeof e==='object'){ remember(e.file_id); remember(e.fileId); remember(e.id); }
          }
        }
      }
      if(v && typeof v==='object') walk(v,depth+1,ad);
    }
  }
  function inspectText(t){
    if(typeof t!=='string' || t.length>6000000) return;
    if(!/state_machine|stateMachine|is_ad|isAd|advertisement|"ad"/i.test(t)) return;
    var p=null; try{ p=JSON.parse(t); }catch(e){ return; }
    adMsgs++; budget=20000; walk(p,0,false); flushIds();
  }
  function inspectData(d){
    try{
      if(typeof d==='string') inspectText(d);
      else if(typeof Blob==='function' && d instanceof Blob){ if(d.size<=6000000) d.text().then(inspectText).catch(function(){}); }
      else if(typeof ArrayBuffer==='function' && d instanceof ArrayBuffer){ if(d.byteLength<=6000000) inspectText(new TextDecoder().decode(d)); }
    }catch(e){}
  }
  try{
    var of=window.fetch;
    if(typeof of==='function'){
      window.fetch=function(input){
        var p=of.apply(this,arguments);
        try{
          var url=(typeof input==='string') ? input : ((input && input.url) || '');
          if(/track-playback|connect-state|\/state|player\/v/.test(url)){
            Promise.resolve(p).then(function(res){ try{ res.clone().text().then(inspectText).catch(function(){}); }catch(e){} }).catch(function(){});
          }
        }catch(e){}
        return p;
      };
    }
  }catch(e){}
  try{
    var NWS=window.WebSocket;
    if(typeof NWS==='function' && !NWS.__nsAdWrapped){
      var WW=function(u,pr){
        var sk=(pr===undefined) ? new NWS(u) : new NWS(u,pr);
        try{ sk.addEventListener('message',function(ev){ inspectData(ev.data); }); }catch(e){}
        return sk;
      };
      WW.prototype=NWS.prototype;
      WW.CONNECTING=NWS.CONNECTING; WW.OPEN=NWS.OPEN; WW.CLOSING=NWS.CLOSING; WW.CLOSED=NWS.CLOSED;
      WW.__nsAdWrapped=true;
      window.WebSocket=WW;
    }
  }catch(e){}

  // ---- 監視ループ ----
  var posN=0, negN=0, active=false, since=0, suppressed=false, count=0;
  function tick(){
    var sig='';
    try{ sig=detect(); }catch(e){}
    if(sig){ posN++; negN=0; } else { negN++; posN=0; }
    var strong=(sig==='dom-testid' || sig==='dom-aria' || sig==='native');
    if(!active){
      if(sig && !suppressed && (strong || posN>=2)){
        active=true; since=Date.now(); count++; maskHoldUntil=0; setMask(true);
        var pm0=playingNow();
        log('広告を検知('+sig+') #'+count+' モード='+MODE+' title='+String(DOC().title).slice(0,30)+' 長さ='+((pm0 && isFinite(pm0.duration))?pm0.duration.toFixed(1):'?')+'秒');
      }
    } else {
      if(!sig && negN>=2){
        active=false; maskHoldUntil=Date.now()+1500;
        restoreAll('広告の終了 '+(Math.round((Date.now()-since)/100)/10)+'秒');
      } else if(Date.now()-since>120000){
        active=false; suppressed=true; maskHoldUntil=0; setMask(false);
        restoreAll('120秒を超えたため、誤検知とみなして停止');
      }
    }
    if(!sig && suppressed && negN>=2) suppressed=false;
    if(active){
      if(sig!=='native'){
        var m=allMedia();
        for(var i=0;i<m.length;i++){ var el=m[i]; if(!el.paused || el.__nsSaved) applyAd(el); }
      }
    } else {
      sample();
    }
    if(active){ postMask(true); }
    else if(maskHoldUntil){
      // 広告が終わった直後: 続けて2つ目の広告が来ることがあるので、黒い四角は、
      // 普通の曲(長さ60秒以上で再生中)が始まったと分かるか、1.5秒たつまで残す
      var pmH=null; try{ pmH=playingNow(); }catch(e){}
      var dH=pmH?pmH.duration:0;
      if(Date.now()>maskHoldUntil || (!sig && isFinite(dH) && dH>=60)){ maskHoldUntil=0; setMask(false); }
      else postMask(true);
    }
  }
  setInterval(tick,150);
  ['playing','loadedmetadata','durationchange','emptied','ratechange'].forEach(function(ev){
    try{ document.addEventListener(ev,function(){ try{ tick(); }catch(e){} },true); }catch(e){}
  });
  window.__narraAdSkipState=function(){ return {mode:MODE, active:active, count:count, suppressed:suppressed, adMsgs:adMsgs, adIds:adIds.length}; };
  log('広告スキップを開始 モード='+MODE+(window===window.top?' (本体フレーム)':' (子フレーム)')+' / ID収集用ブリッジ='+(typeof NarraSpotAd!=='undefined'?'有':'無'));
}catch(e){}
})();
"""
}
