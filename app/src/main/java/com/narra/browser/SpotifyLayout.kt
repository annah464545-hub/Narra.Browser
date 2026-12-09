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
  // 横向きでは、縦向きと同じ拡大率になるように CSS 幅を広げる(高さが足りなくなるのを防ぐ)
  window.__narraVpW=function(){
    try{
      var a=screen.width, b=screen.height, mx=Math.max(a,b), mn=Math.min(a,b), land=false;
      try{ land=window.matchMedia('(orientation: landscape)').matches; }catch(e){ land=a>b; }
      var w=@@WIDTH@@;
      if(land && mn>0) w=Math.round(w*mx/mn);
      return Math.min(1600,Math.max(360,w));
    }catch(e){ return @@WIDTH@@; }
  };
  window.__narraViewportLock=true;   // 拡大縮小を禁止(固定した下部の表示が、拡大でずれないように)
  var logs=window.__narraLayoutLog=window.__narraLayoutLog||[];
  function log(m){ try{ logs.push(m); if(logs.length>60) logs.shift(); }catch(e){} }
  var BAR_H=56;
  var CSS=[
    ':root{--narra-tab-h:'+BAR_H+'px;}',
    'html,body{height:100% !important;overflow:hidden !important;overscroll-behavior:none !important;}',
    '#Desktop_LeftSidebar_Id,[data-testid="left-sidebar"],#Desktop_PanelContainer_Id,[data-testid="right-sidebar"],.Root__right-sidebar,.Root__nav-bar,.narra-hide{display:none !important;}',
    // 画面全体を、見えている範囲(下のタブの上まで)に固定する。再生バーが必ず画面の下に出る
    '.Root__top-container{position:fixed !important;left:0 !important;top:0 !important;right:0 !important;bottom:calc(var(--narra-tab-h) + env(safe-area-inset-bottom,0px)) !important;height:auto !important;min-width:0 !important;grid-template-columns:0px minmax(0,1fr) 0px !important;}',
    // ミニプレーヤー(再生バー): 角を丸くして、曲情報と操作ボタンだけを一行に並べる
    '[data-testid="now-playing-bar"]{position:relative !important;height:64px !important;min-height:0 !important;margin:0 6px 6px 6px !important;border-radius:10px !important;background:#282828 !important;overflow:hidden !important;}',
    '.narra-row{display:flex !important;align-items:center !important;gap:6px !important;width:100% !important;max-width:none !important;height:100% !important;padding:0 8px !important;box-sizing:border-box !important;}',
    '.narra-left{flex:1 1 0 !important;min-width:0 !important;width:auto !important;max-width:none !important;}',
    '.narra-mid{flex:0 0 auto !important;width:auto !important;min-width:0 !important;max-width:none !important;}',
    '.narra-right{display:none !important;}',
    '.narra-mid [data-testid="playback-progressbar"]{display:none !important;}',
    '.narra-mid [data-testid="control-button-shuffle"],.narra-mid [data-testid="control-button-repeat"],.narra-mid [aria-label*="shuffle" i],.narra-mid [aria-label*="repeat" i],.narra-mid [aria-label*="シャッフル"],.narra-mid [aria-label*="リピート"]{display:none !important;}',
    '#narra-prog{position:absolute;left:10px;right:10px;bottom:3px;height:2px;background:#5a5a5a;border-radius:1px;pointer-events:none;}',
    '#narra-prog i{display:block;height:100%;width:0;background:#fff;border-radius:1px;}',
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
              ['lib','<b>📚</b>マイライブラリ',function(){ go('/collection/playlists'); }],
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

  // ---- ミニプレーヤーの整形(構造から左・中央・右を見つけて、目印の class を付ける) ----
  function secs(t){
    var a=String(t||'').trim().split(':'), n=0;
    if(a.length<2 || a.length>3) return 0;
    for(var i=0;i<a.length;i++){ var v=parseInt(a[i],10); if(isNaN(v)) return 0; n=n*60+v; }
    return n;
  }
  var progEl=null;
  function arrange(){
    var npb=document.querySelector('[data-testid="now-playing-bar"]');
    if(!npb) return;
    var w=npb.querySelector('[data-testid="now-playing-widget"]');
    var ctl=npb.querySelector('[data-testid="player-controls"]');
    if(w && ctl && !npb.__narraArr){
      var mid=ctl;
      while(mid.parentElement && mid.parentElement!==npb && !mid.parentElement.contains(w)) mid=mid.parentElement;
      var row=mid.parentElement;
      if(row && row.contains(w)){
        var left=w;
        while(left.parentElement && left.parentElement!==row) left=left.parentElement;
        if(left.parentElement===row && left!==mid){
          npb.__narraArr=true;
          row.classList.add('narra-row'); left.classList.add('narra-left'); mid.classList.add('narra-mid');
          for(var i=0;i<row.children.length;i++){ var c=row.children[i]; if(c!==left && c!==mid) c.classList.add('narra-right'); }
          log('ミニプレーヤーの構造を認識(子要素'+row.children.length+'個)');
        }
      }
    }
    if(!progEl || !npb.contains(progEl)){
      progEl=document.createElement('div'); progEl.id='narra-prog'; progEl.innerHTML='<i></i>'; npb.appendChild(progEl);
    }
    var pos=npb.querySelector('[data-testid="playback-position"]'), dur=npb.querySelector('[data-testid="playback-duration"]');
    var d=secs(dur && dur.textContent), pp=secs(pos && pos.textContent);
    var fill=progEl.firstChild;
    if(fill) fill.style.width=(d>0 ? Math.min(100,Math.max(0,pp/d*100)) : 0)+'%';
  }
  // ---- 画面全体の格子(グリッド)を、実際の構造から1列に作り直す ----
  function areaOf(el){
    try{ var a=getComputedStyle(el).gridArea||''; return a.split('/')[0].trim(); }catch(e){ return ''; }
  }
  function isHiddenName(n){
    n=String(n||'').toLowerCase();
    if(!n || n==='.' || n==='auto') return false;
    if(n.indexOf('main')>=0 || n.indexOf('now-playing')>=0 || n.indexOf('nowplaying')>=0 || n.indexOf('global')>=0 || n.indexOf('top')>=0) return false;
    return n.indexOf('left')>=0 || n.indexOf('right')>=0 || n.indexOf('sidebar')>=0 || n.indexOf('panel')>=0 || n.indexOf('nav')>=0;
  }
  function fixGrid(){
    var root=document.querySelector('.Root__top-container');
    if(!root) return;
    if(!root.__narraAreas){
      var cs0=getComputedStyle(root);
      root.__narraAreas=cs0.gridTemplateAreas||'none';
      log('元の grid-template-areas='+String(root.__narraAreas).slice(0,160));
    }
    var src=String(root.__narraAreas);
    var parts=src.split('"'), rows=[];
    for(var i=1;i<parts.length;i+=2) rows.push(parts[i].split(' ').filter(function(x){ return x; }));
    if(rows.length){
      var out=[], tmpl=[], last='', hasMain=false;
      rows.forEach(function(r){
        var names=[];
        r.forEach(function(n){ if(!isHiddenName(n) && n!=='.' && names.indexOf(n)<0) names.push(n); });
        if(!names.length) return;
        var nm=names[0];
        if(nm===last) return;
        last=nm; out.push('"'+nm+'"');
        if(nm.toLowerCase().indexOf('main')>=0){ tmpl.push('minmax(0,1fr)'); hasMain=true; } else tmpl.push('auto');
      });
      if(hasMain){
        root.style.setProperty('grid-template-areas',out.join(' '),'important');
        root.style.setProperty('grid-template-columns','minmax(0,1fr)','important');
        root.style.setProperty('grid-template-rows',tmpl.join(' '),'important');
      }
    }
    // 隠す部品: 格子の領域名が左/右の部品のもの、または画面の右の外にある大きな部品
    var kids=[];
    for(var k=0;k<root.children.length;k++){
      kids.push(root.children[k]);
      for(var g=0;g<root.children[k].children.length;g++) kids.push(root.children[k].children[g]);
    }
    kids.forEach(function(el){
      if(el.id==='narra-tabbar' || el.id==='narra-sheet') return;
      var hide=isHiddenName(areaOf(el));
      if(!hide){
        var tid=(el.getAttribute('data-testid')||'')+' '+(el.id||'');
        if(/right-sidebar|PanelContainer|LeftSidebar|left-sidebar/.test(tid)) hide=true;
      }
      if(!hide){
        var r=el.getBoundingClientRect();
        var hasMainIn=false;
        try{ hasMainIn=!!(el.querySelector('main,[data-testid=\"now-playing-bar\"],[data-testid=\"top-bar-and-user-menu\"]') || el.matches('main,header,footer')); }catch(e){}
        if(!hasMainIn && r.width>40 && r.height>innerHeight*0.3 && r.left>=innerWidth-8) hide=true;
      }
      if(hide){ if(!el.classList.contains('narra-hide')){ el.classList.add('narra-hide'); log('非表示: '+el.tagName.toLowerCase()+(el.id?'#'+el.id:'')+' area='+areaOf(el)); } }
    });
  }
  setInterval(function(){ try{ arrange(); fixGrid(); }catch(e){} },500);
  window.addEventListener('resize',function(){ try{ fixGrid(); }catch(e){} });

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
