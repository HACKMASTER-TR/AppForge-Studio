package com.appforge.studio.build

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Process

/** Local bounded attempt journal. No logs from user projects, trace dumps,
 * network, permission escalation, or motor mutation. Synchronous commits
 * precede the expensive step; terminal state is never inferred from exit info. */
internal object R549CrashJournal {
    private const val PREF="r549-offline-crash-v1"
    private val safe=Regex("[A-Za-z0-9_.$-]{1,160}")
    private fun prefs(app:Context)=app.getSharedPreferences(PREF,Context.MODE_PRIVATE)
    private fun field(s:String):String=s.take(160).takeIf{safe.matches(it)}?:"UNKNOWN"
    private fun commit(editor:SharedPreferences.Editor){check(editor.commit()){"R549_CRASH_JOURNAL_WRITE_FAILED"}}
    @Synchronized internal fun begin(app:Context,token:String,stage:String,mode:String){
        require(safe.matches(token) && safe.matches(stage) && safe.matches(mode))
        commit(prefs(app).edit().clear().putString("token",token).putString("stage",stage)
            .putString("mode",mode).putInt("pid",Process.myPid()).putLong("started",System.currentTimeMillis())
            .putString("step","OFFLINE_SERVICE").putString("service","REQUESTED").putString("state","RUNNING"))
        R550Diagnostics.event(R550Diagnostics.Source.OFFLINE,R550Diagnostics.Outcome.STARTED)
    }
    @Synchronized internal fun step(app:Context,token:String,name:String){
        val p=prefs(app)
        require(p.getString("token",null)==token && p.getString("state",null)=="RUNNING")
        commit(p.edit().putString("step",field(name)).putLong("stepAt",System.currentTimeMillis()))
        R550Diagnostics.event(R550Diagnostics.Source.OFFLINE,R550Diagnostics.Outcome.PROGRESS)
    }
    @Synchronized internal fun terminal(app:Context,token:String,status:String,error:Throwable?=null){
        require(status in setOf("PASS","FAIL","CANCELED","FATAL"))
        val p=prefs(app)
        require(p.getString("token",null)==token)
        val edit=p.edit().putString("state",status).putLong("ended",System.currentTimeMillis())
        if(error!=null){
            edit.putString("error",field(error.javaClass.name))
            val frame=error.stackTrace.firstOrNull{it.className.startsWith("com.appforge.studio.")}
            if(frame!=null)edit.putString("frame",field(frame.className+"."+frame.methodName)+" line "+frame.lineNumber)
        }
        commit(edit)
        R550Diagnostics.event(R550Diagnostics.Source.OFFLINE,when(status){
            "PASS"->R550Diagnostics.Outcome.PASS
            "CANCELED"->R550Diagnostics.Outcome.CANCELED
            else->R550Diagnostics.Outcome.FAIL
        },error?.let{R550Diagnostics.classify(it)}?:R550Diagnostics.Category.NONE)
    }
    internal fun terminalBestEffort(app:Context,token:String,status:String,error:Throwable){
        runCatching{terminal(app,token,status,error)}
    }
    @Synchronized internal fun serviceBestEffort(app:Context,token:String,status:String){
        runCatching{
            val p=prefs(app)
            if(p.getString("token",null)==token && p.getString("state",null)=="RUNNING")
                commit(p.edit().putString("service",field(status)))
        }
    }
    @Synchronized internal fun heartbeat(app:Context,token:String,importance:Int,wakeHeld:Boolean,
        interactive:Boolean,powerSave:Boolean,batteryExempt:Boolean,notifications:Boolean){
        val p=prefs(app)
        if(p.getString("token",null)!=token || p.getString("state",null)!="RUNNING")return
        commit(p.edit().putLong("heartbeatAt",System.currentTimeMillis()).putInt("heartbeatImportance",importance)
            .putBoolean("heartbeatWake",wakeHeld).putBoolean("heartbeatInteractive",interactive)
            .putBoolean("heartbeatPowerSave",powerSave).putBoolean("heartbeatBatteryExempt",batteryExempt)
            .putBoolean("heartbeatNotifications",notifications))
    }
    @Synchronized internal fun taskRemovedBestEffort(app:Context,token:String){
        runCatching{
            val p=prefs(app)
            if(p.getString("token",null)==token && p.getString("state",null)=="RUNNING")
                commit(p.edit().putLong("taskRemovedAt",System.currentTimeMillis()))
        }
    }
    /** Fixed app-authored fixture output only. Keep a redacted bounded tail; never log user projects. */
    internal class CompilerTail(private val app:Context,private val token:String,private val owner:String){
        private val tail=StringBuilder()
        private var last=0L
        @Synchronized fun append(chunk:String){
            tail.append(chunk)
            if(tail.length>16384)tail.delete(0,tail.length-16384)
            val now=android.os.SystemClock.elapsedRealtime()
            if(last==0L || now-last>=1000L){last=now;flush()}
        }
        @Synchronized fun flush(){
            if(tail.isNotEmpty())compilerBestEffort(app,token,owner,tail.toString())
        }
    }
    @Synchronized internal fun compilerTail(app:Context,id:OfflineModuleId):CompilerTail?{
        val p=prefs(app)
        val token=p.getString("token",null)?:return null
        if(p.getString("state",null)!="RUNNING" || p.getInt("pid",-1)!=Process.myPid() ||
            p.getString("step",null)!="BUILD_"+id.name)return null
        return CompilerTail(app.applicationContext,token,id.name)
    }
    @Synchronized private fun compilerBestEffort(app:Context,token:String,owner:String,output:String){
        runCatching{
            val p=prefs(app)
            if(p.getString("token",null)==token && p.getString("state",null)=="RUNNING" && p.getString("step",null)=="BUILD_"+owner){
                val tail=R88ProjectMatrix.diagnosticTail(output).joinToString("\n").takeLast(12000)
                commit(p.edit().putString("compilerOwner",owner).putString("compilerTail",tail).putLong("compilerAt",System.currentTimeMillis()))
            }
        }
    }
    internal fun matchesAttempt(pid:Int,started:Long,exitPid:Int,timestamp:Long):Boolean=
        pid>0 && started>0 && exitPid==pid && timestamp>=started
    private fun reason(code:Int)=when(code){
        1->"EXIT_SELF";2->"SIGNALED";3->"LOW_MEMORY";4->"CRASH";5->"CRASH_NATIVE"
        6->"ANR";7->"INITIALIZATION_FAILURE";8->"PERMISSION_CHANGE";9->"EXCESSIVE_RESOURCE_USAGE"
        10->"USER_REQUESTED";11->"USER_STOPPED";12->"DEPENDENCY_DIED";13->"OTHER"
        14->"FREEZER";15->"PACKAGE_STATE_CHANGE";16->"PACKAGE_UPDATED";else->"UNKNOWN"
    }
    @Synchronized internal fun report(app:Context,interruptedOnly:Boolean):String?{
        val p=prefs(app)
        val state=p.getString("state",null)
        val pid=p.getInt("pid",-1)
        val started=p.getLong("started",0)
        val interrupted=state=="FATAL" || (state=="RUNNING" && pid!=Process.myPid())
        if(interruptedOnly && !interrupted)return null
        return buildString{
            appendLine("APPFORGE_R549_CRASH_DIAGNOSTIC_V1")
            appendLine("DEVICE="+field(Build.MODEL))
            appendLine("SDK="+Build.VERSION.SDK_INT)
            appendLine("ATTEMPT_STATE="+(state?:"NOT_RECORDED"))
            appendLine("ATTEMPT_INTERRUPTED="+if(interrupted)"YES" else "NOT_ESTABLISHED")
            appendLine("ATTEMPT_MODE="+p.getString("mode","NOT_RECORDED"))
            appendLine("ATTEMPT_STAGE="+p.getString("stage","NOT_RECORDED"))
            appendLine("LAST_STEP="+p.getString("step","NOT_RECORDED"))
            appendLine("LAST_SERVICE_STATE="+p.getString("service","NOT_RECORDED"))
            appendLine("ATTEMPT_PID="+pid)
            appendLine("ATTEMPT_STARTED_MS="+started)
            appendLine("LAST_STEP_MS="+p.getLong("stepAt",0))
            appendLine("ATTEMPT_ENDED_MS="+p.getLong("ended",0))
            appendLine("R561_LAST_HEARTBEAT_MS="+p.getLong("heartbeatAt",0))
            appendLine("R561_TASK_REMOVED_MS="+p.getLong("taskRemovedAt",0))
            appendLine("R561_HEARTBEAT_IMPORTANCE="+p.getInt("heartbeatImportance",-1))
            for((label,key) in listOf("WAKE_HELD" to "heartbeatWake","INTERACTIVE" to "heartbeatInteractive",
                "POWER_SAVE" to "heartbeatPowerSave","BATTERY_EXEMPT" to "heartbeatBatteryExempt",
                "NOTIFICATIONS_ENABLED" to "heartbeatNotifications")){
                appendLine("R561_"+label+"="+if(!p.contains(key))"NOT_RECORDED" else if(p.getBoolean(key,false))"YES" else "NO")
            }
            appendLine("R562_COMPILER_OWNER="+p.getString("compilerOwner","NOT_RECORDED"))
            appendLine("R562_COMPILER_AT_MS="+p.getLong("compilerAt",0))
            val compiler=p.getString("compilerTail",null)
            if(compiler!=null)compiler.lineSequence().forEach{appendLine("R562_COMPILER_TAIL="+it)}
            appendLine("ERROR_CLASS="+p.getString("error","NOT_RECORDED"))
            appendLine("ERROR_FRAME="+p.getString("frame","NOT_RECORDED"))
            if(Build.VERSION.SDK_INT>=30){
                try{
                    val am=requireNotNull(app.getSystemService(ActivityManager::class.java))
                    val exits=am.getHistoricalProcessExitReasons(app.packageName,0,16)
                        .filter{it.processName==app.packageName}
                    val match=exits.firstOrNull{matchesAttempt(pid,started,it.pid,it.timestamp)}
                    appendLine("EXIT_MATCH="+if(match!=null)"ATTEMPT_PID_AND_TIME" else "NOT_FOUND")
                    val rows=if(match!=null)listOf(match)+exits.filter{it!==match}.take(3) else exits.take(4)
                    for(e in rows){
                        appendLine("ANDROID_EXIT PID="+e.pid+" TIME_MS="+e.timestamp+" REASON="+reason(e.reason)+
                            " CODE="+e.reason+" STATUS="+e.status+" IMPORTANCE="+e.importance+
                            " PSS_KB="+e.pss+" RSS_KB="+e.rss)
                    }
                    appendLine("ANDROID_EXIT_HISTORY="+if(exits.isEmpty())"EMPTY" else "AVAILABLE")
                }catch(e:Exception){appendLine("ANDROID_EXIT_HISTORY=UNAVAILABLE "+field(e.javaClass.name))}
            }else appendLine("ANDROID_EXIT_HISTORY=UNSUPPORTED")
            appendLine("TRACE_CONTENT=NOT_COLLECTED")
            appendLine("ADB=NOT_REQUIRED")
            appendLine("MOTOR_MUTATION=NO")
            appendLine("PRODUCTION_ACTIVATION=NO")
        }
    }
}
