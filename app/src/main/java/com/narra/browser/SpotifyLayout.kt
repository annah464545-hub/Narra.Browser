package com.narra.browser

/**
 * Spotify の PC 表示のページを、スマホ向けのレイアウトに作り替えるスクリプト(実験的)。
 *  - 画面の幅(CSS ピクセル)を、PC 表示の 1280 ではなく、設定した値にする(小さいほど文字が大きくなる)
 *  - 左のサイドバーと右のパネルを隠し、画面下にタブ(ホーム・検索・ライブラリ・その他)を置く
 *  - 「その他」に、スリープタイマーを置く
 * 再生・歌詞・キュー・広告スキップなどは、PC 表示のページ本体がそのまま担当するので、PC 表示でしか使えない機能も使える。
 * Spotify 側の画面の部品名が変わると崩れることがあります。その場合は、メニューの
 * 「Spotify 画面の構造をコピー」で現在の構造を取り出し、CSS を合わせ直します。
 * 注意: JavaScript 部分は Kotlin の raw 文字列なので、ドル記号を使わないこと。
 */
object SpotifyLayout {
    val ORIGINS = setOf("https://open.spotify.com")
    val WIDTHS = intArrayOf(480, 600, 800, 1024)

    fun js(width: Int): String = JS.replace("@@WIDTH@@", width.coerceIn(360, 1280).toString())

    private const val JS = """
(function(){
try{
  if(window.__narraSpLayout) return;
  window.__narraSpLayout=true;
  window.__narraViewportWidth=@@WIDTH@@;
  var logs=window.__narraLayoutLog=window.__narraLayoutLog||[];
  function log(m){ try{ logs.push(m); if(logs.length>60) logs.shift(); }catch(e){} }
  var BAR_H=56;
  var CSS=[
    ':root{--narra-tab-h:'+BAR_H+'px;}',
    '#Desktop_LeftSidebar_Id,[data-testid="left-sidebar"],#Desktop_PanelContainer_Id{display:none !important;}',
    '.Root__top-container{grid-template-columns:0px minmax(0,1fr) 0px !important;height:calc(100vh - var(--narra-tab-h) - env(safe-area-inset-bottom,0px)) !important;min-width:0 !important;}',
    '#narra-tabbar{position:fixed;left:0;right:0;bottom:0;height:calc(var(--narra-tab-h) + env(safe-area-inset-bottom,0px));padding-bottom:env(safe-area-inset-bottom,0px);display:flex;background:#000;border-top:1px solid #282828;z-index:2147483000;font-family:system-ui,sans-serif;box-sizing:border-box;}',
    '#narra-tabbar button{flex:1;background:none;border:0;color:#b3b3b3;font-size:11px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:2px;padding:0;cursor:pointer;}',
    '#narra-tabbar button b{font-size:20px;font-weight:normal;line-height:1;}',
    '#narra-tabbar button.on{color:#fff;}',
    '#narra-sheet{position:fixed;left:0;right:0;bottom:calc(var(--narra-tab-h) + env(safe-area-inset-bottom,0px));background:#181818;color:#fff;border-top:1px solid #333;z-index:2147483001;padding:12px 14px;display:none;font-family:system-ui,sans-serif;font-size:14px;box-sizing:border-box;}',
    '#narra-sheet .row{display:flex;gap:8px;margin-top:8px;flex-wrap:wrap;}',
    '#narra-sheet button{background:#333;color:#fff;border:0;border-radius:18px;padding:8px 14px;font-size:13px;cursor:pointer;}',
    '#narra-sheet .st{color:#b3b3b3;margin-top:6px;font-size:12px;}'
  ].join('\n');
  function addStyle(){
    if(document.getElementById('narra-layout-style')) return;
    var st=document.createElement('style'); st.id='narra-layout-style'; st.textContent=CSS;
    (document.documentElement||document).appendChild(st);
  }
  addStyle();

  // ---- ページ移動(再読み込みせずに、Spotify の画面遷移を使う) ----
  function go(path){
    try{ var a=document.querySelector('a[href="'+path+'"]'); if(a){ a.click(); return; } }catch(e){}
    try{ history.pushState({},'',path); window.dispatchEvent(new PopStateEvent('popstate',{state:{}})); }
    catch(e){ try{ location.assign(path); }catch(e2){} }
  }

  // ---- スリープタイマー ----
  var sleepT=null, sleepAt=0;
  function anyPlaying(){
    var m=document.querySelectorAll('audio,video');
    for(var i=0;i<m.length;i++){ if(!m[i].paused && !m[i].ended) return true; }
    return false;
  }
  function pauseNow(){
    try{
      var b=document.querySelector('[data-testid="control-button-playpause"]');
      if(anyPlaying() && b) b.click();
      setTimeout(function(){
        try{ if(anyPlaying()){ var m=document.querySelectorAll('audio,video'); for(var i=0;i<m.length;i++){ try{ m[i].pause(); }catch(e){} } } }catch(e){}
      },1500);
    }catch(e){}
  }
  function sleepSet(min){
    if(sleepT){ clearTimeout(sleepT); sleepT=null; }
    sleepAt=0;
    if(min>0){
      sleepAt=Date.now()+min*60000;
      sleepT=setTimeout(function(){ sleepT=null; sleepAt=0; pauseNow(); log('スリープタイマーで停止'); status(); },min*60000);
      log('スリープタイマー '+min+'分');
    } else log('スリープタイマー解除');
    status();
  }
  window.__narraSleep=sleepSet;
  var stEl=null;
  function status(){
    if(!stEl) return;
    if(sleepAt>0){ var r=Math.max(0,Math.ceil((sleepAt-Date.now())/60000)); stEl.textContent='あと約'+r+'分で再生を止めます'; }
    else stEl.textContent='タイマーは設定されていません';
  }

  // ---- 画面下のタブとメニュー ----
  var bar=null, sheet=null, btns={};
  function mk(tag,cls,html){ var e=document.createElement(tag); if(cls) e.className=cls; if(html!=null) e.innerHTML=html; return e; }
  function build(){
    if(!document.body) return;
    if(bar && document.body.contains(bar)) return;
    bar=mk('div',null,null); bar.id='narra-tabbar';
    var defs=[['home','<b>🏠</b>ホーム',function(){ go('/'); }],
              ['search','<b>🔍</b>検索',function(){ go('/search'); }],
              ['lib','<b>📚</b>ライブラリ',function(){ go('/collection/playlists'); }],
              ['more','<b>⋯</b>その他',function(){ toggleSheet(); }]];
    defs.forEach(function(d){
      var b=mk('button',null,d[1]); b.type='button';
      b.addEventListener('click',function(ev){ ev.preventDefault(); if(d[0]!=='more') hideSheet(); d[2](); });
      btns[d[0]]=b; bar.appendChild(b);
    });
    sheet=mk('div',null,null); sheet.id='narra-sheet';
    sheet.innerHTML='<div>スリープタイマー</div><div class="row"></div><div class="st"></div>';
    var row=sheet.querySelector('.row');
    [[15,'15分'],[30,'30分'],[60,'60分'],[0,'解除']].forEach(function(p){
      var b=mk('button',null,p[1]); b.type='button';
      b.addEventListener('click',function(){ sleepSet(p[0]); });
      row.appendChild(b);
    });
    stEl=sheet.querySelector('.st'); status();
    document.body.appendChild(sheet); document.body.appendChild(bar);
    markActive();
    log('下部タブを作成');
  }
  function toggleSheet(){ if(sheet) sheet.style.display=(sheet.style.display==='block')?'none':'block'; status(); }
  function hideSheet(){ if(sheet) sheet.style.display='none'; }
  function markActive(){
    var p=location.pathname||'/', k='home';
    if(p.indexOf('/search')===0) k='search'; else if(p.indexOf('/collection')===0) k='lib';
    for(var n in btns){ btns[n].className=(n===k)?'on':''; }
  }
  document.addEventListener('DOMContentLoaded',build);
  setInterval(function(){ try{ addStyle(); build(); markActive(); if(sheet && sheet.style.display==='block') status(); }catch(e){} },800);

  // ---- 画面の構造の書き出し(CSS を合わせ直すための資料) ----
  window.__narraLayoutDump=function(){
    var out=[];
    try{
      var q=document.querySelectorAll('[data-testid],[id^="Desktop_"],nav,main,aside,footer,header,.Root__top-container');
      for(var i=0;i<q.length && out.length<150;i++){
        var e=q[i], r=e.getBoundingClientRect(), d=0, p=e;
        while(p && p!==document.body && d<30){ p=p.parentElement; d++; }
        if(d>16) continue;
        if(e.closest && e.closest('#narra-tabbar,#narra-sheet')) continue;
        var cs=getComputedStyle(e);
        var tid=e.getAttribute('data-testid'), al=e.getAttribute('aria-label');
        out.push(e.tagName.toLowerCase()+(e.id?'#'+e.id:'')+(tid?'[t='+tid+']':'')+(al?'[aria='+al.slice(0,20)+']':'')+' '+Math.round(r.left)+','+Math.round(r.top)+' '+Math.round(r.width)+'x'+Math.round(r.height)+(cs.display==='none'?' (非表示)':''));
      }
      var root=document.querySelector('.Root__top-container');
      out.unshift('viewport='+innerWidth+'x'+innerHeight+' root='+(root?getComputedStyle(root).gridTemplateColumns+' / '+getComputedStyle(root).gridTemplateAreas.slice(0,120):'なし')+' path='+location.pathname);
      out=out.concat(['--- 記録 ---'],logs);
    }catch(e){ out.push('err '+e); }
    return out.join('\n');
  };
  log('専用レイアウトを開始 幅='+@@WIDTH@@);
}catch(e){}
})();
"""
}
