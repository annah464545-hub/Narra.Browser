package com.narra.browser

/**
 * Bluetooth などで音声が遅れる時のために、映像の表示を同じだけ遅らせる。
 * 再生中の動画のコマをいったん蓄え、指定した時間だけ遅らせて、動画の上に重ねた canvas に描く。
 * 著作権保護(DRM)の映像はコマを取り出せないので、何もしない。
 */
object VideoDelay {
    /** 今かけている遅れ(ミリ秒)。ページの JavaScript が別スレッドから読む */
    @Volatile var currentMs = 0

    class Bridge {
        @android.webkit.JavascriptInterface
        fun ms(): Int = currentMs
    }

    /**
     * 基本の方式(ページの読み込み前に入れる)。映像と音声が別々に届く配信(MSE)では、
     * 映像の時刻だけを後ろへずらす。画面を描き直さないので軽く、DRM の映像にも使える。
     */
    const val MSE_JS = """
(function(){
  var MS=window.MediaSource; if(!MS || MS.prototype.__narraDelayHook) return;
  MS.prototype.__narraDelayHook=1;
  var desc=Object.getOwnPropertyDescriptor(SourceBuffer.prototype,'timestampOffset');
  var add=MS.prototype.addSourceBuffer;
  var count=0, watching=false;
  function wanted(){ try{ return (window.NarraDelay ? window.NarraDelay.ms() : 0)/1000; }catch(e){ return 0; } }
  // 映像だけ少し後ろへずらすと、切り替えた所に短いすき間ができる。そこで止まったら先へ送る
  function jumpGaps(){
    [].forEach.call(document.querySelectorAll('video'),function(v){
      if(v.paused || v.seeking || v.readyState>2) return;
      var t=v.currentTime, b=v.buffered;
      for(var i=0;i<b.length;i++){ if(b.start(i)>t && b.start(i)-t<1){ v.currentTime=b.start(i)+0.01; return; } }
    });
  }
  MS.prototype.addSourceBuffer=function(mime){
    var sb=add.apply(this,arguments);
    try{
      // 映像だけの流れが対象。音声と一緒になった流れは、ずらしても差が変わらないので触らない
      if(/^video\//i.test(mime) && !/mp4a|opus|vorbis|ac-3|ec-3/i.test(mime)){
        var site=desc.get.call(sb), applied=0, append=sb.appendBuffer;
        Object.defineProperty(sb,'timestampOffset',{configurable:true,
          get:function(){ return site; },
          set:function(x){ desc.set.call(sb,x+applied); site=x; }});
        sb.appendBuffer=function(data){
          var w=wanted();
          if(w!==applied && !sb.updating && sb.mode!=='sequence'){
            // 区切りの途中では変えられないので、失敗したら次の追加の時にもう一度試す
            try{ desc.set.call(sb,site+w); applied=w; }catch(e){}
          }
          if(applied && !watching){ watching=true; setInterval(jumpGaps,300); }
          return append.call(sb,data);
        };
        window.__narraMseVideo=++count;
      }
    }catch(e){}
    return sb;
  };
})();
"""

    /** 予備の方式。上の方式が使えない動画は、コマを蓄えて遅らせて描く */
    const val JS = """
(function(d){
  if(d<=0 && !window.__narraDelayCtl) return;
  window.__narraDelay=d;
  if(window.__narraDelayCtl) return;
  window.__narraDelayCtl=1;
  var v=null,c=null,g=null,q=[],busy=false,last=0,gen=0,bad=new WeakSet();
  function flush(){ q.forEach(function(f){f.b.close()}); q=[]; }
  function stop(){ gen++; flush(); if(c){c.remove();c=null;g=null} if(v){v.removeEventListener('seeking',flush)} v=null; busy=false; }
  function usable(x){ if(window.__narraMseVideo && /^blob:/.test(x.currentSrc||'')) return false; return x.videoWidth>0 && !x.muted && !x.mediaKeys && !bad.has(x); }
  function pick(){
    var best=null,size=0;
    [].forEach.call(document.querySelectorAll('video'),function(x){
      var s=x.clientWidth*x.clientHeight;
      if(!x.paused && usable(x) && s>size){ best=x; size=s; }
    });
    return best;
  }
  function place(){
    var s=getComputedStyle(v), r;
    if(s.position==='fixed'){ r=v.getBoundingClientRect(); c.style.position='fixed'; }
    else { r={left:v.offsetLeft,top:v.offsetTop,width:v.offsetWidth,height:v.offsetHeight}; c.style.position='absolute'; }
    c.style.left=r.left+'px'; c.style.top=r.top+'px'; c.style.width=r.width+'px'; c.style.height=r.height+'px';
    c.style.objectFit=s.objectFit==='fill'?'contain':s.objectFit;
    c.style.transform=s.position==='fixed'?'none':s.transform;
    c.style.zIndex=s.zIndex;
  }
  function start(x){
    v=x; c=document.createElement('canvas'); c.style.cssText='pointer-events:none;margin:0;padding:0;';
    g=c.getContext('2d'); v.parentNode.insertBefore(c,v.nextSibling); v.addEventListener('seeking',flush);
    place(); loop(gen);
  }
  function loop(mine){
    if(mine!==gen || !v) return;
    var now=performance.now();
    if(!v.paused && !busy && now-last>=30){
      busy=true; last=now;
      var w=Math.min(960,v.videoWidth), h=Math.round(w*v.videoHeight/v.videoWidth);
      createImageBitmap(v,{resizeWidth:w,resizeHeight:h}).then(function(b){
        if(mine!==gen){ b.close(); return; }
        q.push({t:now,b:b}); busy=false;
        while(q.length>40) q.shift().b.close();
      }).catch(function(){ if(mine===gen){ bad.add(v); stop(); } });
    }
    var due=null;
    while(q.length && q[0].t<=now-window.__narraDelay){ if(due) due.b.close(); due=q.shift(); }
    if(due){
      if(c.width!==due.b.width||c.height!==due.b.height){ c.width=due.b.width; c.height=due.b.height; }
      g.drawImage(due.b,0,0); due.b.close();
    }
    requestAnimationFrame(function(){loop(mine)});
  }
  setInterval(function(){
    try{
      if(window.__narraDelay<=0){ if(v) stop(); return; }
      var x=pick();
      if(x && x!==v){ stop(); start(x); }
      else if(v && (!v.isConnected || !usable(v))) stop();
      if(v) place();
    }catch(e){ stop(); }
  },400);
})
"""
}
