package com.narra.browser

/** 設定に応じて、ページの読み込み前に差し込むプライバシー保護のスクリプト */
object PrivacyGuard {
    private const val BEACON = """
(function(){
  try{ Navigator.prototype.sendBeacon=function(){ return true; }; }catch(e){}
  function strip(ev){
    var t=ev.target, a=t&&t.closest&&t.closest('a[ping],area[ping]');
    if(a) a.removeAttribute('ping');
  }
  document.addEventListener('click',strip,true);
  document.addEventListener('auxclick',strip,true);
})();
"""

    private const val WEBRTC = """
(function(){
  var O=window.RTCPeerConnection||window.webkitRTCPeerConnection;
  if(!O) return;
  function relay(c){ return Object.assign({},c||{},{iceTransportPolicy:'relay'}); }
  var set=O.prototype.setConfiguration;
  if(set) O.prototype.setConfiguration=function(c){ return set.call(this,relay(c)); };
  function P(c,x){ return new O(relay(c),x); }
  P.prototype=O.prototype;
  O.prototype.constructor=P;
  if(O.generateCertificate) P.generateCertificate=O.generateCertificate.bind(O);
  window.RTCPeerConnection=P;
  if(window.webkitRTCPeerConnection) window.webkitRTCPeerConnection=P;
})();
"""

    fun script(): String = UserScripts.PRIVACY_JS + ";\n" +
        (if (Prefs.blockBeacons) BEACON else "") +
        (if (Prefs.blockWebRtcIp) WEBRTC else "") + ";\n" + YtFullscreen.JS
}
