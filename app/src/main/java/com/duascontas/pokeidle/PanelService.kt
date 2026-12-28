package com.duascontas.pokeidle

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.TextView
import kotlin.math.abs

/** A single foreground controller, one bubble, and four independent WebView processes.
 * A worker is bound exactly once and is not unbound when its tab is hidden. */
class PanelService : Service() {
    private val handler=Handler(Looper.getMainLooper())
    private lateinit var state:PanelState
    private lateinit var wm:WindowManager
    private lateinit var prefs:android.content.SharedPreferences
    private var wake:PowerManager.WakeLock?=null
    private var closed=false
    private var visibleToken=0
    private var requestedId=0
    private var confirmedId=0
    private fun diag(event:String)=SessionDiagnostics.add(this,0,event)
    private fun restorePanel(){
        diag("restore id=${state.selected}")
        state=state.restore()
        confirmedId=0
        sent.remove(state.selected)
        requestWorkers();publish()
    }
    private val ecoListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener{_, key->
        if(key=="economy" && !closed){
            state=state.copy(economy=prefs.getBoolean("economy",false))
            publish()
        }
    }
    private val connections=mutableMapOf<Int,ServiceConnection>()
    private val workers=mutableMapOf<Int,Messenger>()
    private val startup=StartupQueue()
    private var startupTimeout:Runnable?=null
    private val sent=mutableMapOf<Int,PanelState>()
    private var bubble:TextView?=null
    private var bubbleParams:WindowManager.LayoutParams?=null
        private var bubbleX=0
    private var bubbleY=0
    private val inbound=Messenger(Handler(Looper.getMainLooper()){ msg ->
        if(closed) return@Handler true
        when(msg.what){
            Wire.SELECT -> { if(msg.arg1 in 1..4 || msg.arg1==9){if(state.selected!=msg.arg1)confirmedId=0;state=state.select(msg.arg1);requestWorkers();publish()} }
            Wire.MINIMIZE -> {diag("minimize");confirmedId=0;state=state.collapse();publish()}
            Wire.OPACITY -> {state=state.cycleOpacity();publish()}
            Wire.GEO -> {if(state.visible(msg.arg1)){
                val b=msg.data
                state=state.copy(geometry=clamp(Geometry(b.getInt("x"),b.getInt("y"),b.getInt("w"),b.getInt("h"))))
                publish()
            }}
            Wire.READY -> advanceStartup(msg.arg1,"ready")
            Wire.VISIBLE_ACK -> if(state.visible(msg.arg1)&&requestedId==msg.arg1&&visibleToken==msg.arg2){
                confirmedId=msg.arg1;diag("visible confirmed id=${msg.arg1}");removeBubble()
            }
            Wire.RELOAD_ALL -> reloadAll()
            Wire.CLOSE -> stopSelf()
        }
        true
    })
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun clamp(g:Geometry):Geometry {
        val dm=resources.displayMetrics
        return g.clamp(dm.widthPixels,dm.heightPixels,dp(280),dp(200))
    }
    override fun onCreate(){
        super.onCreate()
        wm=getSystemService(WINDOW_SERVICE) as WindowManager
        prefs=SessionDiagnostics.prefs(this)
        diag("controller created")
        val dm=resources.displayMetrics
        val h=(dm.heightPixels*.66f).toInt()
        state=PanelState(selected=prefs.getInt("selected",1).let{if(it in 1..4 || it==9)it else 1},
            minimized=prefs.getBoolean("minimized",false),
            opacity=prefs.getInt("opacity",100).let{if(it in listOf(100,50,25))it else 100},
            geometry=clamp(Geometry(prefs.getInt("x",0),prefs.getInt("y",dp(40)),prefs.getInt("w",dm.widthPixels),prefs.getInt("h",h))),economy=prefs.getBoolean("economy",false))
        prefs.registerOnSharedPreferenceChangeListener(ecoListener)
        bubbleX=prefs.getInt("bx",0);bubbleY=prefs.getInt("by",dp(80))
        foreground()
        if(!Settings.canDrawOverlays(this)){stopSelf();return}
        try{wake=(getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"pokeidle:panel").apply{setReferenceCounted(false);acquire()}}catch(_:Exception){}
    }
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(closed || !Settings.canDrawOverlays(this)){stopSelf();return START_NOT_STICKY}
        when(intent?.action){
            Wire.STOP -> {stopSelf();return START_NOT_STICKY}
            Wire.START -> {confirmedId=0;state=state.select(intent.getIntExtra(Wire.TAB,state.selected));sent.remove(state.selected)}
            Wire.RESTORE -> {restorePanel();return START_STICKY}
        }
        // Selected first; then start every other account, never sharing a profile.
        requestWorkers()
        if(intent?.action==Wire.REFRESH)reloadAll()
        publish()
        return START_STICKY
    }
    private fun requestWorkers(){
        if(closed)return
        if(!BuildConfig.STAGED_STARTUP){
            ensureWorker(state.selected)
            var delay=400L
            for(i in 1..4)if(i!=state.selected){val target=i;handler.postDelayed({ensureWorker(target)},delay);delay+=400L}
            return
        }
        val id=startup.take(state.selected)?:return
        android.util.Log.i("PanelStartup","begin id=$id t=${SystemClock.elapsedRealtime()}")
        val timeout=Runnable{advanceStartup(id,"timeout")}
        startupTimeout=timeout
        handler.postDelayed(timeout,10000L)
        ensureWorker(id)
    }
    private fun advanceStartup(id:Int,reason:String){
        if(!BuildConfig.STAGED_STARTUP || !startup.finish(id))return
        startupTimeout?.let{handler.removeCallbacks(it)};startupTimeout=null
        android.util.Log.i("PanelStartup","release id=$id reason=$reason t=${SystemClock.elapsedRealtime()}")
        // Small breathing room after the page loads, without pausing its session.
        handler.postDelayed({requestWorkers()},150L)
    }
    private fun service(id:Int):Class<out OverlayService> = when(id){
        1->Conta1Service::class.java;2->Conta2Service::class.java;3->Conta3Service::class.java;4->Conta4Service::class.java;else->HuntService::class.java
    }
    private fun ensureWorker(id:Int){
        if(closed || id !in 1..4 && id!=9 || connections.containsKey(id))return
        android.util.Log.i("PanelStartup","bind id=$id t=${SystemClock.elapsedRealtime()}")
        val c=object:ServiceConnection{
            override fun onServiceConnected(name:ComponentName,binder:IBinder){
                if(closed)return
                diag("worker connected id=$id")
                workers[id]=Messenger(binder)
                sent.remove(id)
                publish()
            }
            override fun onServiceDisconnected(name:ComponentName){
                diag("worker disconnected id=$id")
                if(confirmedId==id)confirmedId=0
                workers.remove(id)
                sent.remove(id)
                // OS automatically reconnects the bound service; other sessions remain alive.
                if(!closed)publish()
            }
            override fun onNullBinding(name:ComponentName){onBindingDied(name)}
            override fun onBindingDied(name:ComponentName){
                diag("worker disconnected id=$id")
                if(confirmedId==id)confirmedId=0
                workers.remove(id)
                sent.remove(id)
                connections.remove(id)
                try{unbindService(this)}catch(_:Exception){}
                if(!closed){handler.postDelayed({ensureWorker(id);publish()},5000)}
            }
        }
        connections[id]=c
        try{
            if(!bindService(Intent(this,service(id)),c,Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)){
                connections.remove(id)
                handler.postDelayed({ensureWorker(id)},5000)
            }
        }catch(_:Exception){
            connections.remove(id);handler.postDelayed({ensureWorker(id)},5000)
        }
    }
    private fun sendState(id:Int,m:Messenger){
        if(BuildConfig.STAGED_STARTUP && sent[id]==state)return
        val g=state.geometry
        val token=if(state.visible(id)){
            requestedId=id
            ++visibleToken
        }else 0
        val b=Bundle().apply{
            putInt("visibleToken",token)
            putBoolean("economy",state.economy);putBoolean("visible",state.visible(id));putInt("selected",state.selected)
            putInt("opacity",state.opacity);putInt("x",g.x);putInt("y",g.y);putInt("w",g.w);putInt("h",g.h)
        }
        try{
            m.send(Message.obtain(null,Wire.STATE).apply{data=b;replyTo=inbound})
            sent[id]=state
        }catch(_:RemoteException){diag("ipc failed id=$id");sent.remove(id);if(confirmedId==id)confirmedId=0}
    }
    private fun publish(){
        if(closed)return
        if(!Settings.canDrawOverlays(this)){stopSelf();return}
        // Hide old tab before revealing the new one.
        for((i,m) in workers)if(!state.visible(i))sendState(i,m)
        if(!state.minimized)workers[state.selected]?.let{sendState(state.selected,it)}
        save()
        // Bubble exists only in the controller. Never duplicate per account.
        if(state.minimized || confirmedId!=state.selected)showBubble() else removeBubble()
    }
    private fun reloadAll(){
        workers.values.forEach{try{it.send(Message.obtain(null,Wire.RELOAD))}catch(_:RemoteException){}}
    }
    private fun save(){
        val g=state.geometry
        prefs.edit().putInt("selected",state.selected).putBoolean("minimized",state.minimized).putInt("opacity",state.opacity)
            .putInt("x",g.x).putInt("y",g.y).putInt("w",g.w).putInt("h",g.h)
            .putInt("bx",bubbleX).putInt("by",bubbleY).apply()
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun showBubble(){
        val dm=resources.displayMetrics;val size=dp(54)
        bubbleX=bubbleX.coerceIn(0,maxOf(0,dm.widthPixels-size));bubbleY=bubbleY.coerceIn(0,maxOf(0,dm.heightPixels-size))
        val existing=bubble
        if(existing!=null){bubbleParams?.let{it.alpha=state.opacity/100f;it.x=bubbleX;it.y=bubbleY;try{wm.updateViewLayout(existing,it)}catch(_:Exception){}};return}
        val p=WindowManager.LayoutParams(size,size,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.START;x=bubbleX;y=bubbleY;alpha=state.opacity/100f;setTitle("PokeIdle Painel")}
        val t=TextView(this).apply{
            text="1";textSize=23f;gravity=Gravity.CENTER;setTextColor(Color.WHITE)
            contentDescription="Abrir painel de quatro contas"
            background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(0xFF1E3A5F.toInt());setStroke(dp(2),0xFF93C5FD.toInt())}
            isClickable=true
        }
        var sx=0;var sy=0;var tx=0f;var ty=0f;var moved=false
        t.setOnTouchListener{_,e->
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{sx=p.x;sy=p.y;tx=e.rawX;ty=e.rawY;moved=false}
                MotionEvent.ACTION_MOVE->{
                    val dx=(e.rawX-tx).toInt();val dy=(e.rawY-ty).toInt()
                    if(abs(dx)>dp(5)||abs(dy)>dp(5))moved=true
                    if(moved){p.x=(sx+dx).coerceIn(0,maxOf(0,dm.widthPixels-size));p.y=(sy+dy).coerceIn(0,maxOf(0,dm.heightPixels-size));wm.updateViewLayout(t,p)}
                }
                MotionEvent.ACTION_UP->{
                    bubbleX=p.x;bubbleY=p.y
                    if(!moved)t.performClick() else save()
                }
            }
            true
        }
        t.setOnClickListener{restorePanel()}
        try{wm.addView(t,p);bubble=t;bubbleParams=p}catch(_:Exception){stopSelf()}
    }
    private fun removeBubble(){bubble?.let{try{wm.removeView(it)}catch(_:Exception){}};bubble=null;bubbleParams=null}
    private fun foreground(){
        val n=getSystemService(NotificationManager::class.java)
        n.createNotificationChannel(NotificationChannel("janelas","PokeIdle Contas",NotificationManager.IMPORTANCE_LOW))
        val restore=PendingIntent.getService(this,1,Intent(this,PanelService::class.java).setAction(Wire.RESTORE),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop=PendingIntent.getService(this,2,Intent(this,PanelService::class.java).setAction(Wire.STOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val reload=PendingIntent.getService(this,3,Intent(this,PanelService::class.java).setAction(Wire.REFRESH),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b=Notification.Builder(this,"janelas").setSmallIcon(android.R.drawable.ic_menu_view).setContentTitle("PokeIdle Contas")
            .setContentText("Painel flutuante • quatro sessões").setContentIntent(restore).setOngoing(true)
            .addAction(Notification.Action.Builder(null,"Abrir",restore).build())
            .addAction(Notification.Action.Builder(null,"Recarregar",reload).build())
            .addAction(Notification.Action.Builder(null,"Fechar tudo",stop).build()).build()
        if(Build.VERSION.SDK_INT>=34)startForeground(100,b,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(100,b)
    }
    override fun onConfigurationChanged(newConfig:Configuration){super.onConfigurationChanged(newConfig);state=state.copy(geometry=clamp(state.geometry));publish()}
    override fun onDestroy(){
        diag("controller destroyed");closed=true;prefs.unregisterOnSharedPreferenceChangeListener(ecoListener);handler.removeCallbacksAndMessages(null);removeBubble()
        for(c in connections.values.toList())try{unbindService(c)}catch(_:Exception){}
        connections.clear();workers.clear()
        try{wake?.let{if(it.isHeld)it.release()}}catch(_:Exception){}
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
