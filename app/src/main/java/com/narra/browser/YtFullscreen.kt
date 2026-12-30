package com.narra.browser

/** YouTube の全画面表示の調整: 縦画面の字幕を、映像の近くに大きめの文字で出す */
object YtFullscreen {
    const val JS = """
(function(){
  if(!/(^|\.)youtube\.com$/.test(location.hostname)) return;
  var CSS=[
    'html[data-narra-cap] .caption-window{top:var(--narra-cap-top)!important;bottom:auto!important;margin-top:0!important;left:0!important;width:100%!important;margin-left:0!important;text-align:center!important}',
    'html[data-narra-cap] .caption-window .ytp-caption-segment{font-size:5vw!important;line-height:1.4!important;white-space:pre-wrap!important}'
  ].join('\n');
  var style=document.createElement('style');
  style.textContent=CSS;
  function update(){
    var root=document.documentElement;
    if(!root) return;
    if(!style.isConnected) root.appendChild(style);
    var full=document.fullscreenElement||document.webkitFullscreenElement;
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
