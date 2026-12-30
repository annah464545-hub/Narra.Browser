package com.narra.browser

/** YouTube の全画面表示の調整: 周囲の光を消し、縦画面の字幕を映像の近くに出す */
object YtFullscreen {
    const val JS = """
(function(){
  if(!/(^|\.)youtube\.com$/.test(location.hostname)) return;
  var CSS=[
    // 周囲のにじんだ光(アンビエント表示)を消して、背景を真っ黒にする
    '#cinematics,#cinematics-container,#cinematic-container,ytm-cinematic-container-renderer,ytd-cinematics{display:none!important}',
    'html[data-narra-fs] canvas{display:none!important}',
    'html[data-narra-fs] :fullscreen,html[data-narra-fs] :fullscreen::backdrop,html[data-narra-fs] .html5-video-player,html[data-narra-fs] .html5-video-container,html[data-narra-fs] #player-container-id,html[data-narra-fs] #player{background:#000!important;box-shadow:none!important}',
    'html[data-narra-cap] .caption-window{top:var(--narra-cap-top)!important;bottom:auto!important;margin-top:0!important}'
  ].join('\n');
  var style=document.createElement('style');
  style.textContent=CSS;
  function update(){
    var root=document.documentElement;
    if(!root) return;
    if(!style.isConnected) root.appendChild(style);
    var full=document.fullscreenElement||document.webkitFullscreenElement;
    if(full) root.setAttribute('data-narra-fs',''); else root.removeAttribute('data-narra-fs');
    var v=document.querySelector('video.html5-main-video')||document.querySelector('video');
    var box=document.querySelector('.ytp-caption-window-container');
    if(!full||!v||!v.videoWidth||window.innerHeight<=window.innerWidth){ root.removeAttribute('data-narra-cap'); return; }
    // 映像の下端(枠の中で実際に映っている部分)を求める
    var r=v.getBoundingClientRect();
    var h=Math.min(r.height, r.width*v.videoHeight/v.videoWidth);
    var bottom=r.top+(r.height+h)/2;
    var b=box&&box.getBoundingClientRect();
    if(!b||!b.height) b=(v.closest('.html5-video-player')||full).getBoundingClientRect();
    var top=bottom-b.top+16;
    // 下に余白がない縦長の映像では、YouTube の元の位置のままにする
    if(bottom+80>window.innerHeight){ root.removeAttribute('data-narra-cap'); return; }
    root.style.setProperty('--narra-cap-top', top+'px');
    root.setAttribute('data-narra-cap','');
  }
  ['fullscreenchange','webkitfullscreenchange','resize','playing','loadedmetadata'].forEach(function(n){
    document.addEventListener(n,update,true);
    window.addEventListener(n,update);
  });
  setInterval(update,500);
})();
"""
}
