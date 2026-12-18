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

    /**
     * mode: 1=自動スキップと広告枠の非表示のみ / 2=さらに広告データも除去(独自方式) /
     *       3=uBlock Origin / AdGuard の公開ルールを常に実行(YouTube 向けのスクリプト指定。毎日更新できる)
     *       4=自動切替: ふだんは軽め。再生待ちの原因(広告の配信・長い待ち)を検知したときだけ、3 のルールを適用して動画を読み込み直す
     *       5=ネイティブ併用: ふだんは軽め。広告が配信されたときだけ、広告の出ない取得方法(NewPipe と同じ)でアプリ内蔵のプレイヤーに切り替える
     *       8=軽め+AdGuard方式: 軽め(自動スキップ)に、広告を出させない要求の書き換え(AdGuard 方式など)だけを足す。ルールの処理はしないので軽い
     *       7=ブラウザ優先: ブラウザ内で再生(リスト方式のルール+広告なしの印を常に適用)。設定した秒数以上の読み込み待ちが出たときだけ、その動画を内蔵プレーヤーに切り替える(同じ動画では1回だけ)
     *       6=内蔵プレーヤー常用: 動画(watch / youtu.be / live)を選んだら、すべて内蔵プレイヤーで再生する。ショートはページのまま
     */
    fun js(mode: Int, rules: String = "[]"): String {
        val sl = if (mode == 3 || mode == 4 || mode == 7 || mode == 8) SL_JS.replace("@@RULES@@", if (mode == 8) "[]" else rules).replace("@@NOADM@@", Prefs.ytNoAdMethod.toString()) else ""
        val name = when (mode) { 1 -> "light"; 2 -> "strong"; 3 -> "list"; 4 -> "auto"; 5 -> "native"; 6 -> "native-all"; 7 -> "browser-first"; 8 -> "light-lact"; else -> "off" }
        return JS.replace("@@ADTEXT@@", if (Prefs.ytAdText) "広告をスキップ中…" else "").replace("@@PRUNE@@", if (mode == 2) "true" else "false").replace("@@MODE@@", name)
            .replace("@@SLON@@", if (mode == 3 || mode == 7 || mode == 8) "true" else "false").replace("@@AUTO@@", if (mode == 4) "true" else "false")
            .replace("@@NATIVE@@", if (mode in 5..7) "true" else "false").replace("@@WAITNATIVE@@", if (mode == 7 && Prefs.ytNativeWaitSec > 0) "true" else "false").replace("@@WAITMS@@", (Prefs.ytNativeWaitSec.coerceAtLeast(1) * 1000).toString()).replace("@@NATIVEALL@@", if (mode == 6) "true" else "false").replace("@@NTOKEN@@", YtNative.token)
            .replace("@@SL@@", sl)
    }

    /** uBlock Origin のスクリプトレット(set / json-prune / json-prune-fetch-response / json-edit-fetch-response など)を、自前で再現した実行部分 */
    private const val SL_JS = """
(function(){
try{
var RULES=@@RULES@@;
var H=String(location.hostname||'').toLowerCase();
var DL=String.fromCharCode(36);
var origParse=JSON.parse;
var origSetTimeout=window.setTimeout;
var hitLogged={};
function hit(k){ if(!hitLogged[k]){ hitLogged[k]=1; log('SL hit '+k); } winUntil=Date.now()+25000; wLog=0; }
function hostOk(list){
  var pos=false;
  for(var i=0;i<list.length;i++){
    var d=String(list[i]).toLowerCase(); var neg=d.charAt(0)==='~'; if(neg) d=d.slice(1);
    var m=(H===d||H.slice(-(d.length+1))==='.'+d);
    if(m){ if(neg) return false; pos=true; }
  }
  return pos;
}
function toRe(s){
  if(typeof s==='string'&&s.length>2&&s.charAt(0)==='/'){
    var e=s.lastIndexOf('/');
    if(e>0){ var body=s.slice(1,e), fl=s.slice(e+1); if(fl.replace(/[gimsuy]/g,'')===''){ try{ return new RegExp(body,fl); }catch(x){} } }
  }
  return null;
}
function escRe(s){
  var sp='\\^.*+?()[]{}|/'+DL, o='';
  for(var i=0;i<s.length;i++){ var c=s.charAt(i); if(sp.indexOf(c)>=0) o+='\\'; o+=c; }
  return o;
}
function urlTest(spec,url){
  if(!spec) return true;
  if(spec.indexOf('url:')===0) spec=spec.slice(4);
  var re=toRe(spec);
  if(re) return re.test(url);
  return url.indexOf(spec)>=0;
}
function needleTest(needle,text){
  if(!needle) return true;
  var re=toRe(needle);
  if(re) return re.test(text);
  return text.indexOf(needle)>=0;
}
// ---- JSON から指定のプロパティを取り除く(パスは a.b.c 形式。[] は配列の各要素、[-] は「残りのパスが存在する要素ごと削除」、* は任意のキー)
function exists(o,parts,i){
  if(i>=parts.length) return true;
  if(!o||typeof o!=='object') return false;
  var k=parts[i], j;
  if(k==='[]'||k==='[-]'){ if(!Array.isArray(o)) return false; for(j=0;j<o.length;j++){ if(exists(o[j],parts,i+1)) return true; } return false; }
  if(k==='*'){ for(var key in o){ if(exists(o[key],parts,i+1)) return true; } return false; }
  if(!(k in o)) return false;
  return exists(o[k],parts,i+1);
}
function prune(o,parts,i){
  if(!o||typeof o!=='object') return false;
  var k=parts[i], last=(i===parts.length-1), ch=false, j;
  if(k==='[-]'){ if(!Array.isArray(o)) return false; for(j=o.length-1;j>=0;j--){ if(last||exists(o[j],parts,i+1)){ o.splice(j,1); ch=true; } } return ch; }
  if(k==='[]'){ if(!Array.isArray(o)) return false; if(!last){ for(j=0;j<o.length;j++){ if(prune(o[j],parts,i+1)) ch=true; } } return ch; }
  if(k==='*'){ for(var key in o){ if(last){ delete o[key]; ch=true; } else if(prune(o[key],parts,i+1)) ch=true; } return ch; }
  if(!(k in o)) return false;
  if(last){ delete o[k]; return true; }
  return prune(o[k],parts,i+1);
}
function pruneAll(o,rule){
  if(!o||typeof o!=='object') return false;
  var r, p, ch=false;
  for(r=0;r<rule.req.length;r++){ if(!exists(o,rule.req[r],0)) return false; }
  for(p=0;p<rule.paths.length;p++){ if(prune(o,rule.paths[p],0)) ch=true; }
  return ch;
}
function pathsOf(s){
  var out=[], t=String(s||'').split(/\s+/);
  for(var i=0;i<t.length;i++){ var x=t[i]; if(!x||x==='important'||x==='legacyImportant') continue; out.push(x.split('.')); }
  return out;
}
// ---- JSONPath ふうの編集(..名前 / .名前 / .* / [?.名前] に対応。最後に当たった要素を削除する)
function parseExpr(e){
  var t=[], i=0, m, rest;
  while(i<e.length){
    rest=e.slice(i);
    if((m=/^\.\.([A-Za-z0-9_-]+)/.exec(rest))){ t.push({t:'rec',k:m[1]}); i+=m[0].length; }
    else if((m=/^\.\*/.exec(rest))){ t.push({t:'all'}); i+=2; }
    else if((m=/^\.([A-Za-z0-9_-]+)/.exec(rest))){ t.push({t:'key',k:m[1]}); i+=m[0].length; }
    else if((m=/^\[\?\.([A-Za-z0-9_-]+)\]/.exec(rest))){ t.push({t:'has',k:m[1]}); i+=m[0].length; }
    else return null;
  }
  return t;
}
function collect(v,k,out,depth){
  if(!v||typeof v!=='object'||depth>80) return;
  for(var key in v){ var c=v[key]; if(key===k) out.push({p:v,k:key,v:c}); collect(c,k,out,depth+1); }
}
function editAll(root,toks){
  var nodes=[{p:null,k:null,v:root}], ti, ni, nx, n, v, key;
  for(ti=0;ti<toks.length;ti++){
    var tk=toks[ti]; nx=[];
    for(ni=0;ni<nodes.length;ni++){
      n=nodes[ni]; v=n.v;
      if(tk.t==='rec'){ collect(v,tk.k,nx,0); }
      else if(tk.t==='key'){ if(v&&typeof v==='object'&&(tk.k in v)) nx.push({p:v,k:tk.k,v:v[tk.k]}); }
      else if(tk.t==='all'){ if(v&&typeof v==='object'){ for(key in v) nx.push({p:v,k:key,v:v[key]}); } }
      else if(tk.t==='has'){ if(v&&typeof v==='object'&&v[tk.k]!==undefined) nx.push(n); }
    }
    nodes=nx;
  }
  var del=[], q;
  for(q=0;q<nodes.length;q++){ if(nodes[q].p) del.push(nodes[q]); }
  del.sort(function(a,b){ return (+b.k)-(+a.k); });
  var ch=false;
  for(q=0;q<del.length;q++){
    var d=del[q];
    if(Array.isArray(d.p)){ if(d.p[+d.k]===d.v){ d.p.splice(+d.k,1); ch=true; } }
    else { delete d.p[d.k]; ch=true; }
  }
  return ch;
}
// ---- 登録された処理
var jpRules=[], fRules=[], xRules=[], setList=[], nanoList=[], nosList=[], rmList=[], bypassList=[];
var unsupported={};
function parseVal(v){
  if(v==='undefined') return undefined;
  if(v==='false') return false;
  if(v==='true') return true;
  if(v==='null') return null;
  if(v==='noopFunc') return function(){};
  if(v==='trueFunc') return function(){ return true; };
  if(v==='falseFunc') return function(){ return false; };
  if(v==='emptyStr') return '';
  if(v==='emptyArr') return [];
  if(v==='emptyObj') return {};
  if(v!==''&&!isNaN(+v)) return +v;
  return v;
}
function matchSpec(a,from){
  // 例: [..., 'propsToMatch', 'url:/xxx/']  または [..., 'url 文字列']
  for(var i=from;i<a.length;i++){ if(a[i]==='propsToMatch'){ return a[i+1]||''; } }
  return a[from]||'';
}
function reFrom(pattern,flagsDefault){
  var re=toRe(pattern);
  if(re) return re;
  try{ return new RegExp(escRe(pattern),flagsDefault); }catch(e){ return null; }
}
function register(r){
  var a=r.a, n=r.n;
  for(var q=0;q<a.length;q++){ if(/serverAbrStreamingUrl|ssapConfig/.test(a[q])){ sabrSkipped++; return true; } }   // 配信方式(SABR)の情報を消すと、動画が読み込めなくなるので使わない
  if(AUTO&&(n==='set'||n==='set-constant'||n==='nano-stb'||n==='nano-setTimeout-booster'||n==='nostif'||n==='no-setTimeout-if'||n==='setTimeout-defuser'||n==='rmnt'||n==='remove-node-text'||n==='trusted-prevent-dom-bypass')){ dormant++; return true; }
  if(n==='trusted-replace-outbound-text'){ return true; }   // 「広告なし」の印の追加。下の noad で同じことをするので、ここでは何もしない
  if(n==='set'||n==='set-constant'){ setList.push({parts:String(a[0]).split('.'),val:parseVal(a[1])}); return true; }
  if(n==='json-prune'){ jpRules.push({paths:pathsOf(a[0]),req:pathsOf(a[1])}); return true; }
  if(n==='json-prune-fetch-response'){ fRules.push({kind:'prune',paths:pathsOf(a[0]),req:pathsOf(a[1]),url:matchSpec(a,2)}); return true; }
  if(n==='json-prune-xhr-response'){ xRules.push({kind:'prune',paths:pathsOf(a[0]),req:pathsOf(a[1]),url:matchSpec(a,2)}); return true; }
  if(n==='json-edit-fetch-response'){ var t1=parseExpr(String(a[0])); if(!t1) return false; fRules.push({kind:'edit',toks:t1,url:matchSpec(a,1)}); return true; }
  if(n==='json-edit-xhr-response'){ var t2=parseExpr(String(a[0])); if(!t2) return false; xRules.push({kind:'edit',toks:t2,url:matchSpec(a,1)}); return true; }
  if(n==='trusted-replace-fetch-response'||n==='trusted-rpfr'){
    var re1=reFrom(String(a[0]),'g'); if(!re1) return false;
    fRules.push({kind:'rep',re:re1,rep:String(a[1]===undefined?'':a[1]),url:matchSpec(a,2)}); return true;
  }
  if(n==='trusted-replace-xhr-response'||n==='trusted-rpxr'){
    var re2=reFrom(String(a[0]),'g'); if(!re2) return false;
    xRules.push({kind:'rep',re:re2,rep:String(a[1]===undefined?'':a[1]),url:matchSpec(a,2)}); return true;
  }
  if(n==='nano-stb'||n==='nano-setTimeout-booster'){ nanoList.push({needle:a[0]||'',delay:(a[1]===undefined||a[1]==='')?1000:(a[1]==='*'?null:parseFloat(a[1])),boost:(a[2]===undefined?0.05:parseFloat(a[2]))}); return true; }
  if(n==='nostif'||n==='no-setTimeout-if'||n==='setTimeout-defuser'){ nosList.push({needle:a[0]||'',delay:(a[1]===undefined||a[1]==='')?null:parseFloat(a[1])}); return true; }
  if(n==='rmnt'||n==='remove-node-text'){ rmList.push({node:String(a[0]||'').toLowerCase(),needle:a[1]||''}); return true; }
  if(n==='trusted-prevent-dom-bypass'){ bypassList.push({m:a[0],t:a[1]}); return true; }
  return false;
}
var seen={}, applied=0, dormant=0, sabrSkipped=0;
for(var ri=0;ri<RULES.length;ri++){
  var rule=RULES[ri];
  if(!hostOk(rule.h)) continue;
  var key=rule.n+'|'+rule.a.join('\u0001');
  if(seen[key]) continue; seen[key]=1;
  var ok=false;
  try{ ok=register(rule); }catch(e){ ok=false; }
  if(ok){ applied++; }
  else if(!unsupported[rule.n]){ unsupported[rule.n]=1; }
}
var un=[]; for(var un1 in unsupported) un.push(un1);
log('SL rules for '+H+': applied='+applied+(AUTO?' (page-load rules skipped:'+dormant+')':'')+(sabrSkipped?' (skipped SABR rules:'+sabrSkipped+')':'')+(un.length?' unsupported='+un.join(','):''));

// 「広告なし」の印: 動画情報の要求に isInlinePlaybackNoAd=true を足す(uBlock Origin 公開ルールと同じ)。
// 広告が配信されなければ、YouTube が広告の長さの約8割ぶん動画の開始を遅らせる「見せかけの読み込み待ち」も起きない
var NOADM=@@NOADM@@;   // 1=uBlock方式(広告なしの印) 2=AdGuard方式(スマホ版: lactMilliseconds) 3=両方 0=使わない
var noadN=0, lactN=0;
// AdGuard 方式(スマホ版 m.youtube.com): 動画情報の要求の playbackContext.contentPlaybackContext.lactMilliseconds を現在時刻にする
function lact(o){
  if(!o||typeof o!=='object'||!o.context||!o.context.client) return;
  var pth=location.pathname;
  if(pth.indexOf('/shorts/')===0||location.href.indexOf('youtube.com/tv')>=0||pth.indexOf('/embed/')===0) return;
  var now=String(Date.now()), pc=o.playbackContext, pr=o.playerRequest, done=false;
  if(pc&&pc.contentPlaybackContext&&pc.adPlaybackContext===undefined){ pc.contentPlaybackContext.lactMilliseconds=now; done=true; }
  if(pr&&pr.playbackContext&&pr.playbackContext.contentPlaybackContext&&pr.playbackContext.adPlaybackContext===undefined){ pr.playbackContext.contentPlaybackContext.lactMilliseconds=now; done=true; }
  if(done){ lactN++; if(lactN<=3) log('SL lact set #'+lactN); }
}
function fixBody(s){
  if(!SLON||!(NOADM&1)||typeof s!=='string') return s;
  if(s.indexOf('contentPlaybackContext":{')<0||s.indexOf('isInlinePlaybackNoAd')>=0) return s;
  noadN++; if(noadN<=3) log('SL noad flag #'+noadN);
  return s.replace('contentPlaybackContext":{','contentPlaybackContext":{"isInlinePlaybackNoAd":true,');
}
try{
  var origStr=JSON.stringify;
  JSON.stringify=new Proxy(origStr,{apply:function(t,th,a){
    try{ if(SLON&&(NOADM&2)&&H==='m.youtube.com') lact(a[0]); }catch(e){}
    var r=Reflect.apply(t,th,a); try{ return fixBody(r); }catch(e){ return r; } }});
}catch(e){}
try{
  var origAssign=Object.assign;
  Object.assign=new Proxy(origAssign,{apply:function(t,th,a){ var r=Reflect.apply(t,th,a); try{ if(SLON&&a.length===3&&r&&typeof r.body==='string'){ var nb=fixBody(r.body); if(nb!==r.body) r.body=nb; } }catch(e){} return r; }});
}catch(e){}
// YouTube の「改変を検知したときの処理(onAbnormalityDetected)」を空にする(AdGuard と同じ。PC 版のページだけ)
if(H==='www.youtube.com'){
  try{
    var origThen=Promise.prototype.then, seenF=new WeakMap(), defusedN=0;
    Promise.prototype.then=new Proxy(origThen,{apply:function(t,th,a){
      var f=a[0];
      if(SLON&&typeof f==='function'){
        var v=seenF.get(f);
        if(v===undefined){ try{ v=Function.prototype.toString.call(f).indexOf('onAbnormalityDetected')>=0; }catch(e){ v=false; } seenF.set(f,v); }
        if(v){ a[0]=function(){}; defusedN++; if(defusedN<=2) log('SL defused abnormality-detect #'+defusedN); }
      }
      return Reflect.apply(t,th,a);
    }});
  }catch(e){}
}
// set / set-constant(同じ根の指定はまとめて、一度だけ定義する)
(function(){
  var byRoot={}, k;
  for(var i=0;i<setList.length;i++){ var c=setList[i]; (byRoot[c.parts[0]]=byRoot[c.parts[0]]||[]).push(c); }
  function setDeep(obj,parts,i,val){
    if(!obj||typeof obj!=='object') return;
    var k2=parts[i];
    if(i===parts.length-1){ try{ Object.defineProperty(obj,k2,{get:function(){ return val; },set:function(){},configurable:true,enumerable:false}); }catch(e){} return; }
    setDeep(obj[k2],parts,i+1,val);
  }
  Object.keys(byRoot).forEach(function(root){
    var list=byRoot[root], whole=null, j;
    for(j=0;j<list.length;j++){ if(list[j].parts.length===1) whole=list[j]; }
    try{
      if(whole){ Object.defineProperty(window,root,{get:function(){ return whole.val; },set:function(){},configurable:true}); return; }
      var store=window[root];
      var applyOn=function(obj){ for(var q=0;q<list.length;q++) setDeep(obj,list[q].parts,1,list[q].val); };
      applyOn(store);
      Object.defineProperty(window,root,{configurable:true,get:function(){ return store; },set:function(nv){ store=nv; applyOn(nv); }});
    }catch(e){}
  });
})();

// json-prune: JSON.parse の結果から取り除く
if(jpRules.length){
  try{
    JSON.parse=new Proxy(origParse,{apply:function(t,th,a){
      var r=Reflect.apply(t,th,a);
      try{ if(SLON&&r&&typeof r==='object'){ for(var i=0;i<jpRules.length;i++){ if(pruneAll(r,jpRules[i])) hit('json-prune'); } } }catch(e){}
      return r;
    }});
  }catch(e){}
}
// 応答の本文を、ルールに従って書き換える(fetch / XHR 共通)
function rewrite(rules,url,text){
  if(!SLON) return null;
  var cur=text, changed=false;
  for(var i=0;i<rules.length;i++){
    var r=rules[i];
    if(!urlTest(r.url,url)) continue;
    if(r.kind==='rep'){
      r.re.lastIndex=0;
      var nt=cur.replace(r.re,r.rep);
      if(nt!==cur){ cur=nt; changed=true; hit('replace '+(r.re.source||'').slice(0,30)); }
    } else {
      var obj; try{ obj=origParse.call(JSON,cur); }catch(e){ continue; }
      if(!obj||typeof obj!=='object') continue;
      var ch=(r.kind==='prune')?pruneAll(obj,r):editAll(obj,r.toks);
      if(ch){ cur=JSON.stringify(obj); changed=true; hit(r.kind+' '+String(url).slice(0,40)); }
    }
  }
  return changed?cur:null;
}
if(fRules.length&&window.fetch){
  try{
    var _fetch=window.fetch;
    window.fetch=new Proxy(_fetch,{apply:function(t,th,a){
      var p=Reflect.apply(t,th,a);
      var url=''; try{ var x=a[0]; url=(typeof x==='string')?x:((x&&x.url)?x.url:String(x)); }catch(e){}
      if(!SLON||url.indexOf('googlevideo.com')>=0||url.indexOf('/videoplayback')>=0) return p;
      var any=false; for(var i=0;i<fRules.length;i++){ if(urlTest(fRules[i].url,url)){ any=true; break; } }
      if(!any) return p;
      return p.then(function(resp){
        try{
          if(!resp||resp.type==='opaque'||resp.type==='opaqueredirect'||resp.status===204||resp.status===205||resp.status===304||resp.status<200) return resp;
          var ct=''; try{ ct=String(resp.headers.get('content-type')||''); }catch(e){}
          if(ct&&!/json|text|javascript|xml/i.test(ct)) return resp;   // 動画などの大きなデータは、全部読み終えるまで止めてしまうので触らない
          return resp.clone().text().then(function(txt){
            var out=rewrite(fRules,url,txt);
            if(out===null) return resp;
            var nr=new Response(out,{status:resp.status,statusText:resp.statusText,headers:resp.headers});
            try{ Object.defineProperty(nr,'url',{value:resp.url}); }catch(e){}
            return nr;
          },function(){ return resp; });
        }catch(e){ return resp; }
      });
    }});
  }catch(e){}
}
if(xRules.length&&window.XMLHttpRequest){
  try{
    var XP=XMLHttpRequest.prototype, _open=XP.open;
    XP.open=new Proxy(_open,{apply:function(t,th,a){ try{ th.__narraUrl=String(a[1]); }catch(e){} return Reflect.apply(t,th,a); }});
    var xmod=function(x,text){
      if(x.__narraSrc===text) return x.__narraOut;
      var out=rewrite(xRules,x.__narraUrl||'',text);
      x.__narraSrc=text; x.__narraOut=out;
      return out;
    };
    var dT=Object.getOwnPropertyDescriptor(XP,'responseText'), dR=Object.getOwnPropertyDescriptor(XP,'response');
    if(dT&&dT.get){ Object.defineProperty(XP,'responseText',{configurable:true,enumerable:dT.enumerable,get:function(){
      var v=dT.get.call(this); if(this.readyState!==4||typeof v!=='string') return v;
      var m=xmod(this,v); return m===null?v:m; }}); }
    if(dR&&dR.get){ Object.defineProperty(XP,'response',{configurable:true,enumerable:dR.enumerable,get:function(){
      var v=dR.get.call(this); if(this.readyState!==4) return v;
      var rt=this.responseType;
      if((rt===''||rt==='text')&&typeof v==='string'){ var m=xmod(this,v); return m===null?v:m; }
      if(rt==='json'&&v&&typeof v==='object'){ try{ var s=JSON.stringify(v); var m2=xmod(this,s); if(m2!==null) return origParse.call(JSON,m2); }catch(e){} }
      return v; }}); }
  }catch(e){}
}
// タイマー(nano-stb: 待ちを短くする / nostif: 実行しない)
if(nanoList.length||nosList.length){
  try{
    window.setTimeout=new Proxy(window.setTimeout,{apply:function(t,th,a){
      try{
        if(typeof a[0]==='function'){
          var dl=+a[1], i, src=null;
          for(i=0;i<nanoList.length;i++){
            var nn=nanoList[i];
            if(nn.delay===null||dl===nn.delay){ if(src===null) src=Function.prototype.toString.call(a[0]); if(needleTest(nn.needle,src)){ a[1]=nn.boost; log('SL nano-stb '+dl+'ms -> '+nn.boost); break; } }
          }
          for(i=0;i<nosList.length;i++){
            var ns=nosList[i];
            if(ns.delay===null||dl===ns.delay){ if(src===null) src=Function.prototype.toString.call(a[0]); if(needleTest(ns.needle,src)){ a[0]=function(){}; log('SL nostif '+dl+'ms'); break; } }
          }
        }
      }catch(e){}
      return Reflect.apply(t,th,a);
    }});
  }catch(e){}
}
// rmnt: 条件に合う <script> の中身を空にする
if(rmList.length){
  try{
    var rmCheck=function(node){
      try{
        if(!node||!node.nodeName) return;
        var nm=String(node.nodeName).toLowerCase();
        for(var i=0;i<rmList.length;i++){
          if(rmList[i].node===nm){ var tx=node.textContent||''; if(tx&&needleTest(rmList[i].needle,tx)){ node.textContent=''; hit('rmnt '+nm); } }
        }
      }catch(e){}
    };
    var rmo=new MutationObserver(function(ms){ for(var i=0;i<ms.length;i++){ var ad=ms[i].addedNodes; for(var j=0;j<ad.length;j++) rmCheck(ad[j]); if(ms[i].target&&ms[i].type==='characterData') rmCheck(ms[i].target.parentNode); } });
    rmo.observe(document,{childList:true,subtree:true,characterData:true});
  }catch(e){}
}
// trusted-prevent-dom-bypass: iframe を作って「素の fetch」を取り出す手口を防ぐ(差し替えた fetch を iframe にも渡す)
if(bypassList.length){
  try{
    var _ac=Node.prototype.appendChild;
    Node.prototype.appendChild=new Proxy(_ac,{apply:function(t,th,a){
      var r=Reflect.apply(t,th,a);
      try{
        var nd=a[0];
        if(nd&&nd.contentWindow){
          for(var i=0;i<bypassList.length;i++){ var pn=bypassList[i].t; if(pn&&window[pn]) { try{ nd.contentWindow[pn]=window[pn]; }catch(e){} } }
        }
      }catch(e){}
      return r;
    }});
  }catch(e){}
}
}catch(e){ try{ log('SL error '+e); }catch(x){} }
})();
"""

    private const val JS = """
(function(){
if(window.__narraYt) return; window.__narraYt=1;
var LOG=window.__narraYtLog=[];
var T0=Date.now();
function log(m){ try{ if(LOG.length>=700) LOG.splice(0,200); LOG.push(((Date.now()-T0)/1000).toFixed(1)+'s '+m); }catch(e){} }
var winUntil=0, wLog=0, nLog=0, switchStart=0, waitSince=0, lastWaitLog=0;   // winUntil: 動画切替の応答(広告データ除去)から再生開始までの間だけ、タイマーを詳しく記録する
var NATIVE=@@NATIVE@@, WAITNATIVE=@@WAITNATIVE@@, WAITMS=@@WAITMS@@, NATIVEALL=@@NATIVEALL@@, mainVid='', lastReq=null, bypassUntil=0, nativeOn=false, nativeVid='', nativeAt=0, SLON=@@SLON@@, AUTO=@@AUTO@@, lastPlayAt=0, armedAt=0, escVid='', escAt=0, mainT=0;   // SLON: リスト方式のルールを今使うか。AUTO(自動切替)では、待ちの原因を検知したときだけ true にする
log('script start mode=@@MODE@@ '+location.href.slice(0,80));
function prune(o){
  try{
    if(!o||typeof o!=='object') return o;
    var hit=false, ks=['adPlacements','playerAds','adSlots'];
    for(var q=0;q<ks.length;q++){
      if(o[ks[q]]!==undefined){ o.no_ads=o[ks[q]]; delete o[ks[q]]; hit=true; }   // キー名だけ付け替える
    }
    if(hit){ log('pruned ad data'); winUntil=Date.now()+25000; wLog=0; }
    if(o.playerResponse&&typeof o.playerResponse==='object') prune(o.playerResponse);
    if(Array.isArray(o)){ for(var i=0;i<o.length;i++){ var x=o[i]; if(x&&typeof x==='object'&&(x.playerResponse||x.adPlacements||x.playerAds||x.adSlots)) prune(x); } }
  }catch(e){}
  return o;
}
var PRUNE=@@PRUNE@@;
if(PRUNE){
  // Proxy で包むと toString() が "[native code]" のままになり、差し替えを見つけられにくい
  try{
    var _parse=JSON.parse;
    JSON.parse=new Proxy(_parse,{apply:function(t,th,a){ return prune(Reflect.apply(t,th,a)); }});
  }catch(e){}
  try{
    var _json=Response.prototype.json;
    Response.prototype.json=new Proxy(_json,{apply:function(t,th,a){ return Reflect.apply(t,th,a).then(prune); }});
  }catch(e){}
  try{
    var _ipr;
    Object.defineProperty(window,'ytInitialPlayerResponse',{configurable:true,get:function(){ return _ipr; },set:function(v){ _ipr=prune(v); }});
  }catch(e){}
}
@@SL@@
// 診断+対策: 動画の切替中に使われるタイマーを記録する。
// 強めのときだけ、「17000ms かつ bind された関数([native code])」のタイマーを即時に近づける
// (uBlock Origin の公開ルール nano-stb, [native code], 17000, 0.001 と同じ考え方)
try{
  var _st=window.setTimeout;
  window.setTimeout=new Proxy(_st,{apply:function(t,th,a){
    try{
      var d=+a[1];
      if(d>=1000&&d<=60000){
        var inWin=Date.now()<winUntil;
        var src=''; try{ src=(typeof a[0]==='function')?Function.prototype.toString.call(a[0]):String(a[0]); }catch(e){}
        if(PRUNE&&d===17000&&src.indexOf('[native code]')>=0){ a[1]=0.001; log('timer BOOSTED 17000ms'); }
        else if(inWin&&wLog<60){ wLog++; log('W-timer '+d+'ms fn='+src.replace(/\s+/g,' ').slice(0,90)); }
        else if(!inWin&&nLog<20){ nLog++; log('timer '+d+'ms fn='+src.replace(/\s+/g,' ').slice(0,60)); }
      }
    }catch(e){}
    return Reflect.apply(t,th,a);
  }});
}catch(e){}
var CSS='ytd-ad-slot-renderer,ytd-in-feed-ad-layout-renderer,ytd-display-ad-renderer,ytd-promoted-sparkles-web-renderer,ytd-promoted-video-renderer,ytd-banner-promo-renderer,'+
  'ytd-player-legacy-desktop-watch-ads-renderer,#masthead-ad,#player-ads,.ytp-ad-overlay-container,'+
  'ad-slot-renderer,ytm-promoted-sponsored-banner-renderer,ytm-promoted-video-renderer,ytm-companion-ad-renderer,ytm-companion-slot,'+
  'ytm-statement-banner-renderer,.ytm-mobile-companion-slot{display:none!important;}'+
  // 広告の再生中は、広告の映像が見えないように、プレーヤー全体を黒くおおう(クリックは下に通すので、スキップの処理には影響しない)
  '.html5-video-player.ad-showing,.html5-video-player.ad-interrupting{background:#000!important;}'+
  '.html5-video-player.ad-showing::after,.html5-video-player.ad-interrupting::after{content:"@@ADTEXT@@";position:absolute;left:0;top:0;right:0;bottom:0;z-index:2147483000;display:flex;align-items:center;justify-content:center;background:#000;color:#777;font-size:14px;pointer-events:none;}';
function addCss(){
  try{ var s=document.createElement('style'); s.textContent=CSS; (document.head||document.documentElement).appendChild(s); }catch(e){}
}
try{
  if(document.documentElement){ addCss(); }
  else { var mo=new MutationObserver(function(m,o){ if(document.documentElement){ o.disconnect(); addCss(); } }); mo.observe(document,{childList:true}); }
}catch(e){}

// 診断用: 動画の読み込みの経過を記録(再生開始が遅い原因を調べるため)
try{
  var evs=['loadstart','loadedmetadata','canplay','playing','waiting','emptied','ended','error'];
  for(var k=0;k<evs.length;k++){
    document.addEventListener(evs[k],function(e){
      try{ var v=e.target; if(v&&v.tagName==='VIDEO'){ if(e.type==='loadstart'){ recovered=false; lastT=-1; lastMove=Date.now(); if(!(pl0()))waitSince=Date.now(); } var pl=document.querySelector('.html5-video-player'); var ad=pl&&(pl.classList.contains('ad-showing')||pl.classList.contains('ad-interrupting')); if(e.type==='emptied'&&!ad&&!switchStart){ switchStart=Date.now(); }
          if(e.type==='playing'&&!ad){ if(switchStart){ var dt=(Date.now()-switchStart)/1000; log('WAIT '+dt.toFixed(1)+'s (切替から再生まで)'); switchStart=0; } waitSince=0; }
          if(e.type==='playing'&&!ad&&winUntil){ log('switch done'); winUntil=0; } if(e.type==='playing'&&!ad){ lastPlayAt=Date.now(); if(AUTO&&SLON) disarmSoon(); } log('video '+e.type+(ad?' [ad]':'')+' t='+(v.currentTime||0).toFixed(1)+'/'+(isFinite(v.duration)?v.duration.toFixed(1):'?')); } }catch(x){}
    },true);
  }
}catch(e){}

function pl0(){ var q=document.querySelector('.html5-video-player'); return !!(q&&(q.classList.contains('ad-showing')||q.classList.contains('ad-interrupting'))); }
try{
  new PerformanceObserver(function(list){
    var es=list.getEntries();
    for(var i=0;i<es.length;i++){
      var e=es[i];
      try{
        var ttfb=e.responseStart-e.requestStart;
        var u=''; try{ var x=new URL(e.name); u=x.hostname+x.pathname.slice(0,36); }catch(_){ u=String(e.name).slice(0,50); }
        if(ttfb>1500||(String(e.name).indexOf('youtubei')>=0&&e.duration>800)){ log('RES '+(e.duration/1000).toFixed(1)+'s ttfb='+(ttfb/1000).toFixed(1)+'s '+u); }
      }catch(x2){}
    }
  }).observe({type:'resource',buffered:true});
}catch(e){}
// 自動切替: 待ちの原因(広告の配信・長い待ち)を見つけたときだけルールを入れ、その動画を読み込み直す
function curVid(){
  try{
    var m=/[?&]v=([\w-]{6,})/.exec(location.search); if(m) return m[1];
    var pp=document.getElementById('movie_player'); var d=pp&&pp.getVideoData&&pp.getVideoData(); return (d&&d.video_id)||'';
  }catch(e){ return ''; }
}
function escalate(why){
  if(!AUTO) return;
  var vid=curVid(), now=Date.now();
  if(!vid||(escVid===vid&&now-escAt<60000)) return;   // 同じ動画では、60秒に1回まで
  escVid=vid; escAt=now; SLON=true; armedAt=now;
  var ok=false;
  try{
    var pp=document.getElementById('movie_player');
    if(pp&&typeof pp.loadVideoById==='function'){
      var ts=parseInt((/[?&]t=(\d+)/.exec(location.search)||[])[1],10)||0;
      pp.loadVideoById({videoId:vid,startSeconds:Math.max(ts,Math.floor(mainT))}); ok=true;
    }
  }catch(e){}
  log('ESCALATE ('+why+') rules ON, reload via player='+ok);
  // 読み込み直しても10秒たって再生が始まらなければ、ルールをやめる(読み込み直しはしない。やり直すと、また広告と待ちが最初から始まるため)
  var at=armedAt;
  setTimeout(function(){
    if(!(SLON&&AUTO&&armedAt===at)||lastPlayAt>at) return;
    SLON=false; log('ESCALATE not effective -> rules OFF (keep waiting, no reload)');
  },10000);
}
// ネイティブ併用/常用: 動画を、アプリ内蔵のプレイヤーで再生する(アプリ側に依頼する)
function callNative(vid,list,st,why,href){
  if(!NATIVE||nativeOn||Date.now()<bypassUntil) return false;
  if(document.visibilityState&&document.visibilityState!=='visible') return false;   // 裏のタブからは、プレーヤーを開かない
  var now=Date.now();
  if(why==='wait'){ if(nativeVid===vid) return false; }   // 待ちが理由の切り替えは、同じ動画では1回だけ(閉じたあとに、また立ち上がらないように)
  else if(why==='ad'){ if(nativeVid===vid&&now-nativeAt<120000) return false; } else if(nativeVid===vid&&now-nativeAt<2000) return false;
  nativeVid=vid; nativeAt=now;
  var ok=false;
  try{ ok=!!(window.NarraNative&&window.NarraNative.play('@@NTOKEN@@',vid,list||'',st|0)); }catch(e){}
  log('NATIVE request ('+why+') vid='+vid+' list='+(list||'-')+' start='+st+' accepted='+ok);
  if(ok){
    lastReq={vid:vid,why:why,href:href||'',at:now};
    if(NATIVEALL){   // 常用: ページ側の再生が一瞬でも始まらないよう、すぐに止める
      nativeOn=true;
      var vs=document.querySelectorAll('video'); for(var i=0;i<vs.length;i++){ try{ vs[i].pause(); vs[i].muted=true; }catch(e){} }
    }
  }
  return ok;
}
function qparam(search,k){ var m=new RegExp('[?&]'+k+'=([\\w-]+)').exec(search||''); return m?m[1]:''; }
function onWatchPage(){ return /^\/(watch|live\/)/.test(location.pathname)||location.hostname==='youtu.be'; }
function tryNative(why){
  if(!NATIVE||nativeOn) return;
  if(why==='wait'&&!onWatchPage()) return;   // 一覧のプレビュー再生などでは、切り替えない
  var vid=why==='wait'?qparam(location.search,'v'):curVid(); if(!/^[\w-]{11}$/.test(vid||'')) return;
  var ts=parseInt(qparam(location.search,'t'),10)||0;
  callNative(vid,qparam(location.search,'list'),Math.max(ts,Math.floor(mainT)),why,'');
}
// リンクの行き先が YouTube の動画(watch / youtu.be / live)なら、その動画の ID と再生リストを返す(ショートは対象外)
function parseHref(h){
  try{
    var u=new URL(h,location.href), host=u.hostname.replace(/^(www\.|m\.)/,''), id='';
    if(host==='youtu.be') id=u.pathname.split('/')[1]||'';
    else if(host==='youtube.com'){
      if(u.pathname==='/watch') id=u.searchParams.get('v')||'';
      else if(u.pathname.indexOf('/live/')===0) id=u.pathname.split('/')[2]||'';
    }
    if(!/^[\w-]{11}$/.test(id)) return null;
    var t=parseInt((u.searchParams.get('t')||'').replace(/s$/,''),10)||0;
    return {v:id,l:u.searchParams.get('list')||'',t:t,href:u.href};
  }catch(e){ return null; }
}
if(NATIVEALL){
  document.addEventListener('click',function(e){
    try{
      if(nativeOn||Date.now()<bypassUntil) return;
      var el=e.target, a=null;
      while(el&&el!==document){ if(el.tagName==='A'&&el.getAttribute('href')){ a=el; break; } el=el.parentNode; }
      if(!a) return;
      var r=parseHref(a.href); if(!r) return;
      e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation();
      callNative(r.v,r.l,r.t,'click',r.href);
    }catch(x){}
  },true);
  // 動画のページを直接開いたとき(URL入力・外部リンクなど)
  try{ var r0=parseHref(location.href); if(r0) callNative(r0.v,r0.l,r0.t,'page',''); }catch(e){}
}
window.__narraNativeEvent=function(kind,msg){
  try{
    log('NATIVE '+kind+(msg?' '+msg:''));
    if(kind==='start'||kind==='end') waitSince=0;   // 待ちの計測をやり直す
    if(kind==='start'){
      nativeOn=true;
      var vs=document.querySelectorAll('video'); for(var i=0;i<vs.length;i++){ try{ vs[i].pause(); }catch(e){} }
    } else if(kind==='end'){
      nativeOn=false;
      var vv=document.querySelectorAll('video'); for(var j=0;j<vv.length;j++){ try{ vv[j].muted=false; }catch(e){} }
      // 1度も再生できなかったときは、いつものページ再生に戻す(しばらくは横取りしない)
      if(NATIVEALL&&msg&&msg.indexOf('NOPLAY')===0&&lastReq){
        bypassUntil=Date.now()+60000; log('NATIVE failed -> normal page playback');
        if(lastReq.why==='click'&&lastReq.href) location.href=lastReq.href;
        else { for(var k=0;k<vv.length;k++){ try{ vv[k].play(); }catch(e){} } }
      }
    }
  }catch(e){}
};
function disarmSoon(){
  var at=armedAt;
  setTimeout(function(){ if(SLON&&AUTO&&armedAt===at&&!adActive){ SLON=false; log('rules OFF (back to light)'); } },3000);
}
var adActive=false, adSince=0, lastLog=0, prevMuted=false, prevRate=1, recovered=false, lastT=-1, lastMove=0;
function isAd(p){ return !!(p&&(p.classList.contains('ad-showing')||p.classList.contains('ad-interrupting'))); }
function findSkip(){
  var b=document.querySelector('.ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-ad-skip-button-container button,.ytp-ad-skip-button-slot button');
  if(b) return b;
  var c=document.querySelectorAll('.video-ads button,.ytp-ad-module button,.ytp-ad-player-overlay-layout button');
  for(var i=0;i<c.length;i++){
    var t=(c[i].textContent||'')+' '+(c[i].getAttribute('aria-label')||'');
    if(/スキップ|skip/i.test(t)&&String(c[i].className).indexOf('overlay-close')<0) return c[i];
  }
  return null;
}
function bufferedEnd(v){ try{ return v.buffered.length?v.buffered.end(v.buffered.length-1):0; }catch(e){ return 0; } }
function tick(){
  try{
    var p=document.querySelector('.html5-video-player');
    var v=document.querySelector('video.html5-main-video')||document.querySelector('video');
    if(nativeOn){ if(v&&!v.paused){ try{ v.pause(); }catch(e){} } return; }   // アプリ内蔵のプレイヤーで再生中は、ページ側を止めておく
    if(isAd(p)&&v){
      var now=Date.now();
      if(!adActive){
        adActive=true; adSince=now; prevMuted=v.muted; prevRate=v.playbackRate; recovered=false; lastT=-1; lastMove=now;
        log('AD START dur='+v.duration+' t='+v.currentTime+' ready='+v.readyState);
        escalate('ad'); tryNative('ad');
      }
      v.muted=true;
      try{ if(v.playbackRate!==16) v.playbackRate=16; }catch(e){}
      var b=findSkip();
      if(b){ try{ b.click(); }catch(e){} }
      var dur=v.duration, cur=v.currentTime||0, be=bufferedEnd(v);
      // 終端まで読み込み済みのときだけ、終端へ飛ぶ。未読み込みの位置へ飛ぶと読み込みが止まり、約10秒待たされる
      if(isFinite(dur)&&dur>0&&be>=dur-0.3&&cur<dur-0.6){ try{ v.currentTime=dur-0.5; log('jump to end (buffered '+be.toFixed(1)+')'); }catch(e){} }   // 終端ちょうどに飛ぶと、終了の通知が出るまで数秒止まることがあるので、0.5秒手前に飛んで、16倍速で再生しきる
      if(v.paused){ try{ v.play(); }catch(e){} }
      // 進まなくなったら一度だけ、少し戻して再開させる
      if(Math.abs(cur-lastT)>0.01){ lastT=cur; lastMove=now; }
      else if(now-lastMove>((isFinite(dur)&&dur>0&&cur>=dur-0.6)?600:2500)&&!recovered){   // 終端付近で止まったときは、早めに再開させる
        var acted=false;
        try{
          if(isFinite(dur)&&cur>=dur-0.6){ v.currentTime=Math.max(0,dur-1); acted=true; }
          else if(cur>0.5){ v.currentTime=cur-0.3; acted=true; }
          v.play();
        }catch(e){}
        if(acted) recovered=true;
        lastMove=now;
        log('stall t='+cur.toFixed(1)+' ready='+v.readyState+' recovered='+acted);
      }
      if(now-lastLog>2000){
        lastLog=now;
        log('ad t='+cur.toFixed(1)+'/'+(isFinite(dur)?dur.toFixed(1):'?')+' buf='+be.toFixed(1)+' ready='+v.readyState+' paused='+v.paused+' rate='+v.playbackRate+' skipBtn='+(b?'yes':'no'));
      }
    } else if(adActive&&v){
      adActive=false; v.muted=prevMuted; v.playbackRate=prevRate;
      log('AD END after '+(Date.now()-adSince)+'ms');
    }
    var cvid=curVid(); if(cvid!==mainVid){ mainVid=cvid; mainT=0; }   // 動画が変わったら、前の動画の位置は捨てる
    if(!isAd(p)&&v&&v.currentTime>0) mainT=v.currentTime;
    var c=document.querySelector('.ytp-ad-overlay-close-button');
    if(c) c.click();
  }catch(e){}
}
setInterval(tick,150);
setInterval(function(){
  try{
    if(!waitSince) return;
    var now=Date.now();
    if(WAITNATIVE&&now-waitSince>WAITMS) tryNative('wait');   // ブラウザ優先: 長い待ちが出たときだけ、内蔵プレーヤーに切り替える
    if(now-waitSince>3000&&now-lastWaitLog>2000){
      lastWaitLog=now;
      var v=document.querySelector('video.html5-main-video')||document.querySelector('video');
      if(now-waitSince>6000&&v&&v.networkState===0) escalate('wait');   // 読み込み元が無いまま止まっているときだけ(広告の待ちは、読み込み直してもやり直しになるだけ)
      var q=document.querySelector('.html5-video-player');
      log('WAITING '+((now-waitSince)/1000).toFixed(0)+'s ready='+(v?v.readyState:'-')+' net='+(v?v.networkState:'-')+' cls='+(q?String(q.className).replace(/\\s+/g,' ').slice(0,90):'-'));
    }
  }catch(e){}
},1000);
})();
"""
}
