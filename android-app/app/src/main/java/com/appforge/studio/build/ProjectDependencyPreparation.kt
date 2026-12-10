package com.appforge.studio.build

import android.content.Context
import android.net.*
import com.appforge.studio.model.ProjectDraft
import com.appforge.studio.model.SigningMode
import com.appforge.studio.ModuleDownloadService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit source-execution consent and actual network-disconnected re-build are separate gates. */
internal object ProjectDependencyPreparation {
    val transfer=MutableStateFlow<ModuleProgress?>(null)
    val busy=MutableStateFlow(false)
    private val rustBuildProgress=MutableStateFlow(0)
    val status=MutableStateFlow("Proje bağımlılıkları henüz doğrulanmadı.")
    val rustProjectFolder=MutableStateFlow<String?>(null)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var job:Job?=null
    @Volatile private var operationOrigin=R499PreparationOrigin.EXPLICIT_MODULE_OPERATION
    internal val moduleServiceActive:Boolean
        get()=R499PreparationNotification.moduleServiceActive(operationOrigin,busy.value)
    private var control=DownloadControl()
    val stopPending=MutableStateFlow(false)
    private fun caches(context:Context,override:File?=null):List<File> {
        val root=override?:OfflineBuildPackManager.runtimeRootfs(context)?:error("Normal motor runtime yok")
        return listOf(File(root,"root/.gradle-appforge/caches"),File(root,"opt/appforge-device/npm-cache-v1"),File(root,"opt/appforge-device/npm-cache-expo54-v1"),File(root,"root/.cache/pip"))
    }
    private fun receipt(context:Context,plan:ProjectDependencyPlan)=File(context.noBackupFilesDir,"project-dependency-v4/${plan.fingerprint}.json")
    fun ready(context:Context,plan:ProjectDependencyPlan)=ProjectDependencyEvidence.ready(receipt(context,plan),plan,caches(context))
    @Synchronized fun start(context:Context,draft:ProjectDraft,sourceExecutionConsent:Boolean,offlineVerification:Boolean,rustOnly:Boolean=false) {
        startInternal(context,draft,sourceExecutionConsent,offlineVerification,rustOnly,R499PreparationOrigin.EXPLICIT_MODULE_OPERATION)
    }
    @Synchronized private fun startInternal(context:Context,draft:ProjectDraft,sourceExecutionConsent:Boolean,offlineVerification:Boolean,rustOnly:Boolean,origin:R499PreparationOrigin) {
        check(!busy.value){"Başka proje hazırlığı devam ediyor; yeni işlem/ağ onayı alınmadı."}
        require(sourceExecutionConsent){"Proje build/lifecycle kodunu çalıştırma onayı gerekir."}
        R499PreparationNotification.requireAllowed(origin,offlineVerification,rustOnly)
        operationOrigin=origin
        if(RustProjectPolicy.hasRust(draft) && (rustOnly || !RustProjectPolicy.canPrepareEngineDependencies(draft))){startRust(context,draft.copy(),offlineVerification,origin);return}
        check(origin==R499PreparationOrigin.EXPLICIT_MODULE_OPERATION){"Normal derleme modül hazırlama servisini başlatamaz."}
        rustProjectFolder.value=null
        DownloadNetwork.configure(context)
        DownloadNetwork.prepareJournal()
        if(!offlineVerification)DownloadNetwork.requireExternalConsent()
        control=DownloadControl();stopPending.value=false
        transfer.value=null
        busy.value=true
        try{ModuleDownloadService.start(context.applicationContext)}catch(e:RuntimeException){busy.value=false;status.value="Android veri aktarım servisini başlatmadı; işlem başlamadı.";return}
        job=scope.launch {
            val preparationJob=currentCoroutineContext()[Job]!!
            val graphOperation="project-"+java.util.UUID.randomUUID().toString()
            fun phase(p:ModulePhase){DownloadCoordinator.modulePhase(ModuleProgress(OfflineModuleId.ANDROID_CORE,graphOperation,p))}
            var permit:BuildModuleUsage.PreparationPermit?=null
            var buildId:String?=null
            var generation:RuntimeGenerationStore.Prepared?=null
            var reviewedSource:File?=null
            var callback:ConnectivityManager.NetworkCallback?=null
            val connectivity=context.getSystemService(ConnectivityManager::class.java)
            val networkSeen=AtomicBoolean(false)
            try {
                phase(ModulePhase.RESOLVING)
                val plan=ProjectDependencyEvidence.analyze(draft)
                require(plan.blockers.isEmpty()){plan.blockers.joinToString("\n")}
                require(!FastHtmlApkPolicy.isCandidate(draft)){"Fast HTML ek proje bağımlılığı gerektirmez."}
                val requirements=OfflineBuildPackManager.checkBuildRequirements(context,draft)
                require(requirements.ready){requirements.missing.joinToString("\n")}
                if(offlineVerification) {
                    require(connectivity!=null && connectivity.allNetworks.isEmpty()){"İnternetsiz kabul için ağları kapatın; yalnız --offline bayrağı yeterli değildir."}
                    callback=object:ConnectivityManager.NetworkCallback(){override fun onAvailable(network:Network){networkSeen.set(true);buildId?.let{DeviceBuildEngine.cancel(it)}}}
                    connectivity.registerNetworkCallback(NetworkRequest.Builder().build(),callback!!)
                    require(connectivity.allNetworks.isEmpty()){"Ağ yeniden açıldı; doğrulama başlamadı."}
                }
                permit=BuildModuleUsage.preparationLease()
                reviewedSource=RecoveryPathAnchor.checkedAndroidPath(File(context.cacheDir,"dependency-review/${java.util.UUID.randomUUID()}/source"))
                ProjectDependencyEvidence.copyReviewedSource(draft,reviewedSource!!)
                require(ProjectDependencyEvidence.analyze(draft.copy(importedFolder=reviewedSource!!.path)).fingerprint==plan.fingerprint)
                val activeRoot=DeviceBuildRuntimeV3.ensureReady(context)
                val protected=OfflineBuildPackManager.protectedTools(context)
                generation=RuntimeGenerationStore(activeRoot).prepareOwner("PROJECT_PREPARATION",canceled={if(!preparationJob.isActive)throw CancellationException("İptal edildi")})
                status.value=if(offlineVerification)"Gerçek bağlantısız build çalışıyor; kaynak ve cache yeniden doğrulanacak." else "Onaylı proje build/lifecycle kodu çalışıyor; bağımlılıklar hazırlanıyor. Boyut bilinmiyor."
                val runDraft=draft.copy(importedFolder=reviewedSource!!.path,allowDependencyDownloads=!offlineVerification,signingMode=SigningMode.DEBUG,keystoreUri=null,storePassword="",keyPassword="",keyAlias="")
                phase(if(offlineVerification)ModulePhase.OFFLINE_TEST else ModulePhase.PREPARING)
                buildId=DeviceBuildEngine.start(context,runDraft,null,permit,generation!!.root).id
                var channels:ExternalTelemetryChannels?=null
                var lastTelemetryAt=android.os.SystemClock.elapsedRealtime()
                while(DeviceBuildEngine.isExecuting(buildId!!)){
                    DeviceBuildEngine.transferFile(buildId!!)?.let{file->if(channels==null)channels=ExternalTelemetryChannels(file,OfflineModuleId.ANDROID_CORE,graphOperation);channels!!.poll(android.os.SystemClock.elapsedRealtime()).forEach{lastTelemetryAt=android.os.SystemClock.elapsedRealtime();transfer.value=it}}
                    transfer.value?.let{transfer.value=DownloadCoordinator.withoutStaleRates(it,android.os.SystemClock.elapsedRealtime()-lastTelemetryAt)}
currentCoroutineContext().ensureActive();if(offlineVerification && connectivity!!.allNetworks.isNotEmpty()){networkSeen.set(true);DeviceBuildEngine.cancel(buildId!!)};delay(500)}
                control.checkpoint()
                val result=DeviceBuildEngine.snapshot(buildId!!)?:error("Build sonucu yok")
                require(result.status=="success"){"Proje derlemesi başarısız: "+result.logs.takeLast(8).joinToString("\n").take(2000)}
                require(!offlineVerification || !networkSeen.get()){"Doğrulama sırasında ağ açıldı; offline hazır kaydı yazılmadı."}
                phase(ModulePhase.VERIFYING)
                val after=ProjectDependencyEvidence.analyze(draft);require(after.fingerprint==plan.fingerprint){"Hazırlama sırasında proje değişti; sonuç geçersiz."}
                OfflineBuildPackManager.verifyProtectedTools(generation!!.root,protected)
                require(AndroidRuntimeTrust.ready(generation!!.root)){"Proje TLS veya depo yapılandırmasını değiştirdi; çevrimdışı hazır kaydı yazılmadı."}
                val candidate=File(receipt(context,plan).path+".candidate")
                ProjectDependencyEvidence.record(candidate,plan,caches(context,generation!!.root),offlineVerification)
                if(offlineVerification)check(ProjectDependencyEvidence.ready(candidate,plan,caches(context,generation!!.root)))
                control.checkpoint()
                generation!!.commit(verify={OfflineBuildPackManager.verifyProtectedTools(it,protected);require(AndroidRuntimeTrust.ready(it))})
                require(!offlineVerification || !networkSeen.get()){"Ağ doğrulama bitmeden açıldı; hazır kaydı yayımlanmadı."}
                java.nio.file.Files.move(candidate.toPath(),receipt(context,plan).toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                if(offlineVerification)check(ready(context,plan)){"Cache bütünlüğü doğrulanamadı."}
                // Online preparation never claims the offline-probe/READY stage.
                phase(if(offlineVerification)ModulePhase.READY else ModulePhase.PREPARING)
                status.value=if(offlineVerification)"Proje çevrimdışı build ile doğrulandı; kaynak/cache değişirse hazır kaydı geçersizleşir." else "Online hazırlık bitti; çevrimdışı hazır değil. Ağları kapatıp açık onayla doğrulayın."
            }catch(e:CancellationException){phase(ModulePhase.PAUSED);status.value="Proje hazırlığı iptal edildi; cache hazır kabul edilmez.";throw e}
            catch(e:Exception){phase(ModulePhase.ERROR);status.value="Hazırlama engellendi: ${e.message}"}
            finally {
                callback?.let{runCatching{connectivity?.unregisterNetworkCallback(it)}}
                withContext(NonCancellable){
                    buildId?.let{id->if(DeviceBuildEngine.isExecuting(id))DeviceBuildEngine.cancel(id);while(DeviceBuildEngine.isExecuting(id))delay(250)}
                    try{generation?.close()}finally{
                        reviewedSource?.let{root->runCatching {java.nio.file.Files.walkFileTree(root.toPath(),object:java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                            override fun visitFile(file:java.nio.file.Path,attrs:java.nio.file.attribute.BasicFileAttributes):java.nio.file.FileVisitResult {java.nio.file.Files.delete(file);return java.nio.file.FileVisitResult.CONTINUE}
                            override fun postVisitDirectory(dir:java.nio.file.Path,error:java.io.IOException?):java.nio.file.FileVisitResult {if(error!=null)throw error;java.nio.file.Files.delete(dir);return java.nio.file.FileVisitResult.CONTINUE}
                        })}}
                        permit?.close();busy.value=false
                    }
                }
            }
        }
    }
    /** Shares this controller, cancellation and usage lease, not the module FGS. No parallel installer.
     * Rust offline execution is gated by an inherited socket filter; Cargo flags alone are insufficient. */
    /** Normal build entry: strictly local, uses the same consent, isolated
     * staging, socket restriction and receipt verification as module preparation. */
    suspend fun compileRustForBuild(context:Context,draft:ProjectDraft,sourceExecutionConsent:Boolean,onStatus:(String)->Unit,onProgress:(Int)->Unit):ProjectDraft {
        val store=RustPreparedProjects(RecoveryPathAnchor.checkedAndroidPath(File(context.filesDir,"rust-prepared-v1")))
        withContext(Dispatchers.IO){store.restore(draft)}?.let{onProgress(44);return it}
        require(sourceExecutionConsent){"Rust kaynak çalıştırma onayı gerekir."}
        startInternal(context,draft.copy(allowDependencyDownloads=false),true,true,rustOnly=true,origin=R499PreparationOrigin.NORMAL_BUILD)
        try {
            while(busy.value){
                currentCoroutineContext().ensureActive()
                onStatus("Rust derleniyor")
                onProgress(rustBuildProgress.value)
                delay(250)
            }
            val result=withContext(Dispatchers.IO){store.restore(draft)}
                ?: error(status.value)
            onProgress(44)
            return result
        } catch(e:CancellationException) {
            cancel()
            throw e
        }
    }

    private fun startRust(context:Context,draft:ProjectDraft,offlineVerification:Boolean,origin:R499PreparationOrigin) {
        val projects=RustProjectPolicy.preparationProjects(draft)
        require(projects.isNotEmpty()){"Universal seçili hedeflerinde Rust kaynağı bulunamadı"}
        DownloadNetwork.configure(context);DownloadNetwork.prepareJournal()
        rustProjectFolder.value=draft.importedFolder
        rustBuildProgress.value=R480BuildProgress.rustStage("RUST_PREFLIGHT")
        control=DownloadControl();stopPending.value=false;transfer.value=null;busy.value=true
        // Normal build preparation is local work, not a module download FGS.
        // Keep the same cancellation, runtime lease, offline and integrity gates.
        if(R499PreparationNotification.moduleServiceActive(origin,true)) {
            try{ModuleDownloadService.start(context.applicationContext)}catch(e:RuntimeException){busy.value=false;status.value="Android Rust hazırlık hizmetini başlatmadı.";return}
        }
        val networkContext=DownloadNetwork.takeOperationConsent()
        job=scope.launch(networkContext) {
            val operation="rust-project-"+java.util.UUID.randomUUID().toString()
            val shell=com.appforge.studio.terminal.LinuxShellEngine(context.applicationContext)
            var permit:BuildModuleUsage.PreparationPermit?=null
            var stage:RuntimeGenerationStore.Prepared?=null
            var checkpoint="RUST_PREFLIGHT"
            fun mark(value:String) {
                checkpoint=value
                rustBuildProgress.value=maxOf(rustBuildProgress.value,R480BuildProgress.rustStage(value))
            }
            fun phase(value:ModulePhase,message:String) {
                status.value=message;val event=ModuleProgress(OfflineModuleId.RUST,operation,value,detail=message)
                transfer.value=event;DownloadCoordinator.modulePhase(event)
            }
            try {
                OfflineBuildPackManager.recoverPending(context)
                permit=BuildModuleUsage.preparationLease()
                // R502: the Android Rust ABI is built in the verified Rust/NDK
                // owner, not in Expo's Node/Gradle owner. Only the reviewed
                // output crosses the existing receipt boundary.
                val androidRustOwner = R502RustOwner.androidOwner(
                    projects.map { it.second.sourceBuildEngine })
                val isolatedAndroid = com.appforge.studio.BuildConfig.DEBUG &&
                    androidRustOwner &&
                    IsolatedModuleInstallerV3.ready(context,OfflineModuleId.RUST_ANDROID_NDK)
                if (androidRustOwner && com.appforge.studio.BuildConfig.DEBUG &&
                    IsolatedModuleInstallerV3.hasProtectedCandidate(context,OfflineModuleId.RUST_ANDROID_NDK) &&
                    !isolatedAndroid)
                    error("Rust Android NDK modülünün mevcut doğrulama kaydı geçersiz.")
                val wasmOnly=projects.all { RustProjectPolicy.preparationTarget(it.second)=="wasm32-unknown-unknown" }
                val isolatedWasm=com.appforge.studio.BuildConfig.DEBUG && wasmOnly &&
                    IsolatedModuleInstallerV3.ready(context,OfflineModuleId.RUST)
                if (wasmOnly && com.appforge.studio.BuildConfig.DEBUG &&
                    IsolatedModuleInstallerV3.hasProtectedCandidate(context,OfflineModuleId.RUST) && !isolatedWasm)
                    error("Rust modülünün mevcut doğrulama kaydı geçersiz.")
                val isolatedOwner=when {
                    isolatedAndroid -> OfflineModuleId.RUST_ANDROID_NDK
                    isolatedWasm -> OfflineModuleId.RUST
                    else -> null
                }
                require(isolatedOwner!=null || (!OfflineBuildPackManager.hasPendingLifecycle(context,OfflineModuleId.RUST) && OfflineBuildPackManager.moduleReady(context,OfflineModuleId.RUST))){"Rust modülü/kesilmiş generation yeniden doğrulanamadı."}
                if(isolatedAndroid && offlineVerification) {
                    mark("RUST_TARGET_ADMISSION")
                    require(R460RustAndroidTarget.available(context)){
                        "OFFLINE_RUST_TARGET_MISSING: aarch64-linux-android / Rust 1.100.1"
                    }
                }
                mark("RUST_SOURCE_ANALYSIS")
                val plan=ProjectDependencyEvidence.analyze(draft)
                val storeRoot=RecoveryPathAnchor.androidPlatformPath(File(context.filesDir,"rust-prepared-v1")).apply{mkdirs()}
                val workspace=File(storeRoot,java.util.UUID.randomUUID().toString()).apply{mkdir()}
                val source=File(workspace,"source")
                phase(ModulePhase.PREPARING,"Rust kaynağı ayrı özel kopyaya alınıyor; özgün kaynak korunur.")
                mark("RUST_SOURCE_COPY")
                ProjectDependencyEvidence.copyReviewedSource(draft,source)
                val runtime=File(workspace,"runtime").apply{mkdir()}
                val helpers=listOf("rust-project.py","rust-layout.py","rust-git.py","rust-vendor.py","rust-android.py","rust-android-target-v1.json","rust-windows.py","rust-windows-target-v1.json","rust-python.py","rust-python-target-v1.json","rust-react-native.py","install-rust-module.py",R493RustNetworkGuard.ASSET)
                for(name in helpers){context.assets.open("device-build/$name").use{input->File(runtime,name).outputStream().use{input.copyTo(it)}}}
                // A Python link archive is data, not a tool borrowed from another owner.
                // Read only the pinned ZIP from a verified Python owner before entering
                // the Rust clone lock; no nested packed-owner lock or network fallback.
                val pythonLinkInput=File(workspace,"python-link-input")
                if (isolatedAndroid && offlineVerification && projects.any { it.second.sourceBuildEngine=="python-android" }) {
                    mark("RUST_TARGET_CACHE")
                    val pin=org.json.JSONObject(File(runtime,"rust-python-target-v1.json").readText()).getJSONObject("artifact")
                    val name=pin.getString("file");val sha=pin.getString("sha256")
                    require(name==R507PythonInputs.NAME && sha==R507PythonInputs.SHA)
                    val legacy=RecoveryPathAnchor.checkedAndroidPath(File(context.noBackupFilesDir,"rust-crates-v1/$name"))
                    val shared=R70SharedArchives.objectFile(R70SharedArchives.directory(context.noBackupFilesDir),sha)
                    fun stageInput(input:File) {
                        require(workspace.usableSpace>input.length()+64L*1024*1024)
                        input.inputStream().use { src -> pythonLinkInput.outputStream().use { dst -> src.copyTo(dst) } }
                        require(R455LocalArtifact.select(listOf(pythonLinkInput),sha,R507PythonInputs.MAX_BYTES)!=null)
                    }
                    val cached=R455LocalArtifact.select(listOf(legacy,shared),sha,R507PythonInputs.MAX_BYTES)
                    if(cached!=null)stageInput(cached)
                    else if (IsolatedModuleInstallerV3.ready(context,OfflineModuleId.PYTHON_ANDROID)) {
                        fun copyFromPython(root:File) {
                            val candidate=R507PythonInputs.find(root)
                                ?:error("OFFLINE_PYTHON_TARGET_MISSING: $name")
                            stageInput(candidate)
                        }
                        if (R87PersistentContent.packedAvailable(context,OfflineModuleId.PYTHON_ANDROID)) {
                            R87PersistentContent.acceptanceCopy(context,OfflineModuleId.PYTHON_ANDROID,
                                canceled={control.checkpoint()},fast=true){clone,_->copyFromPython(clone)}
                        } else {
                            copyFromPython(RecoveryPathAnchor.checkedAndroidPath(
                                IsolatedModuleInstallerV3.rootForOwner(context,OfflineModuleId.PYTHON_ANDROID)
                                    ?:error("Doğrulanmış Python çalışma ortamı yok")))
                        }
                    } else error("Doğrulanmış Python modülü veya pinli Python hedef arşivi yok.")
                }
                val guardHash=RustProjectPolicy.digest(File(runtime,R493RustNetworkGuard.ASSET))
                val cargoPending=mutableListOf<R544ScopedDirectoryCache.Pending>()
                val cargoPackedOwner=isolatedOwner!=null && R87PersistentContent.packedAvailable(context,isolatedOwner)
                val currentJob=currentCoroutineContext()[Job]!!
                mark("RUST_RUNTIME_RESTORE")
                suspend fun runInRoot(root:File,workRoot:File) {
                mark("RUST_RUNTIME_EVIDENCE")
                val protected = if(isolatedOwner!=null) IsolatedModuleInstallerV3.protectedEvidencePaths(isolatedOwner).associateWith { rel ->
                    val f=File(root,rel)
                    require(f.isFile && f.canonicalFile.toPath().startsWith(root.canonicalFile.toPath())){"Rust araç kanıtı eksik: $rel"}
                    RustProjectPolicy.digest(f)
                } else OfflineBuildPackManager.protectedTools(context)
                mark("RUST_RUNTIME_STAGE")
                suspend fun guardedTool(command:String):com.appforge.studio.terminal.LinuxShellResult {
                    control.checkpoint()
                    currentJob.ensureActive()
                    require(RustProjectPolicy.digest(File(runtime,R493RustNetworkGuard.ASSET))==guardHash){"Rust ağ filtresi değişti."}
                    val result=shell.execute(operation,workRoot,workspace,R493RustNetworkGuard.command(command,offlineVerification),confirmed=true,timeoutMs=1_800_000L)
                    if(offlineVerification)require(R493RustNetworkGuard.witnessed(result.output)){
                        "Rust ağ filtresi doğrulanamadı; korumasız çalıştırılmadı. "+com.appforge.studio.terminal.TerminalSecretMasker.redact(result.output.takeLast(1000))
                    }
                    return result
                }
                suspend fun trustedTool(command:String) {
                    val result=guardedTool(command)
                    require(!result.timedOut && result.exitCode==0){"Rust bağımlılık verisi/cache doğrulanamadı (exit ${result.exitCode}). "+com.appforge.studio.terminal.TerminalSecretMasker.redact(result.output.takeLast(1500))}
                }
                for((targetIndex,pair) in projects.withIndex()) {
                    val relative=pair.first;val targetDraft=pair.second
                    val source=if(relative.isEmpty())File(workspace,"source")else File(workspace,"source/$relative")
                    RecoveryPathAnchor.check(source)
                    RustPreparedProjects(storeRoot).clearCopiedExport(workspace,if(relative.isEmpty())"source" else "source/$relative")
                    val projectArgument=RustProjectPolicy.shellProjectPath(relative)
                    val compilerName="rust-android-toolchain-$targetIndex"
                    val targetId=RustProjectPolicy.preparationTarget(targetDraft)
                    val native=targetId!="wasm32-unknown-unknown"
                    val windows=targetId=="x86_64-pc-windows-gnu"
                    val python=targetDraft.sourceBuildEngine=="python-android"
                    val jsi=targetDraft.sourceBuildEngine in setOf("expo","react-native")
                    val targetHelper=if(windows)"rust-windows.py" else if(python)"rust-python.py" else if(jsi)"rust-react-native.py" else "rust-android.py"
                mark("RUST_BINDING_CHECK")
                if(native)trustedTool("/usr/bin/python3.12 -I -S /workspace/runtime/$targetHelper $projectArgument --check-project")
                mark("RUST_CARGO_PLAN")
                phase(ModulePhase.RESOLVING,"Cargo.lock kaynakları çözülüyor; proje kodu çalıştırılmaz.")
                trustedTool("/usr/bin/python3.12 -I -S /workspace/runtime/rust-vendor.py plan $projectArgument --output /workspace/crate-plan-$targetIndex.json")
                val planFile=File(workspace,"crate-plan-$targetIndex.json")
                require(planFile.isFile && !java.nio.file.Files.isSymbolicLink(planFile.toPath()) && planFile.length() in 1..2L*1024*1024)
                val cratePlan=org.json.JSONObject(planFile.readText());require(cratePlan.getInt("schema")==1 && cratePlan.getString("lockSha256")==RustProjectPolicy.digest(File(source,"Cargo.lock")))
                val crates=cratePlan.getJSONArray("artifacts");require(crates.length()<=2048)
                val cache=RecoveryPathAnchor.androidPlatformPath(File(context.noBackupFilesDir,"rust-crates-v1")).apply{mkdirs()}
                RecoveryPathAnchor.check(cache)
                val stagedCache=File(workspace,"crate-cache");RecoveryPathAnchor.check(stagedCache);require(stagedCache.isDirectory || stagedCache.mkdir())
                for(index in 0 until crates.length()) {
                    control.checkpoint();currentCoroutineContext().ensureActive()
                    val item=crates.getJSONObject(index);val name=item.getString("name");val version=item.getString("version");val sha=item.getString("sha256")
                    require(name.matches(Regex("[A-Za-z0-9_-]{1,64}")) && version.length<=100 && (if(item.optString("kind")=="git-bundle")version.matches(Regex("[a-f0-9]{40}"))else version.matches(Regex("""[0-9]+\.[0-9]+\.[0-9]+(?:[-+][A-Za-z0-9.-]+)?"""))) && sha.matches(Regex("[a-f0-9]{64}")))
                    val gitBundle=item.optString("kind")=="git-bundle"
                    val localGit=gitBundle && item.has("localPath")
                    val url=if(localGit)"" else if(gitBundle)item.getString("url")else "https://static.crates.io/crates/$name/$name-$version.crate"
                    if(gitBundle && !localGit){val uri=java.net.URI(url);require(uri.scheme=="https" && !uri.host.isNullOrBlank() && uri.rawUserInfo==null && uri.rawQuery==null && uri.rawFragment==null && uri.port in setOf(-1,443));require(version.matches(Regex("[a-f0-9]{40}")))}
                    if(!localGit)require(item.getString("url")==url)
                    val extension=if(gitBundle)"bundle" else "crate"
                    val archive=File(cache,"$sha.$extension")
                    RecoveryPathAnchor.check(archive)
                    if(localGit && !archive.exists()) {
                        val path=item.getString("localPath");require(path.length<=512 && !path.startsWith('/') && !path.contains('\\') && path.split('/').none{it.isBlank() || it in setOf(".","..","target",".git","node_modules","appforge-rust")})
                        val bundled=File(source,path);RecoveryPathAnchor.check(bundled)
                        require(bundled.isFile && bundled.canonicalFile.toPath().startsWith(source.canonicalFile.toPath()) && bundled.length()<=256L*1024*1024 && VerifiedModuleDownload.sha(bundled)==sha){"Yerel Git bundle hash/yol doğrulaması başarısız"}
                        require(cache.usableSpace>bundled.length()+64L*1024*1024)
                        phase(ModulePhase.VERIFYING,"Yerel pinli Git bundle cache'e doğrulanıyor; ağ kullanılmaz.")
                        val temporary=File.createTempFile(".rust-git-",".partial",cache)
                        try {
                            bundled.inputStream().use{input->java.io.FileOutputStream(temporary).use{output->val buffer=ByteArray(65536);while(true){currentJob.ensureActive();control.checkpoint();val n=input.read(buffer);if(n<0)break;output.write(buffer,0,n)};output.fd.sync()}}
                            require(VerifiedModuleDownload.sha(temporary)==sha)
                            java.nio.file.Files.move(temporary.toPath(),archive.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                        }finally{temporary.delete()}
                    }
                    if(!offlineVerification)VerifiedModuleDownload.download(url,sha,archive,OfflineModuleId.RUST,operation,
                        canceled={!currentJob.isActive || control.request!=DownloadControl.Request.NONE},progress={transfer.value=it.copy(detail="Cargo $name $version • "+it.detail)},maxBytes=(if(gitBundle)256L else 64L)*1024*1024)
                    require(archive.isFile && !java.nio.file.Files.isSymbolicLink(archive.toPath()) && archive.length()<=(if(gitBundle)256L else 64L)*1024*1024 && VerifiedModuleDownload.sha(archive)==sha){
                        if (!gitBundle && R508Pyo3Seed.contains(name,version,sha))
                            "Cargo cache eksik/bozuk: $name $version. Ayarlar > Modüler Çevrimdışı Derleme V3 > Rust Android NDK + CMake modülünü güncelleyin."
                        else "Cargo cache eksik/bozuk: $name $version. Bu kilitli bağımlılık çevrimdışı modül kapsamında bulunmuyor."
                    }
                    require(workspace.usableSpace>archive.length()+64L*1024*1024){"Rust cache kopyası için alan yetersiz."}
                    archive.inputStream().use{input->File(stagedCache,"$sha.$extension").outputStream().use{input.copyTo(it)}}
                }
                mark("RUST_TARGET_CACHE")
                if(native) {
                    val target=org.json.JSONObject(File(runtime,if(windows)"rust-windows-target-v1.json" else "rust-android-target-v1.json").readText())
                    require(target.getInt("schema")==1 && target.getString("version")=="1.100.1" && target.getString("target")==targetId)
                    val item=target.getJSONObject("artifact");val name=item.getString("file");val sha=item.getString("sha256");val url=item.getString("url")
                    require(name=="rust-std-1.100.1-$targetId.tar.xz" && sha.matches(Regex("[a-f0-9]{64}")) && url=="https://static.rust-lang.org/dist/2026-11-27/$name")
                    val legacyArchive=File(cache,name)
                    RecoveryPathAnchor.check(legacyArchive)
                    if(!offlineVerification)VerifiedModuleDownload.download(url,sha,legacyArchive,OfflineModuleId.RUST,operation,
                        canceled={!currentJob.isActive || control.request!=DownloadControl.Request.NONE},progress={transfer.value=it.copy(detail="Rust $targetId standard library")},maxBytes=128L*1024*1024)
                    // Installed module archives and host CAS are preferred over
                    // project-specific downloads. Every candidate is hash-pinned.
                    val shared=R70SharedArchives.objectFile(R70SharedArchives.directory(context.noBackupFilesDir),sha)
                    val archive=R455LocalArtifact.select(listOf(File(root,"opt/appforge-device/cache/$name"),shared,legacyArchive),sha,128L*1024*1024)
                        ?: error("OFFLINE_RUST_TARGET_MISSING: $targetId / Rust 1.100.1")
                    require(workspace.usableSpace>archive.length()+64L*1024*1024)
                    archive.inputStream().use{input->File(stagedCache,name).outputStream().use{input.copyTo(it)}}
                }
                if(python) {
                    val pin=org.json.JSONObject(File(runtime,"rust-python-target-v1.json").readText())
                    require(pin.getInt("schema")==1 && pin.getString("chaquopyVersion")=="17.0.0" && pin.getString("pythonVersion")=="3.12.12" && pin.getString("abi")=="arm64-v8a")
                    val item=pin.getJSONObject("artifact");val name=item.getString("file");val sha=item.getString("sha256");val url=item.getString("url")
                    require(name=="target-3.12.12-0-arm64-v8a.zip" && url=="https://repo.maven.apache.org/maven2/com/chaquo/python/target/3.12.12-0/$name" && sha.matches(Regex("[a-f0-9]{64}")))
                    val archive=File(cache,name)
                    RecoveryPathAnchor.check(archive)
                    if(!offlineVerification)VerifiedModuleDownload.download(url,sha,archive,OfflineModuleId.RUST,operation,
                        canceled={!currentJob.isActive || control.request!=DownloadControl.Request.NONE},progress={transfer.value=it.copy(detail="Chaquopy Python3.12 ARM64 link runtime")},maxBytes=32L*1024*1024)
                    val selected=R455LocalArtifact.select(listOf(pythonLinkInput,archive),sha,32L*1024*1024)
                        ?:error("OFFLINE_PYTHON_TARGET_MISSING: $name")
                    require(workspace.usableSpace>selected.length()+64L*1024*1024)
                    selected.inputStream().use{input->File(stagedCache,name).outputStream().use{input.copyTo(it)}}
                }
                mark("RUST_VENDOR")
                phase(ModulePhase.VERIFYING,"SHA-256 doğrulanan crate arşivleri Cargo vendor biçimine hazırlanıyor; kurulum Hazır değildir.")
                val gitMetadata=(0 until crates.length()).any{crates.getJSONObject(it).optString("kind")=="git-bundle"}
                if(gitMetadata && !offlineVerification){phase(ModulePhase.PREPARING,"Pinli Git bundle cache hazır; Git/Cargo metadata işlemi yalnız ayrı çevrimdışı onaydan sonra çalışır.");continue}
                trustedTool("/usr/bin/python3.12 -I -S /workspace/runtime/rust-vendor.py vendor $projectArgument --cache /workspace/crate-cache --output /workspace/vendor-$targetIndex"+(if(offlineVerification)" --offline-metadata-consent" else ""))
                if(!offlineVerification) {
                    phase(ModulePhase.PREPARING,"Kilitli Cargo cache hazırlandı; proje kodu çalıştırılmadı. Ağları kapatıp ayrıca Rust hedef derlemesini onaylayın.")
                    continue
                }
                mark("RUST_COMPILER_PREPARE")
                if(native)trustedTool("/usr/bin/python3.12 -I -S /workspace/runtime/$targetHelper --prepare-target --prefix /workspace/$compilerName --base-prefix /opt/appforge-device/rust-1.100.1 --cache /workspace/crate-cache")
                val trustedRuntime=RuntimeGenerationStore(workRoot).snapshot()
                val compilerSnapshot=if(native)RuntimeGenerationStore(File(workspace,compilerName)).snapshot()else null
                val helperHashes=helpers.associateWith{RustProjectPolicy.digest(File(runtime,it))}
                // Only the verified packed owner, single-target, exact project
                // and compiler identity can use this optional private cache.
                val cargoScope=if(isolatedOwner!=null && projects.size==1 && !windows &&
                    cargoPackedOwner && com.appforge.studio.BuildConfig.DEBUG){
                    R525Digest.linesSha(sequenceOf("r544-cargo-v1",plan.fingerprint,
                        requireNotNull(draft.importedFolder),targetId,
                        context.packageManager.getPackageInfo(context.packageName,0).lastUpdateTime.toString(),
                        RuntimeGenerationStore(workRoot).treeDigest(trustedRuntime),
                        compilerSnapshot?.let{RuntimeGenerationStore(File(workspace,compilerName)).treeDigest(it)}.orEmpty())+
                        helperHashes.toSortedMap().asSequence().map{it.key+":"+it.value})
                }else null
                val cargoTarget=File(source,"target")
                if(cargoScope!=null && !cargoTarget.exists()){
                    R544ScopedDirectoryCache.restore(context.noBackupFilesDir,"cargo",cargoScope,cargoTarget){
                        currentJob.ensureActive();control.checkpoint()
                    }
                }
                mark("RUST_OFFLINE_BUILD")
                phase(ModulePhase.OFFLINE_TEST,"Onaylı Cargo --frozen --offline hedef derlemesi; indirme yapılmaz. Toplam iş miktarı bilinmiyor.")
                val command=if(native)"/usr/bin/python3.12 -I -S /workspace/runtime/$targetHelper $projectArgument --prefix /workspace/$compilerName --source-execution-consent --vendor /workspace/vendor-$targetIndex"+(if(python)" --cache /workspace/crate-cache" else "")+
                    R502RustOwner.sdkArgument(jsi, isolatedAndroid)
                    else "/usr/bin/python3.12 -I -S /workspace/runtime/rust-project.py $projectArgument --target wasm32-unknown-unknown --source-execution-consent --vendor /workspace/vendor-$targetIndex"
                // Stable launcher path only within the reviewed Android preparation; no Windows changes.
                val scopedCommand=if(isolatedAndroid && targetId=="aarch64-linux-android") "APPFORGE_R532_STABLE_NATIVE_PATH=1 "+command else command
                for(step in listOf(scopedCommand+(if(native)" --export" else " --export-wasm"),scopedCommand)) {
                    require(helperHashes.all{(name,sha)->RustProjectPolicy.digest(File(runtime,name))==sha}){"Rust hazırlık doğrulayıcısı değişti"}
                    if(native)require(compilerSnapshot==RuntimeGenerationStore(File(workspace,compilerName)).snapshot()){"Özel Rust derleyicisi değişti"}
                    RustPreparationIntegrity.requireUnchangedRuntime(trustedRuntime,RuntimeGenerationStore(workRoot).snapshot())
                    val result=guardedTool(step)
                    require(!result.timedOut && result.exitCode==0){
                        "Rust derlemesi başarısız (exit ${result.exitCode}).\n"+
                            R511RustFailure.summarize(com.appforge.studio.terminal.TerminalSecretMasker.redact(result.output))
                    }
                }
                control.checkpoint();currentCoroutineContext().ensureActive()
                RustPreparationIntegrity.requireUnchangedRuntime(trustedRuntime,RuntimeGenerationStore(workRoot).snapshot())
                require(helperHashes.all{(name,sha)->RustProjectPolicy.digest(File(runtime,name))==sha}){"Rust hazırlık doğrulayıcısı değişti"}
                if(native)require(compilerSnapshot==RuntimeGenerationStore(File(workspace,compilerName)).snapshot()){"Özel Rust derleyicisi değişti"}
                trustedTool("/usr/bin/python3.12 -I -S /workspace/runtime/rust-vendor.py verify $projectArgument --cache /workspace/crate-cache --output /workspace/vendor-$targetIndex"+(if(offlineVerification)" --offline-metadata-consent" else ""))
                if(isolatedOwner!=null) {
                    require(protected.all{(path,hash)->
                        val f=File(workRoot,path)
                        f.isFile && f.canonicalFile.toPath().startsWith(workRoot.canonicalFile.toPath()) && RustProjectPolicy.digest(f)==hash
                    }){"Rust hazırlığı doğrulanmış izole araçları değiştirdi."}
                } else OfflineBuildPackManager.verifyProtectedTools(workRoot,protected)
                require(AndroidRuntimeTrust.ready(workRoot)){"Rust hazırlığı runtime güven yapılandırmasını değiştirdi."}
                if(cargoScope!=null){
                    runCatching{R544ScopedDirectoryCache.capture(cargoTarget,File(workspace,".r544-cargo-cache.bin"),"cargo",cargoScope){currentJob.ensureActive();control.checkpoint()}}
                        .onSuccess{cargoPending.add(it)}
                    currentJob.ensureActive();control.checkpoint()
                }
                }
                }
                // A packed owner is restored in a disposable verified clone only.
                // Publication happens after clone cleanup and original seal postcheck.
                if(isolatedOwner!=null && R87PersistentContent.packedAvailable(context,isolatedOwner)) {
                    R87PersistentContent.acceptanceCopy(context,isolatedOwner,
                        canceled={currentJob.ensureActive();control.checkpoint()},fast=true) { clone,_ ->
                        runInRoot(clone,clone)
                    }
                } else {
                    val selectedRoot=if(isolatedOwner!=null)IsolatedModuleInstallerV3.rootForOwner(context,isolatedOwner)
                        ?:error("Doğrulanmış Rust çalışma ortamı yok")
                    else OfflineBuildPackManager.runtimeRootfs(context)?:error("Rust runtime yok")
                    val root=RecoveryPathAnchor.checkedAndroidPath(selectedRoot)
                    stage=RuntimeGenerationStore(root).prepareOwner("RUST_PROJECT_PREPARATION",canceled={currentJob.ensureActive();control.checkpoint()})
                    runInRoot(root,stage!!.root)
                }
                if(!offlineVerification) {
                    phase(ModulePhase.PREPARING,"Seçilen bütün Cargo hedeflerinin cache'i hazırlandı; çevrimdışı build kabulü yapılmadı.")
                    return@launch
                }
                // This is intentionally not a runtime-generation commit: source scripts cannot alter active tools/cache.
                phase(ModulePhase.VERIFYING,"Rust hedef çıktısı ve kaynak kimliği doğrulanıyor; runtime stage etkinleştirilmeyecek.")
                mark("RUST_RECEIPT_PUBLISH")
                RustPreparedProjects(storeRoot).publish(draft,workspace,plan.fingerprint){currentJob.isActive && control.request==DownloadControl.Request.NONE}
                for(pending in cargoPending){
                    try{runCatching{R544ScopedDirectoryCache.publish(context.noBackupFilesDir,pending){currentJob.ensureActive();control.checkpoint()}}}
                    finally{pending.file.delete()}
                    currentJob.ensureActive();control.checkpoint()
                }
                phase(ModulePhase.PREPARING,if(RustProjectPolicy.isWindowsLibrary(draft))"DLL kitaplığı doğrulandı; uygulama Hazır değildir. Hazırlık kartından ayrı dosya olarak dışa aktarın."else "Rust çıktısı özel kopyada doğrulandı. Kopyayı ayrıca seçin; fiziksel çalışma kabulü yapılmadı.")
            }catch(e:CancellationException){phase(ModulePhase.PAUSED,"Rust hazırlığı durdu; yarım çıktı hazır kabul edilmez.");throw e}
            catch(e:Exception){
                val location=e.stackTrace.firstOrNull{it.className.startsWith("com.appforge.studio.")}?.let{"${it.fileName}:${it.lineNumber}"}?:"?"
                val reason=com.appforge.studio.terminal.TerminalSecretMasker.redact(e.message?:e.javaClass.simpleName)
                phase(ModulePhase.ERROR,"Rust hazırlığı engellendi [$checkpoint / $location]: $reason")
            }
            finally{withContext(NonCancellable){try{stage?.close()}finally{permit?.close();busy.value=false;DownloadNetwork.restorePreference()}}}
        }
    }
    @Synchronized fun cancel(){stopPending.value=true;control.requestCancel();status.value="Durdurma istendi; çalışan build komutu güvenli kontrol noktasında bitecek."}
    @Synchronized fun pause(){stopPending.value=true;control.requestPause();status.value="Kontrol noktasında duraklatma bekleniyor; bayt düzeyinde pause desteklenmez."}
    @Synchronized fun serviceStopped(){if(moduleServiceActive)job?.cancel()}
}
