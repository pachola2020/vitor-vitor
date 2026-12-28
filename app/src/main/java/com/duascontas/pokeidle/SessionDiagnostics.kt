package com.duascontas.pokeidle

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Local bounded, event-only logs. Never logs URL, cookies, login, page contents, or input. */
internal object SessionDiagnostics {
    private fun file(ctx:Context,slot:Int)=File(ctx.filesDir,"session-diag-$slot.txt")
    @Synchronized fun add(ctx:Context,slot:Int,event:String){
        try{
            val f=file(ctx,slot)
            if(f.length()>16384)f.writeText(f.readLines().takeLast(120).joinToString("\n")+"\n")
            f.appendText("${System.currentTimeMillis()} pid=${Process.myPid()} $event\n")
        }catch(_:Exception){}
    }
    fun report(ctx:Context):String{
        val fmt=SimpleDateFormat("dd/MM HH:mm:ss",Locale("pt","BR"))
        val s=StringBuilder("PokeIdle Contas ${BuildConfig.VERSION_NAME} | Android ${Build.VERSION.SDK_INT}\n")
        if(Build.VERSION.SDK_INT>=30){
            try{
                val manager=ctx.getSystemService(ActivityManager::class.java)
                s.append("Encerramentos recentes registrados pelo Android:\n")
                for(e in manager.getHistoricalProcessExitReasons(ctx.packageName,0,25)){
                    if(e.processName!=ctx.packageName && !e.processName.startsWith(ctx.packageName+":"))continue
                    val reason=when(e.reason){
                        ApplicationExitInfo.REASON_LOW_MEMORY->"memoria baixa"
                        ApplicationExitInfo.REASON_ANR->"nao respondeu"
                        ApplicationExitInfo.REASON_CRASH->"falha"
                        ApplicationExitInfo.REASON_CRASH_NATIVE->"falha nativa"
                        ApplicationExitInfo.REASON_USER_REQUESTED->"solicitacao usuario/sistema"
                        ApplicationExitInfo.REASON_SIGNALED->"sinal do sistema"
                        else->"codigo ${e.reason}"
                    }
                    s.append("${fmt.format(Date(e.timestamp))} ${e.processName.removePrefix(ctx.packageName).ifBlank{"painel"}} pid=${e.pid} $reason PSS=${e.pss}KB\n")
                }
            }catch(_:Exception){s.append("Historico indisponivel\n")}
        }
        for(slot in listOf(0,1,2,3,4,9)){
            val f=file(ctx,slot)
            if(!f.exists())continue
            s.append("\n${if(slot==0)"Painel" else "Conta $slot"}:\n")
            try{for(line in f.readLines().takeLast(55)){
                val time=line.substringBefore(' ').toLongOrNull()?:continue
                s.append(fmt.format(Date(time))).append(' ').append(line.substringAfter(' ')).append('\n')
            }}catch(_:Exception){}
        }
        return s.toString()
    }
    // 2.4 had economy enabled by default. On upgrade prefer stability, allow opt-in.
    fun prefs(ctx:Context):android.content.SharedPreferences{
        val p=ctx.getSharedPreferences("painel_abas",Context.MODE_PRIVATE)
        if(!p.getBoolean("stability_25",false)){
            p.edit().putBoolean("economy",false).putBoolean("stability_25",true).apply()
        }
        return p
    }
}
