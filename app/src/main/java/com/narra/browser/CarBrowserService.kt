package com.narra.browser

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.browse.MediaBrowser
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.hardware.CarHardwareManager
import androidx.car.app.hardware.common.CarValue
import androidx.car.app.hardware.common.OnCarDataAvailableListener
import androidx.car.app.hardware.info.Speed
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.webkit.ScriptHandler
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.ByteArrayInputStream

/** スマホ側のブラウザと車載画面の受け渡し(同じプロセス内) */
object CarBrowserBridge {
    /** スマホで表示中のタブのURL */
    @Volatile var phoneUrl: String? = null
    /** そのタブが PC版表示かどうか(スマホ側がまだ起きていなければ null) */
    @Volatile var phoneDesktop: Boolean? = null
}

private const val TAG = "NarraCar"

/** 車の画面向けに、Spotify の下の操作バーを高くし、ボタンとシークバーを大きくする */
private const val CAR_SPOTIFY_BAR_JS = """
(function(){
  if(window.top!==window) return;
  window.__narraCar=1;
  // 共通のレイアウトは横向きだと幅を約1.9倍に広げるので、車載では幅を固定する(小さいほど大きく表示)
  window.__narraViewportWidth=960;
  window.__narraVpW=function(){ return 960; };
  var css='[data-testid="now-playing-bar"]{height:64px !important;}'+
    '.Root__top-container{bottom:calc(var(--narra-tab-h) + 8px) !important;}'+
    '.narra-mid{width:212px !important;min-width:212px !important;}'+
    '.narra-mid [data-testid="player-controls"],.narra-mid [data-testid="general-controls"]{gap:6px !important;}'+
    '.narra-mid button{min-width:36px !important;min-height:36px !important;}'+
    '.narra-mid button svg{width:20px !important;height:20px !important;}'+
    '#narra-prog{height:4px !important;bottom:0 !important;border-radius:2px !important;}'+
    'html body [data-testid="entityTitle"] h1{font-size:24px !important;line-height:1.25 !important;}'+
    '#narra-car-fav{position:absolute;top:0;height:56px;width:36px;padding:0;border:0;background:transparent;z-index:6;cursor:pointer;}'+
    '#narra-car-fav::after{content:"";position:absolute;left:50%;top:50%;width:22px;height:22px;box-sizing:border-box;border:2px solid #ccc;border-radius:50%;transform:translate(-50%,-50%);}'+
    '#narra-car-fav::before{content:"";position:absolute;left:50%;top:50%;width:10px;height:10px;box-sizing:border-box;background:linear-gradient(#ccc,#ccc) center/100% 2px no-repeat,linear-gradient(#ccc,#ccc) center/2px 100% no-repeat;transform:translate(-50%,-50%);z-index:1;}'+
    '#narra-car-fav.on::after{background:#1ed760;border-color:#1ed760;}'+
    '#narra-car-fav.on::before{width:6px;height:10px;background:none;border:solid #000;border-width:0 2px 2px 0;transform:translate(-50%,-62%) rotate(45deg);}'+
    ':root{--narra-tab-h:56px !important;}'+
    '#narra-car-title{position:absolute;top:0;height:56px;line-height:56px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;pointer-events:none;z-index:5;color:#fff;}'+
    '#narra-car-title b{font-size:19px;font-weight:700;}'+
    '#narra-car-title span{font-size:16px;color:#ccc;white-space:pre;}'+
    '[data-testid="now-playing-bar"] .narra-left [data-testid="context-item-link"],[data-testid="now-playing-bar"] .narra-left [data-testid="now-playing-widget-v2-byline"],[data-testid="now-playing-bar"] .narra-left [data-testid="context-item-info-artist"],[data-testid="now-playing-bar"] [data-testid^="now-playing-widget"] button:not([data-testid="cover-art-button"]){visibility:hidden !important;}'+
    '#narra-pv{bottom:calc(var(--narra-tab-h) + 72px) !important;}'+
    '#narra-pvbar{flex:0 0 52px !important;font-size:17px !important;gap:14px !important;}'+
    '#narra-pvbar button{font-size:17px !important;padding:6px 14px !important;background:#333 !important;border-radius:30px !important;}'+
    '#narra-pvbody .ly{font-size:24px !important;}'+
    '#narra-pvbody .msg{font-size:17px !important;}'+
    '#narra-pvbody h3{font-size:17px !important;}'+
    '#narra-pvbody .qr{padding:12px 0 !important;gap:18px !important;}'+
    '#narra-pvbody .qr img{width:48px !important;height:48px !important;}'+
    '#narra-pvbody .qr .t{font-size:19px !important;}'+
    '#narra-pvbody .qr .s{font-size:15px !important;}';
  function oneLine(){
    var bar=document.querySelector('[data-testid="now-playing-bar"]'); if(!bar) return;
    var t=bar.querySelector('[data-testid="context-item-link"]');
    var a=bar.querySelector('[data-testid="now-playing-widget-v2-byline"]')||bar.querySelector('[data-testid="context-item-info-artist"]');
    var img=bar.querySelector('[data-testid="cover-art-image"]'), mid=bar.querySelector('.narra-mid');
    var box=document.getElementById('narra-car-title');
    var fav=document.getElementById('narra-car-fav');
    if(!t||!img||!mid){ if(box) box.style.display='none'; if(fav) fav.style.display='none'; return; }
    if(!fav||fav.parentNode!==bar){
      if(fav) fav.remove();
      fav=document.createElement('button'); fav.id='narra-car-fav'; fav.type='button';
      fav.addEventListener('click',function(e){
        e.preventDefault(); e.stopPropagation();
        // 再生専用画面のハートと同じ操作(お気に入りの登録と解除だけ)
        if(window.__narraSp) window.__narraSp.cmd('like',null);
        setTimeout(oneLine,500);
      });
      bar.appendChild(fav);
    }
    var liked=false, w=bar.querySelector('[data-testid^="now-playing-widget"]');
    if(w) [].some.call(w.querySelectorAll('button'),function(x){
      var l=x.getAttribute('aria-label')||'', c=x.getAttribute('aria-checked');
      if(c===null && !/お気に入り|ライブラリ|liked|library|favorite|プレイリストに追加|add to playlist/i.test(l)) return false;
      liked=c==='true' || /削除|remove|解除|プレイリストに追加|add to playlist/i.test(l); return true;
    });
    if(!box||box.parentNode!==bar){
      if(box) box.remove();
      box=document.createElement('div'); box.id='narra-car-title';
      box.appendChild(document.createElement('b')); box.appendChild(document.createElement('span'));
      bar.appendChild(box);
    }
    var br=bar.getBoundingClientRect(), artRight=img.getBoundingClientRect().right-br.left;
    fav.style.display='block';
    fav.style.left=(artRight+6)+'px';
    fav.classList.toggle('on',liked);
    var left=artRight+46;
    box.style.display='block';
    box.style.left=left+'px';
    box.style.width=Math.max(0, mid.getBoundingClientRect().left-br.left-left-8)+'px';
    var title=t.textContent, artist=a?'  '+a.textContent:'';
    if(box.firstChild.textContent!==title) box.firstChild.textContent=title;
    if(box.lastChild.textContent!==artist) box.lastChild.textContent=artist;
  }
  setInterval(function(){
    oneLine();
    var root=document.documentElement; if(!root) return;
    var s=document.getElementById('narra-car-css');
    if(!s){ s=document.createElement('style'); s.id='narra-car-css'; s.textContent=css; }
    if(root.lastElementChild!==s) root.appendChild(s);
  },1000);
})();
"""
private const val STOP_MPS = 0.5f
private const val PARK_HOLD_MS = 30_000L
private const val SPEED_STALE_MS = 5_000L

/**
 * Android Auto の車載画面に、停車中だけブラウザを表示する(Narra.TV for Android の車載映像と同じ方式)。
 * Car App Library の描画面を VirtualDisplay にして、その上の Presentation に WebView を置く。
 *
 *  - 通常: 車速が取得でき、停車が30秒続いたときだけ表示
 *  - テストモード: 車速の確認を省略(DHUなど用)。ただし車側が走行中の速度を返したときは表示しない
 */
class CarBrowserService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
    override fun onCreateSession(): Session = BrowserSession()
    override fun onCreateSession(sessionInfo: SessionInfo): Session = BrowserSession()

    private class BrowserSession : Session() {
        override fun onCreateScreen(intent: Intent): Screen = CarBrowserScreen(carContext)
    }
}

private fun carIcon(ctx: CarContext, res: Int): CarIcon =
    CarIcon.Builder(IconCompat.createWithResource(ctx, res)).build()

private class CarBrowserScreen(ctx: CarContext) : Screen(ctx), SurfaceCallback {
    private val handler = Handler(Looper.getMainLooper())

    private var surfaceContainer: SurfaceContainer? = null
    private var display: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var displaySize = Triple(0, 0, 0)
    private var root: FrameLayout? = null
    private var web: WebView? = null
    private var cover: View? = null
    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null

    private var speedMps: Float? = null
    private var lastSpeedAt = 0L
    private var stillSince = 0L
    private var speedRegistered = false

    private var allowed = false
    private var message = ""
    private var playing = false
    private var desktop = false
    private var lastScrollAt = 0L
    private var cssFull = false
    private var seenPhoneDesktop = false
    private var desktopScript: ScriptHandler? = null
    private var layoutScript: ScriptHandler? = null
    private var playerScript: ScriptHandler? = null
    private var spView: SpotifyPlayerView? = null
    private var barScript: ScriptHandler? = null

    @Volatile private var pageHost: String? = null

    private val speedListener = OnCarDataAvailableListener<Speed> { onSpeed(it) }
    private val tick = object : Runnable {
        override fun run() {
            runCatching { evaluate() }.onFailure { Log.e(TAG, "状態の確認に失敗", it) }
            followPhoneDesktop()
            pollPlaying()
            handler.postDelayed(this, 1000)
        }
    }

    // 車のメディアカードに出すには、自分のメディアサービスが起きている必要がある
    private var mediaBrowser: MediaBrowser? = null

    init {
        setCarMediaHandler { action -> handler.post { web?.evaluateJavascript(carMediaJs(action), null) } }
        runCatching {
            mediaBrowser = MediaBrowser(
                carContext, ComponentName(carContext, AutoMediaBrowserService::class.java),
                MediaBrowser.ConnectionCallback(), null
            ).also { it.connect() }
        }.onFailure { Log.w(TAG, "メディアサービスに接続できません: $it") }
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(this)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            // メニュー画面を開いても映像は続けたいので、止めるのは画面が破棄されるときだけ
            override fun onCreate(owner: LifecycleOwner) { handler.post(tick) }
            override fun onStart(owner: LifecycleOwner) { setupSpeed() }
            override fun onDestroy(owner: LifecycleOwner) {
                handler.removeCallbacksAndMessages(null)
                if (speedRegistered) runCatching {
                    carContext.getCarService(CarHardwareManager::class.java).carInfo.removeSpeedListener(speedListener)
                }
                // 車載画面で出した再生中の通知を片付ける
                if (carOwnsPlayback()) runCatching { carContext.stopService(Intent(carContext, PlaybackService::class.java)) }
                setCarMediaHandler(null)
                runCatching { mediaBrowser?.disconnect() }
                releaseDisplay()
                web?.destroy()
                web = null
            }
        })
    }

    // ---------------- 車速と停車判定 ----------------
    private fun setupSpeed() {
        if (speedRegistered) return
        val perm = "com.google.android.gms.permission.CAR_SPEED"
        if (ContextCompat.checkSelfPermission(carContext, perm) != PackageManager.PERMISSION_GRANTED) return
        runCatching {
            carContext.getCarService(CarHardwareManager::class.java).carInfo
                .addSpeedListener(ContextCompat.getMainExecutor(carContext), speedListener)
            speedRegistered = true
        }.onFailure { Log.w(TAG, "車速を使えません: $it") }
    }

    private fun onSpeed(s: Speed) {
        val v = s.rawSpeedMetersPerSecond
        val mps = v.value
        val now = SystemClock.elapsedRealtime()
        if (v.status == CarValue.STATUS_SUCCESS && mps != null) {
            speedMps = Math.abs(mps)
            lastSpeedAt = now
            if (Math.abs(mps) < STOP_MPS) {
                if (stillSince == 0L) stillSince = now
            } else stillSince = 0L
        } else {
            speedMps = null
            stillSince = 0L
        }
        evaluate()
    }

    private fun testMode(): Boolean =
        carContext.getSharedPreferences("narra", Context.MODE_PRIVATE).getBoolean("android_auto_test", false)

    /** 表示してはいけない理由。null なら表示してよい(文面は固定にする) */
    private fun blockReason(): String? {
        val now = SystemClock.elapsedRealtime()
        val mps = speedMps
        if (mps != null && mps >= STOP_MPS) return "走行中のため画面を表示しません"
        if (testMode()) return null
        if (!speedRegistered) return "車速の許可がありません。\nスマホの 設定 → アプリ → Narra Browser → 権限 で許可してください。\n(DHUでの確認は、スマホのメニューからテストモードをオン)"
        if (mps == null || now - lastSpeedAt > SPEED_STALE_MS) return "車速を確認できないため、表示しません。\n(DHUでの確認は、スマホのメニューからテストモードをオン)"
        if (stillSince == 0L || now - stillSince < PARK_HOLD_MS) return "停車を確認中です。\n停止から30秒たつと表示します"
        return null
    }

    private fun evaluate() {
        setupSpeed()
        val reason = blockReason()
        val ok = reason == null
        cover?.visibility = if (ok) View.GONE else View.VISIBLE
        if (ok) ensureDisplay()
        if (ok != allowed || (reason ?: "") != message) {
            allowed = ok
            message = reason ?: ""
            invalidate()
        }
    }

    // ---------------- 描画面と WebView ----------------
    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        this.surfaceContainer = surfaceContainer
        runCatching { ensureDisplay() }.onFailure { Log.e(TAG, "車載画面を作れません", it) }
        evaluate()
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        // 映像の出力先だけ外す(ページと音声は残す)
        this.surfaceContainer = null
        runCatching { display?.surface = null }
    }

    private fun ensureDisplay() {
        val c = surfaceContainer ?: return
        val surf = c.surface ?: return
        if (!surf.isValid || c.width <= 0 || c.height <= 0 || c.dpi <= 0) return
        // 停車を確認できるまでは、ページを読み込まない
        if (web == null && blockReason() != null) return
        val size = Triple(c.width, c.height, c.dpi)
        val d = display
        if (d != null && size == displaySize) {
            if (d.display.isValid) {
                if (d.surface !== surf) d.surface = surf
                return
            }
        }
        releaseDisplay()
        val dm = carContext.getSystemService(DisplayManager::class.java) ?: return
        val vd = dm.createVirtualDisplay(
            "Narra Browser Android Auto", c.width, c.height, c.dpi, surf,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
        ) ?: return
        try {
            val p = Presentation(carContext, vd.display)
            p.window?.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            val firstTime = web == null
            val wv = web ?: createWeb(p.context)
            (wv.parent as? ViewGroup)?.removeView(wv)
            val frame = FrameLayout(p.context)
            frame.setBackgroundColor(Color.BLACK)
            frame.addView(wv, match())
            val black = View(p.context)
            black.setBackgroundColor(Color.BLACK)
            black.visibility = View.GONE
            val outer = FrameLayout(p.context)
            outer.addView(frame, match())
            outer.addView(black, match())
            p.setContentView(outer)
            p.show()
            display = vd
            presentation = p
            displaySize = size
            root = frame
            cover = black
            web = wv
            if (firstTime) load(startUrl())
        } catch (e: Exception) {
            vd.release()
            throw e
        }
    }

    private fun match() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

    private fun releaseDisplay() {
        hideFull()
        hideSpotifyPlayer()
        (web?.parent as? ViewGroup)?.removeView(web)
        runCatching { presentation?.dismiss() }
        runCatching { display?.release() }
        presentation = null
        display = null
        root = null
        cover = null
        displaySize = Triple(0, 0, 0)
    }

    private fun startUrl(): String {
        val s = Prefs.loadSession()
        val url = CarBrowserBridge.phoneUrl?.takeIf { it.startsWith("http") }
            ?: s?.first?.getOrNull(s.second)?.takeIf { it.startsWith("http") }
        // Spotify は2か所で同時に開くと再生を奪い合うので、自動では開かない
        return url?.takeIf { FilterEngine.hostOf(it.lowercase()) != "open.spotify.com" } ?: Prefs.homepage
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWeb(context: Context): WebView {
        // 画面が隠れても音声が止まらないようにする
        val wv = object : WebView(context) {
            override fun onWindowVisibilityChanged(visibility: Int) {
                super.onWindowVisibilityChanged(View.VISIBLE)
            }
        }
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
        }
        seenPhoneDesktop = phoneDesktop()
        desktop = seenPhoneDesktop
        wv.setBackgroundColor(Color.BLACK)
        wv.keepScreenOn = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, !Prefs.blockThirdPartyCookies)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(
                    wv,
                    "history.scrollRestoration='manual';Object.defineProperty(document,'visibilityState',{get:()=>'visible'});Object.defineProperty(document,'hidden',{get:()=>false});document.addEventListener('visibilitychange',e=>e.stopImmediatePropagation(),true);",
                    setOf("*")
                )
            }
            if (Prefs.youtubeMode != 0) runCatching {
                // 車載には内蔵プレイヤーが無いので、切り替えを伴う方式は「軽め+AdGuard方式」にする
                val mode = if (Prefs.youtubeMode in 4..7) 8 else Prefs.youtubeMode
                WebViewCompat.addDocumentStartJavaScript(wv, YoutubeAds.js(mode, YoutubeRules.json), YoutubeAds.ORIGINS)
                WebViewCompat.addDocumentStartJavaScript(wv, YoutubeSkip.JS, YoutubeAds.ORIGINS)
            }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            // Spotify の再生(DRM)対応と、再生要素の記録
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(
                    wv, "document.hasFocus=()=>true;" + MainActivity.SPOTIFY_EME_JS, SpotifyAds.ORIGINS
                )
            }.onFailure { Log.w(TAG, "Spotify の対応を入れられません: $it") }
            if (Prefs.spotifyAdMode != 0) runCatching {
                WebViewCompat.addDocumentStartJavaScript(wv, SpotifyAds.js(Prefs.spotifyAdMode), SpotifyAds.ORIGINS)
            }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) runCatching {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(
                wv.settings, if (Prefs.hideRequestedWith) emptySet() else setOf("*")
            )
        }
        val full = Regex("Chrome/([0-9.]+)").find(WebSettings.getDefaultUserAgent(carContext))?.groupValues?.get(1) ?: "131.0.0.0"
        wv.addJavascriptInterface(
            NarraNetBridge(wv, { desktop }, { pcUa(full) }, { full }, { pageHost }), "NarraNet"
        )
        wv.addJavascriptInterface(
            SpotifyPlayerBridge({ json -> onSpotifyState(json) }, { showSpotifyPlayer() }), "NarraSpPlayer"
        )
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) runCatching {
            WebViewCompat.addDocumentStartJavaScript(wv, UserScripts.PRIVACY_JS, setOf("*"))
        }
        applyUa(wv)
        wv.webViewClient = CarWebClient()
        wv.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                val ok = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                if (ok.isNotEmpty() && request.origin?.scheme == "https") request.grant(ok.toTypedArray()) else request.deny()
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                val r = root
                if (r == null || fullView != null) { callback.onCustomViewHidden(); return }
                fullView = view
                fullCallback = callback
                r.addView(view, match())
                invalidate()
            }

            override fun onHideCustomView() { hideFull() }
        }
        return wv
    }

    private fun hideFull() {
        val v = fullView ?: return
        fullView = null
        (v.parent as? ViewGroup)?.removeView(v)
        fullCallback?.onCustomViewHidden()
        fullCallback = null
        invalidate()
    }

    /** スマホで開いているタブの PC版表示の設定 */
    private fun phoneDesktop(): Boolean =
        CarBrowserBridge.phoneDesktop
            ?: Prefs.loadSession()?.let { it.third.getOrNull(it.second) }
            ?: false

    /** スマホ側で PC版表示を切り替えたら、車載側も合わせる */
    private fun followPhoneDesktop() {
        if (web == null) return
        val phone = phoneDesktop()
        if (phone != seenPhoneDesktop) {
            seenPhoneDesktop = phone
            setDesktop(phone)
        }
    }

    private fun setDesktop(on: Boolean) {
        if (desktop == on) return
        desktop = on
        web?.let { applyUa(it); it.reload() }
    }

    /** UA・Client Hints・画面幅の指定を、PC/スマホに合わせる(スマホ側のブラウザと同じ方式) */
    private fun applyUa(wv: WebView) {
        val def = WebSettings.getDefaultUserAgent(carContext)
        val full = Regex("Chrome/([0-9.]+)").find(def)?.groupValues?.get(1) ?: "131.0.0.0"
        val major = full.substringBefore('.')
        wv.settings.userAgentString =
            if (desktop) pcUa(full)
            else def.replace("; wv", "").replace(" Version/4.0", "")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) runCatching {
            val md = UserAgentMetadata.Builder()
            if (desktop) {
                fun brand(name: String, major: String, full: String) =
                    UserAgentMetadata.BrandVersion.Builder().setBrand(name).setMajorVersion(major).setFullVersion(full).build()
                md.setBrandVersionList(
                    listOf(brand("Chromium", major, full), brand("Google Chrome", major, full), brand("Not_A Brand", "24", "24.0.0.0"))
                )
                    .setFullVersion(full).setPlatform("Windows").setPlatformVersion("15.0.0")
                    .setMobile(false).setModel("").setArchitecture("x86").setBitness(64).setWow64(false)
            }
            WebSettingsCompat.setUserAgentMetadata(wv.settings, md.build())
        }
        desktopScript?.remove()
        desktopScript = null
        layoutScript?.remove()
        layoutScript = null
        playerScript?.remove()
        playerScript = null
        barScript?.remove()
        barScript = null
        if (desktop && Prefs.spotifyLayout && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) runCatching {
            layoutScript = WebViewCompat.addDocumentStartJavaScript(wv, SpotifyLayout.js(600), SpotifyLayout.ORIGINS)
            playerScript = WebViewCompat.addDocumentStartJavaScript(wv, SpotifyPlayerJs.JS, SpotifyLayout.ORIGINS)
            barScript = WebViewCompat.addDocumentStartJavaScript(wv, CAR_SPOTIFY_BAR_JS, SpotifyLayout.ORIGINS)
        }
        if (desktop && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) runCatching {
            // 車の画面は小さいので、PC版の画面幅は 1024px にする(スマホ側は 1280px)
            val js = "window.__narraViewportWidth=window.__narraViewportWidth||1024;" +
                MainActivity.DESKTOP_JS.replace("@@FULL@@", full).replace("@@MAJOR@@", major)
            desktopScript = WebViewCompat.addDocumentStartJavaScript(wv, js, setOf("*"))
        }
    }

    private fun pcUa(full: String) =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$full Safari/537.36"

    // ---------------- Spotify の再生専用画面(スマホ側と同じ部品) ----------------
    private fun showSpotifyPlayer() {
        val r = root ?: return
        if (!allowed || spView != null) return
        val v = SpotifyPlayerView(r.context, { name, arg -> spotifyCommand(name, arg) }, { hideSpotifyPlayer() }, wide = true)
        spView = v
        r.addView(v, match())
        spotifyCommand("active", 1.0)
    }

    private fun hideSpotifyPlayer() {
        val v = spView ?: return
        spView = null
        spotifyCommand("active", 0.0)
        (v.parent as? ViewGroup)?.removeView(v)
    }

    private fun spotifyCommand(name: String, arg: Double) {
        val a = if (arg.isNaN()) "null" else arg.toString()
        web?.evaluateJavascript("window.__narraSp&&window.__narraSp.cmd('$name',$a)", null)
        // シークは再生要素にも直接指示する(10秒送りと同じ方法)
        if (name == "seek") web?.evaluateJavascript(
            "(function(f){var m=window.__narraCarEl||(window.__narraMediaEls||[])[0];" +
                "if(m&&isFinite(m.duration)&&m.duration>40)m.currentTime=m.duration*f})($a)", null
        )
    }

    private fun onSpotifyState(json: String) {
        // 消音・画面点灯・広告隠しの通知はスマホ側専用なので、再生情報だけを画面に反映する
        if (json.startsWith("{\"skipMute\"") || json.startsWith("{\"keepOn\"") || json.startsWith("{\"adMask\"")) return
        spView?.update(json)
    }

    private inner class CarWebClient : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val scheme = request.url.scheme
            // Spotify の広告の音声は、スマホ側と同じく無音に差し替える
            if (Prefs.spotifyAdMode != 0 && !request.isForMainFrame) {
                val ph = pageHost
                if (ph != null && (ph == "spotify.com" || ph.endsWith(".spotify.com"))) {
                    runCatching { SpotifyAdSilence.intercept(request) }.getOrNull()?.let { return it }
                }
            }
            if (!Prefs.adBlock || request.isForMainFrame || (scheme != "http" && scheme != "https")) return null
            val host = pageHost
            if (Prefs.isSiteAllowed(host)) return null
            if (Prefs.youtubeMode != 0 && YoutubeAds.isYoutubeHost(host)) return null
            val path = (request.url.path ?: "").lowercase()
            val type = when {
                path.endsWith(".js") -> FilterEngine.T_SCRIPT
                path.endsWith(".css") -> FilterEngine.T_STYLE
                (request.requestHeaders["Accept"] ?: "").startsWith("image/") -> FilterEngine.T_IMAGE
                else -> FilterEngine.T_SCRIPT or FilterEngine.T_XHR or FilterEngine.T_OTHER
            }
            return if (AdBlocker.shouldBlock(request.url.toString(), host, type))
                WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            else null
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return true
            if (!request.isForMainFrame) return false
            val s = request.url.toString()
            val out = if (Prefs.trackingRemoval) Tracking.clean(s) else s
            if (out != s) { view.loadUrl(out); return true }
            return false
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            if (url != null) pageHost = FilterEngine.hostOf(url.lowercase())
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            if (url != null) showTop(url)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            val host = pageHost ?: return
            if (!Prefs.adBlock || Prefs.isSiteAllowed(host)) return
            if (Prefs.youtubeMode != 0 && YoutubeAds.isYoutubeHost(host)) return
            AdBlocker.cosmeticJs(host)?.let { view.evaluateJavascript(it, null) }
        }
    }

    /** ページを開いた直後は先頭を表示する(サイトが後から位置を動かすので、何回か戻す) */
    private fun showTop(url: String) {
        if (url.contains('#')) return
        val started = SystemClock.elapsedRealtime()
        if (started - lastScrollAt < 2000) return   // 利用者がスクロール中は動かさない
        for (delay in longArrayOf(100, 800, 2000)) {
            handler.postDelayed({
                if (lastScrollAt < started) web?.evaluateJavascript("window.scrollTo(0,0)", null)
            }, delay)
        }
    }

    // ---------------- タッチ操作 ----------------
    override fun onClick(x: Float, y: Float) {
        if (!allowed) return
        val target = presentation?.window?.decorView ?: return
        if (spView?.seekAt(x, y) == true) return
        val now = SystemClock.uptimeMillis()
        for ((action, time) in listOf(MotionEvent.ACTION_DOWN to now, MotionEvent.ACTION_UP to now + 50)) {
            val e = MotionEvent.obtain(now, time, action, x, y, 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            target.dispatchTouchEvent(e)
            e.recycle()
        }
        // 入力欄をタップしたら、車の文字入力画面を自動で開く
        if (fullView == null) handler.postDelayed({ openKeyboardIfInput(x, y) }, 500)
    }

    @Suppress("DEPRECATION")
    private fun openKeyboardIfInput(x: Float, y: Float) {
        val wv = web ?: return
        if (!allowed || screenManager.top !== this) return
        val scale = wv.scale.takeIf { it > 0f } ?: 1f
        wv.evaluateJavascript(
            "(function(x,y){function ed(e){return !!e&&(e.isContentEditable||e.tagName==='TEXTAREA'||" +
                "(e.tagName==='INPUT'&&!/^(button|submit|checkbox|radio|range|file|image|reset|color|hidden)$/i.test(e.type)))}" +
                "var e=document.elementFromPoint(x,y);while(e&&e.shadowRoot){var n=e.shadowRoot.elementFromPoint(x,y);if(!n||n===e)break;e=n}" +
                "while(e&&!ed(e))e=e.parentElement;" +
                "if(!e){var a=document.activeElement;while(a&&a.shadowRoot&&a.shadowRoot.activeElement)a=a.shadowRoot.activeElement;" +
                "if(ed(a)&&a!==window.__narraInput)e=a}" +
                "if(!e)return null;window.__narraInput=e;e.focus();return e.placeholder||e.getAttribute('aria-label')||''})" +
                "(${x / scale},${y / scale})"
        ) { r ->
            if (r != null && r != "null" && screenManager.top === this) {
                val hint = r.trim('"').ifBlank { "入力する文字" }
                screenManager.push(CarInputScreen(carContext, hint) { typeText(it) })
            }
        }
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        scrollPage(distanceX, distanceY)
    }

    override fun onFling(velocityX: Float, velocityY: Float) {
        scrollPage(-velocityX * 0.2f, -velocityY * 0.2f)
    }

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        if (allowed && scaleFactor > 0f) web?.zoomBy(scaleFactor.coerceIn(0.5f, 2f))
    }

    /** 画面中央にあるスクロール可能な部分(無ければページ全体)を動かす。引数は車載画面のピクセル */
    @Suppress("DEPRECATION")
    fun scrollPage(dx: Float, dy: Float) {
        if (!allowed) return
        val wv = web ?: return
        lastScrollAt = SystemClock.elapsedRealtime()
        val scale = wv.scale.takeIf { it > 0f } ?: 1f
        // 動かしたい向きに、まだ動かせる部分だけを選ぶ。横並びの一覧(カルーセル)が画面中央に
        // あると、それを上下に動かそうとしてスクロールできなくなるため
        wv.evaluateJavascript(
            "(function(x,y){var v=Math.abs(y)>=Math.abs(x),d=v?y:x;" +
                "function can(e){var o=getComputedStyle(e)[v?'overflowY':'overflowX'];if(!/auto|scroll|overlay/.test(o))return false;" +
                "var pos=v?e.scrollTop:e.scrollLeft,max=v?e.scrollHeight-e.clientHeight:e.scrollWidth-e.clientWidth;" +
                "return max>2&&(d<0?pos>1:pos<max-1)}" +
                "var e=document.elementFromPoint(innerWidth/2,innerHeight/2);" +
                "while(e&&e!==document.body&&e!==document.documentElement){if(can(e)){e.scrollBy(v?0:x,v?y:0);return}e=e.parentElement}" +
                "var r=document.scrollingElement||document.documentElement,before=v?r.scrollTop:r.scrollLeft;window.scrollBy(x,y);" +
                "if((v?r.scrollTop:r.scrollLeft)!==before)return;" +
                "var best=null,area=0;[].forEach.call(document.querySelectorAll('*'),function(n){" +
                "var a=n.clientWidth*n.clientHeight;if(a>area&&can(n)){best=n;area=a}});" +
                "if(best)best.scrollBy(v?0:x,v?y:0)})(${dx / scale},${dy / scale})", null
        )
    }

    // ---------------- メニューから使う操作 ----------------
    fun load(url: String) {
        hideFull()
        hideSpotifyPlayer()
        val wv = web ?: return
        pageHost = FilterEngine.hostOf(url.lowercase())
        wv.loadUrl(url)
    }

    fun reload() { web?.reload() }

    fun openPhonePage() {
        val url = CarBrowserBridge.phoneUrl?.takeIf { it.startsWith("http") } ?: return
        seenPhoneDesktop = phoneDesktop()
        desktop = seenPhoneDesktop
        web?.let { applyUa(it) }
        load(url)
    }

    fun openInput(input: String) {
        val t = input.trim()
        if (t.isEmpty()) return
        load(
            when {
                t.startsWith("http://") || t.startsWith("https://") -> t
                !t.contains(' ') && t.contains('.') && !t.endsWith(".") -> "https://$t"
                else -> Prefs.searchUrl(t)
            }
        )
    }

    /** 直前にタップした入力欄に文字を入れて、本物の Enter キーを送る */
    fun typeText(text: String) {
        val wv = web ?: return
        wv.evaluateJavascript(
            "(function(v){var e=window.__narraInput;if(!e||!e.isConnected)e=document.activeElement;if(!e)return false;e.focus();" +
                "if(e.tagName==='INPUT'||e.tagName==='TEXTAREA'){var p=e.tagName==='INPUT'?HTMLInputElement.prototype:HTMLTextAreaElement.prototype;" +
                "Object.getOwnPropertyDescriptor(p,'value').set.call(e,v);e.dispatchEvent(new Event('input',{bubbles:true}));" +
                "e.dispatchEvent(new Event('change',{bubbles:true}))}" +
                "else if(e.isContentEditable){document.execCommand('selectAll');document.execCommand('insertText',false,v)}" +
                "else return false;return true})(${JSONObject.quote(text)})"
        ) { r ->
            if (r == "true") {
                wv.requestFocus()
                wv.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                wv.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            } else {
                CarToast.makeText(carContext, "先に画面の入力欄をタップしてください", CarToast.LENGTH_LONG).show()
            }
        }
    }

    fun toggleDesktop() {
        setDesktop(!desktop)
    }

    fun isDesktop() = desktop

    private fun togglePlay() {
        web?.evaluateJavascript(
            "(function(){var b=document.querySelector('[data-testid=control-button-playpause]');if(b){b.click();return}" +
                "var a=[].slice.call(document.querySelectorAll('video,audio')).concat(window.__narraMediaEls||[]);" +
                "var p=a.filter(function(m){return !m.paused&&!m.muted})[0];if(p){p.pause();return}" +
                "var m=a[0];if(m){m.muted=false;m.play()}})()", null
        )
        handler.postDelayed({ pollPlaying() }, 400)
    }

    private fun pollPlaying() {
        web?.evaluateJavascript(
            "(function(){var a=[].slice.call(document.querySelectorAll('video,audio')).concat(window.__narraMediaEls||[]);" +
                "var m=a.filter(function(x){return !x.paused&&!x.ended&&!x.muted})[0];" +
                "var on=!!m;if(m)window.__narraCarEl=m;else m=window.__narraCarEl;" +
                "if(!m)return {fs:!!window.__narraFs};" +
                "var d=(navigator.mediaSession&&navigator.mediaSession.metadata)||{};" +
                "return {fs:!!window.__narraFs,on:on,t:d.title||document.title||'',a:d.artist||''," +
                "p:Math.round((m.currentTime||0)*1000),d:isFinite(m.duration)?Math.round(m.duration*1000):0}})()"
        ) { r ->
            val o = runCatching { JSONObject(r) }.getOrNull()
            val now = o?.optBoolean("on") == true
            val fs = o?.optBoolean("fs") == true
            if (fs != cssFull) {
                cssFull = fs
                invalidate()
            }
            reportCarMedia(carContext, now, o?.optString("t") ?: "", o?.optString("a") ?: "", o?.optLong("p") ?: 0L, o?.optLong("d") ?: 0L)
            if (now != playing) {
                playing = now
                // 車載で音が出始めたら、スマホ側の再生は止める(二重に鳴らないように)
                if (now) {
                    pausePhoneMedia()
                    runCatching { carContext.startForegroundService(Intent(carContext, PlaybackService::class.java)) }
                        .onFailure { Log.w(TAG, "再生中の通知を出せません: $it") }
                }
                invalidate()
            }
        }
    }

    /**
     * 一番大きい動画(または埋め込み枠)を、画面いっぱいに広げる/戻す。
     * サイトの全画面機能は画面へのタップが無いと動かないので、表示の指定を書き換える方式にする。
     */
    private fun toggleFullscreen() {
        if (fullView != null) { hideFull(); return }
        web?.evaluateJavascript(
            "(function(){if(window.__narraFs){window.__narraFs();return false}" +
                "var el=null,best=0;[].forEach.call(document.querySelectorAll('video,iframe'),function(e){" +
                "var r=e.getBoundingClientRect();if(r.width*r.height>best){best=r.width*r.height;el=e}});" +
                "if(!el)return false;var saved=[];function set(e,c){saved.push([e,e.getAttribute('style')]);e.style.cssText+=';'+c}" +
                "set(el,'position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;" +
                "max-width:none!important;max-height:none!important;margin:0!important;transform:none!important;" +
                "object-fit:contain!important;z-index:2147483647!important;background:#000!important');" +
                "for(var p=el.parentElement;p&&p!==document.documentElement;p=p.parentElement)" +
                "set(p,'transform:none!important;filter:none!important;perspective:none!important;contain:none!important;" +
                "will-change:auto!important;z-index:2147483647!important;overflow:visible!important');" +
                "window.__narraFs=function(){saved.forEach(function(s){if(s[1]===null)s[0].removeAttribute('style');" +
                "else s[0].setAttribute('style',s[1])});delete window.__narraFs};return true})()"
        ) { r ->
            cssFull = r == "true"
            invalidate()
        }
    }

    private fun seekBy(seconds: Int) {
        web?.evaluateJavascript(
            "(function(s){var m=window.__narraCarEl||document.querySelector('video,audio')||(window.__narraMediaEls||[])[0];" +
                "if(m)m.currentTime=Math.max(0,m.currentTime+s)})($seconds)", null
        )
    }

    // ---------------- テンプレート ----------------
    private fun action(icon: Int, onClick: () -> Unit): Action =
        Action.Builder().setIcon(carIcon(carContext, icon)).setOnClickListener { onClick() }.build()

    override fun onGetTemplate(): Template {
        if (!allowed) {
            return MessageTemplate.Builder(message.ifEmpty { "準備中です" })
                .setTitle("Narra.Browser")
                .setHeaderAction(Action.APP_ICON)
                .build()
        }
        val strip = ActionStrip.Builder()
            .addAction(action(R.drawable.ic_car_back) {
                if (spView != null) hideSpotifyPlayer()
                else if (fullView != null) hideFull() else web?.let { if (it.canGoBack()) it.goBack() }
            })
            .addAction(action(if (playing) R.drawable.ic_car_pause else R.drawable.ic_car_play) { togglePlay() })
            .addAction(action(R.drawable.ic_car_fullscreen) { toggleFullscreen() })
            .addAction(action(R.drawable.ic_car_menu) { screenManager.push(CarMenuScreen(carContext, this)) })
            .build()
        // PAN を入れると、対応する車ではドラッグ・ピンチ操作が届く
        // 全画面の間はスクロールが要らないので、10秒戻し/送りにする
        val full = fullView != null || cssFull
        val mapStrip = ActionStrip.Builder()
            .addAction(Action.PAN)
            .addAction(
                if (full) action(R.drawable.ic_car_replay10) { seekBy(-10) }
                else action(R.drawable.ic_car_up) { scrollPage(0f, -displaySize.second * 0.6f) }
            )
            .addAction(
                if (full) action(R.drawable.ic_car_forward10) { seekBy(10) }
                else action(R.drawable.ic_car_down) { scrollPage(0f, displaySize.second * 0.6f) }
            )
            .addAction(action(R.drawable.ic_car_home) { load(Prefs.homepage) })
            .build()
        return NavigationTemplate.Builder().setActionStrip(strip).setMapActionStrip(mapStrip).build()
    }
}

private fun listLimit(ctx: CarContext): Int = try {
    ctx.getCarService(ConstraintManager::class.java)
        .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST).coerceAtLeast(1)
} catch (_: Exception) { 6 }

private fun row(title: String, onClick: () -> Unit): Row =
    Row.Builder().setTitle(title).setOnClickListener { onClick() }.build()

private fun listTemplate(title: String, rows: List<Row>, empty: String): Template {
    val items = ItemList.Builder().setNoItemsMessage(empty)
    rows.forEach { items.addItem(it) }
    return ListTemplate.Builder().setTitle(title).setHeaderAction(Action.BACK).setSingleList(items.build()).build()
}

private class CarMenuScreen(ctx: CarContext, private val browser: CarBrowserScreen) : Screen(ctx) {
    override fun onGetTemplate(): Template {
        val rows = listOf(
            row("URL・検索を入力") {
                screenManager.push(CarInputScreen(carContext, "URL または検索語") { browser.openInput(it) })
            },
            row(if (browser.isDesktop()) "PC版表示: ON → OFF" else "PC版表示: OFF → ON") {
                browser.toggleDesktop(); screenManager.popToRoot()
            },
            row("スマホで開いているページ") {
                browser.openPhonePage()
                screenManager.popToRoot()
            },
            row("ブックマーク") { screenManager.push(CarBookmarkScreen(carContext, browser)) },
            row("再読み込み") { browser.reload(); screenManager.popToRoot() }
        )
        return listTemplate("メニュー", rows.take(listLimit(carContext)), "項目がありません")
    }
}

private class CarBookmarkScreen(ctx: CarContext, private val browser: CarBrowserScreen) : Screen(ctx) {
    override fun onGetTemplate(): Template {
        val rows = Prefs.bookmarks().take(listLimit(carContext)).map { b ->
            row(b.title.ifBlank { b.url }) { browser.load(b.url); screenManager.popToRoot() }
        }
        return listTemplate("ブックマーク", rows, "ブックマークがありません")
    }
}

private class CarInputScreen(
    ctx: CarContext,
    private val hint: String,
    private val onDone: (String) -> Unit
) : Screen(ctx) {
    override fun onGetTemplate(): Template =
        SearchTemplate.Builder(object : SearchTemplate.SearchCallback {
            override fun onSearchSubmitted(searchText: String) {
                screenManager.popToRoot()
                onDone(searchText)
            }
        })
            .setHeaderAction(Action.BACK)
            .setSearchHint(hint)
            .setShowKeyboardByDefault(true)
            .build()
}
