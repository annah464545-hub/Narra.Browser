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
    var roots=[['右パネル','#Desktop_PanelContainer_Id'],['歌詞(全画面)','#lyrics-cinema'],['再生バー','[data-testid="now-playing-bar"]']];
    roots.forEach(function(p){
      var e=document.querySelector(p[1]);
      out.push('=== '+p[0]+' ('+p[1]+') ===');
      if(!e){ out.push('(なし)'); return; }
      var r=e.getBoundingClientRect();
      out.push(sig(e)+' '+Math.round(r.left)+','+Math.round(r.top)+' '+Math.round(r.width)+'x'+Math.round(r.height));
      walk(e,1);
      if(!e.children.length || (e.children.length===1 && !e.children[0].children.length)) out.push('(中身が空です。パネルを開いて数秒待ってから、もう一度実行してください)');
    });
    return out.join('\n');
  };
}catch(e){}
})();
"""
}
