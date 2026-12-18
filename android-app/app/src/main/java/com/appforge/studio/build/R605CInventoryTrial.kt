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

    private fun summary(stats:Map<R606Backend,Stats>):String{
        val j=stats.getValue(R606Backend.JVM1)
        val r=stats.getValue(R606Backend.RUST1)
        val p=stats.getValue(R606Backend.RUST4)
        return stats.entries.joinToString(" "){(backend,s)->backend.name+"_SUM_MS="+s.wall+" "+backend.name+"_CPU_MS="+s.cpu}+
            " SINGLE_SPEEDUP="+ratio(j.wall,r.wall)+" RUST4_SPEEDUP="+ratio(j.wall,p.wall)+" PARALLEL_SPEEDUP="+ratio(r.wall,p.wall)
    }

    internal fun run(context:Context,stageId:String,check:()->Unit,progress:(String,Int)->Unit,log:(String)->Unit){
        val app=context.applicationContext
        log("APPFORGE_R606_FULL_VERIFICATION_TRIAL_V1")
        log("R606_STAGE=$stageId DEVICE=${Build.MODEL} SDK=${Build.VERSION.SDK_INT}")
        log("R606_SCOPE=LOCAL_UNSELECTED_CANDIDATE_VERIFICATION_ONLY")
        log("R606_JVM_DEFAULT=YES BACKENDS=JVM1,RUST1,RUST4 R606_WIRE=AFP1_AFI1")
        log("R606_ROUNDS=2_PER_BACKEND ORDER=ROTATED_THEN_REVERSED CACHE=WARM_NO_DROP")
        log("R606_SCOPE_TIMING=ROOT_ADMISSION_RAW_INVENTORY_SEAL_TOPOLOGY_CAS_ARCHIVES")
        log("R606_COMPILER_BUILD=NOT_TESTED R606_RAM_REDUCTION=NOT_MEASURED R606_STORAGE_REDUCTION=NOT_MEASURED")
        log("R606_RESOURCES=APP_PROCESS_CPU PSS_KIB=BEFORE_AFTER_SHARED THERMAL=STATUS_SNAPSHOTS UNAVAILABLE=-1")
        log("R606_HASH_SCOPE=FILE_OPEN_READ_SHA_WORKER_SUM_OVERLAPS_SCAN R606_TIMES=SUM_OF_TWO_ROUNDS")
        require(Build.SUPPORTED_ABIS.contains("arm64-v8a"))
        BuildModuleUsage.mutationLease().use{
            val stage=R540MigrationStage.reopen(app,stageId)
            val home=stage.checkedHome(app)
            val family=requireNotNull(home.parentFile)
            RuntimeMutationLock.acquire(family).use{
                check();stage.requireUnselected(app)
                require(R549MixedGeneration.read(home)==null){"R606_MIXED_ROOT_UNSUPPORTED"}
                val production=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                require(rehearsal.current?.stage!=stageId && rehearsal.previous?.stage!=stageId){"R606_REHEARSAL_ROOT_PROTECTED"}
                val stages=R540MigrationStage.existingStageIds(app)
                val apk=R525Digest.FileHasher().sha(File(app.applicationInfo.sourceDir),check)
                log("R606_STUDIO_APK_SHA256=$apk")
                // An unavailable native library never grants trial acceptance.
                // JVM remains the unchanged normal path in that situation.
                try{R605BRust.available()}catch(e:IllegalStateException){
                    log("R606_NATIVE=UNAVAILABLE R606_NORMAL_BACKEND=JVM R606_TRIAL_ACCEPTANCE=NO")
                    throw e
                }
                val owners=R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}.map{it.id}
                require(owners.size==8)
                val total=R606Backend.values().associateWith{Stats()}
                var entries=0L;var bytes=0L
                for((index,id) in owners.withIndex()){
                    check()
                    val stats=R606Backend.values().associateWith{Stats()}
                    var reference:R540PathStableGeneration.VerifiedInventory?=null
                    for(round in 1..2){
                        for((position,backend) in R606Profile.order(index,round).withIndex()){
                            check()
                            progress(backend.name+"_"+id.name+"_"+round,index)
                            val memory=pss();val temp=thermal(app)
                            val cpu=Process.getElapsedCpuTime()
                            val start=SystemClock.elapsedRealtimeNanos()
                            val profile=R606Profile(backend)
                            val actual=stage.stableInventoryTrial(app,id,check,profile)
                            profile.mark("FINAL_GUARDS")
                            val elapsed=(SystemClock.elapsedRealtimeNanos()-start)/1000000L
                            val cpuMs=Process.getElapsedCpuTime()-cpu
                            val after=pss();val endTemp=thermal(app)
                            val prior=reference
                            if(prior==null)reference=actual
                            else require(prior.digest==actual.digest && prior.entries==actual.entries){"R606_FULL_MAP_MISMATCH:"+id.name}
                            stats.getValue(backend).add(elapsed,cpuMs)
                            total.getValue(backend).add(elapsed,cpuMs)
                            log("R606_SAMPLE OWNER="+id.name+" ROUND="+round+" POSITION="+(position+1)+" BACKEND="+backend.name+
                                " WALL_MS="+elapsed+" APP_CPU_MS="+cpuMs+" PSS_BEFORE_KIB="+memory+" PSS_AFTER_KIB="+after+
                                " THERMAL_BEFORE="+temp+" THERMAL_AFTER="+endTemp+" "+profile.report()+" SEAL_TOPOLOGY_CAS=PASS")
                        }
                    }
                    val expected=requireNotNull(reference)
                    progress("POSTCHECK_"+id.name,index)
                    val store=RuntimeGenerationStore(stage.rootForEvidence(app,id))
                    require(store.acceptanceInventory(check)==expected.entries){"R606_ROOT_POSTCHECK_MISMATCH:"+id.name}
                    val logical=expected.entries.values.sumOf{it.size}
                    entries=Math.addExact(entries,expected.entries.size.toLong())
                    bytes=Math.addExact(bytes,logical)
                    require(stats.values.all{it.runs==2})
                    log("R606_OWNER OWNER="+id.name+" ENTRIES="+expected.entries.size+" BYTES="+logical+
                        " RAW_SHA256="+expected.digest+" FULL_MAP=PASS POSTCHECK=PASS "+summary(stats))
                    progress("PASS_"+id.name,index+1)
                }
                check();stage.requireUnselected(app)
                require(R549MixedGeneration.read(home)==null && R540MigrationStage.existingStageIds(app)==stages &&
                    R540SelectionStore(family).read()==production && R540SelectionStore(family,rehearsal=true).read()==rehearsal &&
                    R525Digest.FileHasher().sha(File(app.applicationInfo.sourceDir),check)==apk){"R606_FINAL_IDENTITY_CHANGED"}
                require(total.values.all{it.runs==16})
                log("R606_TOTAL ROOTS=8/8 ENTRIES=$entries FILE_BYTES=$bytes "+summary(total))
                log("R606_ROOT_POSTCHECK=PASS R606_SELECTION_UNCHANGED=PASS")
                log("R606_PRODUCTION_BACKEND=UNCHANGED R606_NORMAL_MATRIX=NOT_RUN")
            }
        }
    }
}
