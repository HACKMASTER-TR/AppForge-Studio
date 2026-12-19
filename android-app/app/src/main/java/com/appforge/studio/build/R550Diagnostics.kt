package com.appforge.studio.build

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import com.appforge.studio.BuildConfig
import java.io.File
import java.io.OutputStream
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Local observability, not an installer, watchdog or activation credential.
 * Persistent rows contain only typed fields and numeric metrics. No raw logs,
 * commands, project names, environment variables, URLs or credentials. */
internal object R550Diagnostics {
    enum class Source { APP, MODULE, BUILD, OFFLINE, OPERATION, SERVICE }
    enum class Outcome { STARTED, PROGRESS, PASS, FAIL, CANCELED, UNKNOWN }
    enum class Category { NONE, UNKNOWN, MEMORY, STORAGE, PERMISSION, INTEGRITY, TLS, DNS,
        NETWORK, RATE_LIMIT, AUTH, OFFLINE_CACHE, DEPENDENCY, TIMEOUT, GUEST_EXIT,
        NATIVE_LINK, CRASH, ANR, IO, CANCELED }
    internal data class Event(val time:Long,val pid:Int,val source:Source,val outcome:Outcome,
        val category:Category,val module:OfflineModuleId?,val cpuMs:Long,val heapBytes:Long)
    private const val LIMIT=128
    private const val MAX_REPORT=64*1024
    private const val PREF="r550-diagnostics-v1"
    private val lock=ReentrantLock()
    @Volatile private var context:Context?=null
    @Synchronized fun initialize(app:Context){
        if(context!=null)return
        context=app.applicationContext
        val prior=Thread.getDefaultUncaughtExceptionHandler()
        // Preserve Android's original fatal termination behavior.
        if(prior!=null)Thread.setDefaultUncaughtExceptionHandler{thread,error->
            try{event(Source.APP,Outcome.FAIL,classify(error))}
            catch(_:Throwable){}
            finally{prior.uncaughtException(thread,error)}
        }
        event(Source.APP,Outcome.STARTED)
    }
    internal fun classifyText(raw:String):Category{
        val s=raw.take(16384).lowercase(java.util.Locale.ROOT)
        return when{
            "outofmemory" in s || "out of memory" in s || "java heap space" in s->Category.MEMORY
            "no space left" in s || "enospc" in s || "insufficient storage" in s->Category.STORAGE
            "checksum mismatch" in s || "hash mismatch" in s || "signature invalid" in s ||
                "seal_changed" in s || "seal_mismatch" in s->Category.INTEGRITY
            "permission denied" in s || "accessdeniedexception" in s || "securityexception" in s->Category.PERMISSION
            "unsatisfiedlinkerror" in s || "dlopen failed" in s->Category.NATIVE_LINK
            else->when(GradleFailureDiagnostics.classify(s)){
                "TLS_TRUST","AGP_JVM_TLS","AGP_MAVEN_TLS"->Category.TLS
                "INTEGRITY"->Category.INTEGRITY
                "HTTP_AUTH","AGP_MAVEN_HTTP_AUTH"->Category.AUTH
                "HTTP_RATE_LIMIT","AGP_MAVEN_HTTP_RATE_LIMIT"->Category.RATE_LIMIT
                "DNS","AGP_JVM_DNS","AGP_MAVEN_DNS"->Category.DNS
                "NETWORK_TIMEOUT","AGP_JVM_TIMEOUT","AGP_MAVEN_TIMEOUT"->Category.TIMEOUT
                "NETWORK_RESET","HTTP_UPSTREAM","AGP_JVM_CONNECT","AGP_MAVEN_CONNECT","AGP_MAVEN_HTTP_UPSTREAM"->Category.NETWORK
                "GRADLE_OFFLINE_CACHE_MISS"->Category.OFFLINE_CACHE
                "AGP_PLUGIN_UNRESOLVED","CHAQUOPY_PLUGIN_UNRESOLVED","AGP_ARTIFACT_UNRESOLVED","HTTP_NOT_FOUND"->Category.DEPENDENCY
                else->if("r541_network_on" in s)Category.NETWORK else Category.UNKNOWN
            }
        }
    }
    internal fun classify(t:Throwable):Category{
        for(cause in generateSequence(t){it.cause}.take(5)){
            val direct=when(cause){
                is OutOfMemoryError->Category.MEMORY
                is UnsatisfiedLinkError->Category.NATIVE_LINK
                is java.util.concurrent.CancellationException->Category.CANCELED
                is java.net.UnknownHostException->Category.DNS
                is javax.net.ssl.SSLException->Category.TLS
                is java.net.SocketTimeoutException->Category.TIMEOUT
                is SecurityException->Category.PERMISSION
                else->classifyText(cause.message.orEmpty())
            }
            if(direct!=Category.UNKNOWN)return direct
        }
        return if(t is java.io.IOException)Category.IO else if(t is Error)Category.CRASH else Category.UNKNOWN
    }
    internal fun encode(e:Event):String=listOf(e.time,e.pid,e.source.name,e.outcome.name,e.category.name,
        e.module?.name?:"-",e.cpuMs,e.heapBytes).joinToString("\t")
    internal fun decode(raw:String):List<Event>{
        require(raw.length<=64*1024)
        if(raw.isEmpty())return emptyList()
        val rows=raw.split('\n');require(rows.size<=LIMIT)
        return rows.map{line->
            val p=line.split('\t');require(p.size==8)
            Event(p[0].toLong(),p[1].toInt(),Source.valueOf(p[2]),Outcome.valueOf(p[3]),Category.valueOf(p[4]),
                if(p[5]=="-")null else OfflineModuleId.valueOf(p[5]),p[6].toLong(),p[7].toLong())
                .also{require(it.time>=0 && it.pid>0 && it.cpuMs>=0 && it.heapBytes>=0 && encode(it)==line)}
        }
    }
    internal fun append(old:List<Event>,event:Event):List<Event> = (old+event).takeLast(LIMIT)
    fun event(source:Source,outcome:Outcome,category:Category=Category.NONE,module:OfflineModuleId?=null){
        val app=context?:return
        // Best effort; diagnostic failure cannot block the original operation.
        if(!lock.tryLock())return
        try{
            val p=app.getSharedPreferences(PREF,Context.MODE_PRIVATE)
            val old=decode(p.getString("events","").orEmpty())
            val runtime=Runtime.getRuntime()
            val next=Event(System.currentTimeMillis(),Process.myPid(),source,outcome,category,module,
                Process.getElapsedCpuTime().coerceAtLeast(0L),(runtime.totalMemory()-runtime.freeMemory()).coerceAtLeast(0L))
            if(!p.edit().putString("events",append(old,next).joinToString("\n",transform=::encode)).commit())
                android.util.Log.w("AppForgeR550","EVENT_WRITE_FAILED")
        }catch(_:Exception){android.util.Log.w("AppForgeR550","EVENT_RECORD_UNAVAILABLE")}
        finally{lock.unlock()}
    }
    fun failure(t:Throwable,module:OfflineModuleId?=null)=event(Source.OPERATION,Outcome.FAIL,classify(t),module)
    fun module(e:ModuleProgress){
        val outcome=when(e.phase){
            ModulePhase.ERROR->Outcome.FAIL
            ModulePhase.CANCELED,ModulePhase.PAUSED->Outcome.CANCELED
            else->Outcome.PROGRESS
        }
        val category=when(OperationDiagnostics.errorCode(e)){
            "TLS_FAILURE"->Category.TLS
            "IO_FAILURE"->Category.IO
            "NETWORK_WAIT","NETWORK_POLICY","TRANSFER_RETRY"->Category.NETWORK
            "CANCELLED","USER_STOP"->Category.CANCELED
            else->Category.NONE
        }
        event(Source.MODULE,outcome,category,e.moduleId)
    }
    fun operationReport(report:String){
        val keys=setOf("R540_PREPARATION","R540_BUILD_MATRIX","R541_INTEGRATION_BUILD",
            "R541_PYTHON_BUILD","R547_EXPO_BUILD","R549_DONOR_PROBE","R549_SELECTION_REHEARSAL",
            "R549_GC_REVIEW","R549_GC_APPLY")
        val states=report.lineSequence().mapNotNull{
            val k=it.substringBefore('=')
            if(k in keys)it.substringAfter('=') else null
        }.toList()
        val outcome=when{
            "FAIL" in states || report.startsWith("APPFORGE_R540_FAILURE_V1")->Outcome.FAIL
            "CANCELED" in states->Outcome.CANCELED
            "PASS" in states->Outcome.PASS
            else->Outcome.UNKNOWN
        }
        event(Source.OPERATION,outcome,if(outcome==Outcome.FAIL)classifyText(report) else Category.NONE)
    }
    internal fun suggestion(category:Category):String=when(category){
        Category.MEMORY->"Reduce concurrent builds; inspect memory pressure and Android exit reason."
        Category.STORAGE->"Inspect free space and verified GC preview; do not delete motor roots."
        Category.INTEGRITY->"Reverify signed inputs and seals; retain existing roots."
        Category.PERMISSION->"Review Android permissions and contained file paths."
        Category.TLS,Category.DNS,Category.NETWORK,Category.RATE_LIMIT,Category.AUTH->
            "Inspect network/pinned endpoint evidence; never disable TLS or signature checks."
        Category.OFFLINE_CACHE,Category.DEPENDENCY->"Check pinned dependency and offline cache evidence before retry."
        Category.NATIVE_LINK,Category.CRASH,Category.ANR->"Inspect exit history and last stage; preserve crash evidence."
        Category.TIMEOUT,Category.GUEST_EXIT,Category.IO->"Inspect last build stage and recorded error code; retry only with consent."
        else->"No verified cause-specific action."
    }
    private fun resourceReport(app:Context):String=buildString{
        val am=app.getSystemService(ActivityManager::class.java)
        val mem=am?.let{ActivityManager.MemoryInfo().also(it::getMemoryInfo)}
        val runtime=Runtime.getRuntime()
        val thermal=if(Build.VERSION.SDK_INT>=29)runCatching{app.getSystemService(PowerManager::class.java)?.currentThermalStatus}.getOrNull() else null
        appendLine("RAM_TOTAL_BYTES="+(mem?.totalMem?:-1))
        appendLine("RAM_AVAILABLE_BYTES="+(mem?.availMem?:-1))
        appendLine("RAM_LOW="+(mem?.lowMemory?.toString()?:"UNKNOWN"))
        appendLine("HEAP_USED_BYTES="+(runtime.totalMemory()-runtime.freeMemory()))
        appendLine("HEAP_MAX_BYTES="+runtime.maxMemory())
        appendLine("APP_PSS_KB="+runCatching{Debug.getPss()}.getOrDefault(-1L))
        appendLine("APP_CPU_CUMULATIVE_MS="+Process.getElapsedCpuTime())
        appendLine(com.appforge.studio.ai.LocalModelTiming.report())
        appendLine("CPU_CORES_AVAILABLE="+runtime.availableProcessors())
        appendLine("THERMAL_STATUS="+(thermal?.toString()?:"UNAVAILABLE"))
        appendLine("THERMAL_SCOPE=SNAPSHOT_ONLY")
        val policy=R546ResourcePolicy.decide(mem?.availMem?.takeIf{it>=0},mem?.lowMemory,
            thermal?.takeIf{it in 0..6},runtime.availableProcessors().coerceAtLeast(1),
            R546ResourcePolicy.installBaseline(mem?.availMem))
        appendLine("RESOURCE_PRESSURE="+policy.state.name)
        appendLine("PRIVATE_FREE_BYTES="+app.noBackupFilesDir.usableSpace)
        appendLine("PRIVATE_TOTAL_BYTES="+app.noBackupFilesDir.totalSpace)
        val cm=app.getSystemService(ConnectivityManager::class.java)
        val caps=cm?.activeNetwork?.let{cm.getNetworkCapabilities(it)}
        appendLine("ACTIVE_NETWORK="+(if(cm==null)"UNKNOWN" else if(caps==null)"NONE_OR_UNAVAILABLE" else "PRESENT"))
        appendLine("NETWORK_VALIDATED="+(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)?.toString()?:"UNKNOWN"))
        appendLine("DNS_TLS_PROBE=NOT_RUN")
        appendLine("GUEST_CPU_SYSTEM_CPU_IO_WAIT=NOT_MEASURED")
    }
    fun report(app:Context):String{
        val sections=ArrayList<String>()
        fun section(name:String,read:()->String){
            sections.add("["+name+"]\n"+try{read().take(24000)}catch(e:Exception){"UNAVAILABLE "+e.javaClass.simpleName})
        }
        section("DEVICE"){
            "MODEL="+Build.MODEL+"\nSDK="+Build.VERSION.SDK_INT+"\nABI="+Build.SUPPORTED_ABIS.joinToString(",")+
                "\nAPP_VERSION="+BuildConfig.VERSION_NAME+"\nAPP_VERSION_CODE="+BuildConfig.VERSION_CODE
        }
        section("RESOURCES"){resourceReport(app)}
        section("CRASH"){R549CrashJournal.report(app,false)?: "NOT_RECORDED"}
        section("MODULE_JOURNAL"){
            val file=RecoveryPathAnchor.androidPlatformPath(File(app.noBackupFilesDir,"offline-module-v3/operation.json"))
            val j=ModuleOperationJournal(file)
            val rows=j.restoreStrict()
            buildString{
                for(id in OfflineModuleId.entries){
                    val e=rows[id]
                    appendLine(id.name+" JOURNAL_PHASE="+(e?.phase?.name?:"NOT_RECORDED")+" ELAPSED_MS="+(e?.elapsedMs?:0))
                }
                appendLine("JOURNAL_READINESS_AUTHORITY=NO")
                j.history().forEach{appendLine(it)}
            }
        }
        section("BUILD_JOURNAL"){R516BuildJournal.latestReport(app)}
        section("CANDIDATE_GENERATIONS"){
            BuildModuleUsage.mutationLease().use{
                val stages=R540MigrationStage.existingStageIds(app)
                buildString{
                    appendLine("STAGES="+stages.size)
                    for(id in stages.take(16)){
                        val home=R540MigrationStage.reopen(app,id).checkedHome(app)
                        val j=R549UpdateTransaction.read(home)
                        val route=R549MixedGeneration.read(home)
                        appendLine(id+" JOURNAL="+(if(j==null)"LEGACY" else j.completed.size.toString()+"/"+R548EngineSpec.installOrder.size)+
                            " REFERENCED_OWNERS="+(route?.refs?.size?:0))
                    }
                    appendLine("FULL_SEAL_AND_ARTIFACT_ACCEPTANCE=NOT_RUN")
                }
            }
        }
        section("EVENT_HISTORY"){
            val rows=decode(app.getSharedPreferences(PREF,Context.MODE_PRIVATE).getString("events","").orEmpty())
            buildString{
                appendLine("EVENTS="+rows.size+" MAX="+LIMIT+" DELIVERY=BEST_EFFORT")
                for(e in rows)appendLine(encode(e))
                appendLine("FAILURE_HINTS=PATTERN_BASED_NOT_PROVEN_ROOT_CAUSE")
                for(category in rows.filter{it.outcome==Outcome.FAIL}.map{it.category}.distinct().take(12))
                    appendLine(category.name+": "+suggestion(category))
            }
        }
        val body=sections.joinToString("\n\n").take(MAX_REPORT-512)
        return "APPFORGE_R550_DIAGNOSTICS_V1\n"+body+
            "\n\nADB=NOT_REQUIRED\nUPLOAD=NO\nRAW_PROJECT_LOGS=NOT_COLLECTED\nPRODUCTION_ACTIVATION=NO\n"
    }
    fun writeZip(out:OutputStream,report:String){
        require(report.startsWith("APPFORGE_R550_DIAGNOSTICS_V1\n") && report.length<=MAX_REPORT)
        ZipOutputStream(out).use{zip->
            zip.putNextEntry(ZipEntry("diagnostics.txt"))
            zip.write(report.toByteArray(Charsets.UTF_8));zip.closeEntry()
        }
    }
}
