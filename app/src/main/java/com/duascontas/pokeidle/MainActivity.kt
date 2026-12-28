package com.duascontas.pokeidle

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.*

class MainActivity : Activity() {
    private lateinit var status: TextView
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setPadding(dp(18),dp(24),dp(18),dp(18))
            setBackgroundColor(0xFF111827.toInt())
        }
        col.addView(text("PokeIdle Contas",28f))
        col.addView(text("4 sessões • 1 janela flutuante",16f))
        col.addView(text("Alterne as abas sem fechar as outras contas. Recolha tudo na bolinha 1 e use outros aplicativos.",14f))
        status=text("",14f);col.addView(status)
        col.addView(button("Abrir as quatro contas") { startPanel(1) })
        val tabs=LinearLayout(this)
        for(i in 1..4) tabs.addView(button("Conta $i"){startPanel(i)},LinearLayout.LayoutParams(0,dp(54),1f))
        col.addView(tabs)
        col.addView(button("Hunt (ranking)") { startPanel(9) })
        col.addView(button("Recarregar todas as contas"){command(Wire.REFRESH)})
        col.addView(button("Fechar todas as contas"){stopService(Intent(this,PanelService::class.java))})
        col.addView(text("Permissões e bateria",18f))
        val prefs=SessionDiagnostics.prefs(this)
        col.addView(Switch(this).apply{
            text="Economia gráfica em segundo plano"
            setTextColor(Color.WHITE)
            isChecked=prefs.getBoolean("economy",false)
            setOnCheckedChangeListener{_,checked->prefs.edit().putBoolean("economy",checked).apply()}
        })
        col.addView(text("Experimento opcional: reduz animações ocultas. Desligado por segurança. Se a conta parar de progredir ou a bolinha falhar, mantenha desligado.",13f))
        col.addView(button("Copiar diagnóstico de sessões"){
            val data=SessionDiagnostics.report(this)
            val clipboard=getSystemService(android.content.ClipboardManager::class.java)
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Diagnóstico PokeIdle",data))
            Toast.makeText(this,"Diagnóstico copiado (sem logins ou URLs)",Toast.LENGTH_LONG).show()
        })
        col.addView(button("1. Exibir sobre outros apps"){startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))})
        col.addView(button("2. Notificações"){
            if(Build.VERSION.SDK_INT>=33)requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),1)
            else Toast.makeText(this,"Não é necessária nesta versão do Android.",Toast.LENGTH_SHORT).show()
        })
        col.addView(button("3. Configurações de bateria"){startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))})
        col.addView(text("No POCO, permita início automático e deixe o app sem restrição de bateria se quiser mantê-lo ativo. O Android ou o jogo ainda podem encerrar uma sessão.",13f))
        col.addView(text("Na janela: arraste pela barra, redimensione pelo canto, use ⌨ antes de digitar e solte depois. ◐ alterna 100%, 50% e 25%; ↻ recarrega só a aba; — recolhe tudo; × fecha todas. Em falha de conexão, nova tentativa em 5 s.",13f))
        col.addView(button("Ver versões no GitHub"){startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/pachola2020/vitor-vitor/releases")))})
        setContentView(ScrollView(this).apply { addView(col) })
    }
    override fun onResume(){super.onResume();status.text=if(Settings.canDrawOverlays(this)) "✓ Sobreposição liberada" else "⚠ Libere a sobreposição abaixo"}
    private fun startPanel(id:Int) {
        if(!Settings.canDrawOverlays(this)){Toast.makeText(this,"Libere a sobreposição primeiro.",Toast.LENGTH_LONG).show();return}
        startForegroundService(Intent(this,PanelService::class.java).setAction(Wire.START).putExtra(Wire.TAB,id))
    }
    private fun command(action:String){
        if(!Settings.canDrawOverlays(this))return
        startForegroundService(Intent(this,PanelService::class.java).setAction(action))
    }
    private fun text(s:String,z:Float)=TextView(this).apply{
        text=s;textSize=z;setTextColor(Color.WHITE);setPadding(0,dp(8),0,dp(8))
        layoutParams=LinearLayout.LayoutParams(-1,-2)
    }
    private fun button(s:String,f:()->Unit)=Button(this).apply{
        text=s;isAllCaps=false;setOnClickListener{f()}
        layoutParams=LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
