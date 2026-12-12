package com.narra.browser

/**
 * Spotify の右パネル(歌詞・キュー・再生中ビュー)の構造を書き出すスクリプト。
 * 専用レイアウトの設定に関係なく、Spotify のページで常に読み込まれる(関数を用意するだけで、何もしない)。
 * 歌詞の文章そのものは書き出さない(部品の名前・入れ子・大きさ・文字数だけ)。
 * 注意: JavaScript 部分は Kotlin の raw 文字列なので、ドル記号を使わないこと。
 */
object SpotifyDump {
    const val JS = """
(function(){
try{
  if(window.__narraSpDump) return;
  function sig(e){
    var s=e.tagName.toLowerCase();
    var id=e.id, t=e.getAttribute('data-testid'), a=e.getAttribute('aria-label'), r=e.getAttribute('role');
    var c=(typeof e.className==='string'?e.className:'').split(' ').filter(function(x){ return x; }).slice(0,2).join('.');
    return s+(id?'#'+id:'')+(t?'[t='+t+']':'')+(r?'[role='+r+']':'')+(a?'[aria='+a.slice(0,16)+']':'')+(c?'.'+c:'');
  }
  function textLen(e){
    var n=0;
    for(var i=0;i<e.childNodes.length;i++){ if(e.childNodes[i].nodeType===3) n+=e.childNodes[i].nodeValue.trim().length; }
    return n;
  }
  window.__narraSpDump=function(){
    var out=[], MAX=650;
    function walk(e,depth){
      if(out.length>=MAX || depth>16) return;
      var kids=[], i;
      for(i=0;i<e.children.length;i++) kids.push(e.children[i]);
      var j=0;
      while(j<kids.length && out.length<MAX){
        var k=kids[j], sg=sig(k), run=1;
        // 同じ見た目の部品が6個以上並ぶとき(曲の一覧など)だけ、まとめる。少ないときは全部書き出す
        while(j+run<kids.length && sig(kids[j+run])===sg) run++;
        if(run<6){ run=1; }
        var r=k.getBoundingClientRect(), tl=textLen(k);
        var pad='';
        for(var d=0;d<depth;d++) pad+=' ';
        out.push(pad+sg+(run>1?' ×'+run:'')+' '+Math.round(r.left)+','+Math.round(r.top)+' '+Math.round(r.width)+'x'+Math.round(r.height)+(tl?' 文字'+tl:'')+(getComputedStyle(k).display==='none'?' (非表示)':''));
        walk(k,depth+1);
        j+=run;
      }
    }
    out.push('path='+location.pathname+' viewport='+innerWidth+'x'+innerHeight);
    var roots=[['メニュー','#context-menu'],['右パネル','#Desktop_PanelContainer_Id'],['歌詞(全画面)','#lyrics-cinema'],['再生バー','[data-testid="now-playing-bar"]']];
    roots.forEach(function(p){
      var e=document.querySelector(p[1]);
      out.push('=== '+p[0]+' ('+p[1]+') ===');
      if(!e){ out.push('(なし)'); return; }
      var r=e.getBoundingClientRect();
      out.push(sig(e)+' '+Math.round(r.left)+','+Math.round(r.top)+' '+Math.round(r.width)+'x'+Math.round(r.height));
      out.push('子の数='+e.children.length+' html長='+e.innerHTML.length+' shadow='+(!!e.shadowRoot));
      walk(e,1);
      if(!e.children.length || (e.children.length===1 && !e.children[0].children.length)) out.push('(中身が空です。パネルを開いて数秒待ってから、もう一度実行してください)');
    });
    // パネルの外に描画されている歌詞まわりの部品を、名前でページ全体から探す
    var extra=document.querySelectorAll('[data-testid*="lyrics"],[data-testid*="npv"],[data-testid*="NPV"],[data-testid="cover-art-slot"],[data-testid="more-button"]');
    out.push('=== testidに lyrics / npv を含む部品 ('+extra.length+'個) ===');
    for(var x=0;x<extra.length && x<14;x++){
      var ex=extra[x], chain=[], pp=ex;
      while(pp && pp!==document.body && chain.length<12){ chain.unshift(sig(pp).slice(0,70)); pp=pp.parentElement; }
      var rr=ex.getBoundingClientRect();
      out.push('経路: '+chain.join(' > '));
      out.push(sig(ex)+' '+Math.round(rr.left)+','+Math.round(rr.top)+' '+Math.round(rr.width)+'x'+Math.round(rr.height)+' 子'+ex.children.length);
      walk(ex,1);
    }
    // アーティストページ上部のアート画像(切れて見える原因を調べるため)
    out.push('=== 主な画像(main 内で幅が画面の3割以上のもの) ===');
    var mainEl=document.querySelector('main')||document.body;
    if(!mainEl){ out.push('(main がありません)'); }
    else {
      var cs=mainEl.querySelectorAll('*'), cnt=0, vw0=innerWidth;
      for(var q=0;q<cs.length && q<2500 && cnt<8;q++){
        var ce=cs[q], cr=ce.getBoundingClientRect();
        if(cr.width<vw0*0.3 || cr.height<vw0*0.1) continue;
        var cu='', ck='', ps=null;
        if(ce.tagName==='IMG'){ cu=ce.currentSrc||ce.src||''; ck='img'; }
        else {
          var tries=[[null,'bg'],['::before','before'],['::after','after']];
          for(var z=0;z<tries.length && !cu;z++){
            var bi=''; try{ bi=getComputedStyle(ce,tries[z][0]).backgroundImage||''; }catch(e0){}
            var mm=/url\(["']?([^"')]+)/.exec(bi);
            if(mm && mm[1].indexOf('data:')!==0){ cu=mm[1]; ck=tries[z][1]; ps=tries[z][0]; }
          }
        }
        if(!cu) continue;
        var st=getComputedStyle(ce,ps);
        out.push('画像['+ck+'] '+sig(ce)+' '+Math.round(cr.left)+','+Math.round(cr.top)+' '+Math.round(cr.width)+'x'+Math.round(cr.height)+' bgsize='+st.backgroundSize+' bgpos='+st.backgroundPosition+' fit='+st.objectFit+' objpos='+st.objectPosition+(ce.naturalWidth?' 原寸='+ce.naturalWidth+'x'+ce.naturalHeight:'')+' url='+cu.slice(0,90));
        var up=ce.parentElement, lv=0;
        while(up && up!==mainEl && lv<8){
          var us=getComputedStyle(up), ur=up.getBoundingClientRect();
          out.push('  親'+lv+' '+sig(up).slice(0,60)+' '+Math.round(ur.width)+'x'+Math.round(ur.height)+' pos='+us.position+' h='+us.height+' minh='+us.minHeight+' maxh='+us.maxHeight+' ovf='+us.overflow);
          up=up.parentElement; lv++;
        }
        cnt++;
      }
      if(!cnt) out.push('(該当なし。アーティストのページを開いて、画像が出てから実行してください)');
    }
    // 画面の下の方にある小さなアイコン(svg)の形を、そのまま書き出す(下のタブのアイコンを写し取るため)
    out.push('=== 画面下部のアイコン(svg) ===');
    var all=document.querySelectorAll('svg'), shown=0;
    for(var m=0;m<all.length && shown<16;m++){
      var sv=all[m], br=sv.getBoundingClientRect();
      if(br.width<10 || br.width>64 || br.height>64) continue;
      if(br.top<innerHeight*0.78 || br.top>innerHeight) continue;
      var host=sv.closest('button,a,[role=button],[role=tab],li')||sv.parentElement;
      var lb=host?((host.getAttribute('aria-label')||'')+' / '+String(host.textContent||'').trim().slice(0,14)):'';
      out.push('--- '+Math.round(br.left)+','+Math.round(br.top)+' '+Math.round(br.width)+'x'+Math.round(br.height)+' ラベル='+lb+' 親='+(host?sig(host).slice(0,80):''));
      out.push(sv.outerHTML.slice(0,2500));
      shown++;
    }
    if(!shown) out.push('(画面の下の方に svg が見つかりません。ページを開いて、下のタブが見えている状態で実行してください)');
    return out.join('\n');
  };
}catch(e){}
})();
"""
}
