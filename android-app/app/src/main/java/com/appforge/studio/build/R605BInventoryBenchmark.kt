package com.appforge.studio.build

import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Compare the existing JVM raw inventory with independent Rust raw inventory.
 * All normal seal/topology/CAS verification remains JVM-authoritative.
 * No guest execution, restoration, clone, object conversion or deletion. */
internal object R605BInventoryBenchmark {
    private const val ROUNDS=3
    private data class Sample(val wall:Long,val cpu:Long,val pssBefore:Long,val pssAfter:Long,
        val pssMax:Long,val thermalBefore:Int,val thermalAfter:Int)
    private fun pss():Long=runCatching{Debug.getPss()}.getOrDefault(-1L).takeIf{it>0}?:-1L
    private fun thermal(app:Context):Int=if(Build.VERSION.SDK_INT>=29)
        runCatching{requireNotNull(app.getSystemService(PowerManager::class.java)).currentThermalStatus}.getOrDefault(-1) else -1
    private fun snapshot(store:RuntimeGenerationStore,entries:Map<String,RuntimeGenerationStore.Entry>):R605BRust.Result =
        R605BRust.Result(store.treeDigest(entries),entries.size,entries.values.sumOf{it.size})
    private fun verified(app:Context,stage:R540MigrationStage,id:OfflineModuleId,check:()->Unit):R605BRust.Result {
        val v=stage.stableInventory(app,id,check)
        return R605BRust.Result(v.digest,v.entries.size,v.entries.values.sumOf{it.size})
    }
    private fun measure(app:Context,action:()->Unit):Sample{
        val before=pss()
        val peak=AtomicLong(before)
        val temp=thermal(app)
        val done=AtomicBoolean(false)
        val sampler=Thread({
            while(!done.get()){
                try{Thread.sleep(500L)}catch(_:InterruptedException){break}
                if(!done.get()){
                    val value=pss()
                    if(value>0)peak.accumulateAndGet(value){a,b->maxOf(a,b)}
                }
            }
        },"r605b-pss")
        sampler.isDaemon=true
        sampler.start()
        val cpu=Process.getElapsedCpuTime()
        val start=SystemClock.elapsedRealtimeNanos()
        var end=0L
        var cpuEnd=0L
        try{action()}finally{
            end=SystemClock.elapsedRealtimeNanos()
            cpuEnd=Process.getElapsedCpuTime()
            done.set(true);sampler.interrupt();sampler.join()
        }
        val after=pss()
        return Sample((end-start)/1_000_000L,(cpuEnd-cpu).coerceAtLeast(0L),before,after,
            maxOf(before,after,peak.get()),temp,thermal(app))
    }
    private fun sampleLine(owner:String,lang:String,workers:Int,round:Int,s:Sample):String =
        "R605B_SAMPLE OWNER=$owner LANG=$lang WORKERS=$workers ROUND=$round WALL_MS=${s.wall} APP_CPU_MS=${s.cpu}"+
            " APP_PSS_BEFORE_KIB=${s.pssBefore} APP_PSS_AFTER_KIB=${s.pssAfter} APP_PSS_SAMPLED_MAX_KIB=${s.pssMax}"+
            " THERMAL_BEFORE=${s.thermalBefore} THERMAL_AFTER=${s.thermalAfter} CORRECTNESS=PASS"
    private fun median(values:List<Long>):Long{require(values.size==ROUNDS);return values.sorted()[ROUNDS/2]}
    private fun ratio(a:Long,b:Long):String=if(b>0)String.format(Locale.ROOT,"%.3f",a.toDouble()/b) else "NOT_MEASURED"

    internal fun run(context:Context,stageId:String,check:()->Unit,progress:(String,Int)->Unit,log:(String)->Unit){
        val app=context.applicationContext
        require(Build.SUPPORTED_ABIS.contains("arm64-v8a"))
        log("APPFORGE_R605B_REAL_ROOT_BENCHMARK_V1")
        log("R605B_STAGE=$stageId")
        log("R605B_DEVICE=${Build.MODEL} SDK=${Build.VERSION.SDK_INT} ABI=arm64-v8a CPU_CORES=${Runtime.getRuntime().availableProcessors()}")
        log("R605B_SCOPE=VERIFIED_LOCAL_RAW_GUEST_ROOTS_ONLY")
        log("R605B_JVM=EXISTING_RUNTIME_GENERATION_STORE_SHA256 RUST=SHA2_0.11.0_CPU_FEATURE_AUTODETECT")
        log("R605B_CACHE=WARM_NO_DROP ROUNDS=$ROUNDS ORDER=ALTERNATING PROCESS_STARTUP=EXCLUDED")
        log("R605B_RESOURCE_SCOPE=APP_PROCESS_WALL_CPU_AND_SAMPLED_PSS_SHARED_PROCESS_NOT_ISOLATED_PEAK_RSS")
        log("R605B_PSS_INTERVAL_MS=500 PSS_UNAVAILABLE=-1 THERMAL_SNAPSHOT_UNAVAILABLE=-1")
        log("R605B_COMPILER_BUILD=NOT_TESTED R605B_DEPENDENCY_RESOLUTION=NOT_TESTED")
        log("R605B_CAS_GZIP_COPY=NOT_TESTED R605B_STORAGE_REDUCTION=NOT_MEASURED R605B_IO_WAIT=NOT_MEASURED")
        BuildModuleUsage.mutationLease().use{
            val stage=R540MigrationStage.reopen(app,stageId)
            val home=stage.checkedHome(app)
            val family=requireNotNull(home.parentFile)
            RuntimeMutationLock.acquire(family).use{
                check()
                stage.requireUnselected(app)
                require(R549MixedGeneration.read(home)==null){"R605B_MIXED_ROOT_UNSUPPORTED"}
                val production=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                val stages=R540MigrationStage.existingStageIds(app)
                val apk=R525Digest.FileHasher().sha(File(app.applicationInfo.sourceDir),check)
                log("R605B_STUDIO_APK_SHA256="+apk)
                R605BRust.available()
                val owners=R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}.map{it.id}
                require(owners.size==8)
                var jvmWall=0L;var rustWall=0L;var jvmCpu=0L;var rustCpu=0L
                var totalBytes=0L;var totalEntries=0L
                for((index,id) in owners.withIndex()){
                    check();progress("VERIFY_"+id.name,index)
                    val root=stage.rootForEvidence(app,id)
                    val expected=verified(app,stage,id,check)
                    val store=RuntimeGenerationStore(root)
                    log("R605B_ROOT OWNER=${id.name} ENTRIES=${expected.entries} LOGICAL_FILE_BYTES=${expected.bytes} RAW_SHA256=${expected.digest}")
                    val jvm=ArrayList<Sample>();val rust=ArrayList<Sample>()
                    fun runJvm(round:Int){
                        progress("JVM_"+id.name+"_"+round,index)
                        val sample=measure(app){
                            val actual=snapshot(store,store.acceptanceInventory(check))
                            require(actual==expected){"R605B_JVM_RAW_MISMATCH:"+id.name}
                        }
                        jvm.add(sample);log(sampleLine(id.name,"JVM",1,round,sample));check()
                    }
                    fun runRust(round:Int,workers:Int,primary:Boolean){
                        progress("RUST"+workers+"_"+id.name+"_"+round,index)
                        val sample=measure(app){
                            val actual=R605BRust.scan(root,workers,check)
                            require(actual==expected){"R605B_RUST_RAW_MISMATCH:"+id.name}
                        }
                        if(primary)rust.add(sample)
                        log(sampleLine(id.name,"RUST",workers,round,sample));check()
                    }
                    for(round in 1..ROUNDS){
                        if((index+round)%2==0){runJvm(round);runRust(round,4,true)}
                        else{runRust(round,4,true);runJvm(round)}
                    }
                    if(id==OfflineModuleId.EXPO_REACT_NATIVE){
                        log("R605B_EXPO_WORKER_EXPLORATION=ONE_SAMPLE_EACH")
                        runRust(1,1,false);runRust(1,8,false)
                    }
                    progress("POSTCHECK_"+id.name,index)
                    require(verified(app,stage,id,check)==expected){"R605B_ROOT_POSTCHECK_MISMATCH:"+id.name}
                    val jw=median(jvm.map{it.wall});val rw=median(rust.map{it.wall})
                    val jc=median(jvm.map{it.cpu});val rc=median(rust.map{it.cpu})
                    jvmWall=Math.addExact(jvmWall,jw);rustWall=Math.addExact(rustWall,rw)
                    jvmCpu=Math.addExact(jvmCpu,jc);rustCpu=Math.addExact(rustCpu,rc)
                    totalBytes=Math.addExact(totalBytes,expected.bytes);totalEntries=Math.addExact(totalEntries,expected.entries.toLong())
                    log("R605B_OWNER OWNER=${id.name} JVM_MEDIAN_MS=$jw RUST4_MEDIAN_MS=$rw SPEEDUP=${ratio(jw,rw)}"+
                        " JVM_CPU_MEDIAN_MS=$jc RUST4_CPU_MEDIAN_MS=$rc CPU_RATIO=${ratio(jc,rc)} POSTCHECK=PASS")
                    progress("PASS_"+id.name,index+1)
                }
                check()
                stage.requireUnselected(app)
                require(R549MixedGeneration.read(home)==null && R540MigrationStage.existingStageIds(app)==stages &&
                    R540SelectionStore(family).read()==production &&
                    R540SelectionStore(family,rehearsal=true).read()==rehearsal &&
                    R525Digest.FileHasher().sha(File(app.applicationInfo.sourceDir),check)==apk){"R605B_FINAL_IDENTITY_CHANGED"}
                log("R605B_TOTAL ROOTS=8/8 ENTRIES=$totalEntries FILE_BYTES=$totalBytes JVM_SUM_MEDIAN_MS=$jvmWall RUST4_SUM_MEDIAN_MS=$rustWall SPEEDUP=${ratio(jvmWall,rustWall)}"+
                    " JVM_SUM_CPU_MS=$jvmCpu RUST4_SUM_CPU_MS=$rustCpu CPU_RATIO=${ratio(jvmCpu,rustCpu)}")
                log("R605B_ROOT_POSTCHECK=PASS R605B_SELECTION_UNCHANGED=PASS")
            }
        }
    }
}
