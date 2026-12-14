package com.appforge.studio.build

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.os.PowerManager
import android.os.SystemClock
import com.appforge.studio.BuildConfig
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Real two-owner fixed-fixture diagnostic, not production project dispatch.
 * Each compiler uses its own sealed-root clone and workspace. Old matrix and
 * output archive remain historical, never overwritten or promoted. */
internal object R566ParallelProbe {
    private const val MIB=1024L*1024
    private fun budget(app:Context):R564Orchestration.Budget{
        val memory=runCatching{
            ActivityManager.MemoryInfo().also{
                requireNotNull(app.getSystemService(ActivityManager::class.java)).getMemoryInfo(it)
            }
        }.getOrNull()
        val ram=memory?.let{if(it.lowMemory)0L else ((it.availMem/MIB)-768L).coerceAtLeast(0L)}
        val thermal=runCatching{requireNotNull(app.getSystemService(PowerManager::class.java)).currentThermalStatus}.getOrNull()
        val scratch=((app.cacheDir.usableSpace/MIB)-2048L).coerceAtLeast(0L)
        return R564Orchestration.Budget(ram,scratch,thermal)
    }
    internal fun overlap(a:Pair<Long,Long>,b:Pair<Long,Long>):Boolean=
        a.first<a.second && b.first<b.second && maxOf(a.first,b.first)<minOf(a.second,b.second)
    internal suspend fun run(context:Context,checkpoint:()->Unit={},progress:(String)->Unit={}):String{
        require(BuildConfig.DEBUG)
        val app=context.applicationContext
        val networks=requireNotNull(app.getSystemService(ConnectivityManager::class.java))
        val reconnected=AtomicBoolean(false)
        val callback=object:ConnectivityManager.NetworkCallback(){
            override fun onAvailable(network:Network){reconnected.set(true)}
        }
        val job=currentCoroutineContext()
        fun offline(){
            job.ensureActive();checkpoint()
            require(!reconnected.get() && networks.allNetworks.isEmpty()){"R566_NETWORK_ON"}
        }
        networks.registerNetworkCallback(NetworkRequest.Builder().clearCapabilities().build(),callback)
        try{
            offline()
            val rows=ConcurrentHashMap<String,String>()
            val times=ConcurrentHashMap<String,Pair<Long,Long>>()
            val stage=R540MigrationStage.reopen(app,R564StorageAudit.STAGE)
            val tasks=listOf(
                R564Orchestration.Task("node",OfflineModuleId.NODE_WEB,emptySet(),768,2048,setOf("node-root")),
                R564Orchestration.Task("rust",OfflineModuleId.RUST,emptySet(),768,2048,setOf("rust-root")))
            var integrationRows=emptyList<String>()
            var archive:java.io.File?=null
            val result=BuildModuleUsage.mutationLease().use{
                R564StorageAudit.historicalUnderMutation(app,R564StorageAudit.STAGE,::offline,progress)
                R549ScratchLifecycle.requireNoDiagnosticScratch(app)
                stage.requireUnselected(app)
                val root=Files.createTempDirectory(RecoveryPathAnchor.checkedAndroidPath(app.cacheDir).toPath(),"r569-web-").toFile()
                try{
                val execution=RuntimeMutationLock.acquire(requireNotNull(stage.checkedHome(app).parentFile)).use{
                    val execution=R565TaskExecutor.run(tasks,R564Orchestration.Profile.BALANCED,{offline();budget(app)}){t->
                        withContext(Dispatchers.IO){
                            offline()
                            progress("BUILD_"+t.owner.name)
                            val started=SystemClock.elapsedRealtime()
                            try{
                                val report=R88ProjectMatrix.run(app,canceled=::offline,selected=setOf(t.owner),
                                    strictOffline=true,migrationStage=stage,recordCompilerTail=false,
                                    onArtifact={owner,file,size,sha->R569WebIntegration.capture(root,owner,file,size,sha,::offline)})
                                rows[t.id]=report
                                offline()
                                report.lineSequence().any{it.startsWith(t.owner.name+" PROJECT=PASS ORIGINAL_SEAL=PASS ")}
                            }finally{times[t.id]=started to SystemClock.elapsedRealtime()}
                        }
                    }
                    if(execution.state==R565TaskExecutor.State.COMPLETE){
                        offline()
                        integrationRows=R569WebIntegration.build(app,stage,root,::offline,progress)
                    }
                    execution
                }
                offline()
                var currentApk=""
                R564StorageAudit.historicalUnderMutation(app,R564StorageAudit.STAGE,::offline,progress,
                    onVerified={_,apk->currentApk=apk})
                if(execution.state==R565TaskExecutor.State.COMPLETE && integrationRows.isNotEmpty()){
                    progress("R571_EXPORT")
                    val evidence=(integrationRows+listOf("R571_CURRENT_STUDIO_APK="+currentApk,
                        "R571_HISTORICAL_POSTCHECK=PASS","PRODUCTION_ACTIVATION=NO")).joinToString("\n",postfix="\n")
                    archive=R571WebArchive.publish(app.noBackupFilesDir,root,evidence,::offline)
                }
                execution
                }finally{require(root.deleteRecursively()){"R569_TEMP_CLEANUP"}}
            }
            offline()
            val simultaneous=times["node"]?.let{a->times["rust"]?.let{b->overlap(a,b)}}==true
            return buildString{
                appendLine("R566_PARALLEL_PROBE="+(if(result.state==R565TaskExecutor.State.COMPLETE && simultaneous)"PASS" else if(result.state==R565TaskExecutor.State.COMPLETE)"SERIAL_ONLY" else result.state.name))
                appendLine("R566_TASKS="+result.completed.size+"/2")
                appendLine("R566_FIXTURE_INTERVAL_OVERLAP="+simultaneous)
                appendLine("R566_COMPILER_PHASE_OVERLAP=NOT_MEASURED")
                for(t in tasks){
                    appendLine("R566_TASK="+t.id+" STATE="+(if(t.id in result.completed)"PASS" else if(t.id in result.failed)"FAIL" else "BLOCKED"))
                    times[t.id]?.let{appendLine("R566_INTERVAL="+t.id+" "+it.first+" "+it.second)}
                    rows[t.id]?.let{append(it);appendLine()}
                }
                appendLine("R569_WEB_INTEGRATION="+(if(integrationRows.isNotEmpty())"PASS" else "NOT_RUN"))
                integrationRows.forEach{appendLine(it)}
                archive?.let{appendLine("R571_WEB_ARCHIVE="+it.name);appendLine("R571_WEB_ARCHIVE_BYTES="+it.length())}
                appendLine("R571_ARTIFACT_RETENTION="+(if(archive!=null)"PASS" else "NOT_RUN"))
                appendLine("R566_HISTORICAL_POSTCHECK=PASS")
                appendLine("R566_CURRENT_APK_ACCEPTANCE=NOT_RUN")
                appendLine("R566_NORMAL_PROJECT_DISPATCH=NOT_RUN")
                appendLine("PRODUCTION_ACTIVATION=NO")
            }
        }finally{networks.unregisterNetworkCallback(callback)}
    }
}
