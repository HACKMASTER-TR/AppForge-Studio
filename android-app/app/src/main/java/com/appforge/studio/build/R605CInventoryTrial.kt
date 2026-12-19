package com.appforge.studio.build

import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.util.Locale

/** The existing candidate verification pipeline with its raw inventory provider
 * substituted only for this explicit experiment. All normal callers stay JVM. */
internal object R605CInventoryTrial {
    private fun pss()=runCatching{android.os.Debug.getPss()}.getOrDefault(-1L)
    private fun thermal(app:Context)=if(Build.VERSION.SDK_INT>=29)
        runCatching{requireNotNull(app.getSystemService(android.os.PowerManager::class.java)).currentThermalStatus}.getOrDefault(-1) else -1
    private class Stats {
        var wall=0L
        var cpu=0L
        var runs=0
        fun add(ms:Long,cpuMs:Long){wall+=ms;cpu+=cpuMs;runs++}
    }
    private fun ratio(a:Long,b:Long)=if(b>0)String.format(Locale.ROOT,"%.3f",a.toDouble()/b) else "NOT_MEASURED"

    private fun summary(stats:Map<Boolean,Stats>):String{
        val j=stats.getValue(false)
        val r=stats.getValue(true)
        return "JVM_SINGLE_MS="+j.wall+" JVM_CPU_MS="+j.cpu+" SHARED_SINGLE_MS="+r.wall+
            " SHARED_CPU_MS="+r.cpu+" COMBINED_SPEEDUP="+ratio(j.wall,r.wall)
    }
    private fun choose(app:Context):R606Backend{
        val info=runCatching{
            val am=requireNotNull(app.getSystemService(android.app.ActivityManager::class.java))
            android.app.ActivityManager.MemoryInfo().also{am.getMemoryInfo(it)}
        }.getOrNull()
        val policy=R546ResourcePolicy.decide(info?.availMem?.takeIf{it>=0},info?.lowMemory,
            thermal(app).takeIf{it in 0..6},Runtime.getRuntime().availableProcessors().coerceAtLeast(1),4)
        return if(policy.gradleWorkers==4) R606Backend.RUST4 else R606Backend.RUST1
    }

    internal suspend fun run(context:Context,stageId:String,check:()->Unit,progress:(String,Int)->Unit,log:(String)->Unit):Boolean{
        val app=context.applicationContext
        log("APPFORGE_R608_FULL_VERIFICATION_TRIAL_V1")
        log("R608_STAGE=$stageId DEVICE=${Build.MODEL} SDK=${Build.VERSION.SDK_INT}")
        require(stageId==R603StorageRetirement.KEEP){"R608_COMPLETED_R603_STAGE_REQUIRED"}
        val network=requireNotNull(app.getSystemService(android.net.ConnectivityManager::class.java))
        require(network.allNetworks.isEmpty()){"Ağları kapatıp testi yeniden başlatın."}
        log("R608_JVM_DEFAULT=YES BACKENDS=JVM_SINGLE_FRESH,ADAPTIVE_SINGLE_SHARED WIRE=AFP1_AFI2")
        log("R608_ROUNDS=1_PAIRED_PER_ROOT ORDER=ALTERNATING CACHE=WARM_NO_DROP")
        log("R608_RESOURCES=APP_PROCESS_CPU PSS_KIB=SAMPLED_SHARED_1000MS VOLUME_FREE=DEVICE_SAMPLED_BYTES UNAVAILABLE=-1")
        log("R608_HASH_SCOPE=FILE_OPEN_READ_SHA_WORKER_SUM_OVERLAPS_SCAN RAM_REDUCTION=NOT_MEASURED")
        val expectedInputs=linkedMapOf<String,String>()
        var native=true
        BuildModuleUsage.mutationLease().use{
            val stage=R540MigrationStage.reopen(app,stageId)
            val home=stage.checkedHome(app)
            val family=requireNotNull(home.parentFile)
            RuntimeMutationLock.acquire(family).use{
                check();stage.requireUnselected(app)
                require(R549MixedGeneration.read(home)==null){"R608_MIXED_ROOT_UNSUPPORTED"}
                val production=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                require(rehearsal.current?.stage!=stageId && rehearsal.previous?.stage!=stageId){"R608_REHEARSAL_ROOT_PROTECTED"}
                val stages=R540MigrationStage.existingStageIds(app)
                val apk=R525Digest.FileHasher().sha(File(app.applicationInfo.sourceDir),check)
                log("R608_STUDIO_APK_SHA256=$apk")
                expectedInputs["STUDIO_APK"]=apk
                try{R605BRust.available()}catch(e:IllegalStateException){
                    if(e.cause !is LinkageError)throw e
                    native=false
                    log("R608_NATIVE=UNAVAILABLE FALLBACK=JVM RUST_ACCEPTANCE=NO")
                }
                val owners=R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}.map{it.id}
                require(owners.size==8 && owners.distinct().size==8)
                val shared=R553SharedVerificationSession()
                val layers=R608Layers()
                val total=listOf(false,true).associateWith{Stats()}
                var entries=0L;var bytes=0L
                for((index,id) in owners.withIndex()){
                    check()
                    require(network.allNetworks.isEmpty()){"R608_NETWORK_CONNECTED"}
                    val stats=total.keys.associateWith{Stats()}
                    var reference:R540PathStableGeneration.VerifiedInventory?=null
                    val optimizedFirst=index%2==1
                    for(optimized in listOf(optimizedFirst,!optimizedFirst)){
                        check()
                        val backend=if(optimized && native)choose(app) else R606Backend.JVM1
                        progress(backend.name+"_"+id.name,index)
                        val temp=thermal(app)
                        val probe=R607Probe(::pss).also{it.disk=app.noBackupFilesDir}
                        val profile=R606Profile(backend)
                        if(optimized){
                            profile.objects=shared
                            profile.counts.layerObserver={path,digest,size->layers.record(id.name,path,digest,size)}
                        }
                        probe.start()
                        val cpu=Process.getElapsedCpuTime()
                        val start=SystemClock.elapsedRealtime()
                        val actual=try{stage.stableInventoryTrial(app,id,check,profile,null)}
                            finally{probe.stop()}
                        profile.mark("FINAL_GUARDS")
                        val elapsed=SystemClock.elapsedRealtime()-start
                        val cpuMs=Process.getElapsedCpuTime()-cpu
                        val prior=reference
                        if(prior==null)reference=actual
                        else require(prior.digest==actual.digest && prior.entries==actual.entries){"R608_FULL_MAP_MISMATCH:"+id.name}
                        stats.getValue(optimized).add(elapsed,cpuMs)
                        total.getValue(optimized).add(elapsed,cpuMs)
                        log("R608_SAMPLE OWNER="+id.name+" BACKEND="+backend.name+" SHARED="+optimized+
                            " WALL_MS="+elapsed+" APP_CPU_MS="+cpuMs+" THERMAL_BEFORE="+temp+" THERMAL_AFTER="+thermal(app)+
                            " "+profile.report()+" "+profile.counts.report()+" "+probe.report()+" SEAL_TOPOLOGY_CAS=PASS")
                    }
                    val expected=requireNotNull(reference)
                    progress("POSTCHECK_"+id.name,index)
                    val store=RuntimeGenerationStore(stage.rootForEvidence(app,id))
                    require(store.acceptanceInventory(check)==expected.entries){"R608_ROOT_POSTCHECK_MISMATCH:"+id.name}
                    val logical=expected.entries.values.sumOf{it.size}
                    entries=Math.addExact(entries,expected.entries.size.toLong())
                    bytes=Math.addExact(bytes,logical)
                    expectedInputs["ROOT_"+id.name]=expected.digest
                    log("R608_OWNER OWNER="+id.name+" ENTRIES="+expected.entries.size+" BYTES="+logical+
                        " RAW_SHA256="+expected.digest+" FULL_MAP=PASS POSTCHECK=PASS "+summary(stats))
                    progress("PASS_"+id.name,index+1)
                }
                check();stage.requireUnselected(app)
                require(R549MixedGeneration.read(home)==null && R540MigrationStage.existingStageIds(app)==stages &&
                    R540SelectionStore(family).read()==production && R540SelectionStore(family,rehearsal=true).read()==rehearsal &&
                    R525Digest.FileHasher().sha(File(app.applicationInfo.sourceDir),check)==apk){"R608_FINAL_IDENTITY_CHANGED"}
                require(total.values.all{it.runs==8})
                log(shared.finishTrial(check))
                layers.report(log)
                log("R608_TOTAL ROOTS=8/8 ENTRIES=$entries FILE_BYTES=$bytes "+summary(total))
                log("R608_ROOT_POSTCHECK=PASS R608_SELECTION_UNCHANGED=PASS")
            }
        }
        check()
        progress("MATRIX_START",8)
        log("R608_BUILD_SCOPE=FRESH_OFFLINE_FIXED_PROJECTS JVM_DEFAULT=YES VERIFICATION_SESSION_REUSE=NO")
        val probe=R607Probe(::pss).also{it.disk=app.noBackupFilesDir}
        var done=8

        val cpu=Process.getElapsedCpuTime()
        val start=SystemClock.elapsedRealtime()
        probe.start()
        val matrix=try{
            R539DeviceEvidence.runR608Candidate(app,R540MigrationStage.reopen(app,stageId),expectedInputs,
                onStage={progress(it,done)},checkpoint=check){n,total->
                    done=8+(n*10/total).coerceIn(0,10)
                }
        }finally{
            probe.stop()
            log("R608_BUILD_RESOURCES WALL_MS="+(SystemClock.elapsedRealtime()-start)+
                " APP_CPU_MS="+(Process.getElapsedCpuTime()-cpu)+" "+probe.report()+" GUEST_CPU=NOT_MEASURED")
        }
        log(matrix)
        for(marker in listOf("R540_BUILD_MATRIX=PASS","R541_INTEGRATION_BUILD=PASS","R548_EXPORT_READBACK=PASS")){
            require(matrix.lineSequence().count{it==marker}==1){"R608_MISSING_"+marker}
        }
        require(!matrix.contains("R548_MATRIX_REUSED=")){"R608_REPLAY"}
        log("R608_MATRIX=10/10 INTEGRATION=PASS ZIP_READBACK=PASS PRODUCTION_BACKEND=UNCHANGED")
        progress("COMPLETE",18)
        return native
    }
}
