package com.appforge.studio.build

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.appforge.studio.AppForgeBuildNumberStore
import com.appforge.studio.model.ProjectDraft
import com.appforge.studio.model.SigningMode
import com.appforge.studio.model.SourceMode
import com.appforge.studio.terminal.LinuxShellEngine
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

internal data class DeviceBuildStart(
    val id: String,
    val buildNo: Long
)

internal data class DeviceBuildSnapshot(
    val id: String,
    val buildNo: Long,
    val status: String,
    val progress: Int,
    val logs: List<String>,
    val preflight: List<String>,
    val apk: File?,
    val aab: File?,
    val exe: File?
)

object DeviceBuildEngine {
    private data class JobState(
        val id: String,
        val buildNo: Long,
        val rustWorkflow: Boolean = false,
        val journal: R516BuildJournal? = null,
        val expoDeadline: R521ExpoDeadline? = null,
        val preflight: CopyOnWriteArrayList<String> = CopyOnWriteArrayList(),
        @Volatile var offline: Boolean = false,
        @Volatile var packedExpoClone: Boolean = false,
        @Volatile var packedNodeAndroidClone: Boolean = false,
        @Volatile var packedRustPythonClone: Boolean = false,
        @Volatile var r531PackedOwner: OfflineModuleId? = null,
        val r542CandidateStage:String?=null,
        @Volatile var r542Checkpoint:(()->Unit)?=null,
        @Volatile var r542Handoff:Pair<File,R542WebHandoff.Proof>?=null,
        @Volatile var r544CandidateCacheIdentity:String?=null,
        @Volatile var r544CacheHome:File?=null,
        @Volatile var r544CacheScratch:File?=null,
        val r544Pending:MutableList<R544ScopedDirectoryCache.Pending> = mutableListOf(),
        @Volatile var r527TaskCache: R527TaskCache.Session? = null,
        @Volatile var r528NativeCache: R527TaskCache.Session? = null,
        @Volatile var r528SourceSeal: String? = null,
        @Volatile var executionFinished:Boolean=false,
        @Volatile var transferFile:File?=null,
        @Volatile var apk: File? = null,
        @Volatile var aab: File? = null,
        @Volatile var exe: File? = null,
        @Volatile var windowsArtifactKind: DeviceArtifactKind? = null,
        @Volatile var shell: LinuxShellEngine? = null,
        @Volatile var shellSessionId: String? = null
    ) : DeviceBuildTerminalState()

    private val jobs = ConcurrentHashMap<String, JobState>()
    private val executor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "AppForgeDeviceBuild").apply { isDaemon = true }
    }

    /* APPFORGE_EVENT_DRIVEN_BUILD_PROGRESS_V1 */
    private fun advanceProgress(state: JobState, value: Int, status: String? = null) {
        state.advance(value, status)
    }

    internal fun start(
        context: Context,
        draft: ProjectDraft,
        projectZip: File?,
        preparationPermit:BuildModuleUsage.PreparationPermit?=null,
        preparationRoot:File?=null,
        reservedBuildNo:Long?=null,
        candidateStageId:String?=null,
        candidateApproved:Boolean=false
    ): DeviceBuildStart {
        val r522SubmittedNs = System.nanoTime()
        val effectiveDraft = if(preparationPermit!=null && preparationRoot!=null) draft
            else draft.copy(allowDependencyDownloads=false)

        /*
         * OFFLINE_BUILD_PREFLIGHT_GATE_V1
         */
        if(preparationRoot!=null){
            require(preparationPermit!=null && preparationRoot.isDirectory && preparationRoot.absoluteFile==preparationRoot.canonicalFile)
            require(preparationRoot.name.matches(Regex("\\.v3-stage-[0-9a-f-]{36}")) && preparationRoot.parentFile.canonicalFile==OfflineBuildPackManager.runtimeRootfs(context)?.parentFile?.canonicalFile)
        }
        if(candidateStageId!=null){
            require(com.appforge.studio.BuildConfig.DEBUG && candidateApproved &&
                preparationPermit==null && preparationRoot==null && projectZip==null){"R542_EXPLICIT_DIAGNOSTIC_REQUIRED"}
        }
        if(candidateStageId==null && preparationRoot==null && !FastHtmlApkPolicy.isCandidate(effectiveDraft))OfflineBuildPackManager.recoverPending(context)
        val moduleLease=BuildModuleUsage.buildLease(preparationPermit)
        try {
        if(candidateStageId==null)OfflineBuildPackManager
            .requireReadyForBuild(
                context.applicationContext,
                effectiveDraft
            )

        val id = "local-" + UUID.randomUUID().toString().replace("-", "").take(20)
        val buildNo =
            R501BuildIdentity.engineNumber(reservedBuildNo) {
                AppForgeBuildNumberStore.next(context.applicationContext)
            }
        val state = JobState(id = id, buildNo = buildNo,r542CandidateStage=candidateStageId,
            rustWorkflow = preparationPermit == null && RustProjectPolicy.hasRust(effectiveDraft),
            journal = if(preparationPermit==null) R516BuildJournal(context.applicationContext,id,buildNo) else null,
            expoDeadline = if (preparationPermit == null && effectiveSourceEngine(effectiveDraft) == "expo") R521ExpoDeadline(System.nanoTime()) else null)
        state.journal?.stage("worker-queued")
        state.preflight.add("✅ Build cihaz üzerinde çalışacak.")
        state.preflight.add("✅ Clean Device Build Runtime V3 • Terminal Linux ortamından izole.")
        jobs[id] = state

        executor.execute {
            var workerFailure:String?=null
            var resourceLease:java.io.Closeable?=null
            val workerStarted=System.nanoTime()
            state.journal?.stage("worker-start")
            try {
                checkCancelled(state)
                val app=context.applicationContext
                // Normal debug workers now share a conservative resource gate.
                // Preparation owns a distinct exclusive permit; do not wait on itself.
                if(com.appforge.studio.BuildConfig.DEBUG && android.os.Build.VERSION.SDK_INT>=29 && preparationPermit==null){
                    val fast=FastHtmlApkPolicy.isCandidate(effectiveDraft)
                    val estimate=R570BuildAdmission.estimate(effectiveSourceEngine(effectiveDraft),fast,state.rustWorkflow)
                    val request=R570BuildAdmission.Request(id,fast,exclusive=candidateStageId!=null,estimate=estimate)
                    state.logs.add("R591_RESOURCE_RESERVATION OWNER="+estimate.owner.name+
                        " RAM_MIB="+estimate.ramMiB+" SCRATCH_MIB="+estimate.scratchMiB+" BASIS=POLICY_NOT_MEASURED")
                    val began=System.nanoTime()
                    resourceLease=R570BuildAdmission.acquire(app,request,{checkCancelled(state)}){
                        state.journal?.stage("resource-queued")
                        advanceProgress(state,1,"Kaynak ve motor sırası bekleniyor")
                    }
                    state.journal?.stage("resource-admitted")
                    state.logs.add("R570_RESOURCE_ADMISSION=PASS WAIT_MS="+((System.nanoTime()-began)/1_000_000L))
                    checkCancelled(state)
                }
                if(candidateStageId!=null){
                    runBlocking{runCandidateNormal(app,effectiveDraft,state,candidateStageId)}
                    return@execute
                }
                val canUsePackedClone=preparationRoot==null && com.appforge.studio.BuildConfig.DEBUG &&
                    !FastHtmlApkPolicy.isCandidate(effectiveDraft)
                val expoClone=canUsePackedClone && effectiveSourceEngine(effectiveDraft)=="expo" &&
                    R87PersistentContent.packedExpoForProject(app,effectiveDraft)
                val nodeClone=canUsePackedClone && effectiveSourceEngine(effectiveDraft)=="node-web" &&
                    R87PersistentContent.packedNodeAndroidForProject(app,effectiveDraft)
                val pythonClone=canUsePackedClone && effectiveSourceEngine(effectiveDraft)=="python-android" &&
                    RustProjectPolicy.hasRust(effectiveDraft) &&
                    R87PersistentContent.packedAvailable(app,OfflineModuleId.PYTHON_ANDROID)
                val additionalOwner=if(canUsePackedClone && !expoClone && !nodeClone && !pythonClone)
                    R87PersistentContent.packedAndroidOwnerForProject(app,effectiveDraft) else null
                if(expoClone || nodeClone || pythonClone || additionalOwner!=null){
                    // The CAS/root locks cover clone creation, execution,
                    // cleanup and original postcheck. Success stays invisible
                    // until the entire verified scope returns.
                    state.packedExpoClone=expoClone
                    state.packedNodeAndroidClone=nodeClone
                    state.packedRustPythonClone=pythonClone
                    state.r531PackedOwner=additionalOwner
                    if (expoClone) state.logs.add("R521_EXPO_BUDGET_MS=900000 ACTIVE_MS=720000 CLEANUP_RESERVE_MS=180000")
                    state.journal?.stage("verified-clone")
                    advanceProgress(state,5,"Derleme ortamı doğrulanıyor")
                    runBlocking {
                        R87PersistentContent.acceptanceCopy(app,additionalOwner ?: if(pythonClone) OfflineModuleId.PYTHON_ANDROID else OfflineModuleId.EXPO_REACT_NATIVE,
                            canceled={checkCancelled(state)},fast=true,timing={ detail ->
                                state.logs.add(detail)
                                when {
                                    detail.startsWith("R339_SOURCE_RECORDS_MS=") -> advanceProgress(state,10,"Geçici ortam kopyalanıyor")
                                    detail.startsWith("R169_DISPOSABLE_COPY_MS=") -> advanceProgress(state,15,"Araç arşivleri açılıyor")
                                    detail.startsWith("R329_MATERIALIZE_PROGRESS=") -> advanceProgress(state,15,"Araçlar: "+detail.substringAfter('='))
                                    detail.startsWith("R169_MATERIALIZE_MS=") -> advanceProgress(state,20,"Ortam bütünlüğü doğrulanıyor")
                                    detail.startsWith("R169_CLONE_SEAL_MS=") -> advanceProgress(state,24,"Ortam doğrulandı")
                                    else -> Unit
                                }
                            }){clone,_->
                            runBuild(app,effectiveDraft.copy(),projectZip,state,runtimeOverride=clone)
                            if(state.status!="failed") checkCancelled(state)
                            if (state.status != "failed")
                                advanceProgress(state,97,"Son doğrulama ve geçici ortam temizliği")
                        }
                    }
                    if(state.status!="failed"){
                        check(!state.cancelled.get()) { "Derleme iptal edildi." }
                        state.expoDeadline?.requireRemaining(System.nanoTime(), false)
                        state.logs.add(when {
                            expoClone -> "R199_PACKED_EXPO_ORIGINAL_POSTCHECK=PASS"
                            pythonClone -> "R507_PACKED_PYTHON_ORIGINAL_POSTCHECK=PASS"
                            additionalOwner!=null -> "R531_PACKED_OWNER_POSTCHECK=PASS OWNER="+additionalOwner.name
                            else -> "R490_PACKED_NODE_ANDROID_ORIGINAL_POSTCHECK=PASS"
                        })
                        // Optional cache publication comes only after original integrity postcheck.
                        if (!state.cancelled.get() && (state.apk!=null || state.aab!=null)) {
                            listOf("R527_TASK_CACHE" to state.r527TaskCache,"R528_NATIVE_CACHE" to state.r528NativeCache).forEach { (label,session) ->
                                if(session!=null) {
                                    val publishStarted=System.nanoTime()
                                    val cacheResult=runCatching { R527TaskCache.publish(session) {
                                        check(!state.cancelled.get())
                                        state.expoDeadline?.requireRemaining(System.nanoTime(),false)
                                    } }.getOrDefault("PRESERVED")
                                    state.logs.add(label+"_PUBLISH="+cacheResult)
                                    state.logs.add("R535_CACHE_PUBLISH_MS "+label+"="+((System.nanoTime()-publishStarted)/1_000_000L))
                                }
                            }
                        }
                        state.expoDeadline?.requireRemaining(System.nanoTime(), false)
                        state.complete("Hazır • Geçici ortam temizlendi, orijinal mühür doğrulandı.")
                    }
                }else runBuild(app,effectiveDraft.copy(),projectZip,state,runtimeOverride=preparationRoot)
            }catch(t:Throwable){
                workerFailure="Cihaz derleme kapsamı: "+(t.message?:t.javaClass.simpleName)
                state.fail(workerFailure!!)
                state.apk?.delete();state.aab?.delete();state.exe?.delete()
                state.apk=null;state.aab=null;state.exe=null
                File(context.filesDir,"device-build/artifacts/"+state.id).listFiles()?.filter{it.extension in setOf("apk","aab","exe")}?.forEach{it.delete()}
                File(context.filesDir,"device-build/artifacts/"+state.id+"-pending").deleteRecursively()
                projectZip?.takeIf{it.name.startsWith("appforge-")}?.delete()
            }finally{
                // Only Expo's verified clone path is covered by this first cleanup gate.
                // All its published artifacts are outside cache/device-build.
                if(state.packedExpoClone || state.r531PackedOwner!=null || state.r527TaskCache!=null || state.r528NativeCache!=null) {
                    state.journal?.stage("workspace-cleanup")
                    val started=System.nanoTime()
                    val cleaned=runCatching {
                        R516WorkspaceCleanup.clean(context.cacheDir,state.id,listOfNotNull(state.apk,state.aab,state.exe))
                    }.getOrDefault(false)
                    state.logs.add("R516_WORKSPACE_CLEANUP="+(if(cleaned)"PASS" else "PRESERVED")+" MS="+((System.nanoTime()-started)/1_000_000L))
                    state.journal?.stageResult("workspace-cleanup",((System.nanoTime()-started)/1_000_000L),if(cleaned)0 else 1,false)
                }
                try { resourceLease?.close() }
                catch(t:Throwable) { workerFailure=workerFailure ?: ("Kaynak sırası kapatılamadı: "+(t.message?:t.javaClass.simpleName)) }
                try { moduleLease.close() }
                catch(t:Throwable) { workerFailure=workerFailure ?: ("Derleme ortamı kapatılamadı: "+(t.message?:t.javaClass.simpleName)) }
                finally {
                    synchronized(state) {
                        state.finishWorker(workerFailure)
                        state.logs.add("R522_JOB_TOTAL_MS="+((System.nanoTime()-r522SubmittedNs)/1_000_000L)+" STATUS="+state.status+" OFFLINE="+state.offline+" PREPARATION="+(preparationPermit!=null))
                        val outputs=if(state.status=="success")buildMap<String,File>{
                            state.apk?.let{put("apk",it)}
                            state.aab?.let{put("aab",it)}
                            state.exe?.let{put(if(state.windowsArtifactKind==DeviceArtifactKind.WINDOWS_NATIVE_EXE)"native-exe" else "exe",it)}
                        }else emptyMap()
                        state.journal?.finish(state.status,(System.nanoTime()-workerStarted)/1_000_000L,R535PerformanceReport.evidence(state.logs.toList()),outputs)
                        state.executionFinished=true
                    }
                }
            }
        }

        return DeviceBuildStart(id, buildNo)
        } catch(e:Throwable){moduleLease.close();throw e}
    }

    internal fun transferFile(id:String):File?=jobs[id]?.transferFile

    internal fun isExecuting(id:String):Boolean=jobs[id]?.executionFinished==false

    /** Lightweight authoritative clock evidence; no logs or filesystem access. */
    internal fun clockState(id:String):Pair<Boolean,String>? = jobs[id]?.let { state ->
        synchronized(state) { (!state.executionFinished) to R500BuildLifecycle.publicStatus(state.status,state.executionFinished) }
    }

    internal fun snapshot(id: String): DeviceBuildSnapshot? =
        jobs[id]?.let { state ->
            synchronized(state) {
                val visibleStatus=R500BuildLifecycle.publicStatus(state.status,state.executionFinished)
                DeviceBuildSnapshot(
                    id = state.id,
                    buildNo = state.buildNo,
                    status = visibleStatus,
                    progress = R480BuildProgress.engineProgress(state.progress,state.rustWorkflow,visibleStatus=="success"),
                    logs = state.logs.toList(),
                    preflight = state.preflight.toList(),
                    apk = state.apk.takeIf { state.executionFinished && state.artifactsVisible() },
                    aab = state.aab.takeIf { state.executionFinished && state.artifactsVisible() },
                    exe = state.exe.takeIf { state.executionFinished && state.artifactsVisible() }
                )
            }
        }

    fun artifact(id: String, kind: String): File? {
        val state =
            jobs[id]
                ?: return null

        val normalizedKind =
            kind
                .trim()
                .lowercase()

        if (!state.executionFinished || state.status != "success" || state.cancelled.get()) return null

        val file =
            when (
                normalizedKind
            ) {
                "apk" ->
                    state.apk

                "aab" ->
                    state.aab

                "exe",
                "windows-exe",
                "portable-exe",
                "windows-portable-exe" ->
                    state.exe
                        ?.takeIf {
                            state.windowsArtifactKind ==
                                DeviceArtifactKind.WINDOWS_EXE
                        }

                "native-exe",
                "windows-native-exe" ->
                    state.exe
                        ?.takeIf {
                            state.windowsArtifactKind ==
                                DeviceArtifactKind.WINDOWS_NATIVE_EXE
                        }

                else ->
                    null
            }

        return file
            ?.takeIf {
                it.isFile &&
                    it.length() >
                        0L
            }
    }

    fun cancel(id: String): Boolean {
        val state = jobs[id] ?: return false
        synchronized(state) {
            if (!state.cancelBuild()) return false
            state.apk = null
            state.aab = null
            state.exe = null
        }
        state.shellSessionId?.let { session -> state.shell?.cancel(session) }
        return true
    }


    /** Opt-in debug route only. Production start callers never pass a candidate ID.
     * No selection pointer, active catalog, or original root is changed. */
    private suspend fun runCandidateNormal(app:Context,draft:ProjectDraft,state:JobState,stageId:String){
        validateCapabilities(draft)
        require(draft.sourceMode==SourceMode.LOCAL && draft.signingMode==SigningMode.DEBUG &&
            !RustProjectPolicy.hasRust(draft)){"R542_DIAGNOSTIC_SOURCE_SCOPE"}
        val plan=R542CandidateExecution.plan(effectiveSourceEngine(draft),OfflineModules.forProject(draft))
        if(OfflineModuleId.WINDOWS_PORTABLE in plan.bundled){
            require(!WindowsPublisherSigningPolicy.signingRequested(app)){"R542_WINDOWS_SIGNING_UNVERIFIED"}
            WindowsPortableHostStore.requireVerifiedHost(app)
        }
        val stage=R540MigrationStage.reopen(app,stageId)
        val family=requireNotNull(stage.checkedHome(app).parentFile)
        RuntimeMutationLock.acquire(family).use {
        val selection=R540SelectionStore(family)
        val initialSelection=selection.read()
        stage.requireUnselected(app)
        // A surviving guest may still own scratch on the same boot.
        R549ScratchLifecycle.beforeCandidateOperation(app,{checkCancelled(state)}){state.logs.add(it)}
        val networks=requireNotNull(app.getSystemService(ConnectivityManager::class.java))
        val reconnected=java.util.concurrent.atomic.AtomicBoolean(false)
        val callback=object:android.net.ConnectivityManager.NetworkCallback(){
            override fun onAvailable(network:android.net.Network){
                reconnected.set(true)
                state.shellSessionId?.let{session->state.shell?.cancel(session)}
            }
        }
        state.r542Checkpoint={
            require(!reconnected.get() && networks.allNetworks.isEmpty()){"R542_NETWORK_ON"}
        }
        val checkpoint={checkCancelled(state)}
        networks.registerNetworkCallback(android.net.NetworkRequest.Builder().clearCapabilities().build(),callback)
        try{
            checkpoint()
            val scratch=java.nio.file.Files.createTempDirectory(
                RecoveryPathAnchor.checkedAndroidPath(app.cacheDir).toPath(),"r542-normal-").toFile()
            R549ScratchLifecycle.register(app,scratch)
            try{
                val original=RecoveryPathAnchor.checkedAndroidPath(File(requireNotNull(draft.importedFolder)))
                val originalSeal=R528SourceSeal.digest(original,checkpoint)
                val snapshot=File(scratch,"source")
                val copied=requireNotNull(R530SourceCopy.copyAndSeal(original,snapshot,checkpoint)){"R542_SOURCE_COPY_UNSUPPORTED"}
                require(R528SourceSeal.digest(snapshot,checkpoint)==copied)
                require(R528SourceSeal.digest(original,checkpoint)==originalSeal){"R542_SOURCE_CHANGED"}
                val start=draft.startPage?.let{
                    val path=RecoveryPathAnchor.checkedAndroidPath(File(it))
                    require(path.toPath().startsWith(original.toPath())){"R542_START_PAGE"}
                    File(snapshot,original.toPath().relativize(path.toPath()).toString()).path
                }
                val frozen=draft.copy(importedFolder=snapshot.path,startPage=start,allowDependencyDownloads=false)
                if(effectiveSourceEngine(frozen)=="universal-cross-platform")
                    R542UniversalTargets.validate(snapshot,requestedOutputs(frozen))
                // The snapshot was already independently verified against copied.
                val frozenSeal=copied
                state.r544CacheHome=app.noBackupFilesDir
                state.r544CacheScratch=scratch
                state.logs.add("R542_EXECUTION_OWNERS="+plan.owners.joinToString(","){it.name}+" ACTIVATION=NO")
                val resumeScope=if(plan.splitNodeAndroid){
                    val nodeSeal=stage.stableInventory(app,OfflineModuleId.NODE_WEB,checkpoint).digest
                    val androidSeal=stage.stableInventory(app,OfflineModuleId.ANDROID_CORE,checkpoint).digest
                    val apk=R525Digest.FileHasher().sha(File(app.applicationInfo.sourceDir),checkpoint)
                    val sourceIdentity=R525Digest.linesSha(sequenceOf(original.path,draft.startPage.orEmpty()))
                    R590NodeResume.scope(stageId,sourceIdentity,frozenSeal,apk,nodeSeal,androidSeal)
                }else null
                R542CandidateExecution.sequential(plan,checkpoint,runProducer={owner->
                    val dest=File(scratch,"web-handoff")
                    val previous=resumeScope?.let{R516BuildJournal.interruptedProducer(app,it,state.id)}
                    val restored=if(previous!=null)R590NodeResume.restore(app.noBackupFilesDir,requireNotNull(resumeScope),
                        previous.first,previous.second,dest,checkpoint) else null
                    if(restored!=null){
                        state.r542Handoff=dest to restored
                        state.logs.add("R590_NODE_PRODUCER=REPLAYED_VERIFIED")
                    }else{
                    R87PersistentContent.projectEvidenceCopy(app,owner,checkpoint,timing={state.logs.add(it)},migrationStage=stage,
                        onCandidateSeal={seal->state.r544CandidateCacheIdentity=R525Digest.linesSha(sequenceOf("r544-node-v1",stageId,owner.name,seal,original.path,frozenSeal,app.applicationInfo.sourceDir,app.packageManager.getPackageInfo(app.packageName,0).lastUpdateTime.toString()))}){clone,workspace->
                        copyRuntimeAssets(app,File(workspace,"runtime"))
                        requireNotNull(R530SourceCopy.copyAndSeal(snapshot,File(workspace,"source"),checkpoint))
                        val shell=LinuxShellEngine(app,candidateTermux=true)
                        state.shell=shell
                        state.offline=true
                        advanceProgress(state,15,"Node bağımsız ortamı")
                        val site=compileNodeSite(frozen,workspace,clone,shell,state)
                        val proof=R542WebHandoff.capture(site,dest,checkpoint)
                        state.r542Handoff=dest to proof
                        state.logs.add("R542_WEB_HANDOFF_SHA256="+proof.digest()+" FILES="+proof.files.size)
                    }
                    state.logs.add("R542_PRODUCER_POSTCHECK=PASS OWNER="+owner.name)
                    state.logs.add("R590_NODE_PRODUCER=FRESH")
                    }
                    checkpoint()
                    require(R528SourceSeal.digest(snapshot,checkpoint)==frozenSeal &&
                        R528SourceSeal.digest(original,checkpoint)==originalSeal && selection.read()==initialSelection)
                    stage.requireUnselected(app)
                    if(resumeScope!=null){
                        val handoff=requireNotNull(state.r542Handoff)
                        val stored=runCatching{R590NodeResume.publish(app.noBackupFilesDir,scratch,handoff.first,handoff.second,
                            resumeScope,state.id,checkpoint)}.getOrDefault(false)
                        checkpoint()
                        if(stored)state.journal?.producerCheckpoint(resumeScope,handoff.second.digest())
                        state.logs.add("R590_PRODUCER_CHECKPOINT="+if(stored)"STORED" else "UNAVAILABLE")
                    }
                },runConsumer={owner->
                    R87PersistentContent.projectEvidenceCopy(app,owner,checkpoint,timing={state.logs.add(it)},migrationStage=stage,
                        onCandidateSeal={seal->
                            state.r544CandidateCacheIdentity=R525Digest.linesSha(sequenceOf("r544-v1",stageId,owner.name,seal,
                                original.path,frozenSeal,draft.startPage.orEmpty(),state.r542Handoff?.second?.digest().orEmpty()))
                        }){clone,_->
                        runBuild(app,frozen,null,state,runtimeOverride=clone)
                        require(state.status!="failed" && state.status!="cancelled"){"R542_NORMAL_BUILD_FAILED"}
                        checkpoint()
                    }
                    state.logs.add("R542_CONSUMER_POSTCHECK=PASS OWNER="+owner.name)
                })
                require(R528SourceSeal.digest(snapshot,checkpoint)==frozenSeal &&
                    R528SourceSeal.digest(original,checkpoint)==originalSeal){"R542_SOURCE_CHANGED"}
                stage.requireUnselected(app)
                if(OfflineModuleId.WINDOWS_PORTABLE in plan.bundled)
                    WindowsPortableExePackager.verifyFinalArtifact(requireNotNull(state.exe))
                checkpoint()
                state.logs.add("R542_SOURCE_POSTCHECK=PASS")
                require(selection.read()==initialSelection){"R542_SELECTION_CHANGED"}
                if(state.apk!=null || state.aab!=null || state.exe!=null){
                    for(pending in state.r544Pending){
                        checkpoint()
                        val result=runCatching{R544ScopedDirectoryCache.publish(app.noBackupFilesDir,pending,checkpoint)}.getOrDefault("PRESERVED")
                        checkpoint();state.logs.add("R544_DIRECTORY_CACHE_PUBLISH "+pending.lane+"="+result)
                    }
                }
                if(state.apk!=null || state.aab!=null){
                    listOf("R544_CANDIDATE" to state.r527TaskCache,
                        "R544_CANDIDATE_NATIVE" to state.r528NativeCache).forEach{(label,session)->
                        if(session!=null){
                            checkpoint()
                            val started=System.nanoTime()
                            val result=runCatching{R527TaskCache.publish(session,checkpoint)}.getOrDefault("PRESERVED")
                            checkpoint()
                            state.logs.add(label+"_CACHE_PUBLISH="+result)
                            state.logs.add("R535_CACHE_PUBLISH_MS "+label+"="+((System.nanoTime()-started)/1_000_000L))
                        }
                    }
                }
            }finally{
                state.r542Handoff=null
                state.r544CandidateCacheIdentity=null
                state.r544CacheHome=null;state.r544CacheScratch=null;state.r544Pending.clear()
                state.r527TaskCache=null
                state.r528NativeCache=null
                state.shell=null;state.shellSessionId=null
                val cleaned=R516WorkspaceCleanup.clean(app.cacheDir,state.id,listOfNotNull(state.apk,state.aab,state.exe))
                R549ScratchLifecycle.removeOwned(RecoveryPathAnchor.checkedAndroidPath(app.cacheDir),scratch)
                check(cleaned){"R542_WORKSPACE_CLEANUP_FAILED"}
            }
            checkpoint()
            require(selection.read()==initialSelection){"R542_SELECTION_CHANGED"}
            state.logs.add("R542_SELECTION_UNCHANGED=PASS REVISION="+initialSelection.revision)
            state.logs.add("R542_NORMAL_CANDIDATE=PASS ACTIVATION=NO")
            state.complete("Aday normal derleme tamamlandı; mühürler ve geçici alan doğrulandı.")
        }finally{
            networks.unregisterNetworkCallback(callback)
            state.r542Checkpoint=null
        }
        }
    }

    private fun runBuild(
        context: Context,
        draft: ProjectDraft,
        projectZip: File?,
        state: JobState,
        runtimeOverride:File?=null
    ) {
        val workspace = File(context.cacheDir, "device-build/${state.id}")

        try {
            // start() strips download consent for regular builds. Only a
            // separately authorized project-preparation generation can use it.
            val preparationNetwork = draft.allowDependencyDownloads && runCatching {
                val manager = context.getSystemService(ConnectivityManager::class.java)
                val network = manager?.activeNetwork
                network != null && manager?.getNetworkCapabilities(network)
                    ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            }.getOrDefault(false)
            state.offline = !preparationNetwork
            state.logs.add(if (state.offline) {
                "📴 Çevrimdışı build • önceden hazırlanan araçlar kullanılacak."
            } else {
                "Onaylı proje bağımlılığı hazırlığı • geçici ortam."
            })

            RustProjectPolicy.requirePackageable(draft)
            validateCapabilities(draft)
            // Shadow witness only: legacy readiness and real dispatch remain
            // authoritative until candidate closure and activation are approved.
            if(com.appforge.studio.BuildConfig.DEBUG && runtimeOverride==null) {
                val route=runCatching {
                    R542CandidateRoute.plan(effectiveSourceEngine(draft),OfflineModules.forProject(draft)).witness()
                }.getOrDefault("R542_CANDIDATE_ROUTE=BLOCKED REASON=PLAN_UNAVAILABLE DISPATCH=SHADOW_ONLY ACTIVATION=NO")
                state.logs.add(route)
            }
            FastHtmlApkPolicy.normalRouteReasons(draft).takeIf { it.isNotEmpty() }?.let { reasons ->
                state.logs.add("Normal Android engine required: " + reasons.joinToString("; "))
            }

            // FAST_HTML_APK_V1: no rootfs, SDK, JDK, Gradle, or download manager.
            // Never fall back silently to a network toolchain on an eligible HTML/URL project.
            // Shared output-aware policy keeps Windows/combined artifacts on
            // the normal engine path and its own publication/cleanup lifecycle.
            if (FastHtmlApkPolicy.isCandidate(draft)) {
                val fastOutputs = DeviceBuildCapabilities.requestedOutputs(draft.buildOutput)
                val wantsAab = DeviceArtifactKind.AAB in fastOutputs
                val customFastSigner = wantsAab && draft.signingMode == SigningMode.CUSTOM
                if (wantsAab) {
                    // Strict local static only. URL / other engines remain unmodified.
                    FastHtmlAabUnsignedPackager.requireSource(draft)
                    if (customFastSigner) FastHtmlAabUploadKey.requireSelection(context, draft)
                } else {
                    FastHtmlApkPolicy.requireSupported(draft)
                }
                state.preflight.add("✅ Hızlı HTML • internet ve ek derleme paketi yok.")
                state.preflight.add(if (wantsAab) {
                    if (customFastSigner) {
                        "⚠️ AAB seçilmiş PKCS12 ile imzalanır; Play yükleme sertifikası Console'da doğrulanmalıdır."
                    } else {
                        "⚠️ AAB geliştirme anahtarıyla imzalanır; Play yükleme anahtarı değildir."
                    }
                } else {
                    "✅ APK cihazda imzalanacak; özel anahtar desteklenmiyor."
                })
                workspace.deleteRecursively()
                check(workspace.mkdirs()) { "Fast HTML private workspace could not be prepared." }
                val stages = BuildStageTimings { state.logs.add(it) }
                advanceProgress(state, 15, "HTML çıktıları hazırlanıyor")
                checkCancelled(state)
                if (!wantsAab) {
                    // Preserve the existing ~1-second fast APK path byte-for-byte.
                    val apk = FastHtmlApkPackager.build(context, draft, workspace, stages = stages)
                    checkCancelled(state)
                    state.apk = apk
                } else {
                    var candidateApk: File? = null
                    var candidateUnsignedAab: File? = null
                    var candidateSignedAab: File? = null
                    try {
                        val uploadIdentity = if (customFastSigner) {
                            FastHtmlAabUploadKey.load(context, draft)
                        } else null
                        if (uploadIdentity != null) {
                            state.logs.add("APPFORGE_FAST_AAB_STAGE_KEY_OPEN_OK")
                        }
                        if (DeviceArtifactKind.APK in fastOutputs) {
                            candidateApk = FastHtmlApkPackager.build(
                                context, draft.copy(buildOutput = "apk", signingMode = SigningMode.DEBUG),
                                workspace, uploadIdentity?.apkSigner, stages
                            )
                            checkCancelled(state)
                        }
                        val unsigned = FastHtmlAabUnsignedPackager.buildUnsignedCandidate(
                            context, draft, workspace, stages
                        )
                        candidateUnsignedAab = unsigned
                        checkCancelled(state)
                        if (uploadIdentity != null) {
                            state.logs.add("APPFORGE_FAST_AAB_STAGE_UNSIGNED_OK")
                        }
                        candidateSignedAab = stages.measure(BuildStageTimings.Stage.SIGNING) {
                            if (uploadIdentity == null) {
                                FastHtmlAabJarSigner.signDevelopment(unsigned, workspace)
                            } else {
                                FastHtmlAabJarSigner.signWithIdentity(
                                    unsigned, workspace, uploadIdentity.key, uploadIdentity.certificate
                                )
                            }
                        }
                        checkCancelled(state)
                        if (uploadIdentity != null) {
                            state.logs.add("APPFORGE_FAST_AAB_STAGE_SIGNED_OK")
                        }
                        if (uploadIdentity != null && candidateApk != null) {
                            val verified = com.android.apksig.ApkVerifier.Builder(candidateApk)
                                .build().verify()
                            check(verified.isVerified && verified.signerCertificates.size == 1 &&
                                java.security.MessageDigest.isEqual(
                                    verified.signerCertificates.single().encoded,
                                    uploadIdentity.certificate.encoded
                                )) { "APK ve AAB sertifikaları eşleşmiyor." }
                        }
                        // Publish both to state only after every requested artifact succeeded.
                        state.apk = candidateApk
                        state.aab = candidateSignedAab
                        state.preflight.add(
                            if (uploadIdentity != null) "✅ AAB JAR/CMS ve sertifika doğrulandı; APK+AAB varsa seçilmiş ortak kimlik kullanıldı."
                            else "✅ AAB JAR/CMS ve geliştirme sertifikası doğrulandı; debug APK/AAB kalıcı geliştirme kimlikleri ayrıdır."
                        )
                    } catch (failure: Throwable) {
                        candidateApk?.delete()
                        candidateSignedAab?.delete()
                        state.apk = null
                        state.aab = null
                        throw failure
                    } finally {
                        candidateUnsignedAab?.delete()
                    }
                }
                checkCancelled(state)
                state.complete(if (wantsAab) {
                    "✅ Yerel statik HTML AAB çıktısı hazır • dış araç ve internet kullanılmadı."
                } else {
                    "✅ HTML/HTTPS APK hazır • sıfır ek araç indirme."
                })
                return
            }

            val sourceEngine =
                effectiveSourceEngine(
                    draft
                )

            val requestedOutputs =
                DeviceBuildCapabilities
                    .requestedOutputs(
                        draft.buildOutput
                    )

            val wantsWindowsExe =
                DeviceArtifactKind.WINDOWS_EXE in
                    requestedOutputs

            val toolchainEngine =
                if (
                    sourceEngine ==
                        "universal-cross-platform"
                ) {
                    if (
                        DeviceArtifactKind.APK in requestedOutputs ||
                        DeviceArtifactKind.AAB in requestedOutputs
                    ) {
                        "android-gradle"
                    } else {
                        "webview-static"
                    }
                } else {
                    sourceEngine
                }

            if (
                wantsWindowsExe
            ) {
                check(
                    WindowsPortableHostStore
                        .isInstalled(
                            context
                        )
                ) {
                    "Windows Portable Host kurulu değil. " +
                        "Ayarlar > Tam Çevrimdışı Derleme Paketi bölümünden paketi tamamla."
                }
            }

            val wantsWindowsNativeExe =
                DeviceArtifactKind.WINDOWS_NATIVE_EXE in
                    requestedOutputs

            check(
                !(
                    wantsWindowsExe &&
                    wantsWindowsNativeExe
                )
            ) {
                "Portable EXE ve Native EXE aynı artifact kanalını paylaşamaz."
            }

            state.windowsArtifactKind =
                when {
                    wantsWindowsNativeExe ->
                        DeviceArtifactKind.WINDOWS_NATIVE_EXE

                    wantsWindowsExe ->
                        DeviceArtifactKind.WINDOWS_EXE

                    else ->
                        null
                }

            // Device-local execution and runtime ownership were established at job creation.

            if (
                wantsWindowsExe
            ) {
                state.preflight.add(
                    "✅ Windows Portable EXE • doğrulanmış generic host ile cihaz-local paketleme."
                )
            }

            if (
                wantsWindowsNativeExe
            ) {
                state.preflight.add(
                    "🧪 Windows Native EXE • CMake + MinGW-w64 x64 • EXPERIMENTAL kabul hattı."
                )
            }

            workspace.deleteRecursively()
            workspace.mkdirs()
            copyRuntimeAssets(context, File(workspace, "runtime"))

            if (draft.sourceMode == SourceMode.LOCAL) {
                val sourceDir = draft.importedFolder?.let(::File)?.takeIf { it.isDirectory }
                    ?: error("Yerel proje klasörü bulunamadı.")
                val target = File(workspace, "source")
                val sourceCopyStarted=System.nanoTime()
                if(state.r542CandidateStage!=null){
                    state.r528SourceSeal=requireNotNull(R530SourceCopy.copyAndSeal(sourceDir,target){checkCancelled(state)}){"R542_SOURCE_COPY_UNSUPPORTED"}
                }else if (state.offline && draft.signingMode==SigningMode.DEBUG &&
                    (state.packedExpoClone || state.packedNodeAndroidClone || state.packedRustPythonClone || state.r531PackedOwner!=null) &&
                    draft.iconUri.isNullOrBlank() && draft.firebaseConfigUri.isNullOrBlank()) {
                    state.r528SourceSeal=R530SourceCopy.copyAndSeal(sourceDir,target){checkCancelled(state)}
                }
                if(state.r528SourceSeal==null) {
                    check(sourceDir.copyRecursively(target, overwrite = true)) {
                        "Proje çalışma alanına kopyalanamadı."
                    }
                }
                state.logs.add("R530_SOURCE_COPY_MS="+((System.nanoTime()-sourceCopyStarted)/1_000_000L)+" SEALED="+(state.r528SourceSeal!=null))
                state.logs.add("📁 Proje cihaz çalışma alanına hazırlandı.")
            }

            checkCancelled(state)
            advanceProgress(state, 8, "Kaynak hazır")
            advanceProgress(state, 10, "Runtime hazırlanıyor")

            // Only a physically verified debug-acceptance root is eligible.
            // The legacy runtime is never migrated or replaced implicitly.
            if(runtimeOverride==null && com.appforge.studio.BuildConfig.DEBUG) {
                R87PersistentContent.restoreForProject(context,draft,canceled={checkCancelled(state)},onRestoring={state.logs.add("R87: bağımsız araç dosyaları doğrulanarak geri yükleniyor.")})
            }
            val rootfs = runtimeOverride ?:
                (if (com.appforge.studio.BuildConfig.DEBUG)
                    IsolatedModuleInstallerV3.rootForProject(context,draft) else null) ?:
                run {
                    // Normal builds may use only a previously installed, trusted runtime.
                    // Never call the installer here, even if connectivity is available.
                    require(DeviceBuildRuntimeV3.isReady(context)) {
                        "OFFLINE_RUNTIME_NOT_READY: Yerel derleme ortamı doğrulanamadı."
                    }
                    OfflineBuildPackManager.runtimeRootfs(context)
                        ?: error("OFFLINE_RUNTIME_NOT_READY: Yerel derleme ortamı yok.")
                }

            DownloadInstrumentation.install(context,rootfs)
            advanceProgress(state, 12, "Araçlar hazırlanıyor")
            val shell =
                LinuxShellEngine(
                    context,candidateTermux=state.r542CandidateStage!=null
                )
            state.shell = shell
            advanceProgress(state, 15, "Toolchain hazırlanıyor")

            val toolchainCommand =
                if (
                    sourceEngine ==
                        "windows-native"
                ) {
                    "chmod +x /workspace/runtime/install-windows-native-toolchain.sh " +
                        "/workspace/runtime/build-windows-native.sh && " +
                        "APPFORGE_DEVICE_OFFLINE=${if (state.offline) 1 else 0} " +
                        "/bin/sh /workspace/runtime/install-windows-native-toolchain.sh"
                } else {
                    "chmod +x /workspace/runtime/install-toolchain.sh /workspace/runtime/build-node.sh && " +
                        "APPFORGE_DEVICE_OFFLINE=${if (state.offline) 1 else 0} " +
                        "/bin/sh /workspace/runtime/install-toolchain.sh ${sh(toolchainEngine)}"
                }

            /*
             * APPFORGE_FAST_WEB_TOOLCHAIN_REUSE_V1_4
             *
             * HTML/URL wrappers are intentionally the only engine allowed
             * to bypass install-toolchain.sh when the pinned Android/JDK/
             * Gradle set is already complete inside Runtime V3.
             *
             * Expo, Python, native Android, universal and Windows engines
             * keep their existing preparation path unchanged.
             */
            val fastWebToolchainReuse =
                sourceEngine ==
                    "webview-static" ||
                sourceEngine.isBlank() ||
                sourceEngine ==
                    "unknown"

            if(state.r542CandidateStage!=null){
                require(runtimeOverride!=null && state.offline)
                state.logs.add("R542_VERIFIED_CANDIDATE_CLONE=PASS")
                advanceProgress(state,25,"Aday araçları doğrulandı")
            } else if(state.packedExpoClone){
                // Original sealed module was restored and fully verified by
                // R87; never reinstall its tools in this cloned runtime.
                require(sourceEngine=="expo" && runtimeOverride!=null)
                state.logs.add("R199_PACKED_EXPO_TOOLCHAIN=VERIFIED_CLONE")
                advanceProgress(state,25,"Expo araçları doğrulandı")
            } else if (state.packedNodeAndroidClone) {
                require(sourceEngine=="node-web" && runtimeOverride!=null)
                state.logs.add("R490_PACKED_NODE_ANDROID_TOOLCHAIN=VERIFIED_CLONE")
                advanceProgress(state,25,"Derleme araçları doğrulandı")
            } else if (state.packedRustPythonClone) {
                require(sourceEngine=="python-android" && runtimeOverride!=null)
                state.logs.add("R507_PACKED_PYTHON_TOOLCHAIN=VERIFIED_CLONE")
                advanceProgress(state,25,"Python araçları doğrulandı")
            } else if (state.r531PackedOwner!=null) {
                require(runtimeOverride!=null && R531PackedOwner.eligible(sourceEngine,state.r531PackedOwner,requestedOutputs.toSet()))
                // Keep the normal offline installer/probe contract for new owners,
                // but any writes are confined to the verified disposable clone.
                state.logs.add("R531_PACKED_OWNER_TOOLCHAIN=VERIFIED_CLONE OWNER="+state.r531PackedOwner!!.name)
                runShellBlocking(shell,rootfs,workspace,state,toolchainCommand,"toolchain")
            } else if (
                fastWebToolchainReuse &&
                staticWebToolchainReady(
                    rootfs
                )
            ) {
                state.logs.add(
                    "⚡ Fast Web • hazır Android/JDK/Gradle araçları yeniden kullanılıyor."
                )
                advanceProgress(
                    state,
                    25,
                    "Fast Web araçları hazır"
                )
            } else {
                runShellBlocking(
                    shell = shell,
                    rootfs = rootfs,
                    workspace = workspace,
                    state = state,
                    command = toolchainCommand,
                    suffix =
                        if (
                            sourceEngine ==
                                "windows-native"
                        ) {
                            "windows-native-toolchain"
                        } else {
                            "toolchain"
                        }
                )
            }

            checkCancelled(state)
            advanceProgress(state, 25, "Derleniyor")

            when (sourceEngine) {
                "node-web" -> buildNodeWeb(context, draft, workspace, rootfs, shell, state)
                "universal-cross-platform" ->
                    buildUniversalProject(
                        context,
                        draft,
                        workspace,
                        rootfs,
                        shell,
                        state
                    )
                "android-gradle" -> buildAndroidProject(context, draft, workspace, rootfs, shell, state)
                // Keeps the existing experimental NDK capability gate; no READY promotion.
                "android-ndk" -> buildAndroidProject(context, draft, workspace, rootfs, shell, state)
                "react-native" -> buildReactNativeRustProject(context, draft, workspace, rootfs, shell, state)

                "expo" -> buildExpoProject(context, draft, workspace, rootfs, shell, state)
                "python-android" -> buildPythonProject(context, draft, workspace, rootfs, shell, state)
                "windows-native" -> buildWindowsNative(context, draft, workspace, rootfs, shell, state)
                "webview-static", "", "unknown" ->
                    buildStaticWeb(
                        context,
                        draft,
                        workspace,
                        rootfs,
                        shell,
                        state
                    )
                else -> error("${draft.sourceTechnologyLabel} için cihaz build motoru henüz etkin değil.")
            }

            checkCancelled(state)
            advanceProgress(state, 96, "Çıktılar doğrulanıyor")

            val missingOutputs =
                requestedOutputs
                    .filter {
                        artifact ->
                        when (
                            artifact
                        ) {
                            DeviceArtifactKind.APK ->
                                state.apk == null

                            DeviceArtifactKind.AAB ->
                                state.aab == null

                            DeviceArtifactKind.WINDOWS_EXE ->
                                state.exe == null

                            DeviceArtifactKind.WINDOWS_NATIVE_EXE ->
                                state.exe == null
                        }
                    }

            check(
                missingOutputs.isEmpty()
            ) {
                "İstenen cihaz-local çıktılar üretilemedi: " +
                    DeviceBuildCapabilities
                        .outputLabels(
                            missingOutputs
                        )
            }

            val finalWindowsExe =
                state.exe

            if (
                finalWindowsExe != null &&
                WindowsPublisherSigningPolicy
                    .signingRequested(
                        context
                    )
            ) {
                try {
                    WindowsPublisherSigningPolicy
                        .applyIfRequested(
                            context = context,
                            target = finalWindowsExe,
                            rootfs = rootfs,
                            shell = shell,
                            buildId = state.id,
                            offline = state.offline
                        ) {
                            detail ->
                            state.logs.add(
                                detail
                            )
                        }

                    /*
                     * WINDOWS_SIGNED_ARTIFACT_POST_VERIFY_V2
                     *
                     * verifyWindowsX64Pe is the Native C/C++ artifact
                     * architecture contract. Portable EXE uses the
                     * separately verified AppForge Generic Host and its
                     * Authenticode signature has already been verified
                     * by the signing provider.
                     *
                     * Applying the Native PE-machine contract to the
                     * Portable artifact here can incorrectly reject an
                     * otherwise successfully signed Portable EXE.
                     */
                    if (
                        state.windowsArtifactKind ==
                            DeviceArtifactKind.WINDOWS_NATIVE_EXE
                    ) {
                        verifyWindowsX64Pe(
                            finalWindowsExe
                        )

                    } else if (
                        state.windowsArtifactKind ==
                            DeviceArtifactKind.WINDOWS_EXE
                    ) {
                        /*
                         * WINDOWS_SIGNED_PORTABLE_PAYLOAD_VERIFY_V1
                         *
                         * Authenticode verification alone is not enough:
                         * signing appends a PE Certificate Table after the
                         * AppForge overlay payload. Revalidate the logical
                         * AppForge payload boundary before publishing the
                         * final signed Portable EXE.
                         */
                        WindowsPortableExePackager
                            .verifyFinalArtifact(
                                finalWindowsExe
                            )
                        WindowsPortableExePackager.verifyRustFinalArtifact(draft,finalWindowsExe)

                        state.logs.add(
                            "✅ Windows Portable EXE • Authenticode sonrası payload doğrulandı."
                        )
                    }
                } catch (
                    signingFailure: Throwable
                ) {
                    finalWindowsExe
                        .delete()

                    state.exe =
                        null

                    state.logs.add(
                        "🔒 Windows publisher signing fail-closed • final EXE artifact silindi."
                    )

                    throw signingFailure
                }
            }

            checkCancelled(state)
            if(state.r542CandidateStage==null && !state.packedExpoClone && !state.packedNodeAndroidClone && !state.packedRustPythonClone && state.r531PackedOwner==null)state.complete("✅ Hazır • Derleme tamamen cihaz üzerinde tamamlandı.")
        } catch (t: Throwable) {
            state.fail("❌ ${t.message ?: t.javaClass.simpleName}")
            // Android visibility fails closed for every route, including later Windows failure.
            run {
                state.apk?.delete()
                state.aab?.delete()
                state.apk = null
                state.aab = null
                File(context.filesDir, "device-build/artifacts/${state.id}").listFiles()
                    ?.filter { it.extension in setOf("apk", "aab") }?.forEach { it.delete() }
                File(context.filesDir, "device-build/artifacts/${state.id}-pending").deleteRecursively()
            }
        } finally {
            state.shellSessionId = null
            state.shell = null
            projectZip?.takeIf { it.name.startsWith("appforge-") }?.delete()
        }
    }

    private fun validateCapabilities(draft: ProjectDraft) {
        WizardReadinessEvaluator.evaluate(draft).requireReady()
        WebviewProjectSettings.validate(draft)
        require(draft.packageName.matches(Regex("""^[A-Za-z_]\w*(\.[A-Za-z_]\w*)+$"""))) {
            "Geçersiz Android package name."
        }

        require(
            draft.minSdk in 26..37 &&
                draft.targetSdk in 26..37 &&
                draft.minSdk <= draft.targetSdk
        ) {
            "Android SDK aralığı geçersiz."
        }

        if (
            draft.sourceMode ==
                SourceMode.URL
        ) {
            require(
                draft.webUrl.startsWith("https://", true) ||
                draft.webUrl.startsWith("http://", true)
            ) {
                "Web URL HTTP veya HTTPS olmalı."
            }
            if (draft.remoteBridgeAllowed) {
                require(draft.webUrl.startsWith("https://", true)) {
                    "Uzak Native Bridge yalnız HTTPS web kaynağında kullanılabilir."
                }
            }
        }

        val fastHtml = FastHtmlApkPolicy.isCandidate(draft)
        val unsupported =
            buildList {
                if (draft.qrScanner && !fastHtml) add("QR Scanner")
                if (draft.mediaPlayerBridge && !fastHtml) add("Arka plan medya köprüsü")
                if (draft.admobEnabled) add("AdMob")
                if (draft.billingEnabled && !fastHtml) add("uygulama içi Billing enjeksiyonu")

                if (
                    draft.firebaseAnalyticsEnabled ||
                    draft.firebaseCrashlyticsEnabled ||
                    draft.firebaseMessagingEnabled
                ) {
                    add("Firebase otomatik enjeksiyonu")
                }
            }

        require(
            unsupported.isEmpty()
        ) {
            "Cihaz motorunda henüz taşınmamış eklentiler: " +
                unsupported.joinToString(", ")
        }

        val sourceEngine =
            effectiveSourceEngine(
                draft
            )

        val technologyCapability =
            if (
                sourceEngine ==
                    "windows-native"
            ) {
                null
            } else {
                DeviceBuildCapabilities
                    .forTechnology(
                        draft.sourceTechnology
                    )
            }

        /*
         * Preserve the accepted current Expo path from the Universal branch.
         * Native EXE must not weaken the Expo physical-acceptance gate.
         */
        if (sourceEngine == "expo") {
            require(draft.sourceBuildReady) {
                "Expo cihaz-local READY yolu yalnız fiziksel kabulü geçen Expo SDK 54 / React Native 0.81 kaynakları için açıktır."
            }
        }

        if (
            technologyCapability != null &&
            technologyCapability.support !=
                DeviceBuildSupport.READY
        ) {
            error(
                "${draft.sourceTechnologyLabel}: " +
                    technologyCapability.note
            )
        }

        val capability =
            if (
                sourceEngine ==
                    "windows-native"
            ) {
                DeviceBuildCapabilities
                    .forEngine(
                        sourceEngine
                    )
            } else {
                technologyCapability
                    ?: DeviceBuildCapabilities
                        .forEngine(
                            sourceEngine
                        )
            }
                ?: error(
                    "${draft.sourceTechnologyLabel} için cihaz-build capability kaydı yok."
                )

        val sourceExecutable =
            capability.support ==
                DeviceBuildSupport.READY ||
                (
                    sourceEngine ==
                        "windows-native" &&
                    capability.support ==
                        DeviceBuildSupport.EXPERIMENTAL
                )

        require(
            sourceExecutable
        ) {
            capability.note
        }

        val requestedOutputs =
            DeviceBuildCapabilities
                .requestedOutputs(
                    draft.buildOutput
                )

        val unavailable =
            requestedOutputs -
                capability.readyOutputs

        require(
            unavailable.isEmpty()
        ) {
            "Bu motor henüz şu cihaz-local çıktıları üretmiyor: " +
                DeviceBuildCapabilities
                    .outputLabels(
                        unavailable
                    ) +
                ". " +
                capability.note
        }
    }


    private fun effectiveSourceEngine(
        draft: ProjectDraft
    ): String {
        val outputs =
            DeviceBuildCapabilities
                .requestedOutputs(
                    draft.buildOutput
                )

        if (
            DeviceArtifactKind.WINDOWS_NATIVE_EXE in
                outputs
        ) {
            require(
                draft.sourceMode ==
                    SourceMode.LOCAL
            ) {
                "Windows Native EXE yalnız yerel C/C++ kaynak projelerinden üretilebilir."
            }

            val technology =
                draft.sourceTechnology
                    .trim()
                    .lowercase()

            val declaredEngine =
                draft.sourceBuildEngine
                    .trim()
                    .lowercase()

            require(
                technology in
                    setOf(
                        "cpp",
                        "c",
                        "cmake"
                    ) ||
                    declaredEngine in
                        setOf(
                            "android-ndk",
                            "windows-native"
                        )
            ) {
                "Windows Native EXE için C/C++ CMake projesi gerekli."
            }

            return "windows-native"
        }

        return draft
            .sourceBuildEngine
            .trim()
            .lowercase()
            .ifBlank {
                "webview-static"
            }
    }


    private fun requestedOutputs(
        draft: ProjectDraft
    ): Set<DeviceArtifactKind> =
        DeviceBuildCapabilities
            .requestedOutputs(
                draft.buildOutput
            )

    private fun wantsAndroidOutputs(
        draft: ProjectDraft
    ): Boolean {
        val outputs =
            requestedOutputs(
                draft
            )

        return DeviceArtifactKind.APK in outputs ||
            DeviceArtifactKind.AAB in outputs
    }

    private fun buildUniversalProject(
        context: Context,
        draft: ProjectDraft,
        workspace: File,
        rootfs: File,
        shell: LinuxShellEngine,
        state: JobState
    ) {
        val sourceRoot =
            File(
                workspace,
                "source"
            ).canonicalFile

        val manifestFile =
            File(
                sourceRoot,
                "appforge.universal.json"
            ).canonicalFile

        require(
            manifestFile.isFile &&
                manifestFile.parentFile ==
                    sourceRoot
        ) {
            "appforge.universal.json bulunamadı."
        }

        val manifest =
            JSONObject(
                manifestFile.readText(
                    Charsets.UTF_8
                )
            )

        require(
            manifest.optString(
                "format"
            ) ==
                "appforge-universal" &&
            manifest.optInt(
                "formatVersion",
                0
            ) ==
                1
        ) {
            "AppForge Universal proje manifesti geçersiz."
        }

        val targets =
            manifest.optJSONObject(
                "targets"
            )
                ?: error(
                    "Universal hedef tanımları bulunamadı."
                )

        fun targetRoot(
            targetName: String
        ): File {
            val target =
                targets.optJSONObject(
                    targetName
                )
                    ?: error(
                        "Universal $targetName hedefi bulunamadı."
                    )

            val relative =
                target.optString(
                    "root",
                    ""
                )
                    .replace(
                        '\\',
                        '/'
                    )
                    .trim()

            require(
                relative.isNotBlank() &&
                    !relative.startsWith(
                        "/"
                    ) &&
                    !Regex(
                        """^[A-Za-z]:"""
                    ).containsMatchIn(
                        relative
                    )
            ) {
                "Universal $targetName hedef yolu geçersiz."
            }

            val parts =
                relative
                    .split(
                        '/'
                    )
                    .filter {
                        it.isNotBlank()
                    }

            require(
                parts.isNotEmpty() &&
                    parts.none {
                        it ==
                            "." ||
                        it ==
                            ".."
                    }
            ) {
                "Universal $targetName hedefinde path traversal engellendi."
            }

            val resolved =
                File(
                    sourceRoot,
                    parts.joinToString(
                        File.separator
                    )
                ).canonicalFile

            require(
                resolved.isDirectory &&
                    resolved.path.startsWith(
                        sourceRoot.path +
                            File.separator
                    )
            ) {
                "Universal $targetName hedef klasörü bulunamadı."
            }

            return resolved
        }

        if (
            wantsAndroidOutputs(
                draft
            )
        ) {
            val androidProject =
                targetRoot(
                    "android"
                )

            require(
                File(
                    androidProject,
                    "settings.gradle"
                ).isFile ||
                File(
                    androidProject,
                    "settings.gradle.kts"
                ).isFile
            ) {
                "Universal Android hedefinde settings.gradle(.kts) bulunamadı."
            }

            val androidDraft=RustProjectPolicy.universalTarget(draft,"android")?:draft
            if(RustProjectPolicy.sourceRoot(androidDraft)!=null)RustProjectPolicy.stageAndroidJni(androidDraft,androidProject)
            DeviceProjectIcon.install(
                context,
                draft,
                androidProject
            )

            writeSdkFiles(
                androidProject
            )

            val gradleVersion =
                detectGradleVersion(
                    androidProject
                )

            state.logs.add(
                "🌐 Universal proje • Android native hedefi • Gradle $gradleVersion"
            )

            buildGradleProject(
                context = context,
                draft = androidDraft,
                project = androidProject,
                workspace = androidProject,
                rootfs = rootfs,
                shell = shell,
                state = state,
                gradleVersion = gradleVersion
            )
        }

        if (
            DeviceArtifactKind.WINDOWS_EXE in
                requestedOutputs(
                    draft
                )
        ) {
            val windowsSite =
                targetRoot(
                    "windows"
                )

            require(
                File(
                    windowsSite,
                    "index.html"
                ).isFile
            ) {
                "Universal Windows hedefinde index.html bulunamadı."
            }

            state.logs.add(
                "🌐 Universal proje • Windows Portable EXE hedefi"
            )

            buildWindowsIfRequested(
                context =
                    context,
                draft =
                    RustProjectPolicy.universalTarget(draft,"windows")?:draft,
                siteRoot =
                    windowsSite,
                state =
                    state
            )
        }
    }


    private fun staticWebToolchainReady(
        rootfs: File
    ): Boolean {
        val base =
            File(
                rootfs,
                "opt/appforge-device"
            )

        val requiredFiles =
            listOf(
                File(base, ".ready-v5"),
                File(base, ".android-sdk-license-20260428"),
                File(base, "android-sdk/platforms/android-37.0/android.jar"),
                File(base, "android-sdk/build-tools/36.0.0/aapt2"),
                File(base, "jdk-17/bin/java"),
                File(base, "jdk-17/bin/javac"),
                File(base, "gradle-9.3.1/bin/gradle"),
                File(base, "ensure-gradle")
            )

        return requiredFiles.all {
            it.isFile &&
                it.length() >
                    0L
        }
    }


    private fun buildStaticWeb(
        context: Context,
        draft: ProjectDraft,
        workspace: File,
        rootfs: File,
        shell: LinuxShellEngine,
        state: JobState
    ) {
        val siteRoot =
            resolveStaticWebRoot(
                draft,
                workspace
            )

        if (
            wantsAndroidOutputs(
                draft
            )
        ) {
            buildWebWrapper(
                context = context,
                draft = draft,
                workspace = workspace,
                rootfs = rootfs,
                shell = shell,
                state = state,
                siteRoot = siteRoot,
                fastWebBuild = true
            )
        }

        buildWindowsIfRequested(
            context = context,
            draft = draft,
            siteRoot = siteRoot,
            state = state
        )
    }

    private fun buildWindowsNative(
        context: Context,
        draft: ProjectDraft,
        workspace: File,
        rootfs: File,
        shell: LinuxShellEngine,
        state: JobState
    ) {
        require(
            DeviceArtifactKind.WINDOWS_NATIVE_EXE in
                requestedOutputs(
                    draft
                )
        ) {
            "Windows Native build çağrıldı ancak Native EXE çıktısı seçilmedi."
        }

        require(
            draft.sourceMode ==
                SourceMode.LOCAL
        ) {
            "Windows Native EXE yalnız yerel kaynak için kullanılabilir."
        }

        val canonicalWorkspace =
            workspace
                .canonicalFile

        val copiedSource =
            File(
                canonicalWorkspace,
                "source"
            ).canonicalFile

        if(RustProjectPolicy.sourceRoot(draft)!=null) {
            val prepared=RustProjectPolicy.stageWindowsNative(draft,canonicalWorkspace)
            publishWindowsNative(context,draft,state,prepared)
            return
        }

        val cmakeLists =
            copiedSource
                .walkTopDown()
                .maxDepth(8)
                .firstOrNull {
                    it.isFile &&
                        it.name.equals(
                            "CMakeLists.txt",
                            ignoreCase = true
                        )
                }
                ?: error(
                    "Windows Native EXE için CMakeLists.txt bulunamadı."
                )

        val sourceRoot =
            cmakeLists
                .parentFile
                .canonicalFile

        require(
            sourceRoot.path ==
                copiedSource.path ||
                sourceRoot.path.startsWith(
                    copiedSource.path +
                        File.separator
                )
        ) {
            "Windows Native kaynak kökü çalışma alanı dışına çıktı."
        }

        val relative =
            sourceRoot
                .relativeTo(
                    canonicalWorkspace
                )
                .invariantSeparatorsPath

        require(
            relative ==
                "source" ||
                relative.startsWith(
                    "source/"
                )
        ) {
            "Windows Native kaynak yolu /workspace/source altında değil."
        }

        state.logs.add(
            "🪟 Windows Native EXE • CMake/MinGW-w64 x64 derleme başlıyor."
        )

        state.progress =
            maxOf(
                state.progress,
                40
            )

        runShellBlocking(
            shell = shell,
            rootfs = rootfs,
            workspace = workspace,
            state = state,
            command =
                "APPFORGE_WINDOWS_NATIVE_SOURCE=${sh("/workspace/$relative")} " +
                    "/bin/sh /workspace/runtime/build-windows-native.sh",
            suffix =
                "windows-native-build"
        )

        val marker =
            File(
                workspace,
                ".appforge-windows-native-output"
            )

        require(
            marker.isFile &&
                marker.length() in
                    1L..4096L
        ) {
            "Windows Native çıktı işaretçisi bulunamadı."
        }

        val relativeOutput =
            marker
                .readText(
                    Charsets.UTF_8
                )
                .trim()

        require(
            relativeOutput.isNotBlank() &&
                !relativeOutput.startsWith(
                    "/"
                ) &&
                !relativeOutput.contains(
                    ".."
                )
        ) {
            "Windows Native çıktı yolu geçersiz."
        }

        val sourceExe =
            File(
                canonicalWorkspace,
                relativeOutput
            ).canonicalFile

        require(
            sourceExe.path.startsWith(
                canonicalWorkspace.path +
                    File.separator
            ) &&
                sourceExe.isFile &&
                sourceExe.length() >
                    0L
        ) {
            "Windows Native EXE çalışma alanında bulunamadı."
        }

        verifyWindowsX64Pe(
            sourceExe
        )

        publishWindowsNative(context,draft,state,sourceExe)
    }

    private fun publishWindowsNative(context:Context,draft:ProjectDraft,state:JobState,sourceExe:File) {
        val artifactRoot =
            File(
                context.filesDir,
                "device-build/artifacts/${state.id}"
            ).apply {
                mkdirs()
            }

        val target =
            File(
                artifactRoot,
                "${safeName(draft.appName)}-${state.buildNo}.exe"
            )

        sourceExe.copyTo(
            target,
            overwrite = true
        )

        verifyWindowsX64Pe(
            target
        )

        if(RustProjectPolicy.sourceRoot(draft)!=null) {
            RustProjectPolicy.requireWindowsPe(target)
            require(RustProjectPolicy.digest(target)==RustProjectPolicy.digest(RustProjectPolicy.requireWindowsNative(draft))){"Rust Windows yayımında baytlar değişti"}
        }
        state.exe =
            target

        state.progress =
            maxOf(
                state.progress,
                90
            )

        state.logs.add(
            "✅ Windows Native x64 EXE hazır • fiziksel Windows kabulü ayrıca yapılmalı."
        )
    }


    private fun verifyWindowsX64Pe(
        file: File
    ) {
        require(
            file.isFile &&
                file.length() >=
                    256L
        ) {
            "Windows Native EXE boş veya eksik."
        }

        RandomAccessFile(
            file,
            "r"
        ).use {
            pe ->

            fun u16(
                at: Long
            ): Int {
                pe.seek(
                    at
                )

                val lo =
                    pe.readUnsignedByte()

                val hi =
                    pe.readUnsignedByte()

                return lo or
                    (hi shl 8)
            }

            fun u32(
                at: Long
            ): Long =
                u16(
                    at
                ).toLong() or
                    (
                        u16(
                            at +
                                2L
                        ).toLong() shl
                            16
                    )

            require(
                u16(
                    0L
                ) ==
                    0x5A4D
            ) {
                "Windows Native MZ başlığı geçersiz."
            }

            val nt =
                u32(
                    0x3cL
                )

            require(
                nt in
                    64L..
                    (file.length() -
                        24L)
            ) {
                "Windows Native PE offset geçersiz."
            }

            require(
                u32(
                    nt
                ) ==
                    0x00004550L
            ) {
                "Windows Native PE imzası geçersiz."
            }

            require(
                u16(
                    nt +
                        4L
                ) ==
                    0x8664
            ) {
                "Windows Native çıktı x86-64 PE değil."
            }
        }
    }


    private fun buildWindowsIfRequested(
        context: Context,
        draft: ProjectDraft,
        siteRoot: File?,
        state: JobState
    ) {
        if (
            DeviceArtifactKind.WINDOWS_EXE !in
                requestedOutputs(
                    draft
                )
        ) {
            return
        }

        check(
            WindowsPortableHostStore
                .isInstalled(
                    context
                )
        ) {
            "Windows Portable Host doğrulanmadı."
        }

        val artifactRoot =
            File(
                context.filesDir,
                "device-build/artifacts/${state.id}"
            ).apply {
                mkdirs()
            }

        val target =
            File(
                artifactRoot,
                "${safeName(draft.appName)}-${state.buildNo}.exe"
            )

        state.logs.add(
            "🪟 Windows Portable EXE cihaz üzerinde hazırlanıyor."
        )

        state.progress =
            maxOf(
                state.progress,
                70
            )

        runBlocking {
            WindowsPortableExePackager
                .packageProject(
                    context = context,
                    draft = draft,
                    siteRoot = siteRoot,
                    target = target
                ) {
                    detail ->
                    state.logs.add(
                        detail
                    )
                }
        }

        require(
            target.isFile &&
                target.length() >
                    WindowsPortableHostStore.HOST_BYTES
        ) {
            "Windows Portable EXE çıktısı oluşturulamadı."
        }

        state.exe = target
        state.progress =
            maxOf(
                state.progress,
                90
            )

        state.logs.add(
            "✅ Windows Portable EXE hazır."
        )
    }

    private fun buildNodeWeb(
        context: Context,
        draft: ProjectDraft,
        workspace: File,
        rootfs: File,
        shell: LinuxShellEngine,
        state: JobState
    ) {
        val handoff=state.r542Handoff
        val site=if(handoff!=null){
            R542WebHandoff.verify(handoff.first,handoff.second){checkCancelled(state)}
            handoff.first
        }else compileNodeSite(draft,workspace,rootfs,shell,state)
        state.logs.add("✅ Web kaynakları derlendi.")
        state.progress = 55

        if (
            wantsAndroidOutputs(
                draft
            )
        ) {
            buildWebWrapper(
                context,
                draft,
                workspace,
                rootfs,
                shell,
                state,
                site,
                nodeWebAssets = true
            )
        }

        buildWindowsIfRequested(
            context = context,
            draft = draft,
            siteRoot = site,
            state = state
        )
        if(handoff!=null){
            state.apk?.let{R542WebHandoff.verifyArchive(it,"assets/site/",handoff.second){checkCancelled(state)}}
            state.aab?.let{R542WebHandoff.verifyArchive(it,"base/assets/site/",handoff.second){checkCancelled(state)}}
            R542WebHandoff.verify(site,handoff.second){checkCancelled(state)}
            state.logs.add("R542_ANDROID_WEB_PAYLOAD=PASS")
        }
    }

    private fun compileNodeSite(draft:ProjectDraft,workspace:File,rootfs:File,shell:LinuxShellEngine,state:JobState):File {
        state.logs.add("📦 Node/Web bağımlılıkları hazırlanıyor.")
        val candidate=state.r542CandidateStage!=null
        val source=File(workspace,"source")
        if(candidate)require(File(source,"package-lock.json").isFile){"R542_NODE_LOCK_REQUIRED"}
        val pin=if(candidate)"export PATH=/opt/appforge-device/node-26.14.0/bin:\$PATH; " else ""
        val scope=state.r544CandidateCacheIdentity
        val home=state.r544CacheHome
        val scratch=state.r544CacheScratch
        val cacheDir=File(workspace,"r544-npm-cache")
        val restored=if(candidate && state.offline && scope!=null && home!=null && scratch!=null){
            val result=runCatching{
                require(cacheDir.mkdir())
                R544ScopedDirectoryCache.restore(home,"node",scope,File(cacheDir,"_cacache")){checkCancelled(state)}
            }.getOrDefault("INVALID")
            checkCancelled(state);state.logs.add("R544_DIRECTORY_CACHE_RESTORE node="+result)
            result=="HIT"
        }else false
        val override=if(restored)"APPFORGE_R544_NPM_CACHE=1 " else ""
        val command=pin+override+"APPFORGE_DEVICE_OFFLINE="+(if(state.offline)1 else 0)+" "
        val tree=File(source,"node_modules")
        val useTree=candidate && state.offline && scope!=null && home!=null && scratch!=null &&
            !java.nio.file.Files.exists(tree.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS) && R545NodeTree.eligible(source)
        if(useTree){
            val treeScope=R525Digest.linesSha(sequenceOf("r545-node-tree-v1",requireNotNull(scope)))
            val mirror=File(workspace,"r545-node-tree-mirror")
            val hit=runCatching{
                val status=R544ScopedDirectoryCache.restore(requireNotNull(home),"node-tree",treeScope,mirror){checkCancelled(state)}
                if(status=="HIT")R545NodeTree.materialize(mirror,tree){checkCancelled(state)}
                status=="HIT"
            }.getOrDefault(false)
            checkCancelled(state)
            state.logs.add("R545_NODE_TREE_RESTORE="+if(hit)"HIT" else "MISS")
            if(!hit){
                runShellBlocking(shell,rootfs,workspace,state,command+"APPFORGE_R545_NODE_PHASE=prepare /bin/sh /workspace/runtime/build-node.sh","node-web-prepare")
                val snapshot=File(workspace,"r545-node-tree-snapshot")
                runCatching{
                    R545NodeTree.snapshot(tree,snapshot){checkCancelled(state)}
                    R544ScopedDirectoryCache.capture(snapshot,File(requireNotNull(scratch),"node-tree-cache.bin"),"node-tree",treeScope){checkCancelled(state)}
                }.onSuccess{state.r544Pending.add(it)}
                checkCancelled(state)
            }
            runShellBlocking(shell,rootfs,workspace,state,command+"APPFORGE_R545_NODE_PHASE=build /bin/sh /workspace/runtime/build-node.sh","node-web")
        }else runShellBlocking(shell,rootfs,workspace,state,command+" /bin/sh /workspace/runtime/build-node.sh","node-web")
        if(candidate && state.offline && scope!=null && scratch!=null){
            val data=if(restored)File(cacheDir,"_cacache")else File(rootfs,"opt/appforge-device/npm-cache-v1/_cacache")
            runCatching{R544ScopedDirectoryCache.capture(data,File(scratch,"node-cache.bin"),"node",scope){checkCancelled(state)}}
                .onSuccess{state.r544Pending.add(it)}
                .onFailure{state.logs.add("R544_DIRECTORY_CACHE_CAPTURE node=UNAVAILABLE")}
            checkCancelled(state)
        }
        val relative=File(workspace,".appforge-web-output").readText().trim()
        require(relative.isNotBlank()){"Web build çıktısı belirlenemedi."}
        val site=if(candidate)R542WebHandoff.resolveOutput(source,relative) else File(source,relative).canonicalFile
        require(site.isDirectory && File(site,"index.html").isFile){"Derlenmiş web index.html bulunamadı."}
        RustProjectPolicy.stageNodeWebPayload(draft,source,site)
        return site
    }

    private fun resolveStaticWebRoot(draft: ProjectDraft, workspace: File): File? {
        if (draft.sourceMode == SourceMode.URL) return null
        val copiedRoot = File(workspace, "source")
        val originalRoot = draft.importedFolder?.let(::File)?.canonicalFile
        val originalStart = draft.startPage?.let(::File)?.canonicalFile

        if (originalRoot != null && originalStart != null && originalStart.isFile) {
            val rel = runCatching { originalStart.relativeTo(originalRoot) }.getOrNull()
            val copiedStart = rel?.let { File(copiedRoot, it.path) }
            copiedStart?.parentFile?.takeIf { File(it, "index.html").isFile }?.let { return it }
        }

        if (File(copiedRoot, "index.html").isFile) return copiedRoot
        return copiedRoot.walkTopDown().maxDepth(12).firstOrNull {
            it.isFile && it.name.equals("index.html", true)
        }?.parentFile
    }

    private fun buildWebWrapper(
        context: Context,
        draft: ProjectDraft,
        workspace: File,
        rootfs: File,
        shell: LinuxShellEngine,
        state: JobState,
        siteRoot: File?,
        nodeWebAssets: Boolean = false,
        fastWebBuild: Boolean = false
    ) {
        val stages = BuildStageTimings { state.logs.add(it) }
        val project=prepareWebWrapperProject(context,draft,workspace,siteRoot,nodeWebAssets,fastWebBuild,stages)
        val updatedCore=state.r542CandidateStage!=null && R543AndroidCore.enabled(rootfs)
        if(updatedCore){
            R543AndroidCore.prepareWrapper(project)
            state.logs.add("R543_ANDROID_CORE_CANDIDATE=SDK37.2_AGP9.5.3_GRADLE9.9.3")
        }
        state.logs.add("🤖 Android paketi cihazda oluşturuluyor.")
        stages.measure(BuildStageTimings.Stage.PACKAGING) {
            buildGradleProject(
                context = context,
                draft = draft,
                project = project,
                workspace = workspace,
                rootfs = rootfs,
                shell = shell,
                state = state,
                gradleVersion = if(updatedCore) R543AndroidCore.GRADLE else "9.3.1",
                useBuildCache =
                    fastWebBuild
            )
        }
    }

    // Shared generator: normal Node/Web builds and fixed candidate-only integration
    // use the same Java sources, config, manifest, resources and SDK properties.
    internal fun prepareWebWrapperProject(
        context:Context,draft:ProjectDraft,workspace:File,siteRoot:File?,
        nodeWebAssets:Boolean,fastWebBuild:Boolean,stages:BuildStageTimings=BuildStageTimings()
    ):File {
        WebviewProjectSettings.validate(draft)
        val project = File(workspace, "android-wrapper")
        project.deleteRecursively()

        val javaDir = File(project, "app/src/main/java/com/appforge/runtime").apply { mkdirs() }
        val assetsDir = File(project, "app/src/main/assets").apply { mkdirs() }
        stages.measure(BuildStageTimings.Stage.TEMPLATE) {
            File(workspace, "runtime/FastActivity.java").copyTo(File(javaDir, "FastActivity.java"), overwrite = true)
            File(workspace, "runtime/AppForgeLocalAssets.java").copyTo(File(javaDir, "AppForgeLocalAssets.java"), overwrite = true)

            File(workspace, "runtime/AppForgeShareProvider.java").copyTo(File(javaDir, "AppForgeShareProvider.java"), overwrite = true)
            File(workspace, "runtime/AppForgeDocuments.java").copyTo(File(javaDir, "AppForgeDocuments.java"), overwrite = true)
            File(workspace, "runtime/AppForgePdfReader.java").copyTo(File(javaDir, "AppForgePdfReader.java"), overwrite = true)

        }
        val site = File(assetsDir, "site").apply { mkdirs() }
        stages.measure(BuildStageTimings.Stage.ASSETS) {
            if (draft.sourceMode == SourceMode.LOCAL) {
                val source = siteRoot ?: error("index.html bulunamadı.")
                check(source.copyRecursively(site, overwrite = true)) {
                    "Web dosyaları Android assets alanına kopyalanamadı."
                }
            } else {
                File(site, "index.html").writeText("<!doctype html><html><body></body></html>")
            }

        }
        val pdfProject = draft.sourceMode == SourceMode.LOCAL && draft.sourceTechnology == "pdf"
        if (pdfProject) {
            require(siteRoot != null && com.appforge.studio.io.PdfProjectSource.isProject(siteRoot)) { "PDF proje bütünlüğü geçersiz." }
            require(com.appforge.studio.io.PdfProjectSource.isProject(site)) { "Kopyalanmış PDF bütünlüğü geçersiz." }
            com.appforge.studio.io.PdfProjectSource.validate(File(site, com.appforge.studio.io.PdfProjectSource.DOCUMENT))
        }
        val config = JSONObject()
            .put("pdfDocument", pdfProject)
            .put("sourceMode", draft.sourceMode.name)
            .put("assetHttpsEnabled", (nodeWebAssets || draft.microphone) && draft.sourceMode == SourceMode.LOCAL)
            .put("webUrl", draft.webUrl)
            .put("appName", draft.appName)
            .put("splashEnabled", draft.splashEnabled)
            .put("splashText", draft.splashText)
            .put("backgroundColor", draft.backgroundColor)
            .put("statusBarColor", draft.statusBarColor)
            .put("navigationBarColor", draft.navigationBarColor)
            .put("fullscreen", draft.fullscreen)
            .put("notifications", draft.notifications)
            .put("camera", draft.camera)
            .put("microphone", draft.microphone)
            .put("deepLinkEnabled", draft.deepLinkEnabled)
            .put("deepLinkScheme", draft.deepLinkScheme)
            .put("deepLinkHost", draft.deepLinkHost)
            .put("deepLinkPathPrefix", draft.deepLinkPathPrefix)
            .put("location", draft.location)
            .put("fileUpload", draft.fileUpload)
            .put("downloads", draft.downloads)
            .put("webJavaScriptEnabled", draft.webJavaScriptEnabled)
            .put("webDomStorageEnabled", draft.webDomStorageEnabled)
            .put("webZoomEnabled", draft.webZoomEnabled)
            .put("webWideViewPortEnabled", draft.webWideViewPortEnabled)
            .put("webOverviewModeEnabled", draft.webOverviewModeEnabled)
            .put("webMediaAutoplayEnabled", draft.webMediaAutoplayEnabled)
            .put("webMixedContentAllowed", draft.webMixedContentAllowed)
        .put("localNetworkRequired", WebviewProjectSettings.needsLocalNetwork(draft))
            .put("nativeBridge", draft.javascriptBridge)
            .put("nativeBridgeAllowRemote", draft.remoteBridgeAllowed)
            .put("qrScanner", draft.qrScanner)
            .put("versionName", draft.versionName)
            .put("hasCustomIcon", !draft.iconUri.isNullOrBlank())
            .put("shareBridge", draft.shareBridge)
            .put("clipboardBridge", draft.clipboardBridge)
            .put("vibrationBridge", draft.vibrationBridge)
            .put("offlineCache", draft.offlineCache)

        File(assetsDir, "appforge-fast.json").writeText(config.toString())
        writeAndroidRootProject(project)
        File(project, "app/build.gradle.kts").writeText(webAppGradle(draft))
        stages.measure(BuildStageTimings.Stage.MANIFEST) {
            File(project, "app/src/main/AndroidManifest.xml").apply {
                parentFile?.mkdirs()
                writeText(webManifest(draft))
            }
            File(project,"app/src/main/res/xml/zz_appforge_network_security.xml").apply {
                parentFile?.mkdirs();writeText(WebviewProjectSettings.networkSecurityXml(draft))
            }
        }
        stages.measure(BuildStageTimings.Stage.RESOURCES) {
            File(project, "app/src/main/res/values/appforge_theme.xml").apply {
                parentFile?.mkdirs()
                writeText("""<resources><color name="appforge_primary">${xml(draft.primaryColor)}</color>
                    <style name="AppForgeTheme" parent="android:style/Theme.Material.NoActionBar">
                    <item name="android:colorPrimary">@color/appforge_primary</item>
                    <item name="android:colorPrimaryDark">@color/appforge_primary</item>
                    <item name="android:colorAccent">@color/appforge_primary</item></style></resources>""".trimIndent())
            }
            DeviceProjectIcon.install(context, draft, project)
        }
        writeSdkFiles(
            project = project,
            enableBuildCache =
                fastWebBuild
        )

        return project
    }

    internal fun prepareR541JniScaffold(project:File) {
        writeAndroidRootProject(project)
        writeSdkFiles(project)
    }

    private fun buildAndroidProject(
        context: Context,
        draft: ProjectDraft,
        workspace: File,
        rootfs: File,
        shell: LinuxShellEngine,
        state: JobState
    ) {
        val project = File(workspace, "source")
        require(File(project, "settings.gradle").isFile || File(project, "settings.gradle.kts").isFile) {
            "Android Gradle settings.gradle(.kts) bulunamadı."
        }
        RustProjectPolicy.stageAndroidJni(draft,project)
        if (R400NativeIdentity.applyRequested(project,draft.packageName)) {
            state.logs.add("R400_NATIVE_APPLICATION_ID=APPLIED_TO_BUILD_COPY")
        }
        DeviceProjectIcon.install(context, draft, project)
        writeSdkFiles(project)
        val gradleVersion = detectGradleVersion(project)
        state.logs.add("🤖 Native Android proje • Gradle $gradleVersion")
        buildGradleProject(context, draft, project, workspace, rootfs, shell, state, gradleVersion)
    }

    /** Explicit authored standalone RN Android consumer. Public capability gates
     * remain separate; this backend never silently runs Expo prebuild. */
    private fun buildReactNativeRustProject(context:Context,draft:ProjectDraft,workspace:File,rootfs:File,shell:LinuxShellEngine,state:JobState) {
        require(RustProjectPolicy.sourceRoot(draft)!=null){"Standalone React Native Rust kaynağı gerekli"}
        RustProjectPolicy.requireReactNativeJsi(draft)
        val project=RecoveryPathAnchor.checkedAndroidPath(File(workspace,"source/android"))
        require(File(project,"settings.gradle").isFile || File(project,"settings.gradle.kts").isFile){"Kaynak tarafından hazırlanmış Android Gradle projesi gerekli; Expo prebuild'e geçilmedi"}
        require(File(project,"app/build.gradle").isFile || File(project,"app/build.gradle.kts").isFile)
        runShellBlocking(shell,rootfs,workspace,state,"APPFORGE_DEVICE_OFFLINE=${if(state.offline)1 else 0} /bin/sh /workspace/runtime/prepare-rn-rust.sh","react-native-rust-bundle")
        RustProjectPolicy.stageReactNativeJsi(draft,project)
        writeSdkFiles(project,sdkRoot="/opt/appforge-device/expo-sdk-36")
        state.logs.add("React Native Rust • açık Android kaynak projesi • otomatik Expo prebuild yok")
        buildGradleProject(context,draft,project,workspace,rootfs,shell,state,detectGradleVersion(project),nodeRequired=true,variantOverride="AppforgeAcceptance")
    }

    private fun buildExpoProject(
        context: Context,
        draft: ProjectDraft,
        workspace: File,
        rootfs: File,
        shell: LinuxShellEngine,
        state: JobState
    ) {
        state.logs.add(
            "🧪 Expo 54 / React Native 0.81 cihaz motoru hazırlanıyor."
        )
        advanceProgress(state, 32, "Expo kaynakları hazırlanıyor")
        if(state.packedExpoClone){
            runShellBlocking(shell,rootfs,workspace,state,
                "/bin/sh /workspace/runtime/r199-expo-tools.sh","expo-verified-tools",180_000L)
            state.logs.add("R279_EXPO_NPM_SEED_PREPARE=START")
            val seed=R159NpmSeed.prepare(context,workspace,canceled={checkCancelled(state)})
            state.logs.add("R279_EXPO_NPM_SEED_PREPARE=PASS")
            state.logs.add("R199_EXPO_SEED_INPUT_BYTES="+seed.initialBytes)
            runShellBlocking(shell,rootfs,workspace,state,
                "APPFORGE_R91_NETWORK=0 /opt/appforge-device/node-26.14.0/bin/node /workspace/runtime/r91-expo-cache.cjs --seed-only","expo-verified-npm-seed")
        }

        runShellBlocking(
            shell = shell,
            rootfs = rootfs,
            workspace = workspace,
            state = state,
            command =
                "APPFORGE_DEVICE_OFFLINE=${if (state.offline) 1 else 0} " +
                    "APPFORGE_RUST_JSI=${if(R504ExpoNativeApp.enabled(draft.sourceBuildEngine,RustProjectPolicy.sourceRoot(draft)!=null))1 else 0} " +
                    "APPFORGE_RUST_TURBO=${if(RustProjectPolicy.sourceRoot(draft)!=null && RustProjectPolicy.reactNativeBinding(requireNotNull(RustProjectPolicy.sourceRoot(draft))).turbo)1 else 0} " +
                    "APPFORGE_EXPO_PACKAGE_ID=${sh(draft.packageName)} " +
                    "/bin/sh /workspace/runtime/build-expo.sh",
            suffix = "expo-prebuild"
        )
        if(state.packedExpoClone) {
            runShellBlocking(shell,rootfs,workspace,state,
                "/bin/sh /workspace/runtime/r519-expo-native-guard.sh","expo-native-guard",60_000L)
        }
        advanceProgress(state, 52, "Expo Android projesi hazır")
        if (RustProjectPolicy.sourceRoot(draft)!=null) {
            state.logs.add("R503_JSI_STAGE=START")
            RustProjectPolicy.stageReactNativeJsi(draft,File(workspace,"source/android"))
            state.logs.add("R503_JSI_STAGE=PASS")
        }

        val project =
            File(
                workspace,
                "source/android"
            )

        require(
            File(project, "settings.gradle").isFile
        ) {
            "Expo prebuild Android settings.gradle üretmedi."
        }

        writeSdkFiles(
            project = project,
            sdkRoot = "/opt/appforge-device/expo-sdk-36"
        )

        state.logs.add(
            "🧪 Expo native Android proje Gradle ile derleniyor."
        )

        state.logs.add(
            "APPFORGE_EXPO_STANDALONE_VARIANT=AppforgeAcceptance"
        )

        state.logs.add(
            "APPFORGE_EXPO_GRADLE_SDK_ROOT=/opt/appforge-device/expo-sdk-36"
        )

        buildGradleProject(
            context = context,
            draft = draft,
            project = project,
            workspace = workspace,
            rootfs = rootfs,
            shell = shell,
            state = state,
            gradleVersion = detectGradleVersion(project),
            nodeRequired = true,
            variantOverride = "AppforgeAcceptance"
        )
    }


    private fun buildPythonProject(
        context: Context,
        draft: ProjectDraft,
        workspace: File,
        rootfs: File,
        shell: LinuxShellEngine,
        state: JobState
    ) {
        if(state.r542CandidateStage!=null){
            val pythonVersion=R543PythonCandidate.version(rootfs)
            R543PythonCandidate.prepareTemplate(File(workspace,"runtime"),pythonVersion)
            state.logs.add("R543_PYTHON_CANDIDATE_VERSION="+pythonVersion)
        }
        val template = File(workspace, "runtime/python-template")
        val project = File(workspace, "python-android")
        project.deleteRecursively()
        check(template.copyRecursively(project, overwrite = true)) { "Python Android template hazırlanamadı." }

        val source = File(workspace, "source")
        val pythonDest = File(project, "app/src/main/python").apply { mkdirs() }
        val ignored = setOf(".git", ".gradle", ".venv", "venv", "__pycache__", "node_modules", "build", "dist")

        val sourceScanStarted=System.nanoTime()
        val pythonSourceBuffer=ByteArray(128*1024)
        source.walkTopDown().onEnter { dir -> checkCancelled(state); dir == source || dir.name !in ignored }.maxDepth(12).filter {
            it.isFile && it.extension.lowercase() in setOf("py", "json", "txt", "csv", "yaml", "yml", "toml", "ini", "cfg") &&
                it.relativeTo(source).path.split(File.separatorChar).none { part -> part in ignored }
        }.forEach { file ->
            val relative = file.relativeTo(source)
            val target = File(pythonDest, relative.path)
            target.parentFile?.mkdirs()
            file.inputStream().use { input -> target.outputStream().use { output ->
                while(true) {
                    checkCancelled(state)
                    val n=input.read(pythonSourceBuffer)
                    if(n<0)break
                    if(n>0)output.write(pythonSourceBuffer,0,n)
                }
            } }
        }

        state.logs.add("R525_PYTHON_SOURCE_STAGE_MS="+((System.nanoTime()-sourceScanStarted)/1_000_000L))
        val entry = listOf(File(pythonDest, "main.py"), File(pythonDest, "app.py")).firstOrNull { it.isFile }
            ?: pythonDest.walkTopDown().firstOrNull {
                it.isFile && (it.name.equals("main.py", true) || it.name.equals("app.py", true))
            }
            ?: error("Python main.py veya app.py bulunamadı.")

        val module = entry.relativeTo(pythonDest).invariantSeparatorsPath.removeSuffix(".py").replace('/', '.')
        val bridge = File(pythonDest, "appforge_entry.py")
        bridge.writeText(
            bridge.readText().replace(
                "importlib.import_module(\"main\")",
                "importlib.import_module(${JSONObject.quote(module)})"
            )
        )

        source.walkTopDown().maxDepth(3).firstOrNull {
            it.isFile && it.name.equals("requirements.txt", true)
        }?.copyTo(File(project, "app/requirements.txt"), overwrite = true)

        RustProjectPolicy.stagePythonModule(draft,project)
        var localWheels=false
        if(state.r542CandidateStage!=null && state.offline && File(source,"appforge-wheelhouse").exists()){
            val wheelhouse=File(workspace,"r544-wheelhouse")
            // Validate source pins even on a cache hit; the source copy owns the
            // requirements and wheel bytes. Only identical verified data is used.
            localWheels=R544Wheelhouse.stage(source,File(project,"app/requirements.txt"),wheelhouse){checkCancelled(state)}
            val scope=state.r544CandidateCacheIdentity
            val home=state.r544CacheHome
            val scratch=state.r544CacheScratch
            if(localWheels && scope!=null && home!=null && scratch!=null){
                val probe=File(workspace,"r544-wheelhouse-restored")
                val hit=R544ScopedDirectoryCache.restore(home,"python-wheel",scope,probe){checkCancelled(state)}
                state.logs.add("R544_DIRECTORY_CACHE_RESTORE python-wheel="+hit)
                if(hit=="HIT"){
                    require(R528SourceSeal.digest(probe){checkCancelled(state)}==R528SourceSeal.digest(wheelhouse){checkCancelled(state)}){"R544_WHEEL_CACHE_SOURCE_MISMATCH"}
                    // Both are fresh private copies, verified against source pins.
                    // Use the restored wheel bytes, not merely report a cache hit.
                    val checkedOriginal=File(workspace,"r544-wheelhouse-source-verified")
                    java.nio.file.Files.move(wheelhouse.toPath(),checkedOriginal.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                    java.nio.file.Files.move(probe.toPath(),wheelhouse.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                }else{
                    runCatching{R544ScopedDirectoryCache.capture(wheelhouse,File(scratch,"wheel-cache.bin"),"python-wheel",scope){checkCancelled(state)}}
                        .onSuccess{state.r544Pending.add(it)}
                        .onFailure{state.logs.add("R544_DIRECTORY_CACHE_CAPTURE python-wheel=UNAVAILABLE")}
                }
                checkCancelled(state)
            }
        }
        File(project, "app/build.gradle.kts").writeText(pythonAppGradle(draft,localWheels))
        val manifest = File(project, "app/src/main/AndroidManifest.xml")
        manifest.writeText(
            manifest.readText().replace(
                "android:label=\"AppForge Python\"",
                "android:label=\"${xml(draft.appName)}\""
            )
        )
        DeviceProjectIcon.install(context, draft, project)
        writeSdkFiles(project)

        state.logs.add("🐍 Python / Chaquopy cihaz derlemesi hazırlanıyor.")
        buildGradleProject(context, draft, project, workspace, rootfs, shell, state, "9.3.1")
    }

    private fun buildGradleProject(
        context: Context,
        draft: ProjectDraft,
        project: File,
        workspace: File,
        rootfs: File,
        shell: LinuxShellEngine,
        state: JobState,
        gradleVersion: String,
        nodeRequired: Boolean = false,
        variantOverride: String? = null,
        useBuildCache: Boolean = false
    ) {
        val safeWorkspace =
            workspace
                .canonicalFile

        val safeProject =
            project
                .canonicalFile

        require(
            safeProject == safeWorkspace ||
                safeProject.path.startsWith(
                    safeWorkspace.path +
                        File.separator
                )
        ) {
            "Gradle proje kökü çalışma alanı dışında."
        }

        val relativeProject =
            safeProject
                .relativeTo(
                    safeWorkspace
                )
                .invariantSeparatorsPath
                .ifBlank {
                    "."
                }

        state.logs.add(
            "APPFORGE_GRADLE_MOUNT_SCOPE=" +
                if (
                    safeProject ==
                        safeWorkspace
                ) {
                    "PROJECT_ROOT"
                } else {
                    "WORKSPACE_ROOT"
                }
        )

        state.logs.add(
            "APPFORGE_GRADLE_PROJECT_REL=" +
                relativeProject
        )
        advanceProgress(state, 56, "Gradle hazırlanıyor")
        val gradleSeed = if (nodeRequired && state.packedExpoClone && gradleVersion=="8.14.3") {
            R339GradleSeed.prepare(context,safeWorkspace){checkCancelled(state)}.also{
                state.logs.add("R339_GRADLE_SEED="+(if(it)"VERIFIED" else "MISSING"))
            }
        } else false
        val gradleExecutable = "/opt/appforge-device/gradle-$gradleVersion/bin/gradle"
        val gradlePath = runShellBlocking(
            shell,
            rootfs,
            safeWorkspace,
            state,
            "test -x ${sh(gradleExecutable)} || { echo APPFORGE_OFFLINE_GRADLE_MISSING >&2; exit 42; }; " +
                "printf '%s\n' ${sh(gradleExecutable)}",
            "gradle-$gradleVersion"
        ).lineSequence().lastOrNull { it.isNotBlank() }?.trim()
            ?: error("Gradle hazırlanamadı.")
        advanceProgress(state, 60, "Gradle hazır")

        val variant =
            variantOverride
                ?: if (
                    draft.signingMode == SigningMode.CUSTOM
                ) "Release" else "Debug"

        val requestedArtifacts =
            requestedOutputs(
                draft
            )

        val tasks =
            buildList {
                if (
                    DeviceArtifactKind.APK in requestedArtifacts
                ) {
                    add(":app:assemble$variant")
                }

                if (
                    DeviceArtifactKind.AAB in requestedArtifacts
                ) {
                    add(":app:bundle$variant")
                }
            }

        require(
            tasks.isNotEmpty()
        ) {
            "Android build çağrıldı ancak APK/AAB çıktısı seçilmedi."
        }

        val signingArgs = if (draft.signingMode == SigningMode.CUSTOM) {
            val key = copyKeystore(context, draft, safeWorkspace)
            listOf(
                "-Pandroid.injected.signing.store.file=/workspace/${key.name}",
                "-Pandroid.injected.signing.store.password=${draft.storePassword}",
                "-Pandroid.injected.signing.key.alias=${draft.keyAlias}",
                "-Pandroid.injected.signing.key.password=${draft.keyPassword}"
            ).joinToString(" ") { sh(it) }
        } else ""

        val androidSdkRoot =
            if (nodeRequired) {
                "/opt/appforge-device/expo-sdk-36"
            } else {
                "/opt/appforge-device/android-sdk"
            }

        val candidateCache=state.r542CandidateStage!=null && state.r544CandidateCacheIdentity!=null
        val r527Cache = if (state.offline && draft.signingMode==SigningMode.DEBUG &&
            (candidateCache || state.packedExpoClone || state.packedNodeAndroidClone || state.packedRustPythonClone || state.r531PackedOwner!=null) &&
            draft.sourceBuildEngine in R527TaskCache.engines && draft.importedFolder!=null &&
            state.r527TaskCache==null && state.r528SourceSeal!=null) {
            runCatching {
                val fingerprint=requireNotNull(state.r528SourceSeal)
                val info=context.packageManager.getPackageInfo(context.packageName,0)
                val sanitized=draft.copy(storePassword="",keyPassword="",buildApiKey="",keystoreUri=null,keyAlias="")
                val scope=if(candidateCache){
                    R525Digest.linesSha(sequenceOf("r544-candidate-v1",info.versionCode.toString(),info.lastUpdateTime.toString(),
                        requireNotNull(state.r544CandidateCacheIdentity),fingerprint,gradleVersion,variant,relativeProject,
                        sanitized.copy(importedFolder=null,startPage=null).toString()))
                }else{
                    val source=RecoveryPathAnchor.checkedAndroidPath(File(requireNotNull(draft.importedFolder)))
                    val seal=File(requireNotNull(rootfs.parentFile),".v3-active-generation.json")
                    RecoveryPathAnchor.check(seal)
                    require(seal.isFile && seal.length() in 1..(4L*1024*1024))
                    R525Digest.linesSha(sequenceOf("r530-v3",info.versionCode.toString(),source.path,fingerprint,
                        VerifiedModuleDownload.sha(seal),gradleVersion,variant,relativeProject,sanitized.toString()))
                }
                val (session,result)=if(candidateCache)
                    R527TaskCache.prepareCandidate(context.noBackupFilesDir,safeWorkspace,draft.sourceBuildEngine,scope){checkCancelled(state)}
                else R527TaskCache.prepare(context.noBackupFilesDir,safeWorkspace,draft.sourceBuildEngine,scope){checkCancelled(state)}
                checkCancelled(state)
                state.r527TaskCache=session
                state.logs.add((if(candidateCache)"R544_CANDIDATE_CACHE_RESTORE=" else "R527_TASK_CACHE_RESTORE=")+result)
                if(nodeRequired && (state.packedExpoClone || (candidateCache && draft.sourceBuildEngine=="expo"))) {
                    val label=if(candidateCache)"R544_CANDIDATE_NATIVE_CACHE_RESTORE" else "R528_NATIVE_CACHE_RESTORE"
                    runCatching {
                        val (native,nativeResult)=if(candidateCache)
                            R527TaskCache.prepareCandidateNative(context.noBackupFilesDir,safeWorkspace,scope){checkCancelled(state)}
                        else R527TaskCache.prepareNative(context.noBackupFilesDir,safeWorkspace,scope){checkCancelled(state)}
                        checkCancelled(state)
                        state.r528NativeCache=native
                        state.logs.add(label+"="+nativeResult)
                    }.onFailure { state.logs.add(label+"=UNAVAILABLE") }
                }
                true
            }.getOrElse { state.logs.add("R527_TASK_CACHE_RESTORE=UNAVAILABLE"); false }
        } else false
        checkCancelled(state)
        advanceProgress(state, 65, "Native derleme çalışıyor")

        val command = buildString {
            append("export JAVA_HOME=/opt/appforge-device/jdk-17; ")
            if (nodeRequired) {
                append("export PATH=/opt/appforge-device/node-26.14.0/bin:/opt/appforge-device/jdk-17/bin:\$PATH; ")
                append("export NODE_ENV=production; ")
                append("export CI=1; ")
                append("export EXPO_NO_TELEMETRY=1; ")
            } else {
                append("export PATH=/opt/appforge-device/jdk-17/bin:\$PATH; ")
            }
            if (state.r528NativeCache!=null) append("export APPFORGE_R528_NATIVE_CACHE=1; ")
            append("export ANDROID_SDK_ROOT=${sh(androidSdkRoot)}; ")
            append("export ANDROID_HOME=${sh(androidSdkRoot)}; ")
            append("export GRADLE_USER_HOME=/root/.gradle-appforge; export APPFORGE_DOWNLOAD_TELEMETRY=/workspace/module-download.json; ")

            if (nodeRequired) {
                if (gradleSeed) append("export GRADLE_RO_DEP_CACHE=/workspace/r339-gradle-seed; ")
                append(
                    "APPFORGE_EXPO_NATIVE_ROOT=\$(grep -oE " +
                        "'/opt/appforge-device/expo-native-gradle-work/[0-9]+' " +
                        sh("/workspace/$relativeProject/build.gradle") +
                        " | sort -u); "
                )

                append(
                    "if [ -z \"\$APPFORGE_EXPO_NATIVE_ROOT\" ] || " +
                        "[ ! -d \"\$APPFORGE_EXPO_NATIVE_ROOT\" ] || " +
                        "[ ! -s \"\$APPFORGE_EXPO_NATIVE_ROOT/appforge-agp-runtime.init.gradle\" ] || " +
                        "[ ! -s \"\$APPFORGE_EXPO_NATIVE_ROOT/appforge-prefab-exec-shim.init.gradle\" ]; then " +
                        "echo APPFORGE_EXPO_NATIVE_ROOT_DISCOVERY=FAIL; " +
                        "exit 88; " +
                        "fi; "
                )

                append(
                    "echo \"APPFORGE_EXPO_NATIVE_ROOT=\$APPFORGE_EXPO_NATIVE_ROOT\"; "
                )

                append(
                    "export APPFORGE_EXPO_NATIVE_ROOT; "
                )
                if(state.packedExpoClone){
                    append("cp /workspace/runtime/r199-expo-build-tools.init.gradle \"\$APPFORGE_EXPO_NATIVE_ROOT/appforge-r189-build-tools.init.gradle\" || exit 88; ")
                }

                append(
                    "APPFORGE_EXPO_EXEC_PROBE=" +
                        "\"\$APPFORGE_EXPO_NATIVE_ROOT/.appforge-exec-probe-\$\$\"; "
                )

                append(
                    "printf '#!/bin/sh\\nexit 0\\n' > " +
                        "\"\$APPFORGE_EXPO_EXEC_PROBE\"; "
                )

                append(
                    "chmod 0755 \"\$APPFORGE_EXPO_EXEC_PROBE\"; "
                )

                append(
                    "if \"\$APPFORGE_EXPO_EXEC_PROBE\"; then " +
                        "echo APPFORGE_EXPO_ROOTFS_EXEC_PROBE=PASS; " +
                        "else " +
                        "echo APPFORGE_EXPO_ROOTFS_EXEC_PROBE=FAIL; " +
                        "stat -c 'APPFORGE_EXPO_ROOTFS_PROBE_MODE=%a' " +
                        "\"\$APPFORGE_EXPO_EXEC_PROBE\" 2>/dev/null || true; " +
                        "rm -f \"\$APPFORGE_EXPO_EXEC_PROBE\"; " +
                        "exit 89; " +
                        "fi; "
                )

                append(
                    "rm -f \"\$APPFORGE_EXPO_EXEC_PROBE\"; "
                )

                append(
                    "echo \"APPFORGE_EXPO_NATIVE_ROOT_MODE=\$(stat -c '%a' \"\$APPFORGE_EXPO_NATIVE_ROOT\" 2>/dev/null || echo unknown)\"; "
                )

                append("set +e; ")
            }

            append(
                "echo APPFORGE_GRADLE_WORKSPACE_MOUNT=/workspace; "
            )

            append("APPFORGE_GRADLE_PROJECT_DIR=")
            append(
                sh(
                    "/workspace/$relativeProject"
                )
            )
            append("; ")

            append(
                "test -d \"\$APPFORGE_GRADLE_PROJECT_DIR\" || { " +
                    "echo APPFORGE_GRADLE_PROJECT_DIR_MISSING; " +
                    "exit 90; " +
                    "}; "
            )

            append(
                "if [ ! -f \"\$APPFORGE_GRADLE_PROJECT_DIR/settings.gradle\" ] && " +
                    "[ ! -f \"\$APPFORGE_GRADLE_PROJECT_DIR/settings.gradle.kts\" ]; then " +
                    "echo APPFORGE_GRADLE_SETTINGS_MISSING; " +
                    "exit 91; " +
                    "fi; "
            )

            append(
                "cd \"\$APPFORGE_GRADLE_PROJECT_DIR\"; "
            )

            append(
                "echo \"APPFORGE_GRADLE_PROJECT_CWD=\$(pwd)\"; "
            )

            append(sh(gradlePath))
            append(" -p . --no-daemon --console=plain --full-stacktrace ")
            // Typed transfer observation is incompatible with configuration-cache
            // replay. Keep task/build caches; explicitly retain resource events.
            append("--no-configuration-cache ")

            if (useBuildCache || r527Cache) {
                append("--build-cache ")
            }
            if (r527Cache) append("--init-script /workspace/r527-cache.init.gradle ")

            if (nodeRequired) {
                append("--init-script /workspace/runtime/r518-expo-task-timing.init.gradle ")
                if(state.packedExpoClone){
                    append("-Pandroid.aapt2FromMavenOverride=/opt/appforge-device/android-sdk/build-tools/36.0.0/aapt2 -Pandroid.builder.sdkDownload=false ")
                    append("--init-script \"\$APPFORGE_EXPO_NATIVE_ROOT/appforge-r189-build-tools.init.gradle\" ")
                }
                if (R504ExpoNativeApp.enabled(draft.sourceBuildEngine, RustProjectPolicy.sourceRoot(draft)!=null)) {
                    append(R504ExpoNativeApp.earlyInitArgument)
                }
                // APPFORGE_EXPO_AGP_RUNTIME_INIT_V1
                append(
                    "--init-script " +
                        "\"\$APPFORGE_EXPO_NATIVE_ROOT/appforge-agp-runtime.init.gradle\" "
                )

                // APPFORGE_EXPO_PREFAB_EXEC_SECURITY_SHIM_V1
                append(
                    "--init-script " +
                        "\"\$APPFORGE_EXPO_NATIVE_ROOT/appforge-prefab-exec-shim.init.gradle\" "
                )
            }

            if (nodeRequired) append("-Porg.gradle.java.installations.auto-download=false -Porg.gradle.java.installations.paths=/opt/appforge-device/jdk-17 ")
            if (state.offline) append("--offline ")
            append(tasks.joinToString(" "))
            if (signingArgs.isNotBlank()) append(" $signingArgs")

            if (nodeRequired) {
                append("; APPFORGE_GRADLE_RC=\$?; ")
                if(state.packedExpoClone) append("if [ -f /workspace/r519-clang-events.log ]; then cat /workspace/r519-clang-events.log; fi; ")
                if (R504ExpoNativeApp.enabled(draft.sourceBuildEngine, RustProjectPolicy.sourceRoot(draft)!=null)) {
                    append(R504ExpoNativeApp.copybackCommand)
                }

                append(
                    "if [ \"\$APPFORGE_GRADLE_RC\" -ne 0 ] && [ \"\$APPFORGE_GRADLE_RC\" -ne 92 ]; then "
                )

                append(
                    "APPFORGE_EXPO_PREFAB_COMMAND=\$(find " +
                        "\"\$APPFORGE_EXPO_NATIVE_ROOT\" " +
                        "-type f -name prefab_command -print 2>/dev/null | head -n 1); "
                )

                append(
                    "if [ -n \"\$APPFORGE_EXPO_PREFAB_COMMAND\" ]; then "
                )

                append(
                    "echo \"APPFORGE_EXPO_PREFAB_COMMAND_PATH=\$APPFORGE_EXPO_PREFAB_COMMAND\"; "
                )

                append(
                    "echo \"APPFORGE_EXPO_PREFAB_MODE=\$(stat -c '%a' \"\$APPFORGE_EXPO_PREFAB_COMMAND\" 2>/dev/null || echo unknown)\"; "
                )

                append(
                    "echo \"APPFORGE_EXPO_PREFAB_MODE_LONG=\$(stat -c '%A' \"\$APPFORGE_EXPO_PREFAB_COMMAND\" 2>/dev/null || echo unknown)\"; "
                )

                append(
                    "echo \"APPFORGE_EXPO_PREFAB_OWNER=\$(stat -c '%U:%G' \"\$APPFORGE_EXPO_PREFAB_COMMAND\" 2>/dev/null || echo unknown)\"; "
                )

                append(
                    "echo \"APPFORGE_EXPO_PREFAB_PARENT_MODE=\$(stat -c '%a' \"\$(dirname \"\$APPFORGE_EXPO_PREFAB_COMMAND\")\" 2>/dev/null || echo unknown)\"; "
                )

                append(
                    "if [ -x \"\$APPFORGE_EXPO_PREFAB_COMMAND\" ]; then " +
                        "echo APPFORGE_EXPO_PREFAB_EXECUTABLE=YES; " +
                        "else " +
                        "echo APPFORGE_EXPO_PREFAB_EXECUTABLE=NO; " +
                        "fi; "
                )

                append(
                    "if [ -r \"\$APPFORGE_EXPO_PREFAB_COMMAND\" ]; then " +
                        "echo APPFORGE_EXPO_PREFAB_READABLE=YES; " +
                        "else " +
                        "echo APPFORGE_EXPO_PREFAB_READABLE=NO; " +
                        "fi; "
                )

                append(
                    "if [ \"\$(head -c 2 \"\$APPFORGE_EXPO_PREFAB_COMMAND\" 2>/dev/null || true)\" = '#!' ]; then " +
                        "echo APPFORGE_EXPO_PREFAB_SHEBANG=YES; " +
                        "else " +
                        "echo APPFORGE_EXPO_PREFAB_SHEBANG=NO; " +
                        "fi; "
                )

                append(
                    "echo \"APPFORGE_EXPO_PREFAB_FILE_TYPE=\$(file -b \"\$APPFORGE_EXPO_PREFAB_COMMAND\" 2>/dev/null || echo unknown)\"; "
                )

                // APPFORGE_EXPO_PREFAB_EXECUTION_DIAGNOSTICS_V1

                append(
                    "APPFORGE_EXPO_AGP_VERSION_FILE=" +
                        "\"\$APPFORGE_EXPO_NATIVE_ROOT/appforge-agp-runtime-version.txt\"; "
                )

                append(
                    "if [ -s \"\$APPFORGE_EXPO_AGP_VERSION_FILE\" ]; then " +
                        "echo \"APPFORGE_EXPO_AGP_RUNTIME_VERSION=\$(tr -d '\\r\\n' < \"\$APPFORGE_EXPO_AGP_VERSION_FILE\")\"; " +
                        "else " +
                        "echo APPFORGE_EXPO_AGP_RUNTIME_VERSION=UNKNOWN; " +
                        "fi; "
                )

                append(
                    "echo \"APPFORGE_EXPO_PREFAB_LINE_COUNT=\$(wc -l < \"\$APPFORGE_EXPO_PREFAB_COMMAND\" 2>/dev/null || echo unknown)\"; "
                )

                append(
                    "echo \"APPFORGE_EXPO_PREFAB_SHA256=\$(sha256sum \"\$APPFORGE_EXPO_PREFAB_COMMAND\" 2>/dev/null | cut -d ' ' -f 1)\"; "
                )

                append(
                    "APPFORGE_EXPO_PREFAB_FIRST_LINE=\$(head -n 1 " +
                        "\"\$APPFORGE_EXPO_PREFAB_COMMAND\" 2>/dev/null | " +
                        "sed 's#/opt/appforge-device#[DEVICE]#g; " +
                        "s#/workspace/source#[SOURCE]#g' | cut -c 1-240); "
                )

                append(
                    "echo \"APPFORGE_EXPO_PREFAB_FIRST_LINE=\$APPFORGE_EXPO_PREFAB_FIRST_LINE\"; "
                )

                append(
                    "APPFORGE_EXPO_PREFAB_CWD=" +
                        "/workspace/source/node_modules/expo-modules-core/android; "
                )

                append(
                    "APPFORGE_EXPO_JAVA_PROBE=" +
                        "\"\$APPFORGE_EXPO_NATIVE_ROOT/AppForgeProcessProbe.java\"; "
                )

                append(
                    "APPFORGE_EXPO_JAVA_PROBE_LOG=" +
                        "\"\$APPFORGE_EXPO_NATIVE_ROOT/appforge-java-prefab-probe.log\"; "
                )

                append(
                    "set +e; " +
                        "\"\$JAVA_HOME/bin/java\" " +
                        "\"\$APPFORGE_EXPO_JAVA_PROBE\" " +
                        "\"\$APPFORGE_EXPO_PREFAB_COMMAND\" " +
                        "\"\$APPFORGE_EXPO_PREFAB_CWD\" " +
                        "> \"\$APPFORGE_EXPO_JAVA_PROBE_LOG\" 2>&1; " +
                        "APPFORGE_EXPO_JAVA_PROBE_RC=\$?; "
                )

                append(
                    "grep '^APPFORGE_EXPO_JAVA_PREFAB_' " +
                        "\"\$APPFORGE_EXPO_JAVA_PROBE_LOG\" 2>/dev/null || true; "
                )

                append(
                    "echo \"APPFORGE_EXPO_JAVA_PREFAB_PROBE_RC=\$APPFORGE_EXPO_JAVA_PROBE_RC\"; "
                )

                append(
                    "rm -f \"\$APPFORGE_EXPO_JAVA_PROBE_LOG\"; "
                )

                append(
                    "APPFORGE_EXPO_SH_PROBE_LOG=" +
                        "\"\$APPFORGE_EXPO_NATIVE_ROOT/appforge-sh-prefab-probe.log\"; "
                )

                append(
                    "(cd \"\$APPFORGE_EXPO_PREFAB_CWD\" && " +
                        "/bin/sh \"\$APPFORGE_EXPO_PREFAB_COMMAND\") " +
                        "> \"\$APPFORGE_EXPO_SH_PROBE_LOG\" 2>&1; " +
                        "APPFORGE_EXPO_SH_PROBE_RC=\$?; "
                )

                append(
                    "echo \"APPFORGE_EXPO_SH_PREFAB_PROBE_RC=\$APPFORGE_EXPO_SH_PROBE_RC\"; "
                )

                append(
                    "if [ \"\$APPFORGE_EXPO_SH_PROBE_RC\" -eq 0 ]; then " +
                        "echo APPFORGE_EXPO_SH_PREFAB_PROBE=PASS; " +
                        "else " +
                        "echo APPFORGE_EXPO_SH_PREFAB_PROBE=FAIL; " +
                        "echo APPFORGE_EXPO_SH_PREFAB_LOG_BEGIN; " +
                        "sed 's#/opt/appforge-device#[DEVICE]#g; " +
                        "s#/workspace/source#[SOURCE]#g' " +
                        "\"\$APPFORGE_EXPO_SH_PROBE_LOG\" 2>/dev/null | " +
                        "head -n 20 || true; " +
                        "echo APPFORGE_EXPO_SH_PREFAB_LOG_END; " +
                        "fi; "
                )

                append(
                    "rm -f \"\$APPFORGE_EXPO_SH_PROBE_LOG\"; "
                )

                append(
                    "else " +
                        "echo APPFORGE_EXPO_PREFAB_COMMAND=NOT_FOUND; " +
                        "fi; "
                )

                append("fi; ")
                append("exit \"\$APPFORGE_GRADLE_RC\"")
            }
        }

        runShellBlocking(shell, rootfs, safeWorkspace, state, command, "android-build")
        advanceProgress(state, 90, "Gradle tamamlandı")

        /*
         * APPFORGE_DETERMINISTIC_GRADLE_ARTIFACT_SELECTION_V22
         *
         * Gradle was previously followed by a project-wide APK/AAB scan
         * and max(lastModified). That could select a stale artifact from
         * another module or variant.
         *
         * Selection is now scoped to the exact :app Gradle outputs and
         * requested variant.
         */
        val sources = linkedMapOf<String, File?>()
        if (DeviceArtifactKind.APK in requestedArtifacts)
            sources["apk"] = GradleArtifactSelector.selectApk(project, variant)
        if (DeviceArtifactKind.AAB in requestedArtifacts)
            sources["aab"] = GradleArtifactSelector.selectAab(project, variant)
        // Use the same copied normal-route keystore, preserving SAF/JKS/BKS selection.
        // The fast-route vault-only PKCS12 loader is deliberately not used here.
        if ("apk" in sources) state.logs.add("📦 Deterministik APK • seçilen variant")
        if ("aab" in sources) state.logs.add("📦 Deterministik AAB • seçilen variant")
        val expectedCertificate = if (draft.signingMode == SigningMode.CUSTOM) {
            val password = draft.storePassword.toCharArray()
            try {
                val copiedKey = File(safeWorkspace, "appforge-release.keystore")
                listOf("PKCS12", "JKS", "BKS").firstNotNullOfOrNull { type ->
                    runCatching {
                        java.security.KeyStore.getInstance(type).also { store ->
                            copiedKey.inputStream().use { store.load(it, password) }
                        }.getCertificate(draft.keyAlias)
                    }.getOrNull()
                } ?: error("Normal Android signer certificate unavailable.")
            } finally { password.fill('\u0000') }
        } else null
        var apkCertificates: List<java.security.cert.X509Certificate>? = null
        var aabCertificates: List<java.security.cert.Certificate>? = null
        val collected = AndroidArtifactPublication.collect(
            File(context.filesDir, "device-build/artifacts"), state.id, project, sources,
            checkCancelled = { checkCancelled(state) },
            verify = { kind, file ->
                RustProjectPolicy.verifyAndroidJniPackage(draft,kind,file)
                RustProjectPolicy.verifyPythonPackage(draft,kind,file)
                RustProjectPolicy.verifyJsiPackage(draft,kind,file)
                if (kind == "apk") {
                    val result = com.android.apksig.ApkVerifier.Builder(file).build().verify()
                    require(result.isVerified && result.signerCertificates.isNotEmpty()) { "APK signature invalid." }
                    apkCertificates = result.signerCertificates
                    if (expectedCertificate != null) require(result.signerCertificates.any {
                        it.encoded.contentEquals(expectedCertificate.encoded)
                    }) { "APK signer identity mismatch." }
                    val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
                    if (info?.packageName != draft.packageName) {
                        val identityError = R370PackageIdentity.failure(draft.packageName, info?.packageName)
                        state.logs.add("DIAG ROOT_CAUSE: $identityError")
                        error(identityError)
                    }
                    state.logs.add("APPFORGE_APK_PACKAGE_IDENTITY=PASS PACKAGE=${draft.packageName}")
                    if(RustProjectPolicy.sourceRoot(draft)!=null && draft.sourceBuildEngine in setOf("android-gradle","android-ndk","python-android","expo","react-native"))require((info?.applicationInfo?.minSdkVersion?:0)>=26){"Rust JNI APK manifest minSdk26 gerektirir"}
                } else {
                    if(RustProjectPolicy.sourceRoot(draft)!=null && draft.sourceBuildEngine in setOf("android-gradle","android-ndk","python-android","expo","react-native"))java.util.zip.ZipFile(file).use{zip->
                        val entry=requireNotNull(zip.getEntry("base/manifest/AndroidManifest.xml"));require(entry.size in 1..1_048_576)
                        val bytes=java.io.ByteArrayOutputStream().also{out->zip.getInputStream(entry).use{input->val buffer=ByteArray(8192);var total=0;while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=1_048_576);out.write(buffer,0,n)}}}.toByteArray()
                        require(FastHtmlAabProtoManifest.minimumSdkVersion(bytes)>=26){"Rust JNI AAB manifest minSdk26 gerektirir"}
                    }
                    // JAR verification reads every payload; mere META-INF presence is insufficient.
                    java.util.jar.JarFile(file, true).use { jar ->
                        val entries = jar.entries().asSequence().filter { !it.isDirectory && !it.name.startsWith("META-INF/") }.toList()
                        require(entries.isNotEmpty())
                        var expanded = 0L
                        entries.forEach { entry ->
                            require(entry.size in 0..2_147_483_647L) { "Invalid AAB payload size." }
                            jar.getInputStream(entry).use { input ->
                                val buffer = ByteArray(65536)
                                while (true) {
                                    checkCancelled(state)
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    expanded += count
                                    require(expanded <= 2_147_483_647L) { "AAB expanded size exceeded." }
                                }
                            }
                            val certificates = requireNotNull(entry.certificates) { "AAB unsigned payload." }.toList()
                            require(certificates.isNotEmpty()) { "AAB unsigned payload." }
                            val expected = expectedCertificate?.let { listOf(it) } ?: apkCertificates
                            if (expected != null) require(certificates.any { actual ->
                                expected.any { it.encoded.contentEquals(actual.encoded) }
                            }) { "AAB signer identity mismatch." }
                            if (aabCertificates != null) require(certificates.map { it.encoded.toList() }.toSet() ==
                                aabCertificates!!.map { it.encoded.toList() }.toSet()) { "AAB mixed signer identity." }
                            aabCertificates = certificates
                        }
                    }
                }
            }
        )
        checkCancelled(state)
        state.apk = collected["apk"]
        state.aab = collected["aab"]
        advanceProgress(state, 93, "Artefaktlar hazır")
    }

    /*
     * MANAGED_KEYSTORE_BUILD_SOURCE_V1_5
     *
     * Builder can select SAF content:// or AppForge-vault file:// sources.
     */
    private fun copyKeystore(
        context: Context,
        draft: ProjectDraft,
        workspace: File
    ): File {
        val rawUri =
            draft.keystoreUri
                ?: error(
                    "Release keystore seçilmedi."
                )

        require(
            draft.keyAlias.isNotBlank() &&
                draft.storePassword.isNotBlank() &&
                draft.keyPassword.isNotBlank()
        ) {
            "Release signing bilgileri eksik."
        }

        val target =
            File(
                workspace,
                "appforge-release.keystore"
            )

        val parsed =
            Uri.parse(
                rawUri
            )

        val input =
            if (
                parsed.scheme.equals(
                    "file",
                    ignoreCase = true
                )
            ) {
                val source =
                    File(
                        parsed.path
                            ?: error(
                                "Yönetilen keystore yolu geçersiz."
                            )
                    )

                require(
                    source.isFile &&
                        source.length() >
                            0L
                ) {
                    "Yönetilen keystore dosyası bulunamadı."
                }

                source.inputStream()
            } else {
                context.contentResolver
                    .openInputStream(
                        parsed
                    )
                    ?: error(
                        "Keystore açılamadı."
                    )
            }

        input.use {
            source ->

            target.outputStream()
                .use {
                    output ->

                    source.copyTo(
                        output
                    )
                }
        }

        require(
            target.length() >
                0L
        ) {
            "Keystore boş."
        }

        return target
    }

    private fun writeAndroidRootProject(project: File) {
        project.mkdirs()
        File(project, "settings.gradle.kts").writeText(
            """
            pluginManagement {
                repositories {
                    google()
                    mavenCentral()
                    gradlePluginPortal()
                }
            }
            dependencyResolutionManagement {
                repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                repositories {
                    google()
                    mavenCentral()
                }
            }
            rootProject.name = "AppForgeDeviceBuild"
            include(":app")
            """.trimIndent()
        )
        File(project, "build.gradle.kts").writeText(
            """
            plugins {
                id("com.android.application") version "9.1.1" apply false
            }
            """.trimIndent()
        )
    }

    private fun writeSdkFiles(
        project: File,
        sdkRoot: String = "/opt/appforge-device/android-sdk",
        enableBuildCache: Boolean = false
    ) {
        File(project, "local.properties").writeText("sdk.dir=$sdkRoot\n")
        val gradleProperties = File(project, "gradle.properties")
        val existing = if (gradleProperties.isFile) gradleProperties.readText() else ""
        val filtered = existing.lineSequence().filterNot {
            it.startsWith("android.aapt2FromMavenOverride=") ||
                it.trimStart().startsWith("android.builder.sdkDownload=") ||
                it.startsWith("org.gradle.workers.max=") ||
                it.startsWith("org.gradle.jvmargs=") ||
                it.startsWith("org.gradle.caching=")
        }.joinToString("\n")
        gradleProperties.writeText(
            filtered.trimEnd() + "\n" +
                "android.aapt2FromMavenOverride=$sdkRoot/build-tools/36.0.0/aapt2\n" +
                "android.builder.sdkDownload=false\n" +
                "org.gradle.workers.max=2\n" +
                "org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8\n" +
                if (enableBuildCache) {
                    "org.gradle.caching=true\n"
                } else {
                    ""
                }
        )
    }

    private fun webAppGradle(draft: ProjectDraft): String =
        """
        plugins { id("com.android.application") }
        android {
            namespace = ${JSONObject.quote(draft.packageName)}
            compileSdk = 37
            defaultConfig {
                applicationId = ${JSONObject.quote(draft.packageName)}
                minSdk = ${draft.minSdk}
                targetSdk = ${draft.targetSdk}
                versionCode = ${draft.versionCode.coerceAtLeast(1)}
                versionName = ${JSONObject.quote(draft.versionName.ifBlank { "1.0.0" })}
            }
        }
        """.trimIndent()

    private fun pythonAppGradle(draft: ProjectDraft,localWheels:Boolean=false): String =
        """
        plugins {
            id("com.android.application")
            id("com.chaquo.python")
        }
        android {
            namespace = "com.appforge.pythonruntime"
            compileSdk = 37
            defaultConfig {
                applicationId = ${JSONObject.quote(draft.packageName)}
                minSdk = ${draft.minSdk}
                targetSdk = ${draft.targetSdk}
                versionCode = ${draft.versionCode.coerceAtLeast(1)}
                versionName = ${JSONObject.quote(draft.versionName.ifBlank { "1.0.0" })}
                ndk { abiFilters += listOf("arm64-v8a") }
            }
        }
        chaquopy {
            defaultConfig {
                version = "3.12"
                buildPython("/usr/bin/python3.12")
                pip { install("-r", "requirements.txt") ${if(localWheels) """; options("--no-index", "--find-links", "/workspace/r544-wheelhouse", "--require-hashes")""" else ""} }
            }
        }
        """.trimIndent()

    private fun webManifest(draft: ProjectDraft): String {
        WebviewProjectSettings.validate(draft)
        val permissions = buildString {
            append("<uses-permission android:name=\"android.permission.INTERNET\" />\n")
            if (WebviewProjectSettings.needsLocalNetwork(draft)) append("<uses-permission android:name=\"android.permission.ACCESS_LOCAL_NETWORK\" />\n")
            if (draft.notifications) append("<uses-permission android:name=\"android.permission.POST_NOTIFICATIONS\" />\n")
            if (draft.camera) append("<uses-permission android:name=\"android.permission.CAMERA\" />\n")
            if (draft.microphone) append("<uses-permission android:name=\"android.permission.RECORD_AUDIO\" />\n")
            if (draft.location) {
                append("<uses-permission android:name=\"android.permission.ACCESS_COARSE_LOCATION\" />\n")
                append("<uses-permission android:name=\"android.permission.ACCESS_FINE_LOCATION\" />\n")
            }
            if (draft.javascriptBridge && draft.vibrationBridge) append("<uses-permission android:name=\"android.permission.VIBRATE\" />\n")
            if (draft.networkState) append("<uses-permission android:name=\"android.permission.ACCESS_NETWORK_STATE\" />\n")
            if (draft.wakeLock) append("<uses-permission android:name=\"android.permission.WAKE_LOCK\" />\n")
            if (draft.nfc) append("<uses-permission android:name=\"android.permission.NFC\" />\n")

            WebviewProjectSettings.additionalPermissions(draft)
                .forEach { permission ->
                    append(
                        "<uses-permission android:name=\"android.permission.$permission\" />\n"
                    )
                }

        }
        val orientation = draft.orientation.takeIf { it in setOf("portrait", "landscape", "unspecified") } ?: "unspecified"
        val usesCleartextTraffic =
            draft.sourceMode == SourceMode.URL &&
            draft.webUrl.trim().startsWith("http://", true)
        val deepLink = if (draft.deepLinkEnabled) {
            """
            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <category android:name="android.intent.category.BROWSABLE" />
                <data android:scheme="${xml(draft.deepLinkScheme)}" android:host="${xml(draft.deepLinkHost)}" android:pathPrefix="${xml(draft.deepLinkPathPrefix)}" />
            </intent-filter>
            """.trimIndent()
        } else ""

        return """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                $permissions
                <application
                    android:allowBackup="false"
                    android:hardwareAccelerated="true"
                    android:label="${xml(draft.appName.ifBlank { "AppForge App" })}"
                    android:theme="@style/AppForgeTheme"
                    ${if (draft.appCategory == "game") "android:appCategory=\"game\"" else ""}
                    android:usesCleartextTraffic="$usesCleartextTraffic"
                    android:networkSecurityConfig="@xml/zz_appforge_network_security">
                    <provider android:name="com.appforge.runtime.AppForgeShareProvider"
                        android:authorities="${xml(draft.packageName)}.appforge.documents"
                        android:exported="false" android:grantUriPermissions="true" />
                    <activity
                        android:name="com.appforge.runtime.FastActivity"
                        android:exported="true"
                        android:launchMode="singleTop"
                        android:screenOrientation="$orientation">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                        $deepLink
                    </activity>
                </application>
            </manifest>
        """.trimIndent().trimStart()
    }

    private fun detectGradleVersion(project: File): String {
        val wrapper = File(project, "gradle/wrapper/gradle-wrapper.properties")
        if (wrapper.isFile) {
            Regex("""gradle-([0-9]+(?:\.[0-9]+){1,2})-(?:bin|all)\.zip""")
                .find(wrapper.readText())?.let { return it.groupValues[1] }
        }
        return "9.3.1"
    }

    private fun runShellBlocking(
        shell: LinuxShellEngine,
        rootfs: File,
        workspace: File,
        state: JobState,
        command: String,
        suffix: String,
        timeoutMs: Long = 1_800_000L
    ): String = runBlocking {
        runShell(shell, rootfs, workspace, state, command, suffix, timeoutMs)
    }

    private suspend fun runShell(
        shell: LinuxShellEngine,
        rootfs: File,
        workspace: File,
        state: JobState,
        command: String,
        suffix: String,
        timeoutMs: Long
    ): String {
        checkCancelled(state)
        val sessionId = "device-${state.id}-$suffix"
        state.shellSessionId = sessionId
        state.transferFile=File(workspace,"module-download.json").also{it.delete()}
        val stageStarted=System.nanoTime()
        state.journal?.stage(suffix)
        val budget = state.expoDeadline?.shellTimeout(timeoutMs,System.nanoTime(),state.packedExpoClone) ?: timeoutMs
        if(state.expoDeadline != null) state.logs.add("R521_STAGE_BUDGET_MS=$suffix $budget")
        val result = shell.execute(
            sessionId = sessionId,
            rootfs = rootfs,
            workspace = workspace,
            command = "export PYTHONPATH=/workspace/runtime/python-telemetry:\${PYTHONPATH:-}; export PATH=/opt/appforge-device/telemetry-bin:\$PATH; export APPFORGE_DOWNLOAD_TELEMETRY=/workspace/module-download.json; " + command,
            confirmed = true,
            timeoutMs = budget
        )
        state.shellSessionId = null
        val elapsed=(System.nanoTime()-stageStarted)/1_000_000L
        state.logs.add("R339_STAGE_MS="+suffix+" "+elapsed)
        state.journal?.stageResult(suffix,elapsed,result.exitCode,result.timedOut)

        val nativeEvents = if (suffix == "android-build" && state.packedExpoClone)
            R523ExpoNativeEvents.read(File(workspace,"r519-clang-events.log")) else emptyList()
        if(suffix=="android-build" && state.packedExpoClone) state.logs.add("R535_NATIVE_EVENTS="+if(nativeEvents.isEmpty())"MISSING" else "PRESENT")
        if (nativeEvents.isNotEmpty()) {
            state.logs.add("R523_NATIVE_EVENTS_BEGIN")
            state.logs.addAll(nativeEvents)
            state.logs.add("R523_NATIVE_EVENTS_END")
            if(state.r528NativeCache!=null) {
                val hits=nativeEvents.count{it=="R528_NATIVE_OBJECT=HIT"}
                val misses=nativeEvents.count{it=="R528_NATIVE_OBJECT=MISS"}
                val stored=nativeEvents.count{it=="R528_NATIVE_OBJECT=STORED"}
                state.logs.add("R528_NATIVE_CACHE_OBSERVED HIT=$hits MISS=$misses STORED=$stored")
            }
        }
        val outputLines =
            result.output
                .lineSequence()
                .filter {
                    it.isNotBlank()
                }
                .toList()

        /*
         * Long Gradle/Kotlin stack traces can push the original compiler
         * diagnostics out of the normal 120-line UI tail. Preserve the
         * earliest useful compiler errors before adding the regular tail.
         */
        if(suffix=="android-build") state.logs.addAll(R535PerformanceReport.gradleEvidence(outputLines))
        val compilerDiagnostics =
            if (
                result.exitCode !=
                    0
            ) {
                outputLines
                    .filter {
                        line ->
                        val value =
                            line.trim()

                        value.startsWith("e:") ||
                            value.startsWith("error:") ||
                            value.contains("Unresolved reference") ||
                            value.contains("Cannot access") ||
                            value.contains("Type mismatch") ||
                            value.contains("Cannot infer type") ||
                            value.contains("Overload resolution ambiguity") ||
                            value.contains("None of the following candidates") ||
                            value.contains("Execution failed for task") ||
                            value.contains("Compilation error") ||
                            value.contains("CMake Error", ignoreCase = true) ||
                            value.contains("[CXX", ignoreCase = true) ||
                            value.startsWith("ninja:", ignoreCase = true) ||
                            value.contains("NDK", ignoreCase = true) ||
                            value.contains("cmake", ignoreCase = true) ||
                            value.contains("Exec format error", ignoreCase = true) ||
                            value.contains("No such file or directory", ignoreCase = true) ||
                            value.contains("A problem occurred starting process", ignoreCase = true) ||
                            value.contains("Process 'command", ignoreCase = true) ||
                            value.startsWith("Caused by:")
                    }
                    .take(
                        80
                    )
            } else {
                emptyList()
            }

        if (
            compilerDiagnostics
                .isNotEmpty()
        ) {
            state.logs.add(
                "🔎 APPFORGE_COMPILER_DIAGNOSTICS_BEGIN"
            )

            compilerDiagnostics
                .forEach {
                    line ->
                    state.logs.add(
                        "DIAG ${line.take(700)}"
                    )
                }

            state.logs.add(
                "🔎 APPFORGE_COMPILER_DIAGNOSTICS_END"
            )
        }

        // Full bounded detail below already contains the tail on failure.
        // Keep the normal tail only for successful shell stages.
        if (result.exitCode == 0 && !result.timedOut) outputLines
            .takeLast(
                120
            )
            .forEach {
                line ->
                state.logs.add(
                    line.take(
                        700
                    )
                )
            }

        if(result.exitCode!=0 || result.timedOut) {
            if(suffix=="android-build") {
                val timings=R518ExpoTaskTiming.recent(outputLines)
                if(timings.isNotEmpty()) {
                    state.logs.add("R518_TIMING_TAIL_BEGIN")
                    state.logs.addAll(timings)
                    state.logs.add("R518_TIMING_TAIL_END")
                }
            }
            state.logs.add("R340_DETAIL_BEGIN=$suffix EXIT=${result.exitCode} TIMEOUT=${result.timedOut}")
            state.logs.add(R340FailureReport.payload(result.output))
            state.logs.add("R340_DETAIL_END=$suffix")
        }
        check(!result.timedOut) {
            if (state.expoDeadline != null && budget < timeoutMs) "R521_EXPO_DEADLINE: 15 dakikalık derleme bütçesi doldu: $suffix (exit 124); güvenli temizlik uygulanır."
            else "Cihaz build komutu zaman aşımına uğradı: $suffix (${elapsed/1000} sn, exit 124)."
        }
        check(result.exitCode == 0) {
            val evidence = if (result.exitCode == 92 &&
                outputLines.any { it.trim() == "R506_GRADLE_PASSED_OUTPUT_EXPORT_FAILED" }) {
                listOf("Gradle başarılı; APK/AAB çıktı aktarımı başarısız.") +
                    outputLines.filter { it.startsWith("R506_NATIVE_APP_OUTPUT_COPYBACK=FAIL:") }.takeLast(1)
            } else R329BuildFailureEvidence.extract(outputLines + nativeEvents)
            evidence.forEach { state.logs.add("DIAG ROOT_CAUSE: ${it.take(700)}") }
            evidence.joinToString("\n").take(4000).ifBlank {
                "Cihaz build komutu başarısız: $suffix (exit ${result.exitCode})"
            }
        }
        checkCancelled(state)
        return result.output
    }

    private fun checkCancelled(state: JobState) {
        check(!state.cancelled.get()) { "Derleme iptal edildi." }
        state.r542Checkpoint?.invoke()
        state.expoDeadline?.requireRemaining(System.nanoTime(),state.packedExpoClone)
    }

    private fun copyRuntimeAssets(context: Context, target: File) {
        target.deleteRecursively()
        target.mkdirs()
        copyAssetTree(context, "device-build", target)
    }

    private fun copyAssetTree(context: Context, assetPath: String, target: File) {
        val children = context.assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            return
        }
        target.mkdirs()
        children.forEach { child ->
            copyAssetTree(context, "$assetPath/$child", File(target, child))
        }
    }

    private fun safeName(value: String): String =
        value.trim().replace(Regex("""[^A-Za-z0-9._-]+"""), "-").trim('-').take(80).ifBlank { "AppForge" }

    private fun sh(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"

    private fun xml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
