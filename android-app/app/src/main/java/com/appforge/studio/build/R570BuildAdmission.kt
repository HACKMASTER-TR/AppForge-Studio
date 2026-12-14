package com.appforge.studio.build

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import java.io.Closeable

/** Normal debug project worker admission. Existing build leases remain
 * authoritative for mutation exclusion. Legacy shared writable tooling is
 * conservatively serialized; only independently scoped work can overlap.
 * No persisted consent, commands, source paths or automatic replay. */
internal object R570BuildAdmission {
    private const val MIB=1024L*1024
    private const val MAX_WAIT_MS=180_000L
    internal data class Request(val id:String,val fast:Boolean,val exclusive:Boolean=false){
        val task:R564Orchestration.Task get(){
            val resources=if(exclusive)setOf("fast-template","shared-build-root")
                else if(fast)setOf("fast-template") else setOf("shared-build-root")
            return R564Orchestration.Task(id,if(fast)OfflineModuleId.FAST_HTML else OfflineModuleId.ANDROID_CORE,
                emptySet(),if(fast)256L else 1024L,if(fast)128L else 1024L,resources)
        }
    }
    internal class Gate {
        private val running=linkedMapOf<String,Request>()
        @Synchronized fun tryAcquire(request:Request,budget:R564Orchestration.Budget):Closeable?{
            require(request.id !in running)
            val tasks=running.values.map{it.task}+request.task
            if(request.id !in R564Orchestration.admit(tasks,emptySet(),running.keys.toSet(),
                R564Orchestration.Profile.BALANCED,budget))return null
            running[request.id]=request
            var closed=false
            return Closeable{
                synchronized(this){if(!closed){closed=true;check(running.remove(request.id)==request)}}
            }
        }
    }
    private val gate=Gate()
    private fun sample(app:Context):R564Orchestration.Budget{
        val info=runCatching{ActivityManager.MemoryInfo().also{
            requireNotNull(app.getSystemService(ActivityManager::class.java)).getMemoryInfo(it)
        }}.getOrNull()
        val ram=info?.let{if(it.lowMemory)0L else ((it.availMem/MIB)-512L).coerceAtLeast(0L)}
        val thermal=if(Build.VERSION.SDK_INT>=29)runCatching{
            requireNotNull(app.getSystemService(PowerManager::class.java)).currentThermalStatus
        }.getOrNull() else null
        val scratch=((app.cacheDir.usableSpace/MIB)-512L).coerceAtLeast(0L)
        return R564Orchestration.Budget(ram,scratch,thermal)
    }
    internal fun acquire(app:Context,request:Request,check:()->Unit,onWaiting:()->Unit):Closeable{
        val start=android.os.SystemClock.elapsedRealtime()
        var notified=false
        while(true){
            check()
            gate.tryAcquire(request,sample(app))?.let{return it}
            if(!notified){onWaiting();notified=true}
            require(android.os.SystemClock.elapsedRealtime()-start<MAX_WAIT_MS){"R570_BUILD_RESOURCE_ADMISSION_TIMEOUT"}
            Thread.sleep(250L)
        }
    }
}
