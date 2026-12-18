package com.narra.browser

/**
 * YouTube で次の動画に切り替わるとき、出だしの雑音を消す(Spotify の曲送りと同じ方式)。
 * 音量を下げて端末もミュートし、新しい動画の再生が始まったら、すぐに音を戻す。
 * あわせて「続きを視聴しますか?」の確認画面に自動で答える。
 * きっかけは「次の動画」「前の動画」ボタンと、再生中の動画の読み直し(一覧から選ぶ・自動再生)。
 */
object YoutubeSkip {
    val JS = """
(function(){
  try{ if(window.top!==window || window.__narraYtSkip) return; }catch(e){ return; }
  window.__narraYtSkip=1;
  // ---- 動画の再生が始まったとき、ミュートで始まっていたら、音あり再生に戻す(動画ごとに1回だけ) ----
  var unmutedFor='';
  function storedMuted(){
    try{ var d=JSON.parse(localStorage.getItem('yt-player-volume')||'{}'); var v=JSON.parse(d.data||'{}'); return v.muted===true; }catch(e){ return false; }
  }
  document.addEventListener('playing',function(e){
    try{
      var el=e.target; if(!el || el.tagName!=='VIDEO' || location.pathname!=='/watch' || el!==mainVideo()) return;
      if(isAd()) return;   // 広告のミュートは広告の処理に任せ、本編が始まったときに確認する
      var id=location.search; if(unmutedFor===id) return; unmutedFor=id;
      setTimeout(function(){
        try{
          if(el.__sk || !el.muted || storedMuted()) return;   // 切り替え処理中・もともと音あり・利用者がミュートにしていた場合は、何もしない
          var pl=document.getElementById('movie_player');
          if(pl && pl.unMute) pl.unMute(); else el.muted=false;
          if(window.__narraYtLog) window.__narraYtLog.push('ミュートで始まったので、音ありに戻した');
        }catch(err){}
      },400);
    }catch(err){}
  },true);
  // ---- 確認画面の「指示」(youThereRenderer)を、動画情報から取り除く(画面そのものを出させない) ----
  function dropYouThere(o,d){
    if(!o || typeof o!=='object' || d>6) return;
    if(Array.isArray(o)){
      for(var i=o.length-1;i>=0;i--){ if(o[i] && o[i].youThereRenderer) o.splice(i,1); else dropYouThere(o[i],d+1); }
      return;
    }
    if(o.youThereRenderer) delete o.youThereRenderer;
    for(var k in o){ if(o[k] && typeof o[k]==='object') dropYouThere(o[k],d+1); }
  }
  try{
    JSON.parse=new Proxy(JSON.parse,{apply:function(t,th,a){
      var r=Reflect.apply(t,th,a);
      try{ if(typeof a[0]==='string' && a[0].indexOf('youThereRenderer')>=0) dropYouThere(r,0); }catch(e){}
      return r;
    }});
  }catch(e){}
  try{
    var origJson=Response.prototype.json;
    Response.prototype.json=function(){
      var url=String(this.url||'');
      return origJson.apply(this,arguments).then(function(o){
        try{ if(!url || /youtubei\/v1\/(player|next|get_watch)/.test(url)) dropYouThere(o,0); }catch(e){}
        return o;
      });
    };
  }catch(e){}
  // ページに最初から埋め込まれている動画情報
  document.addEventListener('DOMContentLoaded',function(){ try{ dropYouThere(window.ytInitialPlayerResponse,0); }catch(e){} });
  // ---- 「動画が一時停止されました。続きを視聴しますか?」に自動で「はい」と答える ----
  function answerPrompt(){
    try{
      var list=document.querySelectorAll('button,[role="button"],a');
      for(var i=0;i<list.length;i++){
        var b=list[i], t=String(b.textContent||'').trim();
        if(t!=='はい' && t!=='Yes') continue;
        // 近くの枠の文章が、視聴の確認のときだけ押す(ほかの「はい」は押さない)
        for(var p=b.parentElement, n=0; p && n<8; p=p.parentElement, n++){
          var s=String(p.textContent||'');
          if(s.length>200) break;
          if(/一時停止されました|続きを視聴|Video paused|Continue watching/i.test(s)){
            b.click();
            if(window.__narraYtLog) window.__narraYtLog.push('視聴の確認画面に「はい」と回答');
            setTimeout(function(){
              var v=document.querySelector('video');
              if(v && v.paused){ var r=v.play(); if(r && r.catch) r.catch(function(){}); }
            },500);
            return;
          }
        }
      }
    }catch(e){}
  }
  setInterval(answerPrompt,1000);
  // 止まった直後にも確認する。確認画面らしい枠が残っていれば、その構造を診断ログに残す
  document.addEventListener('pause',function(){
    setTimeout(answerPrompt,300);
    setTimeout(function(){
      try{
        var d=document.querySelectorAll('ytm-popup-container,dialog,[role="dialog"],[role="alertdialog"]');
        for(var i=0;i<d.length;i++){
          if(/一時停止されました|続きを視聴/.test(d[i].textContent||'') && window.__narraYtLog){
            window.__narraYtLog.push('確認画面の構造: '+String(d[i].outerHTML).slice(0,600)); break;
          }
        }
      }catch(e){}
    },1500);
  },true);
  // YouTube が持つ「最後に操作した時刻」を更新して、確認画面が出にくいようにする
  setInterval(function(){ try{ window._lact=Date.now(); }catch(e){} },60000);
  // SK_POS: この秒数まで再生できたら解除する。SK_REWIND: 頭に戻すと再バッファが起きるので false。
  var SK_POS=0.05, SK_LOW=0.0001, SK_GAP=40, SK_IN=30, SK_MAX=10000, SK_REWIND=false;
  var h=null, gen=0, timer=0;
  function log(m){ try{ if(window.__narraYtLog) window.__narraYtLog.push('曲送り: '+m); }catch(e){} }
  function skNative(ms){
    try{ if(window.NarraSpPlayer && window.NarraSpPlayer.state) window.NarraSpPlayer.state(JSON.stringify({skipMute:ms})); }catch(e){}
  }
  var mut=Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype,'muted');
  var vol=Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype,'volume');
  // 処理中(el.__sk がある間)は、ページ側の音量・ミュートの書き込みを保留して、後で反映する
  try{
    Object.defineProperty(HTMLMediaElement.prototype,'muted',{configurable:true,enumerable:true,
      get:mut.get,
      set:function(v){ if(this.__sk){ this.__sk.m=!!v; return; } mut.set.call(this,v); }});
    Object.defineProperty(HTMLMediaElement.prototype,'volume',{configurable:true,enumerable:true,
      get:function(){ return this.__sk ? this.__sk.v : vol.get.call(this); },
      set:function(v){ if(this.__sk){ var n=+v; if(n>=0 && n<=1) this.__sk.v=n; return; } vol.set.call(this,v); }});
  }catch(e){ return; }
  function watching(){ return location.pathname==='/watch'; }
  function mainVideo(){ return document.querySelector('.html5-video-player video') || document.querySelector('video'); }
  function isAd(){ return !!document.querySelector('.html5-video-player.ad-showing'); }
  function src(el){ return el.currentSrc||el.src||''; }
  function give(el){
    var s=el.__sk; if(!s) return;
    clearInterval(s.iv); delete el.__sk;
    try{ vol.set.call(el,s.v); mut.set.call(el,s.m); }catch(e){}
  }
  function fadeIn(el,ms){
    var s=el.__sk; if(!s) return;
    if(el.paused || s.m){ give(el); return; }
    var t0=Date.now();
    s.iv=setInterval(function(){
      var r=(Date.now()-t0)/ms;
      if(r>=1){ give(el); return; }
      vol.set.call(el,s.v*Math.max(r,0));
    },15);
  }
  function release(ok,why){
    var x=h; if(!x) return;
    h=null; clearInterval(timer); skNative(0);
    var g=gen, el=x.el;
    log('音を戻す('+why+') '+(Date.now()-x.t)+'ms');
    setTimeout(function(){
      if(g!==gen) return;
      // 動画の頭から始まった場合だけ戻す(続きから再生・広告は戻さない)
      if(SK_REWIND && ok && !isAd() && !el.paused && x.start<0.3 && el.currentTime<2){
        var ended=false;
        var finish=function(){
          if(ended) return;
          ended=true; el.removeEventListener('seeked',finish);
          if(g===gen) fadeIn(el,30);
        };
        el.addEventListener('seeked',finish);
        try{ el.currentTime=0; }catch(e){ finish(); return; }
        setTimeout(finish,800);
      }else{
        fadeIn(el,SK_IN);
      }
    },SK_GAP);
  }
  function poll(){
    var x=h; if(!x) return;
    try{
      var el=x.el, ct=el.currentTime, age=Date.now()-x.t;
      if(!x.fresh && (src(el)!==x.src || ct<x.ct-0.5)) x.fresh=true;
      if(x.fresh && (x.start===undefined || ct<x.start)) x.start=ct;
      if(x.fresh && !el.paused && !el.seeking && el.readyState>=2 && ct>=SK_POS && x.last>=0 && ct>x.last){ release(true,'再生開始'); return; }
      x.last=x.fresh?ct:-1;
      if((!x.fresh && age>2500) || age>SK_MAX){ release(false,'時間切れ'); return; }
      if(Date.now()-x.sent>1000){ x.sent=Date.now(); skNative(2500); }
    }catch(e){ release(false,'エラー'); }
  }
  function begin(el,fresh){
    if(h && h.el!==el) release(false,'別の動画');
    if(!el.__sk) el.__sk={v:vol.get.call(el), m:mut.get.call(el), iv:0};
    clearInterval(el.__sk.iv);
    vol.set.call(el,Math.min(SK_LOW,el.__sk.v));
    gen++;
    h={el:el, src:src(el), ct:el.currentTime, last:-1, fresh:fresh, start:undefined, t:Date.now(), sent:Date.now()};
    skNative(2500);
    clearInterval(timer); timer=setInterval(poll,30);
  }
  document.addEventListener('timeupdate',function(e){
    var el=e.target; if(el && el.tagName==='VIDEO' && !el.paused) el.__nsLast=Date.now();
  },true);
  // 再生中だった動画が読み直された = 次の動画に切り替わった
  document.addEventListener('emptied',function(e){
    try{
      var el=e.target; if(!el || el.tagName!=='VIDEO' || !watching() || el!==mainVideo()) return;
      if(h && h.el===el){ h.fresh=true; h.start=undefined; h.last=-1; return; }
      if(Date.now()-(el.__nsLast||0)<1500) begin(el,true);
    }catch(err){}
  },true);
  document.addEventListener('click',function(e){
    try{
      var t=e.target; if(!watching() || !t || !t.closest) return;
      var b=t.closest('button,a,[role="button"]'); if(!b || b.disabled || b.getAttribute('aria-disabled')==='true') return;
      var label=b.getAttribute('aria-label')||b.getAttribute('title')||'';
      if(!/次の動画|前の動画|^next video|^previous video/i.test(label) && !/ytp-(next|prev)-button/.test(String(b.className))) return;
      var el=mainVideo(); if(el && !el.paused) begin(el,false);
    }catch(err){}
  },true);
})();
"""
}
