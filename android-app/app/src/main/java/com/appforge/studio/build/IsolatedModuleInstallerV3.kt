package com.appforge.studio.build

import android.content.Context
import android.os.Build
import com.appforge.studio.model.ProjectDraft
import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.LinuxDistribution
import com.appforge.studio.terminal.LinuxRuntimeManifestRegistry
import com.appforge.studio.terminal.LinuxRootfsMetadataCodec
import com.appforge.studio.terminal.LinuxShellEngine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

/**
 * V541 isolated acceptance installer. Each selected target owns a complete Ubuntu
 * runtime, dependency closure and APT/dpkg database. A signed object may be read
 * from the common download-only CAS, but installed files are never shared.
 *
 * This is opt-in/debug-only until physical Android acceptance. No implicit
 * migration, removal of legacy roots, or promotion based on downloads alone.
 */
internal object IsolatedModuleInstallerV3 {
    private interface InstallGeneration:AutoCloseable {
        val root:File
        fun commit(verify:(File)->Unit)
    }
    private val installMutex = Mutex()
    private const val RECEIPT = "opt/appforge-device/isolated-v3/receipt.json"
    private const val MAX_RECEIPT = 32 * 1024L

    private val evidenceFiles = mapOf(
        OfflineModuleId.LINUX_RUNTIME to listOf("var/lib/dpkg/status"),
        OfflineModuleId.ANDROID_CORE to listOf(
            "opt/appforge-device/jdk-17/bin/java",
            "opt/appforge-device/android-sdk/build-tools/36.0.0/aapt2"),
        OfflineModuleId.NODE_WEB to listOf("opt/appforge-device/node-26.14.0/bin/node"),
        OfflineModuleId.PYTHON_ANDROID to listOf("usr/bin/python3.12"),
        OfflineModuleId.RUST to listOf("opt/appforge-device/rust-1.100.1/bin/rustc",
            "opt/appforge-device/rust-1.100.1/bin/cargo"),
        OfflineModuleId.EXPO_REACT_NATIVE to listOf(
            "opt/appforge-device/android-sdk/cmake/3.22.1/bin/cmake",
            "opt/appforge-device/android-sdk/ndk/27.1.12297006/source.properties"),
        OfflineModuleId.RUST_ANDROID_NDK to listOf(
            "opt/appforge-device/ndk-host-v7/verified.tsv",
            "opt/appforge-device/android-sdk/ndk/27.1.12297006/source.properties"),
        OfflineModuleId.WINDOWS_NATIVE to listOf(
            "opt/appforge-device/windows-native-v1/.ready",
            "opt/appforge-device/windows-native-v1/cmake-4.5.1-ninja-1.13.2/bin/cmake",
            "opt/appforge-device/windows-native-v1/cmake-4.5.1-ninja-1.13.2/bin/ninja"),
    )

    private fun arch(): LinuxArchitecture? =
        LinuxArchitecture.fromAndroidAbis(Build.SUPPORTED_ABIS.toList())

    /** Read-only: a module is never READY merely because rootfs or cached debs exist. */
    fun ready(context: Context, target: OfflineModuleId, allowArchiveCompaction:Boolean=false,allowTmpRecovery:Boolean=false, migrationStage:R540MigrationStage?=null): Boolean = runCatching {
        readyImpl(context,target,allowArchiveCompaction,allowTmpRecovery,migrationStage,null)
    }.getOrDefault(false)

    private class Trial(val profile:R606Profile,val check:()->Unit){
        lateinit var verified:R540PathStableGeneration.VerifiedInventory
        lateinit var root:File
    }

    internal fun trialReady(context:Context,target:OfflineModuleId,stage:R540MigrationStage,
        profile:R606Profile,check:()->Unit):Pair<File,R540PathStableGeneration.VerifiedInventory>{
        val trial=Trial(profile,check)
        require(readyImpl(context,target,false,false,stage,trial)){"R540_CANDIDATE_RECEIPT_INVALID"}
        return trial.root to trial.verified
    }

    private fun readyImpl(context:Context,target:OfflineModuleId,allowArchiveCompaction:Boolean,
        allowTmpRecovery:Boolean,migrationStage:R540MigrationStage?,trial:Trial?):Boolean {
        val profile=trial?.profile
        if (target in setOf(OfflineModuleId.FAST_HTML, OfflineModuleId.WINDOWS_PORTABLE))
            return false
        val architecture = arch() ?: return false
        val home = migrationStage?.checkedHome(context) ?: context.applicationContext.noBackupFilesDir
        val base = File(home, "isolated-modules-v1/${target.name.lowercase()}")
        if (!base.isDirectory || Files.isSymbolicLink(base.toPath())) return false
        val layout = IsolatedModuleRuntimeV2.layout(home, target, architecture)
        val root = layout.linux.rootfsDirectory
        if(R87PersistentContent.hasMarker(root))require(migrationStage==null && R87PersistentContent.packedAvailable(context,target)){"R87_PENDING_OR_INVALID"}
        if(!allowTmpRecovery)require(!Files.exists(File(layout.linux.runtimeDirectory,".r78d-tmp-recovery.json").toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)){"R78D_PENDING"}
        if(!allowArchiveCompaction)require(!Files.exists(File(layout.linux.runtimeDirectory,".r74-archive-compaction.json").toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)){"R74_PENDING"}
        val manifest = LinuxRuntimeManifestRegistry.find(LinuxDistribution.UBUNTU, architecture)
            ?: return false
        val meta = LinuxRootfsMetadataCodec.read(layout.linux.metadataFile)
            ?: return false
        require(meta.archiveSha256.equals(manifest.archiveSha256, ignoreCase = true) &&
            meta.distribution == manifest.distribution && meta.architecture == manifest.architecture &&
            meta.release == manifest.release)
        profile?.mark("LAYOUT_METADATA")
        require(AndroidRuntimeTrust.ready(root))
        profile?.mark("TRUST")
        val file = File(root, RECEIPT)
        require(file.isFile && !Files.isSymbolicLink(file.toPath()) && file.length() in 1..MAX_RECEIPT)
        val obj = JSONObject(file.readText())
        require(obj.getInt("schema") == 3 && obj.getString("target") == target.name &&
            obj.getString("ubuntuSha256") == manifest.archiveSha256)
        val order = ModuleIsolationV1.request(target).dependencyOrder
        val deps = obj.getJSONArray("dependencies")
        require(deps.length() == order.size &&
            (0 until deps.length()).map { deps.getString(it) } == order.map { it.name })
        val status = File(root, "var/lib/dpkg/status")
        require(status.isFile && !Files.isSymbolicLink(status.toPath()) &&
            obj.getString("dpkgSha256") == VerifiedModuleDownload.sha(status))
        profile?.counts?.receipt("var/lib/dpkg/status")
        profile?.mark("RECEIPT_DPKG")
        val files = obj.getJSONObject("files")
        val expected = pathsFor(order)
        require(files.length() == expected.size && expected.isNotEmpty())
        for (relative in expected) {
            val candidate = File(root, relative)
            // Authentic distro symlinks are permitted only if fully contained
            // and resolved to an existing target inside this private root.
            val expectedSha=files.getString(relative)
            if(candidate.isFile) {
                require(candidate.canonicalFile.toPath().startsWith(root.canonicalFile.toPath()))
                require(expectedSha == VerifiedModuleDownload.sha(candidate))
                profile?.counts?.receipt(relative)
            } else {
                // A packed evidence file is not a runnable file. Only the
                // exact reviewed receipt SHA and the original sealed CAS may
                // attest readiness; normal dispatch restores before execution.
                require(!Files.exists(candidate.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))
                require(migrationStage==null && R87PersistentContent.hasMarker(root) &&
                    R87PersistentContent.packedEvidenceMatches(context,target,relative,expectedSha))
            }
        }
        if(migrationStage!=null) {
            profile?.mark("RECEIPT_FILES")
            // Cheap version-specific proof first: obsolete Expo owners cannot
            // be READY and need not hash their entire multi-GB tree to find out.
            if(target==OfflineModuleId.EXPO_REACT_NATIVE)R545ExpoCandidateInputs.requireNativeBuild(root)
            if(target==OfflineModuleId.RUST_ANDROID_NDK)R545Ndk30Install.requireInstalled(context,root)
            if(trial!=null){
                trial.profile.mark("VERSION_PROOFS")
                val generation=R540PathStableGeneration.open(home,target,architecture)
                require(generation.root==root)
                trial.root=root
                trial.verified=R607Verification.run(context,generation,trial.check,trial.profile)
                return true
            }
            val verified=R540PathStableGeneration.open(home,target,architecture).verifiedInventory()
            R549ArchiveProjection.verify(context,root)
            R549ToolProjection.verify(context,root,verified.entries)
        }
        return true
    }

    /** Read-only fail-closed admission. A valid baseline MAY resume a failed
     *  installation; an interrupted/untrusted candidate NEVER triggers another
     *  network acquisition, stage clone, or implicit wipe.
     */
    fun hasProtectedCandidate(context: Context, target: OfflineModuleId, migrationStage:R540MigrationStage?=null): Boolean = runCatching {
        if (target in setOf(OfflineModuleId.FAST_HTML, OfflineModuleId.WINDOWS_PORTABLE) ||
                (target==OfflineModuleId.LINUX_RUNTIME && migrationStage==null) ||
                ready(context,target,migrationStage=migrationStage)) return@runCatching false
        val architecture = arch() ?: return@runCatching true
        val manifest = LinuxRuntimeManifestRegistry.find(LinuxDistribution.UBUNTU,architecture)
            ?: return@runCatching true
        val home = migrationStage?.checkedHome(context) ?: context.applicationContext.noBackupFilesDir
        val base = File(home, "isolated-modules-v1/${target.name.lowercase()}")
        if (Files.isSymbolicLink(base.toPath())) return@runCatching true
        if (!base.exists()) return@runCatching false
        require(base.isDirectory)
        val layout = IsolatedModuleRuntimeV2.layout(home,target,architecture)
        val runtime = layout.linux.runtimeDirectory
        val root = layout.linux.rootfsDirectory
        val protected = listOf(root,layout.linux.metadataFile,layout.seal,
            File(runtime,".module-generation.json"),File(runtime,".r540-path-stable-v1.json"))
        val present = protected.any {
            Files.exists(it.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)
        }
        val unsafeLinks = protected.any { Files.isSymbolicLink(it.toPath()) }
        val journalExists = Files.exists(File(runtime,".module-generation.json").toPath(),
            java.nio.file.LinkOption.NOFOLLOW_LINKS)
        val interrupted = listOf(layout.linux.stagingDirectory,layout.linux.restoreDirectory)
            .any { dir -> Files.isSymbolicLink(dir.toPath()) ||
                dir.listFiles().orEmpty().isNotEmpty() }
        val generation = runtime.listFiles().orEmpty().any {
            it.name.startsWith(".v3-stage-") || it.name.startsWith(".v3-discard-") ||
                it.name.startsWith(".v3-previous-")
        }
        unsafeLinks || journalExists || interrupted || generation ||
            (migrationStage!=null && Files.exists(File(runtime,".r540-path-stable-v1.json").toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)) ||
            (present && !IsolatedModuleRuntimeV2.baselineVerified(layout,manifest)) ||
            (File(root,RECEIPT).exists() && !ready(context,target,migrationStage=migrationStage))
    }.getOrDefault(true)

    /** Exactly one single-target project may route to an isolated build runtime. */
    internal fun targetForProject(draft: ProjectDraft): OfflineModuleId? {
        val engine = draft.sourceBuildEngine.trim().lowercase()
        return when (engine) {
            "windows-native" -> OfflineModuleId.WINDOWS_NATIVE
            "expo", "react-native" -> OfflineModuleId.EXPO_REACT_NATIVE
            "android-ndk" -> OfflineModuleId.RUST_ANDROID_NDK
            "python-android" -> OfflineModuleId.PYTHON_ANDROID
            "node-web" -> OfflineModuleId.NODE_WEB
            "android-gradle" -> if (RustProjectPolicy.hasRust(draft))
                OfflineModuleId.RUST_ANDROID_NDK else OfflineModuleId.ANDROID_CORE
            "webview-static" -> OfflineModuleId.ANDROID_CORE
            else -> null // Mixed/universal outputs must not borrow an unrelated root.
        }
    }

    /** Node-to-Android requires both tools in one verified root. The Expo owner
     * already has this exact dependency superset. Never mix files from roots,
     * infer readiness from UI, or broaden unsupported mixed-output plans. */
    internal fun targetForPlan(draft: ProjectDraft, plan: OfflineModulePlan): OfflineModuleId? {
        if (plan.error != null) return null
        val preferred = targetForProject(draft) ?: return null
        val target = if (preferred == OfflineModuleId.NODE_WEB &&
            plan.modules.toSet() == setOf(OfflineModuleId.LINUX_RUNTIME,
                OfflineModuleId.NODE_WEB, OfflineModuleId.ANDROID_CORE))
            OfflineModuleId.EXPO_REACT_NATIVE else preferred
        return target.takeIf {
            ModuleIsolationV1.request(it).dependencyOrder.toSet().containsAll(plan.modules)
        }
    }

    internal fun rootForProject(context: Context, draft: ProjectDraft,
                                plan: OfflineModulePlan = OfflineModules.forProject(draft)): File? {
        if (!com.appforge.studio.BuildConfig.DEBUG) return null
        if (plan.error != null) return null
        val target = targetForPlan(draft, plan) ?: return null
        return rootForOwner(context,target)
    }

    internal fun rootForOwner(context:Context,target:OfflineModuleId):File? {
        if (!com.appforge.studio.BuildConfig.DEBUG || !ready(context, target)) return null
        val a = arch() ?: return null
        val root=IsolatedModuleRuntimeV2.layout(context.applicationContext.noBackupFilesDir,
            target, a).linux.rootfsDirectory
        return root.takeUnless{R87PersistentContent.hasMarker(it) || R87PersistentContent.pending(context)}
    }

    internal fun protectedEvidencePaths(target:OfflineModuleId):List<String> = pathsFor(ModuleIsolationV1.request(target).dependencyOrder)

    private fun pathsFor(order: List<OfflineModuleId>): List<String> =
        order.flatMap { evidenceFiles[it].orEmpty() }.distinct().sorted()

    /** The latest signed release is required for ANY externally acquired APT object. */
    suspend fun installSelected(context: Context, target: OfflineModuleId,
        sdkConsent: Boolean, control: DownloadControl = DownloadControl(),
        migrationStage:R540MigrationStage?=null,
        onProgress: (ModuleProgress) -> Unit = {}) = installMutex.withLock {
        check(com.appforge.studio.BuildConfig.DEBUG) {
            "Physical acceptance of per-module isolation requires a debug APK"
        }
        val request = ModuleIsolationV1.request(target)
        require(request.requiresLinux && !request.bundledOnly)
        require(!request.requiresSdkLicense || sdkConsent) {
            "Android SDK license consent required"
        }
        val app = context.applicationContext
        val operation = UUID.randomUUID().toString()
        fun phase(id: OfflineModuleId, p: ModulePhase, message: String) {
            onProgress(ModuleProgress(id, operation, p, detail = message))
        }
        control.checkpoint()
        if (ready(app, target,migrationStage=migrationStage)) {
            if(migrationStage!=null) {
                // A completed candidate must still carry its full generation seal.
                val candidate=IsolatedModuleRuntimeV2.layout(migrationStage.checkedHome(app),target,requireNotNull(arch())).linux.rootfsDirectory
                migrationStage.stableDigest(app,target){control.checkpoint()}
                phase(target,ModulePhase.READY,"Aday ortam yeniden doğrulandı; etkinleştirilmedi.")
                return@withLock
            }
            // Legacy installations may have accepted a C-only NDK probe.
            // Update only the missing immutable Rust target, never the installed root.
            if(target==OfflineModuleId.RUST_ANDROID_NDK && !R460RustAndroidTarget.available(app)) {
                BuildModuleUsage.mutationLease().use {
                    control.checkpoint()
                    DownloadNetwork.configure(app)
                    val pin=toolArchives(app,target).single()
                    require(pin.name==R460RustAndroidTarget.NAME && pin.sha256==R460RustAndroidTarget.SHA)
                    val job=currentCoroutineContext()
                    VerifiedModuleDownload.download(pin.url,pin.sha256,R460RustAndroidTarget.shared(app),target,operation,
                        canceled={ !job.isActive || control.request!=DownloadControl.Request.NONE },
                        progress=onProgress,maxBytes=R460RustAndroidTarget.MAX_BYTES)
                    require(R460RustAndroidTarget.available(app)){"OFFLINE_RUST_TARGET_MISSING"}
                }
            }
            // R508: existing verified roots remain untouched; only missing
            // locked PyO3 archives are acquired during this explicit module operation.
            if(target==OfflineModuleId.RUST_ANDROID_NDK && !R508Pyo3Seed.ready(app)) {
                BuildModuleUsage.mutationLease().use {
                    DownloadNetwork.configure(app)
                    val job=currentCoroutineContext()
                    R508Pyo3Seed.acquire(app,operation,
                        canceled={ !job.isActive || control.request!=DownloadControl.Request.NONE },
                        checkpoint={job.ensureActive();control.checkpoint()},progress=onProgress)
                }
            }
            phase(target, ModulePhase.READY, "Bağımsız modülün SHA-256 kanıtları tekrar doğrulandı.")
            return@withLock
        }
        // Before ANY R2 prefetch, network access or generation copy, refuse
        // an unverified root or interrupted stage. A valid baseline may resume.
        check(!hasProtectedCandidate(app,target,migrationStage)) {
            "ISOLATED_CANDIDATE_REPAIR_REQUIRED:${target.name}: " +
                "Korunan yarım kurulum var; indirme ve kopyalama engellendi. " +
                (if(migrationStage!=null) "Eski adayı koruyarak yeni aday başlatın." else "")
        }
        require(DeviceBuildRuntimeV3.platformError() == null) {
            DeviceBuildRuntimeV3.platformError() ?: "Unsupported platform"
        }
        DownloadNetwork.configure(app)
        DownloadNetwork.prepareJournal()
        VerifiedArtifactCache.configure(app.noBackupFilesDir,
            OfflineBuildPackManager.runtimeRootfs(app)?.parentFile)
        val architecture = arch() ?: error("Unsupported Android ABI")
        val manifest = LinuxRuntimeManifestRegistry.find(LinuxDistribution.UBUNTU, architecture)
            ?: error("Signed Ubuntu rootfs not pinned")
        val selectedApt = request.dependencyOrder.flatMap { id ->
            when (id) {
                OfflineModuleId.RUST -> listOf(OfflineModuleId.PYTHON_ANDROID)
                OfflineModuleId.RUST_ANDROID_NDK -> listOf(OfflineModuleId.EXPO_REACT_NATIVE)
                OfflineModuleId.ANDROID_CORE, OfflineModuleId.NODE_WEB,
                OfflineModuleId.PYTHON_ANDROID, OfflineModuleId.EXPO_REACT_NATIVE,
                OfflineModuleId.WINDOWS_NATIVE -> listOf(id)
                else -> emptyList()
            }
        }.toSet()
        val release = if (selectedApt.isNotEmpty()) V9R2ReleaseStore.load(app) else null
        if (selectedApt.isNotEmpty()) {
            val bundle = requireNotNull(release)
            onProgress(ModuleProgress(target,operation,ModulePhase.VERIFYING,
                detail="Yalnız seçilen modülün imzalı Ubuntu paketleri ve bağımlılıkları doğrulanıyor.",
                acquisitionPending=true))
            val job = currentCoroutineContext()
            if(migrationStage!=null) {
                R540ArchivePrefetch.requireSignedApt(app,bundle,selectedApt,architecture.distroArchitecture)
            } else V9SelectiveR2ModuleCache.fetchSelectedWithConsent(app, bundle.manifest,
                bundle.signature, bundle.sequence, selectedApt,
                architecture.distroArchitecture, true,
                canceled = { !job.isActive || control.request != DownloadControl.Request.NONE },
                onProgress = { i, total, done, bytes ->
                    onProgress(ModuleProgress(target, operation, ModulePhase.DOWNLOADING,
                        bytesDownloaded = done, bytesTotal = bytes,
                        detail = "İmzalı R2 paketi $i/$total",acquisitionPending=true))
                })
        }
        control.checkpoint()
        val layout = IsolatedModuleRuntimeV2.layout(migrationStage?.checkedHome(app) ?: app.noBackupFilesDir, target, architecture)
        // R68: also acquire pinned SDK, JDK, Gradle and NDK distribution files
        // before extracting the base or creating a mutable tool generation.
        // Dynamic Maven/npm/SDK metadata resolution remains online-capable.
        val installOrder = request.dependencyOrder.filter { it != OfflineModuleId.LINUX_RUNTIME }
        val archives = installOrder.associateWith { id -> toolArchives(app,id) }
        val sharedArchiveRoot=R70SharedArchives.directory(app.noBackupFilesDir)
        val androidArchives=R68PinnedAndroidArchives.plan(
            app.assets.open("device-build/verified-toolchain-sources-v4.json").bufferedReader().use { it.readText() },
            installOrder,Build.SUPPORTED_ABIS.contains("arm64-v8a")) +
            (if(migrationStage!=null && target==OfflineModuleId.ANDROID_CORE) R543AndroidCore.archives else emptyList()) +
            (if(migrationStage!=null && target==OfflineModuleId.EXPO_REACT_NATIVE) listOf(R545ExpoCandidateInputs.gradleArchive) else emptyList())
        for (archive in androidArchives) {
            currentCoroutineContext().ensureActive()
            control.checkpoint()
            val job=currentCoroutineContext()
            val archiveSource=R70SharedArchives.objectFile(sharedArchiveRoot,archive.sha256)
            if(migrationStage!=null && R540ArchivePrefetch.requireIfDelta(app,archive.sha256,archiveSource))continue
            if(migrationStage!=null) {
                R540ArchivePrefetch.requirePinned(archiveSource,archive.sha256,archive.bytes)
                continue
            }
            VerifiedModuleDownload.download(archive.url,archive.sha256,
                archiveSource,target,operation,
                canceled={ !job.isActive || control.request!=DownloadControl.Request.NONE },
                open={ ModuleArtifactBroker.Companion.RedirectConnection(it) },
                progress={ onProgress(it.copy(acquisitionPending=true)) },
                maxBytes=2L*1024*1024*1024,expectedBytes=archive.bytes)
        }
        for (id in installOrder) {
            for (archive in archives.getValue(id)) {
                currentCoroutineContext().ensureActive()
                control.checkpoint()
                val job = currentCoroutineContext()
                val archiveSource=R70SharedArchives.objectFile(sharedArchiveRoot,archive.sha256)
                if(migrationStage!=null && R540ArchivePrefetch.requireIfDelta(app,archive.sha256,archiveSource))continue
                if(migrationStage!=null) {
                    R540ArchivePrefetch.requirePinned(archiveSource,archive.sha256,maxBytes=1024L*1024*1024)
                    continue
                }
                VerifiedModuleDownload.download(archive.url,archive.sha256,
                    archiveSource,id,operation,
                    canceled = { !job.isActive || control.request != DownloadControl.Request.NONE },
                    progress = { onProgress(it.copy(acquisitionPending=true)) })
            }
        }
        if(target==OfflineModuleId.RUST_ANDROID_NDK) {
            val job=currentCoroutineContext()
            if(migrationStage!=null) {
                require(R508Pyo3Seed.ready(app)){"R540_PYO3_REQUIRED"}
            } else R508Pyo3Seed.acquire(app,operation,
                canceled={ !job.isActive || control.request!=DownloadControl.Request.NONE },
                checkpoint={job.ensureActive();control.checkpoint()},progress=onProgress)
        }
        control.checkpoint()
        var freshBaseline=false
        if (!IsolatedModuleRuntimeV2.baselineVerified(layout, manifest)) {
            // Existing/partial or modified roots are never reset or force-overwritten.
            onProgress(ModuleProgress(target,operation,ModulePhase.CONNECTING,
                detail="İmzalı Ubuntu arşivi hazırlanıyor.",acquisitionPending=true))
            IsolatedModuleRuntimeV2.stageFreshBaseline(app, target, true,migrationStage=migrationStage) { progress ->
                // Do not interrupt the baseline's atomic activation/seal window.
                if(progress.stage==com.appforge.studio.terminal.LinuxInstallStage.DOWNLOADING)
                    control.checkpoint()
                val transfer=progress.transfer
                if(transfer!=null) {
                    onProgress(transfer.copy(moduleId=target,operationId=operation,acquisitionPending=true))
                } else {
                    val extracting=progress.stage==com.appforge.studio.terminal.LinuxInstallStage.EXTRACTING ||
                        progress.stage==com.appforge.studio.terminal.LinuxInstallStage.FINALIZING ||
                        progress.stage==com.appforge.studio.terminal.LinuxInstallStage.COMPLETE
                    onProgress(ModuleProgress(target,operation,
                        if(extracting)ModulePhase.INSTALLING else ModulePhase.VERIFYING,
                        detail=progress.detail,acquisitionPending=!extracting))
                }
            }
            freshBaseline=true
        }
        require(IsolatedModuleRuntimeV2.baselineVerified(layout, manifest)) {
            "Separate Ubuntu rootfs baseline failed verification"
        }
        val root = layout.linux.rootfsDirectory
        check(!Files.exists(File(root, RECEIPT).toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            "Existing candidate receipt is not trusted; preserved for inspection"
        }
        val workspace = File(app.cacheDir, "isolated-acceptance/${UUID.randomUUID()}")
        check(workspace.mkdirs()) { "Cannot create owned acceptance workspace" }
        try {
            copyAssetTree(app, "device-build", File(workspace, "runtime"))
            val candidatePython=migrationStage!=null && OfflineModuleId.PYTHON_ANDROID in installOrder
            if(candidatePython) R543PythonCandidate.prepareTemplate(File(workspace,"runtime"),R543PythonCandidate.CANDIDATE)
            phase(target, ModulePhase.PREPARING, "Ayrı rootfs üzerinde tek kurulum işlemi hazırlanıyor.")
            val job = currentCoroutineContext()
            val canceled={job.ensureActive();control.checkpoint()}
            val sharedBase=if(migrationStage!=null && freshBaseline)
                R556UbuntuBaseContent.capture(root,manifest.archiveSha256,canceled) else null
            val transaction:InstallGeneration=if(migrationStage==null){
                val legacy=RuntimeGenerationStore(root).prepareOwner("ISOLATED:${target.name}",canceled=canceled)
                object:InstallGeneration{
                    override val root=legacy.root
                    override fun commit(verify:(File)->Unit){legacy.commit(verify)}
                    override fun close(){legacy.close()}
                }
            }else{
                val stable=R540PathStableGeneration.begin(migrationStage.checkedHome(app),target,architecture){
                    it==root && IsolatedModuleRuntimeV2.baselineVerified(layout,manifest)
                }
                object:InstallGeneration{
                    override val root=stable.root
                    override fun commit(verify:(File)->Unit){stable.complete(verify,canceled)}
                    override fun close(){stable.close()}
                }
            }
            transaction.use { generation ->
                if(migrationStage!=null){
                    for(name in listOf(".l2s","workspace")){
                        val dir=File(generation.root,name)
                        RecoveryPathAnchor.check(dir)
                        require(dir.isDirectory||dir.mkdir())
                    }
                }
                val staged = generation.root
                if(migrationStage!=null){
                    R540PathStableGeneration.open(migrationStage.checkedHome(app),target,architecture).requirePreparing()
                    com.appforge.studio.terminal.R540TermuxLaunchContract.prepareShmMountpoint(staged)
                }
                DownloadInstrumentation.install(app, staged)
                // Use the exact filenames consumed by the unchanged installer.
                // Each file is SHA-256 checked again before the private stage copy.
                // Optional independent durable CoW for fresh unpublished
                // guest archive seeds. Never hardlink a writable root.
                val seedCache=File(staged,"opt/appforge-device/cache").apply { mkdirs() }
                val seedReflink=migrationStage!=null && RuntimeFileClone.supported(seedCache)
                var deltaSkipped=0
                var deltaCreated=0
                var deltaSkippedBytes=0L
                var deltaCreatedBytes=0L
                var deltaReplaced=0
                var deltaReplacedBytes=0L
                val candidateSeed:((File,File,String,Long?)->Unit)?=migrationStage?.let{stage->
                    {source,destination,sha,bytes->
                        stage.requireInstallationRoot(app,target,target,staged)
                        val result=R549VerifiedFileSeed.seed(seedCache,source,destination.name,sha,bytes,seedReflink,
                            prior={
                                val home=stage.checkedHome(app)
                                val current=R549UpdateTransaction.read(home)
                                val currentPin=current?.identity?.pins?.singleOrNull{it.name==destination.name && it.sha==sha}
                                if(currentPin==null)null else {
                                    val other=R540MigrationStage.existingStageIds(app).filter{it!=home.name}.singleOrNull()
                                    val oldHome=other?.let{R540MigrationStage.reopen(app,it).checkedHome(app)}
                                    val old=oldHome?.let{R549UpdateTransaction.read(it)}
                                    val oldPin=old?.takeIf{it.completed==R548EngineSpec.installOrder &&
                                        it.identity.sequence<=requireNotNull(current).identity.sequence &&
                                        R549EngineInputPlan.read(requireNotNull(oldHome),it.identity)!=null}
                                        ?.identity?.pins?.singleOrNull{it.name==destination.name && it.sha!=sha}
                                    oldPin?.let{R549VerifiedFileSeed.Prior(R70SharedArchives.objectFile(sharedArchiveRoot,it.sha),it.sha,it.bytes)}
                                }
                            }){
                            job.ensureActive();control.checkpoint()
                        }
                        when(result.action){
                            R549VerifiedFileSeed.Action.SKIPPED_IDENTICAL->{deltaSkipped++;deltaSkippedBytes=Math.addExact(deltaSkippedBytes,result.bytes)}
                            R549VerifiedFileSeed.Action.CREATED->{deltaCreated++;deltaCreatedBytes=Math.addExact(deltaCreatedBytes,result.bytes)}
                            R549VerifiedFileSeed.Action.REPLACED_VERIFIED_PRIOR->{deltaReplaced++;deltaReplacedBytes=Math.addExact(deltaReplacedBytes,result.bytes)}
                        }
                    }
                }
                if(androidArchives.isNotEmpty()) {
                    val cache=seedCache
                    for (archive in androidArchives) {
                        job.ensureActive();control.checkpoint()
                        val source=R70SharedArchives.objectFile(sharedArchiveRoot,archive.sha256)
                        val destination=File(cache,archive.name)
                        if(candidateSeed!=null)candidateSeed(source,destination,archive.sha256,archive.bytes)
                        else if(destination.exists()) {
                            require(VerifiedArtifactCache.matches(destination,archive.sha256,archive.bytes)) {
                                "R68_STAGE_ARCHIVE_MISMATCH:${archive.name}"
                            }
                        } else copyToStage(source,destination,archive.sha256,seedReflink)
                    }
                }
                var completedUnits=0
                val totalUnits=installOrder.size.coerceAtLeast(1)
                fun observed(event:ModuleProgress):ModuleProgress = event.copy(
                    installUnitsCompleted=completedUnits,installUnitsTotal=totalUnits)
                for (id in installOrder) {
                    job.ensureActive(); control.checkpoint()
                    onProgress(observed(ModuleProgress(id,operation,ModulePhase.INSTALLING,
                        detail="${OfflineModules.spec(id).title} yalnız $target ortamında hazırlanıyor.")))
                    var signedPlan:V9SelectiveR2ModuleCache.SignedSelection?=null
                    if (id in setOf(OfflineModuleId.RUST, OfflineModuleId.RUST_ANDROID_NDK,
                            OfflineModuleId.ANDROID_CORE, OfflineModuleId.EXPO_REACT_NATIVE,
                            OfflineModuleId.PYTHON_ANDROID, OfflineModuleId.WINDOWS_NATIVE,
                            OfflineModuleId.NODE_WEB)) {
                        if(migrationStage!=null){
                            signedPlan=R540SignedAptAdmission.seedCached(app,staged,id)
                        }else{
                            val result = V9R2AptInstallReuse.seedForDebug(app, staged, id)
                            require(result.missing == 0) {
                                "ISOLATED_R2_MISSING:${id.name}:${result.missing}; signed cache preserved"
                            }
                        }
                    }
                    seedToolArchive(sharedArchiveRoot, staged, workspace, id, archives.getValue(id),seedReflink,candidateSeed)
                    if(candidateSeed!=null)onProgress(observed(ModuleProgress(id,operation,ModulePhase.PREPARING,
                        detail="R549 FILE_DELTA SKIPPED="+deltaSkipped+" SKIPPED_BYTES="+deltaSkippedBytes+
                            " CREATED="+deltaCreated+" CREATED_BYTES="+deltaCreatedBytes+
                            " REPLACED="+deltaReplaced+" REPLACED_BYTES="+deltaReplacedBytes+" PRIOR_RETAINED=YES")))
                    val expo58AndroidDependency=migrationStage!=null && target==OfflineModuleId.EXPO_REACT_NATIVE && id==OfflineModuleId.ANDROID_CORE
                    val setupCommands=commands(id,File(staged,
                            "opt/appforge-device/rust-1.100.1/bin/rustc").isFile)
                    for (command in setupCommands.filterNot{expo58AndroidDependency && it=="prepare-offline-pack.sh android"}) {
                        job.ensureActive(); control.checkpoint()
                        if (OfflineBuildPackManager.hasValidatedInternet(app))
                            DownloadNetwork.requireExternalConsent()
                        // Android's validated active-network resolver must be provided to the
                        // isolated, owned generation before guest SDK/Gradle executes.
                        // The active rootfs, R2 cache and other modules are never changed.
                        if (id == OfflineModuleId.ANDROID_CORE) {
                            if(migrationStage==null) IsolatedResolverBridge.prepare(app, staged)
                            else IsolatedResolverBridge.prepareCandidate(app,staged,migrationStage,target)
                        }
                        onProgress(observed(ModuleProgress(id,operation,ModulePhase.INSTALLING,
                            detail="${id.name}: $command")))
                        val prefix = "APPFORGE_MODULE_REFRESH=0 APPFORGE_MODULE_ID=${id.name} " +
                            "APPFORGE_ANDROID_CORE_PREPARED=${if (id in setOf(OfflineModuleId.PYTHON_ANDROID, OfflineModuleId.EXPO_REACT_NATIVE, OfflineModuleId.RUST_ANDROID_NDK)) 1 else 0} " +
                            "APPFORGE_ANDROID_SDK_LICENSE_ACCEPTED=${if (sdkConsent) 1 else 0} " +
                            "APPFORGE_DEVICE_OFFLINE=0 "
                        val exec = if (id == OfflineModuleId.RUST && command.startsWith("install-rust-module.py"))
                            "/usr/bin/python3.12 -I -S" else "/bin/sh"
                        OfflineBuildPackManager.executeIsolatedForAcceptance(app, staged,
                            workspace, id, operation, prefix + exec + " /workspace/runtime/$command",
                            { onProgress(observed(it)) }, control,migrationStage=migrationStage,owner=target)
                    }
                    // Expo is not accepted on a native linker probe alone. Build the
                    // pinned application fixture and require the offline APK result.
                    // The fixed fixture can warm missing pinned caches only during
                    // this explicitly approved module installation, never a user build.
                    if(id==OfflineModuleId.EXPO_REACT_NATIVE && !(migrationStage!=null && target in setOf(OfflineModuleId.EXPO_REACT_NATIVE,OfflineModuleId.RUST_ANDROID_NDK))) {
                        val allowWarmup=OfflineBuildPackManager.hasValidatedInternet(app)
                        if(allowWarmup)DownloadNetwork.requireExternalConsent()
                        onProgress(observed(ModuleProgress(id,operation,ModulePhase.PREPARING,
                            detail="Expo SDK54 sabit bağımlılık paketi doğrulanıyor.")))
                        OfflineBuildPackManager.executeIsolatedForAcceptance(app,staged,
                            workspace,id,operation,
                            "APPFORGE_R91_NETWORK=${if(allowWarmup) 1 else 0} /bin/sh /workspace/runtime/r88-project-matrix.sh EXPO_REACT_NATIVE",
                            { onProgress(observed(it)) },control,migrationStage=migrationStage,owner=target)
                        require(R88ProjectMatrix.validOutput(RecoveryPathAnchor.checkedAndroidPath(File(workspace,"r88-output.apk")),id)){
                            "OFFLINE_EXPO_APK_ACCEPTANCE_INVALID"
                        }
                    }
                    if(id==OfflineModuleId.EXPO_REACT_NATIVE && migrationStage!=null && target in setOf(OfflineModuleId.EXPO_REACT_NATIVE,OfflineModuleId.RUST_ANDROID_NDK))
                        onProgress(observed(ModuleProgress(id,operation,ModulePhase.PREPARING,
                            detail="R546: SDK54 tam APK testi tekrarlanmıyor; seçilen motorun gerçek çevrimdışı testi zorunlu.")))
                    if(expo58AndroidDependency)
                        onProgress(observed(ModuleProgress(id,operation,ModulePhase.PREPARING,
                            detail="R546: Expo58 bağımlılığında eski Android Gradle derlemesi tekrarlanmıyor.")))
                    // For standalone Node and Windows module installs, exercise
                    // the production build scripts as well as interpreter/compiler probes.
                    if(id==target && id in setOf(OfflineModuleId.NODE_WEB,OfflineModuleId.WINDOWS_NATIVE)) {
                        OfflineBuildPackManager.executeIsolatedForAcceptance(app,staged,
                            workspace,id,operation,
                            "APPFORGE_R91_NETWORK=0 /bin/sh /workspace/runtime/r88-project-matrix.sh ${id.name}",
                            { onProgress(observed(it)) },control,migrationStage=migrationStage,owner=target)
                        require(R88ProjectMatrix.validOutput(RecoveryPathAnchor.checkedAndroidPath(File(workspace,R88ProjectMatrix.outputName(id))),id)){
                            "OFFLINE_PROJECT_ACCEPTANCE_INVALID:${id.name}"
                        }
                    }
                    onProgress(observed(ModuleProgress(id,operation,ModulePhase.OFFLINE_TEST,
                        detail="${id.name}: gerçek çevrimdışı fonksiyon testi çalıştırılıyor.")))
                    // Verify the actual prepared Android/Python Gradle cache with a
                    // fresh warmup project and Gradle --offline before acceptance.
                    // This is a Gradle offline resolution gate, not a network sandbox
                    // or a promise that arbitrary future project dependencies exist.
                    if(id in setOf(OfflineModuleId.ANDROID_CORE,OfflineModuleId.PYTHON_ANDROID) && !expo58AndroidDependency) {
                        val mode=if(id==OfflineModuleId.ANDROID_CORE)"android" else "python"
                        OfflineBuildPackManager.executeIsolatedForAcceptance(app,staged,
                            workspace,id,operation,
                            "APPFORGE_DEVICE_OFFLINE=1 /bin/sh /workspace/runtime/prepare-offline-pack.sh $mode",
                            { onProgress(observed(it)) },control,migrationStage=migrationStage,owner=target)
                    }
                    OfflineBuildPackManager.executeIsolatedForAcceptance(app, staged,
                        workspace, id, operation,
                        (if (id == OfflineModuleId.EXPO_REACT_NATIVE)
                            "/bin/sh /workspace/runtime/expo-functional-test-r64.sh && "
                        else "/bin/sh /workspace/runtime/module-functional-test.sh ${id.name} && ") +
                            "/bin/sh /workspace/runtime/isolated-physical-acceptance.sh ${id.name}",
                        { onProgress(observed(it)) }, control,migrationStage=migrationStage,owner=target)
                    if (id in setOf(OfflineModuleId.ANDROID_CORE, OfflineModuleId.PYTHON_ANDROID,
                            OfflineModuleId.RUST, OfflineModuleId.WINDOWS_NATIVE)) {
                        val apt=if(migrationStage==null) AptModuleLocks.inspect(staged,id) else AptModuleLocks.inspectTermuxCandidate(staged,id)
                        check(apt.transactions > 0) {
                            "ISOLATED_APT_ADMISSION_NOT_VERIFIED:${id.name}"
                        }
                    }
                    if(signedPlan!=null) R540SignedAptAdmission.requireStaged(staged,signedPlan)
                    completedUnits++
                    onProgress(observed(ModuleProgress(target,operation,ModulePhase.INSTALLING,
                        detail="Doğrulanmış bağımlılık: $completedUnits/$totalUnits")))
                }
                job.ensureActive(); control.checkpoint()
                if (target == OfflineModuleId.LINUX_RUNTIME) {
                    phase(target, ModulePhase.OFFLINE_TEST,
                        "Ayrı Ubuntu /bin/sh ve dpkg çalıştırma kontrolü.")
                    val result = LinuxShellEngine(app,candidateTermux=migrationStage!=null).execute(
                        sessionId = "isolated-linux-$operation", rootfs = staged,
                        workspace = workspace,
                        command = "/bin/sh -c 'test -x /bin/sh && test -f /var/lib/dpkg/status && dpkg-query --version'",
                        confirmed = true, timeoutMs = 120_000L)
                    check(result.exitCode == 0 && !result.timedOut) {
                        "ISOLATED_LINUX_RUNTIME_PROBE_FAILED:" + result.output.takeLast(1000)
                    }
                }
                if(migrationStage!=null && target==OfflineModuleId.ANDROID_CORE){
                    job.ensureActive();control.checkpoint()
                    DownloadNetwork.requireExternalConsent()
                    for(command in listOf(
                        "APPFORGE_R543_ANDROID_CANDIDATE=1 APPFORGE_DEVICE_OFFLINE=0 /bin/sh /workspace/runtime/r543-install-android-core.sh",
                        "APPFORGE_R543_ANDROID_CANDIDATE=1 APPFORGE_DEVICE_OFFLINE=0 /bin/sh /workspace/runtime/prepare-offline-pack.sh android",
                        "APPFORGE_R543_ANDROID_CANDIDATE=1 APPFORGE_DEVICE_OFFLINE=1 /bin/sh /workspace/runtime/prepare-offline-pack.sh android")){
                        job.ensureActive();control.checkpoint()
                        OfflineBuildPackManager.executeIsolatedForAcceptance(app,staged,workspace,target,operation,command,
                            {onProgress(observed(it))},control,migrationStage=migrationStage,owner=target)
                    }
                    R543AndroidCore.recordAccepted(staged)
                }
                if(migrationStage!=null && target==OfflineModuleId.RUST_ANDROID_NDK){
                    val auth=R545Ndk30Install.stageInputs(app,workspace,canceled)
                    for(command in R545Ndk30Install.commands){
                        job.ensureActive();control.checkpoint()
                        OfflineBuildPackManager.executeIsolatedForAcceptance(app,staged,workspace,target,operation,
                            "APPFORGE_DEVICE_OFFLINE=1 "+command,{onProgress(observed(it))},control,migrationStage=migrationStage,owner=target)
                    }
                    R545Ndk30Install.record(staged,auth)
                }
                if(migrationStage!=null && target==OfflineModuleId.EXPO_REACT_NATIVE){
                    job.ensureActive();control.checkpoint()
                    R545ExpoCandidateInputs.stage(app,staged,canceled)
                    val allowWarmup=OfflineBuildPackManager.hasValidatedInternet(app)
                    if(allowWarmup){
                        DownloadNetwork.requireExternalConsent()
                        OfflineBuildPackManager.executeIsolatedForAcceptance(app,staged,workspace,target,operation,
                            "APPFORGE_DEVICE_OFFLINE=0 /bin/sh /workspace/runtime/r545-expo-candidate-smoke.sh warm",
                            {onProgress(observed(it))},control,migrationStage=migrationStage,owner=target)
                    }
                    job.ensureActive();control.checkpoint()
                    OfflineBuildPackManager.executeIsolatedForAcceptance(app,staged,workspace,target,operation,
                        "APPFORGE_DEVICE_OFFLINE=1 /bin/sh /workspace/runtime/r545-expo-candidate-smoke.sh offline",
                        {onProgress(observed(it))},control,migrationStage=migrationStage,owner=target)
                    R545ExpoCandidateInputs.recordLocalExport(staged)
                    R545ExpoCandidateInputs.recordNativeBuild(staged)
                }
                if(candidatePython) R543PythonCandidate.recordAccepted(staged)
                val seal = File(staged, RECEIPT)
                check(!seal.exists() && !Files.isSymbolicLink(seal.toPath()))
                val versioned = pathsFor(request.dependencyOrder)
                val hashes = JSONObject()
                for (relative in versioned) {
                    val f = File(staged, relative)
                    require(f.isFile && f.canonicalFile.toPath()
                        .startsWith(staged.canonicalFile.toPath())) {
                        "ISOLATED_WITNESS_MISSING:$relative"
                    }
                    hashes.put(relative, VerifiedModuleDownload.sha(f))
                }
                val dpkgStatus = File(staged, "var/lib/dpkg/status")
                require(dpkgStatus.isFile && !Files.isSymbolicLink(dpkgStatus.toPath()))
                val record = JSONObject().put("schema", 3)
                    .put("target", target.name)
                    .put("ubuntuSha256", manifest.archiveSha256)
                    .put("dpkgSha256", VerifiedModuleDownload.sha(dpkgStatus))
                    .put("dependencies", JSONArray(request.dependencyOrder.map { it.name }))
                    .put("files", hashes)
                    .put("functionalTests", "PASS_DEVICE_LOCAL")
                require(record.toString().toByteArray().size <= MAX_RECEIPT)
                seal.parentFile.mkdirs()
                val tmp = File(seal.parentFile, ".receipt-${UUID.randomUUID()}.part")
                FileOutputStream(tmp).use { it.write(record.toString().toByteArray()); it.fd.sync() }
                Files.move(tmp.toPath(), seal.toPath(), StandardCopyOption.ATOMIC_MOVE)
                onProgress(ModuleProgress(target,operation,ModulePhase.VERIFYING,
                    detail="Yalnız özel rootfs ve doğrulanmış araçlar etkinleştiriliyor.",
                    installUnitsCompleted=totalUnits,installUnitsTotal=totalUnits))
                if(migrationStage!=null){
                    val compact=R549ArchiveProjection.compactPreparing(app,staged,target,migrationStage,canceled)
                    onProgress(ModuleProgress(target,operation,ModulePhase.VERIFYING,
                        detail="R549 shared archive projection files="+compact.files+" logicalBytes="+compact.logicalBytes))
                    val tools=R549ToolProjection.compactPreparing(app,staged,target,migrationStage,canceled,sharedBase)
                    onProgress(ModuleProgress(target,operation,ModulePhase.VERIFYING,
                        detail="R549 tool projection files="+tools.files+" logicalBytes="+tools.logicalBytes+" newObjectBytes="+tools.newBytes+
                            " UBUNTU_FILES="+tools.ubuntuFiles+" UBUNTU_LOGICAL_BYTES="+tools.ubuntuLogicalBytes+
                            " NPM_FILES="+tools.npmFiles+" NPM_LOGICAL_BYTES="+tools.npmLogicalBytes+
                            " WHEEL_FILES="+tools.wheelFiles+" WHEEL_LOGICAL_BYTES="+tools.wheelLogicalBytes+
                            " RUST_SYSROOT_FILES="+tools.rustFiles+" RUST_SYSROOT_LOGICAL_BYTES="+tools.rustLogicalBytes+
                            " WINDOWS_PAYLOAD_FILES="+tools.windowsFiles+" WINDOWS_PAYLOAD_LOGICAL_BYTES="+tools.windowsLogicalBytes+
                            " ANDROID_TOOL_FILES="+tools.androidToolFiles+" ANDROID_TOOL_LOGICAL_BYTES="+tools.androidToolLogicalBytes+
                            " BASE_SNAPSHOT="+(if(sharedBase!=null)"FRESH" else "NOT_CAPTURED")+
                            " BASE_ONLY_FILES="+tools.baseFiles+" BASE_ONLY_LOGICAL_BYTES="+tools.baseLogicalBytes))
                }
                generation.commit(verify = { candidate ->
                    require(File(candidate, RECEIPT).isFile && AndroidRuntimeTrust.ready(candidate))
                    require(File(candidate, "var/lib/dpkg/status").isFile)
                })
            }
            if(target==OfflineModuleId.RUST_ANDROID_NDK)
                require(R460RustAndroidTarget.available(app) && R508Pyo3Seed.ready(app)){"OFFLINE_RUST_TARGET_OR_PYO3_SEED_MISSING"}
            require(ready(app, target,migrationStage=migrationStage)) {
                "ISOLATED_FINAL_RECEIPT_INVALID: installation retained, not marked READY"
            }
            if(migrationStage!=null) migrationStage.stableDigest(app,target){control.checkpoint()}
            phase(target, ModulePhase.READY,
                if(migrationStage!=null) "Aday rootfs doğrulandı; etkinleştirilmedi." else "Bağımsız rootfs • APT/dpkg ve gerçek fonksiyon testleri PASS.")
        } finally {
            // Only this operation's disposable workspace; no runtime/cache deletion.
            if (workspace.isDirectory && workspace.parentFile.canonicalFile ==
                    File(app.cacheDir, "isolated-acceptance").canonicalFile)
                workspace.deleteRecursively()
        }
    }

    internal data class ToolArchive(val name:String,val url:String,val sha256:String)

    internal fun toolArchives(app:Context,id:OfflineModuleId):List<ToolArchive> = when(id) {
        OfflineModuleId.NODE_WEB -> {
            val architecture = if (Build.SUPPORTED_ABIS.contains("arm64-v8a")) "arm64" else "x64"
            val name = "node-v26.14.0-linux-$architecture.tar.xz"
            val hash = if (architecture == "arm64")
                "99064162db575e6a4cf77a6c34ea278b41d535808078766ec6ebd833915e872b"
                else "9d71dc178e15eb59247e7acfc863b1ad501d0c8feffbec81ff775d43cfb0e8f1"
            listOf(
                ToolArchive(name, "https://nodejs.org/dist/v26.14.0/$name", hash),
                ToolArchive("npm-12.2.3.tgz", "https://registry.npmjs.org/npm/-/npm-12.2.3.tgz",
                    "fa0711dd513fa1386bbad3962a292cb813461cb57dedf07d6eb7efe76dffe897")
            )
        }
        OfflineModuleId.WINDOWS_NATIVE -> {
            val architecture = when {
                Build.SUPPORTED_ABIS.contains("arm64-v8a") -> "aarch64"
                Build.SUPPORTED_ABIS.contains("x86_64") -> "x86_64"
                else -> error("Windows native build tools require an ARM64 or x86_64 host.")
            }
            app.assets.open("device-build/r539-windows-build-tools.tsv").bufferedReader().useLines { lines ->
                lines.map { it.split('\t') }.filter { it.first() == architecture }.map { row ->
                    require(row.size == 4 && row[1].matches(Regex("[A-Za-z0-9_.-]+")) &&
                        row[2].matches(Regex("[a-f0-9]{64}")) && row[3].startsWith("https://github.com/"))
                    ToolArchive(row[1], row[3], row[2])
                }.toList().also { require(it.size == 2) }
            }
        }
        OfflineModuleId.RUST -> {
            val manifest = JSONObject(app.assets.open("device-build/rust-toolchain-v1.json")
                .bufferedReader().use { it.readText() })
            val host = if (Build.SUPPORTED_ABIS.contains("arm64-v8a"))
                "aarch64-unknown-linux-gnu" else "x86_64-unknown-linux-gnu"
            val packages=manifest.getJSONArray("artifacts")
            buildList {
                for(i in 0 until packages.length()) {
                    val item=packages.getJSONObject(i)
                    if(item.getString("host")!=host)continue
                    val name=item.getString("file")
                    require(name.matches(Regex("[A-Za-z0-9_.-]+")))
                    add(ToolArchive(name,item.getString("url"),item.getString("sha256")))
                }
            }.also { require(it.isNotEmpty()) }
        }
        OfflineModuleId.RUST_ANDROID_NDK -> {
            val pin = JSONObject(app.assets.open("device-build/rust-android-target-v1.json")
                .bufferedReader().use { it.readText() })
            require(pin.getInt("schema")==1 && pin.getString("version")=="1.100.1" &&
                pin.getString("target")=="aarch64-linux-android")
            val artifact=pin.getJSONObject("artifact")
            val name=artifact.getString("file")
            val url=artifact.getString("url")
            val sha=artifact.getString("sha256")
            require(name=="rust-std-1.100.1-aarch64-linux-android.tar.xz" &&
                url=="https://static.rust-lang.org/dist/2026-11-27/$name" && sha.matches(Regex("[a-f0-9]{64}")))
            listOf(ToolArchive(name,url,sha))
        }
        else -> emptyList()
    }

    // This stage is strictly local: if a required archive is missing or changed,
    // copyToStage rejects it. It never silently starts a new network download.
    private fun seedToolArchive(sharedArchiveRoot: File,
        staged: File, workspace: File, id: OfflineModuleId, archives:List<ToolArchive>,reflink:Boolean=false,
        candidateSeed:((File,File,String,Long?)->Unit)?=null) {
        val destination = File(staged, "opt/appforge-device/cache").apply { mkdirs() }
        for (archive in archives){
            val source=R70SharedArchives.objectFile(sharedArchiveRoot,archive.sha256)
            val file=File(destination,archive.name)
            if(candidateSeed!=null)candidateSeed(source,file,archive.sha256,null)
            else copyToStage(source,file,archive.sha256,reflink)
        }
        if (id == OfflineModuleId.RUST) {
            val original = File(workspace, "runtime/apt-snapshot-lock.sh").readText()
            require(original.split("as_configure() {").size == 2)
            File(workspace, "runtime/rust-apt-base.sh")
                .writeText(original.replace("as_configure() {", "as_configure_original() {"))
        }
    }

    private fun copyToStage(source: File, target: File, expectedSha: String,reflink:Boolean=false) {
        require(source.isFile && !Files.isSymbolicLink(source.toPath()) &&
            VerifiedModuleDownload.sha(source) == expectedSha)
        require(!target.exists() && !Files.isSymbolicLink(target.toPath()))
        val temp = File(target.parentFile, ".copy-${UUID.randomUUID()}")
        try {
            if(reflink && source.length()>=1024L*1024){
                RuntimeFileClone.copy(source.toPath(),temp.toPath(),true)
                require(!Files.isSameFile(source.toPath(),temp.toPath()))
            }else FileOutputStream(temp).use { out ->
                source.inputStream().use { it.copyTo(out, 65536) }; out.fd.sync()
            }
            require(VerifiedModuleDownload.sha(temp) == expectedSha)
            require(!Files.exists(target.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(requireNotNull(target.parentFile),true)
        } finally { if (temp.isFile && !Files.isSymbolicLink(temp.toPath())) temp.delete() }
    }

    private fun commands(id: OfflineModuleId, rustAlreadyThere: Boolean): List<String> = when (id) {
        OfflineModuleId.ANDROID_CORE -> listOf("install-toolchain.sh webview-static",
            "prepare-offline-pack.sh android")
        OfflineModuleId.NODE_WEB -> listOf("install-node-module.sh")
        OfflineModuleId.PYTHON_ANDROID -> listOf("install-toolchain.sh python-android",
            "prepare-offline-pack.sh python")
        OfflineModuleId.EXPO_REACT_NATIVE -> listOf("install-toolchain.sh expo")
        OfflineModuleId.RUST -> listOf("install-rust-prerequisites.sh",
            if (rustAlreadyThere) "install-rust-module.py --verify" else "install-rust-module.py")
        OfflineModuleId.RUST_ANDROID_NDK -> listOf("install-toolchain.sh rust-native")
        OfflineModuleId.WINDOWS_NATIVE -> listOf("install-windows-native-toolchain.sh")
        else -> error("Unsupported isolated module: $id")
    }

    private fun copyAssetTree(app: Context, asset: String, target: File) {
        val children = app.assets.list(asset).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            app.assets.open(asset).use { input -> target.outputStream().use { input.copyTo(it) } }
        } else {
            require(target.isDirectory || target.mkdirs())
            children.forEach { child -> copyAssetTree(app, "$asset/$child", File(target, child)) }
        }
    }
}
