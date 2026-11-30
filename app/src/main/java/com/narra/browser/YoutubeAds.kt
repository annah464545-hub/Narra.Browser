package com.narra.browser

/**
 * YouTube の広告を、ページ側で取り除くスクリプト(ページの読み込み前に差し込む)。
 *  1. プレイヤーの応答データ(JSON)から広告の指定(adPlacements / playerAds / adSlots)を削除
 *  2. 広告枠を CSS で非表示
 *  3. それでも広告が始まったとき、早送りして終わらせ、スキップボタンを押す
 * YouTube 側の仕様変更で効かなくなることがあります。
 */
object YoutubeAds {
    // 注意: オリジンは完全一致。m.youtube.com / www.youtube.com / music.youtube.com をまとめて指定するためワイルドカードを使う
    val ORIGINS = setOf("https://*.youtube.com", "https://youtube.com", "https://www.youtube-nocookie.com")

    fun isYoutubeHost(h: String?): Boolean =
        h != null && (h == "youtube.com" || h.endsWith(".youtube.com") || h == "youtube-nocookie.com" || h.endsWith(".youtube-nocookie.com"))

    /** YouTube 自身が使う(=広告ブロックの対象にしない)ホストか */
    fun isYoutubeOwned(h: String?): Boolean {
        if (h == null) return false
        val d = FilterEngine.regDomain(h)
        return d == "youtube.com" || d == "youtu.be" || d == "youtube-nocookie.com" || d == "googlevideo.com" ||
            d == "ytimg.com" || d == "ggpht.com" || d == "gstatic.com" || d == "googleapis.com" ||
            d == "google.com" || d == "googleusercontent.com"
    }

    /** mode: 1=自動スキップと広告枠の非表示のみ(YouTube のデータには手を付けない) / 2=広告データの除去も行う */
    fun js(mode: Int): String = JS.replace("@@PRUNE@@", if (mode >= 2) "true" else "false")

    private const val JS = """
(function(){
if(window.__narraYt) return; window.__narraYt=1;
var LOG=window.__narraYtLog=[];
var T0=Date.now();
function log(m){ try{ if(LOG.length>=700) LOG.splice(0,200); LOG.push(((Date.now()-T0)/1000).toFixed(1)+'s '+m); }catch(e){} }
var winUntil=0, wLog=0, nLog=0, switchStart=0, waitSince=0, lastWaitLog=0;   // winUntil: 動画切替の応答(広告データ除去)から再生開始までの間だけ、タイマーを詳しく記録する
log('script start mode='+(@@PRUNE@@?'strong':'light')+' '+location.href.slice(0,80));
function prune(o){
  try{
    if(!o||typeof o!=='object') return o;
    var hit=false, ks=['adPlacements','playerAds','adSlots'];
    for(var q=0;q<ks.length;q++){
      if(o[ks[q]]!==undefined){ o.no_ads=o[ks[q]]; delete o[ks[q]]; hit=true; }   // キー名だけ付け替える
    }
    if(hit){ log('pruned ad data'); winUntil=Date.now()+25000; wLog=0; }
    if(o.playerResponse&&typeof o.playerResponse==='object') prune(o.playerResponse);
    if(Array.isArray(o)){ for(var i=0;i<o.length;i++){ var x=o[i]; if(x&&typeof x==='object'&&(x.playerResponse||x.adPlacements||x.playerAds||x.adSlots)) prune(x); } }
  }catch(e){}
  return o;
}
var PRUNE=@@PRUNE@@;
if(PRUNE){
  // Proxy で包むと toString() が "[native code]" のままになり、差し替えを見つけられにくい
  try{
    var _parse=JSON.parse;
    JSON.parse=new Proxy(_parse,{apply:function(t,th,a){ return prune(Reflect.apply(t,th,a)); }});
  }catch(e){}
  try{
    var _json=Response.prototype.json;
    Response.prototype.json=new Proxy(_json,{apply:function(t,th,a){ return Reflect.apply(t,th,a).then(prune); }});
  }catch(e){}
  try{
    var _ipr;
    Object.defineProperty(window,'ytInitialPlayerResponse',{configurable:true,get:function(){ return _ipr; },set:function(v){ _ipr=prune(v); }});
  }catch(e){}
}
// 診断+対策: 動画の切替中に使われるタイマーを記録する。
// 強めのときだけ、「17000ms かつ bind された関数([native code])」のタイマーを即時に近づける
// (uBlock Origin の公開ルール nano-stb, [native code], 17000, 0.001 と同じ考え方)
try{
  var _st=window.setTimeout;
  window.setTimeout=new Proxy(_st,{apply:function(t,th,a){
    try{
      var d=+a[1];
      if(d>=1000&&d<=60000){
        var inWin=Date.now()<winUntil;
        var src=''; try{ src=(typeof a[0]==='function')?Function.prototype.toString.call(a[0]):String(a[0]); }catch(e){}
        if(PRUNE&&d===17000&&src.indexOf('[native code]')>=0){ a[1]=0.001; log('timer BOOSTED 17000ms'); }
        else if(inWin&&wLog<60){ wLog++; log('W-timer '+d+'ms fn='+src.replace(/\s+/g,' ').slice(0,90)); }
        else if(!inWin&&nLog<20){ nLog++; log('timer '+d+'ms fn='+src.replace(/\s+/g,' ').slice(0,60)); }
      }
    }catch(e){}
    return Reflect.apply(t,th,a);
  }});
}catch(e){}
var CSS='ytd-ad-slot-renderer,ytd-in-feed-ad-layout-renderer,ytd-display-ad-renderer,ytd-promoted-sparkles-web-renderer,ytd-promoted-video-renderer,ytd-banner-promo-renderer,'+
  'ytd-player-legacy-desktop-watch-ads-renderer,#masthead-ad,#player-ads,.ytp-ad-overlay-container,'+
  'ad-slot-renderer,ytm-promoted-sponsored-banner-renderer,ytm-promoted-video-renderer,ytm-companion-ad-renderer,ytm-companion-slot,'+
  'ytm-statement-banner-renderer,.ytm-mobile-companion-slot{display:none!important;}';
function addCss(){
  try{ var s=document.createElement('style'); s.textContent=CSS; (document.head||document.documentElement).appendChild(s); }catch(e){}
}
try{
  if(document.documentElement){ addCss(); }
  else { var mo=new MutationObserver(function(m,o){ if(document.documentElement){ o.disconnect(); addCss(); } }); mo.observe(document,{childList:true}); }
}catch(e){}

// 診断用: 動画の読み込みの経過を記録(再生開始が遅い原因を調べるため)
try{
  var evs=['loadstart','loadedmetadata','canplay','playing','waiting','emptied','ended','error'];
  for(var k=0;k<evs.length;k++){
    document.addEventListener(evs[k],function(e){
      try{ var v=e.target; if(v&&v.tagName==='VIDEO'){ if(e.type==='loadstart'){ recovered=false; lastT=-1; lastMove=Date.now(); if(!(pl0()))waitSince=Date.now(); } var pl=document.querySelector('.html5-video-player'); var ad=pl&&(pl.classList.contains('ad-showing')||pl.classList.contains('ad-interrupting')); if(e.type==='emptied'&&!ad&&!switchStart){ switchStart=Date.now(); }
          if(e.type==='playing'&&!ad){ if(switchStart){ var dt=(Date.now()-switchStart)/1000; log('WAIT '+dt.toFixed(1)+'s (切替から再生まで)'); switchStart=0; } waitSince=0; }
          if(e.type==='playing'&&!ad&&winUntil){ log('switch done'); winUntil=0; } log('video '+e.type+(ad?' [ad]':'')+' t='+(v.currentTime||0).toFixed(1)+'/'+(isFinite(v.duration)?v.duration.toFixed(1):'?')); } }catch(x){}
    },true);
  }
}catch(e){}

function pl0(){ var q=document.querySelector('.html5-video-player'); return !!(q&&(q.classList.contains('ad-showing')||q.classList.contains('ad-interrupting'))); }
try{
  new PerformanceObserver(function(list){
    var es=list.getEntries();
    for(var i=0;i<es.length;i++){
      var e=es[i];
      try{
        var ttfb=e.responseStart-e.requestStart;
        var u=''; try{ var x=new URL(e.name); u=x.hostname+x.pathname.slice(0,36); }catch(_){ u=String(e.name).slice(0,50); }
        if(ttfb>1500||(String(e.name).indexOf('youtubei')>=0&&e.duration>800)){ log('RES '+(e.duration/1000).toFixed(1)+'s ttfb='+(ttfb/1000).toFixed(1)+'s '+u); }
      }catch(x2){}
    }
  }).observe({type:'resource',buffered:true});
}catch(e){}
var adActive=false, adSince=0, lastLog=0, prevMuted=false, prevRate=1, recovered=false, lastT=-1, lastMove=0;
function isAd(p){ return !!(p&&(p.classList.contains('ad-showing')||p.classList.contains('ad-interrupting'))); }
function findSkip(){
  var b=document.querySelector('.ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-ad-skip-button-container button,.ytp-ad-skip-button-slot button');
  if(b) return b;
  var c=document.querySelectorAll('.video-ads button,.ytp-ad-module button,.ytp-ad-player-overlay-layout button');
  for(var i=0;i<c.length;i++){
    var t=(c[i].textContent||'')+' '+(c[i].getAttribute('aria-label')||'');
    if(/スキップ|skip/i.test(t)&&String(c[i].className).indexOf('overlay-close')<0) return c[i];
  }
  return null;
}
function bufferedEnd(v){ try{ return v.buffered.length?v.buffered.end(v.buffered.length-1):0; }catch(e){ return 0; } }
function tick(){
  try{
    var p=document.querySelector('.html5-video-player');
    var v=document.querySelector('video.html5-main-video')||document.querySelector('video');
    if(isAd(p)&&v){
      var now=Date.now();
      if(!adActive){
        adActive=true; adSince=now; prevMuted=v.muted; prevRate=v.playbackRate; recovered=false; lastT=-1; lastMove=now;
        log('AD START dur='+v.duration+' t='+v.currentTime+' ready='+v.readyState);
      }
      v.muted=true;
      try{ if(v.playbackRate!==16) v.playbackRate=16; }catch(e){}
      var b=findSkip();
      if(b){ try{ b.click(); }catch(e){} }
      var dur=v.duration, cur=v.currentTime||0, be=bufferedEnd(v);
      // 終端まで読み込み済みのときだけ、終端へ飛ぶ。未読み込みの位置へ飛ぶと読み込みが止まり、約10秒待たされる
      if(isFinite(dur)&&dur>0&&be>=dur-0.3&&cur<dur-0.1){ try{ v.currentTime=dur; log('jump to end (buffered '+be.toFixed(1)+')'); }catch(e){} }
      if(v.paused){ try{ v.play(); }catch(e){} }
      // 進まなくなったら一度だけ、少し戻して再開させる
      if(Math.abs(cur-lastT)>0.01){ lastT=cur; lastMove=now; }
      else if(now-lastMove>2500&&!recovered){
        var acted=false;
        try{
          if(isFinite(dur)&&cur>=dur-0.1){ v.currentTime=Math.max(0,dur-1); acted=true; }
          else if(cur>0.5){ v.currentTime=cur-0.3; acted=true; }
          v.play();
        }catch(e){}
        if(acted) recovered=true;
        lastMove=now;
        log('stall t='+cur.toFixed(1)+' ready='+v.readyState+' recovered='+acted);
      }
      if(now-lastLog>2000){
        lastLog=now;
        log('ad t='+cur.toFixed(1)+'/'+(isFinite(dur)?dur.toFixed(1):'?')+' buf='+be.toFixed(1)+' ready='+v.readyState+' paused='+v.paused+' rate='+v.playbackRate+' skipBtn='+(b?'yes':'no'));
      }
    } else if(adActive&&v){
      adActive=false; v.muted=prevMuted; v.playbackRate=prevRate;
      log('AD END after '+(Date.now()-adSince)+'ms');
    }
    var c=document.querySelector('.ytp-ad-overlay-close-button');
    if(c) c.click();
  }catch(e){}
}
setInterval(tick,150);
setInterval(function(){
  try{
    if(!waitSince) return;
    var now=Date.now();
    if(now-waitSince>3000&&now-lastWaitLog>2000){
      lastWaitLog=now;
      var v=document.querySelector('video.html5-main-video')||document.querySelector('video');
      var q=document.querySelector('.html5-video-player');
      log('WAITING '+((now-waitSince)/1000).toFixed(0)+'s ready='+(v?v.readyState:'-')+' net='+(v?v.networkState:'-')+' cls='+(q?String(q.className).replace(/\\s+/g,' ').slice(0,90):'-'));
    }
  }catch(e){}
},1000);
})();
"""
}
