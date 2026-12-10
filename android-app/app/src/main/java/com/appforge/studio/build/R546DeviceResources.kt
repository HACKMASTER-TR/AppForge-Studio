package com.appforge.studio.build

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager

/** Candidate-only, sampled at command boundaries. Never changes running jobs.
 * Critical pressure uses one worker, not a forced failure of an ongoing
 * migration; admission/pause policy is intentionally not enabled here.
 */
internal object R546DeviceResources {
    fun prefix(context:Context):String{
        val memory=runCatching{
            val service=context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            ActivityManager.MemoryInfo().also{service.getMemoryInfo(it)}
        }.getOrNull()
        val available=memory?.availMem?.takeIf{it>=0}
        val thermal=if(Build.VERSION.SDK_INT>=29)runCatching{
            (context.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus
        }.getOrNull()?.takeIf{it in 0..6} else null
        val decision=R546ResourcePolicy.decide(available,memory?.lowMemory,thermal,
            Runtime.getRuntime().availableProcessors().coerceAtLeast(1),R546ResourcePolicy.installBaseline(available))
        return "APPFORGE_R546_WORKERS="+decision.gradleWorkers+" APPFORGE_R546_PRESSURE="+decision.state.name+" "
    }
}
