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
    internal fun choose(app:Context):R606Backend{
        val info=runCatching{
            val am=requireNotNull(app.getSystemService(android.app.ActivityManager::class.java))
            android.app.ActivityManager.MemoryInfo().also{am.getMemoryInfo(it)}
        }.getOrNull()
        val policy=R546ResourcePolicy.decide(info?.availMem?.takeIf{it>=0},info?.lowMemory,
            thermal(app).takeIf{it in 0..6},Runtime.getRuntime().availableProcessors().coerceAtLeast(1),4)
        return R610Trial.choose(policy.gradleWorkers,thermal(app),info?.availMem,info?.lowMemory,pss())
    }

    internal suspend fun run(context:Context,stageId:String,check:()->Unit,progress:(String,Int)->Unit,log:(String)->Unit):Boolean{
        val stats=R610DeviceStats(context.applicationContext)
        return try{
            stats.start()
            measure(context,stageId,check,progress,log,stats)
        }finally{stats.finish(log)}
    }

    private suspend fun measure(context:Context,stageId:String,check:()->Unit,progress:(String,Int)->Unit,
        log:(String)->Unit,resources:R610DeviceStats):Boolean{
        val app=context.applicationContext
        log("APPFORGE_R613_FULL_VERIFICATION_TRIAL_V1")
        log("R613_SCHEMA=R610A EXPO_MAX_GRADLE_WORKERS=1 KOTLIN=IN_PROCESS CMAKE_PARALLEL_LEVEL=1")
        log("R610A_STAGE=$stageId DEVICE=${Build.MODEL} SDK=${Build.VERSION.SDK_INT}")
        require(stageId==R603StorageRetirement.KEEP){"R610A_COMPLETED_R603_STAGE_REQUIRED"}
        val network=requireNotNull(app.getSystemService(android.net.ConnectivityManager::class.java))
        require(network.allNetworks.isEmpty()){"Ağları kapatıp testi yeniden başlatın."}
        log("R610A_JVM_DEFAULT=YES BACKENDS=JVM_SINGLE_FRESH,ADAPTIVE_SINGLE_SHARED WIRE=AFP1_AFI2")
        log("R610A_ROUNDS=1_PAIRED_PER_ROOT ORDER=ALTERNATING CACHE=WARM_NO_DROP")
        log("R610A_RESOURCES=APP_PROCESS_CPU PSS_KIB=SAMPLED_SHARED_1000MS VOLUME_FREE=DEVICE_SAMPLED_BYTES UNAVAILABLE=-1")
        log("R610A_HASH_SCOPE=FILE_OPEN_READ_SHA_WORKER_SUM_OVERLAPS_SCAN RAM_REDUCTION=NOT_MEASURED")
        val expectedInputs=linkedMapOf<String,String>()
        var native=true
        resources.begin("VERIFY")
        BuildModuleUsage.mutationLease().use{
            val stage=R540MigrationStage.reopen(app,stageId)
            val home=stage.checkedHome(app)
            val family=requireNotNull(home.parentFile)
            RuntimeMutationLock.acquire(family).use{
                check();stage.requireUnselected(app)
                require(R549MixedGeneration.read(home)==null){"R610A_MIXED_ROOT_UNSUPPORTED"}
                val production=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                require(rehearsal.current?.stage!=stageId && rehearsal.previous?.stage!=stageId){"R610A_REHEARSAL_ROOT_PROTECTED"}
                val stages=R540MigrationStage.existingStageIds(app)
                val apk=R525Digest.FileHasher().sha(File(app.applicationInfo.sourceDir),check)
                log("R610A_STUDIO_APK_SHA256=$apk")
                expectedInputs["STUDIO_APK"]=apk
                try{R605BRust.available();R605BRust.probe(app.cacheDir,check)}catch(e:IllegalStateException){
                    if(e.cause !is LinkageError)throw e
                    native=false
                    log("R610A_NATIVE=UNAVAILABLE FALLBACK=JVM RUST_ACCEPTANCE=NO")
                }
                val owners=R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}.map{it.id}
                require(owners.size==8 && owners.distinct().size==8)
                val shared=R553SharedVerificationSession()
                val layers=R608Layers()
                val total=listOf(false,true).associateWith{Stats()}
                var entries=0L;var bytes=0L
                for((index,id) in owners.withIndex()){
                    check()
                    require(network.allNetworks.isEmpty()){"R610A_NETWORK_CONNECTED"}
                    val stats=total.keys.associateWith{Stats()}
                    var reference:R540PathStableGeneration.VerifiedInventory?=null
                    val optimizedFirst=index%2==1
                    for(optimized in listOf(optimizedFirst,!optimizedFirst)){
                        check()
                        val backend=if(optimized)R609Build.select(id,native,choose(app)) else R606Backend.JVM1
                        progress((if(optimized)"SHARED_" else "FRESH_")+backend.name+"_"+id.name,index)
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
                        else require(prior.digest==actual.digest && prior.entries==actual.entries){"R610A_FULL_MAP_MISMATCH:"+id.name}
                        stats.getValue(optimized).add(elapsed,cpuMs)
                        total.getValue(optimized).add(elapsed,cpuMs)
                        log("R610A_SAMPLE OWNER="+id.name+" BACKEND="+backend.name+" SHARED="+optimized+
                            " WALL_MS="+elapsed+" APP_CPU_MS="+cpuMs+" THERMAL_BEFORE="+temp+" THERMAL_AFTER="+thermal(app)+
                            " "+profile.report()+" "+profile.counts.report()+" "+probe.report()+" SEAL_TOPOLOGY_CAS=PASS")
                    }
                    val expected=requireNotNull(reference)
                    progress("POSTCHECK_"+id.name,index)
                    val store=RuntimeGenerationStore(stage.rootForEvidence(app,id))
                    require(store.acceptanceInventory(check)==expected.entries){"R610A_ROOT_POSTCHECK_MISMATCH:"+id.name}
                    val logical=expected.entries.values.sumOf{it.size}
                    entries=Math.addExact(entries,expected.entries.size.toLong())
                    bytes=Math.addExact(bytes,logical)
                    expectedInputs["ROOT_"+id.name]=expected.digest
                    log("R610A_OWNER OWNER="+id.name+" ENTRIES="+expected.entries.size+" BYTES="+logical+
                        " RAW_SHA256="+expected.digest+" FULL_MAP=PASS POSTCHECK=PASS "+summary(stats))
                    progress("PASS_"+id.name,index+1)
                }
                check();stage.requireUnselected(app)
                require(R549MixedGeneration.read(home)==null && R540MigrationStage.existingStageIds(app)==stages &&
                    R540SelectionStore(family).read()==production && R540SelectionStore(family,rehearsal=true).read()==rehearsal &&
                    R525Digest.FileHasher().sha(File(app.applicationInfo.sourceDir),check)==apk){"R610A_FINAL_IDENTITY_CHANGED"}
                require(total.values.all{it.runs==8})
                log(shared.finishTrial(check))
                layers.report(log)
                log("R610A_TOTAL ROOTS=8/8 ENTRIES=$entries FILE_BYTES=$bytes "+summary(total))
                log("R610A_ROOT_POSTCHECK=PASS R610A_SELECTION_UNCHANGED=PASS")
            }
        }
        resources.end()
        check()
        val stage=R540MigrationStage.reopen(app,stageId)
        var baseTime=0L
        var baseCpu=0L
        var baselineInputs=listOf<String>()
        log("R610A_COMPARISON=FIXED_OFFLINE_SAME_APK ORDER=BASELINE_THEN_HYBRID ROUNDS=1 ZIP=HYBRID_ONLY CACHE=NO_DROP")
        val ledger=R610Trial()
        for(optimized in listOf(false,true)){
            check()
            // Cooldown outside timed builds. Unknown status never enables more workers.
            val pause=SystemClock.elapsedRealtime()
            while(thermal(app)>=3 && SystemClock.elapsedRealtime()-pause<120000L){
                check()
                require(network.allNetworks.isEmpty()){"R610A_NETWORK_CONNECTED"}
                kotlinx.coroutines.delay(2000L)
            }
            log("R610A_COOLDOWN_MS="+(SystemClock.elapsedRealtime()-pause)+" THERMAL="+thermal(app))
            val arm=if(optimized)"HYBRID" else "BASELINE"
            var done=if(optimized)18 else 8
            val offset=done
            progress(arm+"_START",done)
            val probe=R607Probe(::pss).also{it.disk=app.noBackupFilesDir}
            resources.begin(arm)
            val temp=thermal(app)
            val cpu=Process.getElapsedCpuTime()
            val start=SystemClock.elapsedRealtime()
            var exportStart=0L
            var exportCpu=0L
            suspend fun build()=R539DeviceEvidence.runR608Candidate(app,stage,expectedInputs,
                onStage={
                    if(it=="ARTIFACT_EXPORT" || it=="BASE_CLOSE"){
                        exportStart=SystemClock.elapsedRealtime()
                        exportCpu=Process.getElapsedCpuTime()
                    }
                    resources.stage(it)
                    progress(arm+"_"+it,done)
                },checkpoint=check){n,total->done=offset+(n*10/total).coerceIn(0,10)}
            probe.start()
            val matrix=try{
                kotlinx.coroutines.withContext(ledger){
                    if(optimized)kotlinx.coroutines.withContext(R609Build(stage,native)){build()} else build()
                }
            }finally{
                probe.stop()
                resources.end()
                log("R610A_BUILD_RESOURCES ARM=$arm WALL_MS="+(SystemClock.elapsedRealtime()-start)+
                    " APP_CPU_MS="+(Process.getElapsedCpuTime()-cpu)+" THERMAL_BEFORE=$temp THERMAL_AFTER="+thermal(app)+
                    " "+probe.report()+" GUEST_CPU=SEE_SHELL_TIMES_PARTIAL")
            }
            val wall=(if(exportStart==0L)SystemClock.elapsedRealtime() else exportStart)-start
            val appCpu=(if(exportStart==0L)Process.getElapsedCpuTime() else exportCpu)-cpu
            // Keep only timings and outcomes for the baseline. The single complete
            // evidence envelope remains unambiguous for existing ZIP tooling.
            if(optimized)log(matrix) else matrix.lineSequence().filter{
                it.startsWith("R613_EXPO ") || it.startsWith("R610_") || it.startsWith("R99_FIXTURE_ELAPSED_MS=") || it.contains(" PROJECT=") ||
                it.contains("FAIL") || it.startsWith("R159_") || it.startsWith("R548_CLONE_")
            }.forEach{log("R610A_BASELINE "+it)}
            R610Guest.firstFailure(matrix)?.let { failure ->
                log("R613_FIRST_PROJECT_FAILURE ARM=$arm $failure")
                throw IllegalArgumentException("R613_PROJECT_FAILED ARM=$arm $failure")
            }
            for(marker in listOf("R540_BUILD_MATRIX=PASS","R541_INTEGRATION_BUILD=PASS","R609_BUILD_MODE="+arm)){
                require(matrix.lineSequence().count{it==marker}==1){"R610A_MISSING_"+marker}
            }
            require(matrix.lineSequence().count{it=="R610_WASM_GUEST=PASS ANSWER=42"}==1){"R610A_WASM_REQUIRED"}
            require(!matrix.contains("R548_MATRIX_REUSED=")){"R610A_REPLAY"}
            val inputs=matrix.lineSequence().filter{it.startsWith("R540_INPUT_")}.toList()
            require(inputs.size==R540BuildEvidenceBinding.keys.size)
            if(!optimized){
                baselineInputs=inputs
                baseTime=wall
                baseCpu=appCpu
                log("R610A_BASELINE_MATRIX=10/10 INTEGRATION=PASS")
            }else{
                require(matrix.lineSequence().count{it=="R548_EXPORT_READBACK=PASS"}==1 && exportStart>0)
                require(inputs==baselineInputs){"R610A_AB_INPUT_CHANGE"}
                require(matrix.lineSequence().count{it.startsWith("R609_CLONE_OWNER=")}==9){"R610A_ROUTE_COUNT"}
                log("R610A_AB INPUTS=MATCH BASELINE_MS=$baseTime HYBRID_MS=$wall SPEEDUP="+ratio(baseTime,wall)+
                    " BASELINE_CPU_MS=$baseCpu HYBRID_CPU_MS=$appCpu FINAL_EXPORT_EXCLUDED=YES ZIP_CAPTURE=BOTH")
            }
        }
        log(ledger.report())
        log("R610A_MATRIX=10/10 INTEGRATION=PASS ZIP_READBACK=PASS PRODUCTION_BACKEND=UNCHANGED")
        progress("COMPLETE",28)
        return native
    }
}
