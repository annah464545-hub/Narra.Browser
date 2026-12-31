package com.narra.browser

/** 「アプリをダウンロード」などの案内を隠すスクリプト */
object AppPromo {
    const val JS = """
(function(){
  if(window.top!==window || window.__narraPromo || location.host==='play.google.com') return;
  window.__narraPromo=1;
  var RE=/(アプリ(を|で)(ダウンロード|インストール|開く|入手|見る|使う)|デスクトップアプリ|(open|continue|view) in (the )?app|(get|download|install|use) (the|our) ([\w.]+ )?app)/i;
  var STORE='a[href*="play.google.com/store/apps"],a[href*="apps.apple.com"]';
  var KNOWN='.smartbanner,#smartbanner,.smart-banner,#branch-banner-iframe,.branch-banner';
  function hide(e){ e.style.setProperty('display','none','important'); e.setAttribute('data-narra-promo','1'); }
  // 案内を含む、画面に固定された箱(またはダイアログ)のうち一番外側を探す。
  // 文章が長いもの、入力欄や動画があるものは、本文とみなして触らない
  function box(e){
    var found=null;
    for(; e && e!==document.body && e!==document.documentElement; e=e.parentElement){
      if((e.textContent||'').length>300 || e.querySelector('input,textarea,video,audio')) break;
      var p=getComputedStyle(e).position, r=e.getAttribute('role');
      if(p==='fixed'||p==='sticky'||r==='dialog'||r==='alertdialog'||e.getAttribute('aria-modal')==='true') found=e;
    }
    return found;
  }
  function scan(){
    var hit=false, i, b;
    var known=document.querySelectorAll(KNOWN);
    for(i=0;i<known.length;i++) if(!known[i].getAttribute('data-narra-promo')) hide(known[i]);
    var q=document.querySelectorAll('a,button,h1,h2,h3,p,span');
    for(i=0;i<q.length;i++){
      var t=(q[i].textContent||'').trim();
      if(!(t.length<120 && RE.test(t)) && !q[i].matches(STORE)) continue;
      b=box(q[i]);
      if(b && !b.getAttribute('data-narra-promo')){ hide(b); hit=true; }
    }
    if(!hit) return;
    // 案内と一緒に出る暗幕と、スクロールの固定を解除する
    var c=document.body.children;
    for(i=0;i<c.length;i++){
      var s=getComputedStyle(c[i]), r=c[i].getBoundingClientRect();
      if(s.position==='fixed' && !(c[i].textContent||'').trim() && !c[i].querySelector('img,video,canvas,iframe,input')
         && r.width>=innerWidth*0.9 && r.height>=innerHeight*0.9) hide(c[i]);
    }
    [document.body,document.documentElement].forEach(function(e){
      if(getComputedStyle(e).overflow==='hidden') e.style.setProperty('overflow','auto','important');
    });
  }
  var timer=0;
  function later(){ if(!timer) timer=setTimeout(function(){ timer=0; try{ if(document.body) scan(); }catch(e){} },400); }
  new MutationObserver(later).observe(document,{childList:true,subtree:true});
  later();
})();
"""

    /** Spotify のメニューの「デスクトップアプリで開く」と、アプリ入手のボタンを隠す */
    const val SPOTIFY_JS = """
(function(){
  if(window.__narraNoDesktop) return;
  window.__narraNoDesktop=1;
  function run(){
    var q=document.querySelectorAll('#context-menu [role="menuitem"],[role="menu"] [role="menuitem"]');
    for(var i=0;i<q.length;i++){
      if(/デスクトップアプリ|desktop app/i.test(q[i].textContent||'')) (q[i].closest('li')||q[i]).style.setProperty('display','none','important');
    }
    var a=document.querySelectorAll('a[href="/download"],a[href^="https://www.spotify.com/download"]');
    for(var j=0;j<a.length;j++) a[j].style.setProperty('display','none','important');
  }
  new MutationObserver(run).observe(document,{childList:true,subtree:true});
})();
"""
}
