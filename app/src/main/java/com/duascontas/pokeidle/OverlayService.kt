package com.duascontas.pokeidle

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.*
import android.provider.Settings
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.webkit.*
import android.widget.*
import kotlin.math.abs

/**
 * One process per session preserves the original private WebView suffix and cookies.
 * The WebView stays attached, sized and running on tab change/minimize.
 * The hidden window is fully transparent, non-touchable and non-focusable.
 * No script injection, credentials collection, timer overrides or game automation.
 */
open class OverlayService : Service() {
    protected open val accountId:Int=1
    protected open val dataSuffix:String get()="conta$accountId"
    protected open val startUrl:String get()=if(BuildConfig.LOCAL_FIXTURE) "http://10.0.2.2:8765/?slot=$accountId" else "https://pokeidle.io/app"
    private val handler=Handler(Looper.getMainLooper())
    private lateinit var wm:WindowManager
    private var panel:Messenger?=null
    private var frame:LinearLayout?=null
    private var page:FrameLayout?=null
    private var web:WebView?=null
    private var params:WindowManager.LayoutParams?=null
    private val tabs=mutableMapOf<Int,TextView>()
    private val chromeViews=mutableListOf<View>()
    private var keyBtn:TextView?=null
    private var alphaBtn:TextView?=null
    private var isVisible=false
    private var economy=false
    private var rendererUnresponsive=false
    private fun diag(event:String)=SessionDiagnostics.add(this,accountId,event)
    private var ecoPaused=false
    private var typing=false
    private var opacity=100
    private var closed=false
    private var created=false
    private var startupReady=false
    private var readySent=false
    private var retry:Runnable?=null
    private var lastUrl=""
    private var mainError=false
    private var offline=false
    private var callback:ConnectivityManager.NetworkCallback?=null
    companion object {
        // process-local: the same suffix must be reused on service recreation
        private var initializedSuffix:String?=null
        const val RETRY_MS=5000L
    }
    private val flusher=object:Runnable{
        override fun run(){
            if(closed)return
            try{CookieManager.getInstance().flush()}catch(_:Exception){}
            handler.postDelayed(this,15000)
        }
    }
    private val incoming=Messenger(Handler(Looper.getMainLooper()){m->
        if(!closed)when(m.what){
            Wire.STATE->{panel=m.replyTo;applyState(m.data);reportReady()}
            Wire.RELOAD->reloadCurrent()
        }
        true
    })
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()

    override fun onCreate(){
        super.onCreate()
        diag("worker created")
        if(!Settings.canDrawOverlays(this))return
        // Never fall back to a shared cookie store if isolation fails.
        check(Build.VERSION.SDK_INT>=28){"Android 9 ou superior necessário"}
        if(initializedSuffix==null){WebView.setDataDirectorySuffix(dataSuffix);initializedSuffix=dataSuffix}
        check(initializedSuffix==dataSuffix)
        wm=getSystemService(WINDOW_SERVICE) as WindowManager
        android.util.Log.i("PanelStartup","create id=$accountId t=${SystemClock.elapsedRealtime()}")
        createWindow()
        android.util.Log.i("PanelStartup","window id=$accountId t=${SystemClock.elapsedRealtime()}")
        registerNetwork()
        handler.postDelayed(flusher,15000)
    }
    override fun onBind(intent:Intent?):IBinder?=if(created)incoming.binder else null
    private fun emit(what:Int,arg:Int=accountId,payload:Bundle?=null){
        try{panel?.send(Message.obtain(null,what).apply{arg1=arg;if(payload!=null)this.data=payload})}catch(_:RemoteException){}
    }
    private fun reportReady(){
        if(!startupReady || readySent)return
        val m=panel?:return
        try{m.send(Message.obtain(null,Wire.READY).apply{arg1=accountId});readySent=true}catch(_:RemoteException){}
    }
    @SuppressLint("SetJavaScriptEnabled")
    private fun makeWebView(url:String):WebView {
        val w=WebView(this)
        w.layoutParams=FrameLayout.LayoutParams(-1,-1)
        w.settings.javaScriptEnabled=true
        w.settings.domStorageEnabled=true
        w.settings.mediaPlaybackRequiresUserGesture=true
        w.settings.allowFileAccess=false
        w.settings.allowContentAccess=false
        val cs=CookieManager.getInstance();cs.setAcceptCookie(true);cs.setAcceptThirdPartyCookies(w,true)
        w.webChromeClient=WebChromeClient()
        if(Build.VERSION.SDK_INT>=29)w.webViewRenderProcessClient=object:WebViewRenderProcessClient(){
            override fun onRenderProcessUnresponsive(view:WebView,renderer:WebViewRenderProcess?){
                if(view===web&&!rendererUnresponsive){rendererUnresponsive=true;diag("renderer unresponsive")}
            }
            override fun onRenderProcessResponsive(view:WebView,renderer:WebViewRenderProcess?){
                if(view===web&&rendererUnresponsive){rendererUnresponsive=false;diag("renderer responsive")}
            }
        }
        w.webViewClient=object:WebViewClient(){
            override fun onPageStarted(view:WebView,url:String?,favicon:android.graphics.Bitmap?){
                if(view!==web)return
                diag("page started")
                if(url!=null && (url.startsWith("https://") || BuildConfig.LOCAL_FIXTURE && url.startsWith("http://10.0.2.2:8765/")))lastUrl=url
                mainError=false
            }
            override fun onPageFinished(view:WebView,url:String?){
                if(view!==web)return
                if(!mainError && !offline){
                    diag("page finished");cancelRetry()
                    if(!startupReady){
                        startupReady=true
                        android.util.Log.i("PanelStartup","page id=$accountId t=${SystemClock.elapsedRealtime()}")
                        reportReady()
                    }
                }
                try{CookieManager.getInstance().flush()}catch(_:Exception){}
            }
            override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError){
                if(view===web && request.isForMainFrame){diag("main frame error code=${error.errorCode}");mainError=true;scheduleRetry()}
            }
            override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean{
                if(view===web){
                    diag("renderer gone crashed=${detail.didCrash()} priority=${detail.rendererPriorityAtExit()}")
                    // Dead WebView is unusable; remove immediately, before another IPC can touch it.
                    web=null;ecoPaused=false;rendererUnresponsive=false
                    try{page?.removeView(view);view.destroy()}catch(_:Exception){}
                    handler.post{if(!closed && web==null)replaceWebView()}
                }else{
                    try{(view.parent as? ViewGroup)?.removeView(view);view.destroy()}catch(_:Exception){}
                }
                return true
            }
        }
        // Assign before load so callbacks belong to this instance.
        web=w;lastUrl=url;w.loadUrl(url)
        return w
    }
    private fun reloadCurrent(){
        diag("reload requested")
        if(closed)return
        cancelRetry()
        val w=web?:return
        try{
            if(mainError || w.url==null)w.loadUrl(lastUrl.ifBlank{startUrl}) else w.reload()
        }catch(_:Exception){scheduleRetry()}
    }
    private fun cancelRetry(){retry?.let{handler.removeCallbacks(it)};retry=null}
    private fun scheduleRetry(){
        if(closed || retry!=null)return
        val r=Runnable{
            retry=null
            if(closed)return@Runnable
            // Wait while offline; recover on a real connection returning.
            if(!hasNetwork()){offline=true;scheduleRetry();return@Runnable}
            offline=false
            reloadCurrent()
        }
        retry=r;handler.postDelayed(r,RETRY_MS)
    }
    private fun hasNetwork():Boolean {
        return try{
            val cm=getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            val cap=cm.getNetworkCapabilities(cm.activeNetwork)
            cap?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)==true
        }catch(_:Exception){true}
    }
    private fun registerNetwork(){
        val cm=getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        offline=!hasNetwork()
        if(offline)scheduleRetry()
        val cb=object:ConnectivityManager.NetworkCallback(){
            override fun onLost(network:Network){
                handler.postDelayed({
                    if(!closed && !hasNetwork()){offline=true;scheduleRetry()}
                },350)
            }
            override fun onAvailable(network:Network){
                handler.post{
                    if(!closed && offline){scheduleRetry()}
                }
            }
        }
        try{cm.registerDefaultNetworkCallback(cb);callback=cb}catch(_:Exception){}
    }
    private fun replaceWebView(){
        cancelRetry()
        val old=web;val target=lastUrl.ifBlank{startUrl}
        web=null
        old?.let{try{page?.removeView(it);it.destroy()}catch(_:Exception){}}
        page?.addView(makeWebView(target))
        ecoPaused=false;applyEconomy()
        if(typing&&isVisible)web?.requestFocus()
    }

    private fun pill(color:Int,r:Int=9):GradientDrawable=GradientDrawable().apply{setColor(color);cornerRadius=dp(r).toFloat()}
    private fun button(label:String,description:String,action:()->Unit):TextView=TextView(this).apply{
        text=label;contentDescription=description;textSize=16f;gravity=Gravity.CENTER;setTextColor(Color.WHITE)
        isClickable=true;isFocusable=false;setOnClickListener{action()}
    }
    private fun createWindow(){
        val dm=resources.displayMetrics
        val p=WindowManager.LayoutParams(if(BuildConfig.COMPACT_BACKGROUND)dp(56) else dm.widthPixels,if(BuildConfig.COMPACT_BACKGROUND)dp(56) else (dm.heightPixels*.66f).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.START;x=0;y=dp(40);alpha=0f;setTitle("PokeIdle Conta $accountId");softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN}
        params=p
        val f=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(0xFF111827.toInt())}
        val tabbar=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL;setPadding(dp(5),dp(4),dp(5),0);setBackgroundColor(0xFF17263B.toInt())
        }
        for(i in 1..4){
            val t=button("Conta $i","Abrir conta $i"){emit(Wire.SELECT,i)}
            t.textSize=12f
            val lp=LinearLayout.LayoutParams(0,dp(38),1f).apply{setMargins(dp(2),0,dp(2),0)}
            t.background=pill(0xFF26364B.toInt());tabbar.addView(t,lp);tabs[i]=t
        }
        f.addView(tabbar,LinearLayout.LayoutParams(-1,dp(43)))
        val toolbar=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL;setPadding(dp(5),0,dp(3),0);setBackgroundColor(0xFF203149.toInt())
        }
        val drag=TextView(this).apply{
            text=if(accountId==9)"≡ Hunt" else "≡ Conta $accountId";setTextColor(0xFFDBEAFE.toInt())
            textSize=12f;gravity=Gravity.CENTER_VERTICAL;setSingleLine()
            contentDescription="Arraste para mover a janela"
        }
        toolbar.addView(drag,LinearLayout.LayoutParams(0,dp(36),1f))
        fun tool(label:String,desc:String,action:()->Unit):TextView {
            val b=button(label,desc,action);toolbar.addView(b,LinearLayout.LayoutParams(dp(34),dp(36)));return b
        }
        val hunt=tool("H","Ranking Hunt"){emit(Wire.SELECT,9)}
        hunt.textSize=12f
        keyBtn=tool("⌨","Ativar ou desativar teclado"){setTyping(!typing)}
        alphaBtn=tool("◐","Alternar opacidade 100 50 25"){emit(Wire.OPACITY)}
        tool("↻","Recarregar esta aba"){reloadCurrent()}
        tool("—","Minimizar todas as contas"){setTyping(false);emit(Wire.MINIMIZE)}
        tool("×","Fechar todas as contas"){emit(Wire.CLOSE)}
        f.addView(toolbar)
        val host=FrameLayout(this).apply{setBackgroundColor(Color.BLACK)}
        page=host;f.addView(host,LinearLayout.LayoutParams(-1,0,1f))
        host.addView(makeWebView(startUrl))
        val footer=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.END;setBackgroundColor(0xFF203149.toInt())}
        val grip=TextView(this).apply{
            text="◢ tamanho";textSize=12f;setTextColor(0xFFDBEAFE.toInt());gravity=Gravity.CENTER
            setPadding(dp(18),0,dp(10),0);contentDescription="Arraste para redimensionar"
        }
        footer.addView(grip,LinearLayout.LayoutParams(-2,dp(27)));f.addView(footer)
        chromeViews.addAll(listOf(tabbar,toolbar,footer))
        if(BuildConfig.COMPACT_BACKGROUND)chromeViews.forEach{it.visibility=View.GONE}
        frame=f
        attachDrag(drag,false);attachDrag(grip,true)
        try{wm.addView(f,p);created=true}catch(_:Exception){created=false}
    }
    private fun applyState(b:Bundle){
        val f=frame?:return;val p=params?:return
        val next=b.getBoolean("visible");opacity=b.getInt("opacity",100)
        if(!next && typing)setTyping(false)
        isVisible=next
        economy=b.getBoolean("economy",false)
        applyEconomy()
        val compact=BuildConfig.COMPACT_BACKGROUND && !next
        p.width=if(compact)dp(56) else b.getInt("w",p.width)
        p.height=if(compact)dp(56) else b.getInt("h",p.height)
        p.x=b.getInt("x",p.x);p.y=b.getInt("y",p.y)
        if(BuildConfig.COMPACT_BACKGROUND)chromeViews.forEach{it.visibility=if(compact)View.GONE else View.VISIBLE}
        p.alpha=if(next)opacity/100f else 0f
        if(next){
            p.flags=p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            p.flags=p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            if(typing)p.flags=p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        }else{
            p.flags=p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        for((id,v) in tabs){
            v.background=pill(if(id==b.getInt("selected"))0xFF3265A5.toInt() else 0xFF26364B.toInt())
            v.isSelected=id==b.getInt("selected")
        }
        alphaBtn?.text=when(opacity){50->"50";25->"25";else->"◐"}
        // Only native chrome is hidden. Keep the WebView attached and nonzero; never pause timers or reload on tab changes.
        try{
            wm.updateViewLayout(f,p)
            if(next){
                val token=b.getInt("visibleToken")
                panel?.send(Message.obtain(null,Wire.VISIBLE_ACK).apply{arg1=accountId;arg2=token})
                diag("visible applied")
            }
        }catch(_:Exception){diag("window update failed")}
    }
    // Android's documented WebView lifecycle hint: animations can pause; JS timers
    // and network aren't explicitly paused. Never use pauseTimers or destroy a session.
    private fun applyEconomy(){
        val w=web?:return
        val next=economy && !isVisible
        if(next==ecoPaused)return
        if(next)w.onPause() else w.onResume()
        ecoPaused=next
        android.util.Log.i("PanelEco","id=$accountId paused=$next");diag("economy paused=$next")
    }
    private fun setTyping(on:Boolean){
        val p=params?:return;val f=frame?:return
        typing=on && isVisible
        val w=web
        if(typing){
            p.flags=p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            w?.isFocusableInTouchMode=true
        }else{
            try{(getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(w?.windowToken?:f.windowToken,0)}catch(_:Exception){}
            w?.clearFocus()
            p.flags=p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        keyBtn?.setTextColor(if(typing)0xFF86EFAC.toInt() else Color.WHITE)
        try{wm.updateViewLayout(f,p)}catch(_:Exception){}
        if(typing)w?.requestFocus()
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun attachDrag(handle:View,resize:Boolean){
        var sx=0;var sy=0;var tx=0f;var ty=0f;var moved=false
        handle.setOnTouchListener{_,e->
            val p=params?:return@setOnTouchListener true
            val f=frame?:return@setOnTouchListener true
            val dm=resources.displayMetrics
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{sx=if(resize)p.width else p.x;sy=if(resize)p.height else p.y;tx=e.rawX;ty=e.rawY;moved=false}
                MotionEvent.ACTION_MOVE->{
                    val dx=(e.rawX-tx).toInt();val dy=(e.rawY-ty).toInt()
                    if(abs(dx)>dp(5)||abs(dy)>dp(5))moved=true
                    if(moved){
                        val g=if(resize)Geometry(p.x,p.y,sx+dx,sy+dy) else Geometry(sx+dx,sy+dy,p.width,p.height)
                        val cl=g.clamp(dm.widthPixels,dm.heightPixels,dp(280),dp(200))
                        p.x=cl.x;p.y=cl.y;p.width=cl.w;p.height=cl.h
                        try{wm.updateViewLayout(f,p)}catch(_:Exception){}
                    }
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
                    if(moved)emit(Wire.GEO,accountId,Bundle().apply{putInt("x",p.x);putInt("y",p.y);putInt("w",p.width);putInt("h",p.height)})
                }
            }
            true
        }
    }
    override fun onDestroy(){
        diag("worker destroyed");closed=true;handler.removeCallbacksAndMessages(null)
        callback?.let{try{(getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it)}catch(_:Exception){}}
        if(initializedSuffix!=null)try{CookieManager.getInstance().flush()}catch(_:Exception){}
        if(created)try{frame?.let{wm.removeView(it)}}catch(_:Exception){}
        web?.let{try{(it.parent as? ViewGroup)?.removeView(it);it.destroy()}catch(_:Exception){}}
        web=null;frame=null;page=null;panel=null
        super.onDestroy()
    }
}
class Conta1Service:OverlayService(){override val accountId=1}
class Conta2Service:OverlayService(){override val accountId=2}
class Conta3Service:OverlayService(){override val accountId=3}
class Conta4Service:OverlayService(){override val accountId=4}
class HuntService:OverlayService(){
    override val accountId=9
    override val dataSuffix="hunt"
    override val startUrl get()=if(BuildConfig.LOCAL_FIXTURE) "http://10.0.2.2:8765/?slot=9" else "https://pokeidleguide.io/#hunt"
}
