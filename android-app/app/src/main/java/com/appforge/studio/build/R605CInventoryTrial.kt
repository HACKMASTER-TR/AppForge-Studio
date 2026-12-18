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

    private fun summary(stats:Map<R607Arm,Stats>):String{
        val j=stats.getValue(R607Arm.JVM_DOUBLE)
        val r=stats.getValue(R607Arm.JVM_SINGLE)
        val p=stats.getValue(R607Arm.RUST4_SINGLE)
        return stats.entries.joinToString(" "){(backend,s)->backend.name+"_SUM_MS="+s.wall+" "+backend.name+"_CPU_MS="+s.cpu}+
            " SINGLE_SPEEDUP="+ratio(j.wall,r.wall)+" RUST4_SPEEDUP="+ratio(j.wall,p.wall)+" RUST_VS_SINGLE_JVM="+ratio(r.wall,p.wall)
    }

    internal fun run(context:Context,stageId:String,check:()->Unit,progress:(String,Int)->Unit,log:(String)->Unit){
        val app=context.applicationContext
        log("APPFORGE_R607_FULL_VERIFICATION_TRIAL_V1")
        log("R607_STAGE=$stageId DEVICE=${Build.MODEL} SDK=${Build.VERSION.SDK_INT}")
        log("R607_SCOPE=LOCAL_UNSELECTED_CANDIDATE_VERIFICATION_ONLY")
        log("R607_JVM_DEFAULT=YES BACKENDS=JVM_DOUBLE,JVM_SINGLE,RUST4_SINGLE R607_WIRE=AFP1_AFI2")
        log("R607_ROUNDS=3_PER_BACKEND ORDER=LATIN_ROTATION CACHE=WARM_NO_DROP")
        log("R607_SCOPE_TIMING=ROOT_ADMISSION_RAW_INVENTORY_SEAL_TOPOLOGY_CAS_ARCHIVES")
        log("R607_COMPILER_BUILD=NOT_TESTED R607_RAM_REDUCTION=NOT_MEASURED R607_STORAGE_REDUCTION=NOT_MEASURED")
        log("R607_RESOURCES=APP_PROCESS_CPU PSS_KIB=SAMPLED_SHARED_1000MS THERMAL=STATUS_SNAPSHOTS UNAVAILABLE=-1")
        log("R607_HASH_SCOPE=FILE_OPEN_READ_SHA_WORKER_SUM_OVERLAPS_SCAN R607_TIMES=SUM_OF_THREE_ROUNDS")
        require(Build.SUPPORTED_ABIS.contains("arm64-v8a"))
        BuildModuleUsage.mutationLease().use{
            val stage=R540MigrationStage.reopen(app,stageId)
            val home=stage.checkedHome(app)
            val family=requireNotNull(home.parentFile)
            RuntimeMutationLock.acquire(family).use{
                check();stage.requireUnselected(app)
                require(R549MixedGeneration.read(home)==null){"R607_MIXED_ROOT_UNSUPPORTED"}
                val production=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                require(rehearsal.current?.stage!=stageId && rehearsal.previous?.stage!=stageId){"R607_REHEARSAL_ROOT_PROTECTED"}
                val stages=R540MigrationStage.existingStageIds(app)
                val apk=R525Digest.FileHasher().sha(File(app.applicationInfo.sourceDir),check)
                log("R607_STUDIO_APK_SHA256=$apk")
                // An unavailable native library never grants trial acceptance.
                // JVM remains the unchanged normal path in that situation.
                try{R605BRust.available()}catch(e:IllegalStateException){
                    log("R607_NATIVE=UNAVAILABLE R607_NORMAL_BACKEND=JVM R607_TRIAL_ACCEPTANCE=NO")
                    throw e
                }
                val owners=R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}.map{it.id}
                    .filter{it in setOf(OfflineModuleId.EXPO_REACT_NATIVE,OfflineModuleId.PYTHON_ANDROID,OfflineModuleId.RUST_ANDROID_NDK)}
                require(owners.size==3 && owners.distinct().size==3)
                log("R607_SCOPE_ROOTS=3_OF_8 IO=PROCESS_PROC_SELF BLOCK_DELAY=CALLER_ONLY_ZERO_MAY_BE_DISABLED IO_WAIT_SYSTEM=NOT_MEASURED")
                log("R607_COUNTERS=SUCCESSFUL_LOGICAL_CHECKS_PER_SAMPLE POSTCHECK_EXCLUDED RECEIPT_MATCH=RELATIVE_PATH_ONLY")
                log("R607_JVM_DOUBLE=INSTRUMENTED_TWO_PASSES_WITH_MAP_COMPARE SINGLE=ONE_FRESH_PASS NO_CROSS_SAMPLE_REUSE")
                val total=R607Arm.values().associateWith{Stats()}
                var entries=0L;var bytes=0L
                for((index,id) in owners.withIndex()){
                    check()
                    val stats=R607Arm.values().associateWith{Stats()}
                    var reference:R540PathStableGeneration.VerifiedInventory?=null
                    for(round in 1..3){
                        for((position,backend) in R607Arm.order(index,round).withIndex()){
                            check()
                            progress(backend.name+"_"+id.name+"_"+round,index)
                            val memory=pss();val temp=thermal(app)
                            val probe=R607Probe(::pss)
                            probe.start()
                            val cpu=Process.getElapsedCpuTime()
                            val start=SystemClock.elapsedRealtimeNanos()
                            val profile=R606Profile(backend.backend)
                            val second=if(backend==R607Arm.JVM_DOUBLE) R606Profile(backend.backend).also{it.counts=profile.counts} else null
                            val actual=try{stage.stableInventoryTrial(app,id,check,profile,second)}
                                finally{probe.stop()}
                            (second?:profile).mark("FINAL_GUARDS")
                            val elapsed=(SystemClock.elapsedRealtimeNanos()-start)/1000000L
                            val cpuMs=Process.getElapsedCpuTime()-cpu
                            val resources=probe.report();val after=pss();val endTemp=thermal(app)
                            val prior=reference
                            if(prior==null)reference=actual
                            else require(prior.digest==actual.digest && prior.entries==actual.entries){"R607_FULL_MAP_MISMATCH:"+id.name}
                            stats.getValue(backend).add(elapsed,cpuMs)
                            total.getValue(backend).add(elapsed,cpuMs)
                            if(second!=null)log("R607_REPEAT OWNER="+id.name+" ROUND="+round+" "+second.report())
                            log("R607_SAMPLE OWNER="+id.name+" ROUND="+round+" POSITION="+(position+1)+" BACKEND="+backend.name+
                                " WALL_MS="+elapsed+" APP_CPU_MS="+cpuMs+" PSS_BEFORE_KIB="+memory+" PSS_AFTER_KIB="+after+
                                " THERMAL_BEFORE="+temp+" THERMAL_AFTER="+endTemp+" "+profile.report()+" "+profile.counts.report()+" "+resources+" SEAL_TOPOLOGY_CAS=PASS")
                        }
                    }
                    val expected=requireNotNull(reference)
                    progress("POSTCHECK_"+id.name,index)
                    val store=RuntimeGenerationStore(stage.rootForEvidence(app,id))
                    require(store.acceptanceInventory(check)==expected.entries){"R607_ROOT_POSTCHECK_MISMATCH:"+id.name}
                    val logical=expected.entries.values.sumOf{it.size}
                    entries=Math.addExact(entries,expected.entries.size.toLong())
                    bytes=Math.addExact(bytes,logical)
                    require(stats.values.all{it.runs==3})
                    log("R607_OWNER OWNER="+id.name+" ENTRIES="+expected.entries.size+" BYTES="+logical+
                        " RAW_SHA256="+expected.digest+" FULL_MAP=PASS POSTCHECK=PASS "+summary(stats))
                    progress("PASS_"+id.name,index+1)
                }
                check();stage.requireUnselected(app)
                require(R549MixedGeneration.read(home)==null && R540MigrationStage.existingStageIds(app)==stages &&
                    R540SelectionStore(family).read()==production && R540SelectionStore(family,rehearsal=true).read()==rehearsal &&
                    R525Digest.FileHasher().sha(File(app.applicationInfo.sourceDir),check)==apk){"R607_FINAL_IDENTITY_CHANGED"}
                require(total.values.all{it.runs==9})
                log("R607_TOTAL ROOTS=3/3 ENTRIES=$entries FILE_BYTES=$bytes "+summary(total))
                log("R607_ROOT_POSTCHECK=PASS R607_SELECTION_UNCHANGED=PASS")
                log("R607_PRODUCTION_BACKEND=UNCHANGED R607_NORMAL_MATRIX=NOT_RUN")
            }
        }
    }
}
