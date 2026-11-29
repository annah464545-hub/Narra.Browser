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
function prune(o){
  try{
    if(!o||typeof o!=='object') return o;
    if(o.adPlacements!==undefined) delete o.adPlacements;
    if(o.playerAds!==undefined) delete o.playerAds;
    if(o.adSlots!==undefined) delete o.adSlots;
    if(o.playerResponse&&typeof o.playerResponse==='object') prune(o.playerResponse);
    if(Array.isArray(o)){ for(var i=0;i<o.length;i++){ var x=o[i]; if(x&&typeof x==='object'&&(x.playerResponse||x.adPlacements||x.playerAds||x.adSlots)) prune(x); } }
  }catch(e){}
  return o;
}
var PRUNE=@@PRUNE@@;
if(PRUNE){
  try{
    var _parse=JSON.parse;
    JSON.parse=function(){ return prune(_parse.apply(this,arguments)); };
  }catch(e){}
  try{
    var _json=Response.prototype.json;
    Response.prototype.json=function(){ return _json.apply(this,arguments).then(prune); };
  }catch(e){}
  try{
    var _ipr;
    Object.defineProperty(window,'ytInitialPlayerResponse',{configurable:true,get:function(){ return _ipr; },set:function(v){ _ipr=prune(v); }});
  }catch(e){}
}
var CSS='ytd-ad-slot-renderer,ytd-in-feed-ad-layout-renderer,ytd-display-ad-renderer,ytd-promoted-sparkles-web-renderer,ytd-promoted-video-renderer,ytd-banner-promo-renderer,'+
  'ytd-player-legacy-desktop-watch-ads-renderer,#masthead-ad,#player-ads,.ytp-ad-module,.ytp-ad-overlay-container,.video-ads,'+
  'ad-slot-renderer,ytm-promoted-sponsored-banner-renderer,ytm-promoted-video-renderer,ytm-companion-ad-renderer,ytm-companion-slot,'+
  'ytm-statement-banner-renderer,.ytm-mobile-companion-slot{display:none!important;}';
function addCss(){
  try{ var s=document.createElement('style'); s.textContent=CSS; (document.head||document.documentElement).appendChild(s); }catch(e){}
}
try{
  if(document.documentElement){ addCss(); }
  else { var mo=new MutationObserver(function(m,o){ if(document.documentElement){ o.disconnect(); addCss(); } }); mo.observe(document,{childList:true}); }
}catch(e){}
var adActive=false, prevMuted=false, prevRate=1;
setInterval(function(){
  try{
    var p=document.querySelector('.html5-video-player');
    var v=document.querySelector('video.html5-main-video')||document.querySelector('video');
    var showing=!!(p&&p.classList.contains('ad-showing'));
    if(showing&&v){
      if(!adActive){ adActive=true; prevMuted=v.muted; prevRate=v.playbackRate; }
      v.muted=true; v.playbackRate=16;
      if(isFinite(v.duration)&&v.duration>0&&v.currentTime<v.duration-0.1){ v.currentTime=v.duration; }
      var b=document.querySelector('.ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-ad-skip-button-container button');
      if(b) b.click();
    } else if(adActive&&v){
      adActive=false; v.muted=prevMuted; v.playbackRate=prevRate;
    }
    var c=document.querySelector('.ytp-ad-overlay-close-button');
    if(c) c.click();
  }catch(e){}
},400);
})();
"""
}
