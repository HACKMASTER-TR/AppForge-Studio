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
    private data class Measurement(val verified:R540PathStableGeneration.VerifiedInventory,val wall:Long,val cpu:Long)
    private fun measure(action:()->R540PathStableGeneration.VerifiedInventory):Measurement {
        val start=SystemClock.elapsedRealtimeNanos()
        val cpu=Process.getElapsedCpuTime()
        val result=action()
        return Measurement(result,(SystemClock.elapsedRealtimeNanos()-start)/1_000_000L,
            (Process.getElapsedCpuTime()-cpu).coerceAtLeast(0))
    }
    private fun ratio(a:Long,b:Long)=if(b>0)String.format(Locale.ROOT,"%.3f",a.toDouble()/b) else "NOT_MEASURED"

    internal fun run(context:Context,stageId:String,check:()->Unit,progress:(String,Int)->Unit,log:(String)->Unit){
        val app=context.applicationContext
        log("APPFORGE_R605C_FULL_VERIFICATION_TRIAL_V1")
        log("R605C_STAGE=$stageId DEVICE=${Build.MODEL} SDK=${Build.VERSION.SDK_INT}")
        log("R605C_SCOPE=LOCAL_UNSELECTED_CANDIDATE_VERIFICATION_ONLY")
        log("R605C_JVM_DEFAULT=YES R605C_RUST_WORKERS=4 R605C_WIRE=AFI1")
        log("R605C_ROUNDS=1_PAIRED_PER_OWNER ORDER=ALTERNATING CACHE=WARM_NO_DROP")
        log("R605C_SCOPE_TIMING=ROOT_ADMISSION_RAW_INVENTORY_SEAL_TOPOLOGY_CAS_ARCHIVES")
        log("R605C_COMPILER_BUILD=NOT_TESTED R605C_RAM_REDUCTION=NOT_MEASURED R605C_STORAGE_REDUCTION=NOT_MEASURED")
        require(Build.SUPPORTED_ABIS.contains("arm64-v8a"))
        BuildModuleUsage.mutationLease().use{
            val stage=R540MigrationStage.reopen(app,stageId)
            val home=stage.checkedHome(app)
            val family=requireNotNull(home.parentFile)
            RuntimeMutationLock.acquire(family).use{
                check();stage.requireUnselected(app)
                require(R549MixedGeneration.read(home)==null){"R605C_MIXED_ROOT_UNSUPPORTED"}
                val production=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                require(rehearsal.current?.stage!=stageId && rehearsal.previous?.stage!=stageId){"R605C_REHEARSAL_ROOT_PROTECTED"}
                val stages=R540MigrationStage.existingStageIds(app)
                val apk=R525Digest.FileHasher().sha(File(app.applicationInfo.sourceDir),check)
                log("R605C_STUDIO_APK_SHA256=$apk")
                // An unavailable native library never grants trial acceptance.
                // JVM remains the unchanged normal path in that situation.
                try{R605BRust.available()}catch(e:IllegalStateException){
                    log("R605C_NATIVE=UNAVAILABLE R605C_NORMAL_BACKEND=JVM R605C_TRIAL_ACCEPTANCE=NO")
                    throw e
                }
                val owners=R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}.map{it.id}
                require(owners.size==8)
                var jw=0L;var rw=0L;var jc=0L;var rc=0L;var entries=0L;var bytes=0L
                for((index,id) in owners.withIndex()){
                    check()
                    fun jvm():Measurement{
                        progress("JVM_"+id.name,index)
                        return measure{stage.rootForEvidence(app,id);stage.stableInventory(app,id,check)}
                    }
                    fun rust():Measurement{
                        progress("RUST_"+id.name,index)
                        return measure{stage.stableInventoryRustTrial(app,id,check)}
                    }
                    val (baseline,native)=if(index%2==0){
                        val j=jvm();val r=rust();j to r
                    }else{
                        val r=rust();val j=jvm();j to r
                    }
                    val expected=baseline.verified
                    require(expected.digest==native.verified.digest &&
                        expected.entries==native.verified.entries){"R605C_FULL_MAP_MISMATCH:"+id.name}
                    progress("POSTCHECK_"+id.name,index)
                    val store=RuntimeGenerationStore(stage.rootForEvidence(app,id))
                    require(store.acceptanceInventory(check)==expected.entries){"R605C_ROOT_POSTCHECK_MISMATCH:"+id.name}
                    val logical=expected.entries.values.sumOf{it.size}
                    entries=Math.addExact(entries,expected.entries.size.toLong())
                    bytes=Math.addExact(bytes,logical)
                    jw=Math.addExact(jw,baseline.wall);rw=Math.addExact(rw,native.wall)
                    jc=Math.addExact(jc,baseline.cpu);rc=Math.addExact(rc,native.cpu)
                    log("R605C_OWNER OWNER=${id.name} ENTRIES=${expected.entries.size} BYTES=$logical RAW_SHA256=${expected.digest}"+
                        " JVM_MS=${baseline.wall} RUST4_MS=${native.wall} SPEEDUP=${ratio(baseline.wall,native.wall)}"+
                        " JVM_CPU_MS=${baseline.cpu} RUST4_CPU_MS=${native.cpu} FULL_MAP=PASS SEAL_TOPOLOGY_CAS=PASS POSTCHECK=PASS")
                    progress("PASS_"+id.name,index+1)
                }
                check();stage.requireUnselected(app)
                require(R549MixedGeneration.read(home)==null && R540MigrationStage.existingStageIds(app)==stages &&
                    R540SelectionStore(family).read()==production && R540SelectionStore(family,rehearsal=true).read()==rehearsal &&
                    R525Digest.FileHasher().sha(File(app.applicationInfo.sourceDir),check)==apk){"R605C_FINAL_IDENTITY_CHANGED"}
                log("R605C_TOTAL ROOTS=8/8 ENTRIES=$entries FILE_BYTES=$bytes JVM_SUM_MS=$jw RUST4_SUM_MS=$rw SPEEDUP=${ratio(jw,rw)} JVM_SUM_CPU_MS=$jc RUST4_SUM_CPU_MS=$rc")
                log("R605C_ROOT_POSTCHECK=PASS R605C_SELECTION_UNCHANGED=PASS")
                log("R605C_PRODUCTION_BACKEND=UNCHANGED R605C_NORMAL_MATRIX=NOT_RUN")
            }
        }
    }
}
