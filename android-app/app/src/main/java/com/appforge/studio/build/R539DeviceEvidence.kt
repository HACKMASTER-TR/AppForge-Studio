package com.appforge.studio.build

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import com.appforge.studio.BuildConfig
import com.appforge.studio.model.ProjectDraft
import com.appforge.studio.terminal.LinuxShellEngine
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** User-initiated fixed projects. No external intents, imports, or arbitrary commands. */
internal object R539DeviceEvidence {
    suspend fun run(context: Context, progress: (Int, Int) -> Unit): String = runInternal(context,null,progress)

    internal suspend fun runCandidate(context:Context,stage:R540MigrationStage,progress:(Int,Int)->Unit,
        onStage:(String)->Unit={},onResult:(OfflineModuleId,String)->Unit={_,_->},checkpoint:()->Unit={},retainArtifacts:Boolean=false):String =
        runInternal(context,stage,progress,onStage,onResult,checkpoint,retainArtifacts)

    internal suspend fun runHistoricalCandidate(context:Context,stage:R540MigrationStage,progress:(Int,Int)->Unit,
        onStage:(String)->Unit={},onResult:(OfflineModuleId,String)->Unit={_,_->},checkpoint:()->Unit={}):String =
        runInternal(context,stage,progress,onStage,onResult,checkpoint,retainArtifacts=true,historicalRequalification=true)

    internal suspend fun runPackedCandidate(context:Context,stage:R540MigrationStage,progress:(Int,Int)->Unit,
        onStage:(String)->Unit={},onResult:(OfflineModuleId,String)->Unit={_,_->},checkpoint:()->Unit={}):String{
        val trial=R604PackedTrial()
        try{
            return kotlinx.coroutines.withContext(trial){
                runInternal(context,stage,progress,onStage,onResult,checkpoint,retainArtifacts=true,historicalRequalification=true)
            }
        }finally{trial.close()}
    }

    internal suspend fun runR608Candidate(context:Context,stage:R540MigrationStage,expected:Map<String,String>,
        onStage:(String)->Unit,checkpoint:()->Unit,progress:(Int,Int)->Unit):String{
        require(stage.checkedHome(context).name==R603StorageRetirement.KEEP)
        require(expected.keys==R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}
            .map{"ROOT_"+it.id.name}.toSet()+"STUDIO_APK")
        return runInternal(context,stage,progress,onStage,checkpoint=checkpoint,retainArtifacts=true,
            historicalRequalification=true,r608=expected.toMap())
    }

    private suspend fun runInternal(context:Context,migrationStage:R540MigrationStage?,progress:(Int,Int)->Unit,
        onStage:(String)->Unit={},onResult:(OfflineModuleId,String)->Unit={_,_->},checkpoint:()->Unit={},retainArtifacts:Boolean=false,
        historicalRequalification:Boolean=false,r608:Map<String,String>?=null):String {
        check(BuildConfig.DEBUG)
        require(!historicalRequalification || (migrationStage!=null && retainArtifacts))
        val app = context.applicationContext
        val networks = requireNotNull(app.getSystemService(ConnectivityManager::class.java))
        val reconnected = AtomicBoolean(false)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { reconnected.set(true) }
        }
        val job = currentCoroutineContext()
        val audit=job[R610Trial]
        require(audit==null || r608!=null)
        val hybrid=job[R609Build]
        require(hybrid==null || r608!=null)
        hybrid?.requireStage(migrationStage)
        val packedTrial=job[R604PackedTrial]
        require(r608==null || (packedTrial==null && historicalRequalification))
        require(packedTrial==null || historicalRequalification)
        fun checkOffline() {
            job.ensureActive()
            checkpoint()
            check(!reconnected.get() && networks.allNetworks.isEmpty()) {
                "Ağları kapatıp testi yeniden başlatın."
            }
        }

        networks.registerNetworkCallback(NetworkRequest.Builder().clearCapabilities().build(), callback)
        try {
            checkOffline()
            return BuildModuleUsage.mutationLease().use {
                migrationStage?.requireUnselected(app)
                try {
                if(migrationStage!=null){
                    onStage("R549_SCRATCH_RECOVERY")
                    R549ScratchLifecycle.beforeCandidateOperation(app,::checkOffline)
                }
                onStage("INPUT_VERIFY")
                val inputs=if(packedTrial!=null)R603StorageRetirement.completedInputs(app,requireNotNull(migrationStage),::checkOffline)
                    else if(r608!=null)R603StorageRetirement.completedInputs(app,requireNotNull(migrationStage),::checkOffline,hybrid)
                    else if(historicalRequalification)R567Requalification.inputs(app,requireNotNull(migrationStage),::checkOffline)
                    else migrationStage?.evidenceInputs(app,::checkOffline)
                if(r608!=null)require(requireNotNull(inputs).entries.containsAll(r608.entries)){"R608_INPUT_DRIFT"}
                val storageReceipt=if(migrationStage!=null && !historicalRequalification)
                    R593StorageReceipt.read(migrationStage.checkedHome(app)) else null
                if(storageReceipt!=null)R593StorageReceipt.requireScope(storageReceipt,requireNotNull(migrationStage).checkedHome(app).name,
                    requireNotNull(inputs).getValue("STUDIO_APK"),R540MigrationStage.existingStageIds(app),
                    R549MixedGeneration.read(migrationStage.checkedHome(app))!=null)
                val evidenceHome=if(historicalRequalification)R567Requalification.namespace(app.noBackupFilesDir) else app.noBackupFilesDir
                val storageRequalification=historicalRequalification && migrationStage?.checkedHome(app)?.name==R603StorageRetirement.KEEP
                val detachedProof=if(packedTrial!=null || r608!=null)null else if(storageRequalification)R603StorageRetirement.detachedProof(app,::checkOffline)
                    else if(historicalRequalification)R574RetirementHolding.detachedProof(app,::checkOffline) else null
                val results = StringBuilder(if(migrationStage==null) "APPFORGE_R539_OFFLINE_EVIDENCE_V1\n" else "APPFORGE_R540_CANDIDATE_EVIDENCE_V1\n")
                if(migrationStage!=null){
                    results.appendLine("R540_STAGE="+migrationStage.checkedHome(app).name)
                    R549MixedGeneration.read(migrationStage.checkedHome(app))?.let{route->
                        results.appendLine("R549_MIXED_DONOR="+route.donor)
                        for(ref in route.refs)results.appendLine("R549_MIXED_OWNER_"+ref.owner.name+"="+ref.seal)
                    }
                }
                if(historicalRequalification)results.appendLine("R567_SCOPE=NEW_APK_FIXED_FIXTURES_ON_HISTORICAL_ROOTS")
                // Every full candidate test checkpoints independently of ZIP export.
                // All roots and the installed Studio APK were freshly verified above.
                // Detached acceptance must freshly build every fixture, not replay pre-detach checkpoints.
                if(packedTrial!=null){
                    results.appendLine("R604_PACKED_TRIAL=YES")
                    results.appendLine("R604_FRESH_MATRIX_NO_REPLAY=YES")
                    packedTrial.prepare(app,requireNotNull(migrationStage),requireNotNull(inputs),::checkOffline,onStage){results.appendLine(it)}
                }
                val saved=if(detachedProof!=null || packedTrial!=null || r608!=null)null else if(migrationStage!=null)R548MatrixCheckpoint.open(evidenceHome,
                    requireNotNull(migrationStage).checkedHome(app).name,requireNotNull(inputs),::checkOffline) else null
                val integrationRoot=if(migrationStage!=null)File(RecoveryPathAnchor.checkedAndroidPath(app.cacheDir),"r541-integration-"+UUID.randomUUID()) else null
                hybrid?.flush("INPUT"){results.appendLine(it)}
                // Baseline builds and audits all outputs, retains no second ZIP.
                if(r608!=null)results.appendLine("R609_BUILD_MODE="+(if(hybrid==null)"BASELINE" else "HYBRID"))
                val export=if(retainArtifacts)R541ArtifactExport(R541ArtifactExport.directory(evidenceHome),requireNotNull(migrationStage).checkedHome(app).name,::checkOffline,compressExport=packedTrial!=null || r608!=null) else null
                fun deliver(id:OfflineModuleId,file:File,size:Long,sha:String){
                    audit?.record(hybrid!=null,id,file,sha,::checkOffline)
                    export?.add(id,file,size,sha)
                    if(integrationRoot!=null)R541AndroidIntegration.capture(integrationRoot,id,file,size,sha,::checkOffline)
                }
                try {
                if(integrationRoot!=null)check(integrationRoot.mkdir())
                var completed = 0
                suspend fun fixture(id: OfflineModuleId, build: suspend (File) -> File) {
                    onStage("BUILD_"+id.name)
                    checkOffline()
                    val start = System.nanoTime()
                    val restored=saved?.restore(id){file,size,sha->
                        R548ArtifactAudit.inspect(file,::checkOffline).forEach{results.appendLine(it)}
                        deliver(id,file,size,sha)
                    }
                    if(restored!=null){
                        results.appendLine("R548_MATRIX_REUSED="+id.name)
                        results.appendLine(restored)
                        onResult(id,restored)
                        results.appendLine("R99_FIXTURE_ELAPSED_MS=${id.name} ${(System.nanoTime()-start)/1_000_000}")
                        progress(++completed,10)
                        return
                    }
                    val workspace = File(RecoveryPathAnchor.checkedAndroidPath(app.cacheDir), "r539-evidence-${UUID.randomUUID()}")
                    var phase="WORKSPACE"
                    try {
                        check(workspace.mkdir())
                        RecoveryPathAnchor.check(workspace)
                        phase="BUILD"
                        val artifact = build(workspace)
                        checkOffline()
                        phase="OUTPUT_VERIFY"
                        require(artifact.isFile && artifact.length() > 0){"R551_FIXTURE_OUTPUT_INVALID"}
                        phase="ARTIFACT_AUDIT"
                        if(migrationStage!=null)R548ArtifactAudit.inspect(artifact,::checkOffline).forEach{results.appendLine(it)}
                        phase="HASH"
                        val hash = VerifiedModuleDownload.sha(artifact)
                        phase="CHECKPOINT_CAPTURE"
                        saved?.capture(id,artifact,artifact.length(),hash)
                        phase="DELIVER"
                        deliver(id,artifact,artifact.length(),hash)
                        val row="${id.name} PROJECT=PASS ARTIFACT=${artifact.name} BYTES=${artifact.length()} SHA256=$hash"
                        phase="CHECKPOINT_COMPLETE"
                        saved?.complete(id,row)
                        results.appendLine(row)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        checkOffline()
                        val reason = e.message?.substringBefore(": ")?.takeIf { it.matches(Regex("R[0-9]+_[A-Z0-9_]+(?::[.a-z0-9-]+)?|R78D_PENDING|R74_PENDING|PENDING_GENERATION")) }
                            ?: "UNSPECIFIED"
                        results.appendLine("${id.name} PROJECT=FAIL TYPE=${e.javaClass.simpleName} REASON=$reason")
                        results.appendLine("R551_FIXTURE_FAILURE OWNER="+id.name+" PHASE="+phase)
                        generateSequence<Throwable>(e){it.cause}.take(4).forEachIndexed{index,cause->
                            results.appendLine("R551_FIXTURE_CAUSE="+index+" "+cause.javaClass.simpleName)
                            cause.stackTrace.filter{it.className.startsWith("com.appforge.studio.")}.take(6).forEach{frame->
                                results.appendLine("R551_FIXTURE_FRAME="+frame.className+"."+frame.methodName+":"+frame.lineNumber)
                            }
                        }
                        R550Diagnostics.failure(e,id)
                    } finally {
                        saved?.discardPending(id)
                        workspace.deleteRecursively()
                    }
                    results.lineSequence().lastOrNull{it.startsWith(id.name+" PROJECT=")}?.let{onResult(id,it)}
                    results.appendLine("R99_FIXTURE_ELAPSED_MS=${id.name} ${(System.nanoTime()-start)/1_000_000}")
                    progress(++completed, 10)
                }

                fixture(OfflineModuleId.FAST_HTML) { work ->
                    val source=File(work,"source").apply{check(mkdir())}
                    val page = File(source, "index.html").apply {
                        writeText("<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><title>R541 Safe Area</title><style>html,body{margin:0;background:#07101F;color:#FFFFFF;font:16px sans-serif}main{box-sizing:border-box;min-height:100vh;display:flex;flex-direction:column;justify-content:space-between;text-align:center}header,footer{padding:12px;background:#174A63;color:#FFFFFF}p{margin:16px 8px;font-weight:bold}input{margin:8px;padding:8px;max-width:80%}</style></head><body><main><header>SAFE AREA TOP</header><section><p>APPFORGE_R539_HTML_42</p><input aria-label='Keyboard test' placeholder='Klavye testi'></section><footer>SAFE AREA BOTTOM</footer></main></body></html>")
                    }
                    val output = FastHtmlApkPackager.build(app, ProjectDraft(
                        appName = "AppForge R539 HTML",
                        packageName = "com.appforge.r539.htmlfixture",
                        importedFolder = source.path,
                        startPage = page.path
                    ), File(work, "build"))
                    ZipFile(output).use { apk ->
                        require((apk.getEntry("AndroidManifest.xml")?.size?:0)>0){"R551_HTML_MANIFEST_MISSING"}
                        require((apk.getEntry("classes.dex")?.size?:0)>0){"R551_HTML_DEX_MISSING"}
                        val embedded = requireNotNull(apk.getEntry("assets/site/index.html")){"R551_HTML_ASSET_MISSING"}
                        require(embedded.size == page.length()){"R551_HTML_ASSET_SIZE"}
                        require(apk.getInputStream(embedded).use { it.readBytes() }.contentEquals(page.readBytes())){"R551_HTML_ASSET_BYTES"}
                    }
                    output
                }

                fixture(OfflineModuleId.LINUX_RUNTIME) { work ->
                    val artifact = File(work, "linux-runtime.txt")
                    R87PersistentContent.projectEvidenceCopy(app, OfflineModuleId.LINUX_RUNTIME, ::checkOffline, timing = { results.appendLine(it) },migrationStage=migrationStage) { clone, workspace ->
                        val result = LinuxShellEngine(app,candidateTermux=migrationStage!=null).execute(
                            "r539-linux-${UUID.randomUUID()}", clone, workspace,
                            """printf '%s\n' 'printf "APPFORGE_R539_LINUX_%s\\n" "$((6*7))"' > /workspace/fixture.sh &&
                               /bin/sh -n /workspace/fixture.sh &&
                               /bin/sh /workspace/fixture.sh > /workspace/r539-linux.txt""".trimIndent(),
                            confirmed = true, timeoutMs = 60_000
                        )
                        require(result.exitCode == 0 && !result.timedOut) { "R539_LINUX_SHELL_EXIT_${result.exitCode}" }
                        val candidate = File(workspace, "r539-linux.txt")
                        require(candidate.isFile && candidate.length() in 1..64)
                        require(candidate.readText() == "APPFORGE_R539_LINUX_42\n")
                        candidate.copyTo(artifact)
                    }
                    artifact
                }

                fixture(OfflineModuleId.WINDOWS_PORTABLE) { work ->
                    val site = File(work, "site").apply { check(mkdir()) }
                    File(site, "index.html").writeText("<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><title>R541 Windows Portable</title><style>html,body{margin:0;background:#07101F;color:#FFFFFF;font:16px sans-serif}main{box-sizing:border-box;min-height:100vh;display:flex;flex-direction:column;justify-content:space-between;text-align:center}header,footer{padding:12px;background:#174A63;color:#FFFFFF}p{font-size:24px;font-weight:bold;margin:16px 8px}input{margin:8px;padding:8px;max-width:80%}</style></head><body><main><header>WINDOWS PORTABLE TOP</header><section><p>APPFORGE_R539_PORTABLE_42</p><input aria-label='Keyboard test' placeholder='Klavye testi'></section><footer>WINDOWS PORTABLE BOTTOM</footer></main></body></html>")
                    val output = File(work, "windows-portable.exe")
                    WindowsPortableExePackager.packageLocalSite(app, WindowsPortablePackageSpec(
                        appName = "AppForge R539 Windows",
                        appId = "com.appforge.r539.windowsfixture",
                        versionName = "1.0.0",
                        versionCode = 1,
                        siteRoot = site,
                        startPage = "index.html"
                    ), output)
                    WindowsPortableExePackager.verifyFinalArtifact(output)
                    output
                }

                results.append(R88ProjectMatrix.run(app, canceled = ::checkOffline, strictOffline = true,migrationStage=migrationStage,onStage={onStage("BUILD_"+it.name)},onResult={id,row->
                    // Called only after projectEvidenceCopy has returned through
                    // its final original-root verification and scratch cleanup.
                    if(row.startsWith(id.name+" PROJECT=PASS "))saved?.complete(id,row)
                    else saved?.discardPending(id)
                    onResult(id,row)
                },onArtifact={id,file,size,sha->
                    saved?.capture(id,file,size,sha)
                    deliver(id,file,size,sha)
                },resume={id->saved?.restore(id){file,size,sha->
                    R548ArtifactAudit.inspect(file,::checkOffline).forEach{results.appendLine(it)}
                    deliver(id,file,size,sha)
                }}) { count, _ ->
                    progress(completed + count, 10)
                })
                checkOffline()
                results.appendLine("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN")
                if(migrationStage!=null) {
                    val passed=results.lineSequence().filter{it.matches(Regex("[A-Z_]+ PROJECT=PASS .+"))}
                        .map{it.substringBefore(' ')}.toList()
                    val expected=R540MigrationStage.order.map{it.name}.toSet()
                    val matrixPassed=passed.size==10 && passed.toSet()==expected
                    results.appendLine("R540_BUILD_MATRIX="+(if(matrixPassed)"PASS" else "FAIL"))
                    var integrationPassed=false
                    if(matrixPassed) {
                        onStage("ANDROID_INTEGRATION")
                        try {
                            val rows=R541AndroidIntegration.build(app,migrationStage,requireNotNull(integrationRoot),::checkOffline,
                                log={results.appendLine(it)},onArtifact={id,file,size,sha->
                                    audit?.record(hybrid!=null,id,file,sha,::checkOffline)
                                    export?.add(id,file,size,sha)})
                            rows.forEach{results.appendLine(it)}
                            integrationPassed=true
                        } catch(e:CancellationException){throw e}
                          catch(e:Exception){
                            checkOffline()
                            val reason=e.message?.takeIf{it.matches(Regex("R541_[A-Z0-9_]+"))}?:"UNSPECIFIED"
                            results.appendLine("R541_INTEGRATION_FAILURE="+e.javaClass.simpleName+" "+reason)
                        }
                    }
                    results.appendLine("R541_INTEGRATION_BUILD="+(if(integrationPassed)"PASS" else if(matrixPassed)"FAIL" else "SKIPPED"))
                    packedTrial?.finish(matrixPassed && integrationPassed){results.appendLine(it)}
                    onStage("FINAL_INPUT_VERIFY")
                    val after=if(packedTrial!=null)R603StorageRetirement.completedInputs(app,migrationStage,::checkOffline)
                        else if(r608!=null)R603StorageRetirement.completedInputs(app,migrationStage,::checkOffline,hybrid)
                        else if(historicalRequalification)R567Requalification.inputs(app,migrationStage,::checkOffline)
                        else migrationStage.evidenceInputs(app,::checkOffline)
                    hybrid?.flush("FINAL"){results.appendLine(it)}
                    require(inputs==after){"R540_EVIDENCE_INPUTS_CHANGED"}
                    R540BuildEvidenceBinding.lines(after).forEach{results.appendLine(it)}
                    if(matrixPassed && integrationPassed)
                        R553EngineContentIdentity.lines(after).forEach{results.appendLine(it)}
                    results.appendLine("R540_STABLE_CLOSURE=NOT_VERIFIED")
                    results.appendLine("R540_ACTIVATION=NOT_AUTHORIZED")
                    if(historicalRequalification){
                        if(detachedProof!=null){
                            if(storageRequalification){
                                require(R603StorageRetirement.detachedProof(app,::checkOffline)==detachedProof)
                                results.appendLine("R603_DETACHED_HOLD_SHA256="+detachedProof)
                                results.appendLine("R603_FRESH_MATRIX_NO_REPLAY=YES")
                            }else{
                                require(R574RetirementHolding.detachedProof(app,::checkOffline)==detachedProof)
                                results.appendLine("R576_DETACHED_HOLD_SHA256="+detachedProof)
                                results.appendLine("R576_FRESH_MATRIX_NO_REPLAY=YES")
                            }
                        }
                        results.appendLine("R567_HISTORICAL_INPUTS_POSTCHECK=PASS")
                        results.appendLine("R567_ORIGINAL_EVIDENCE_MUTATION=NO")
                        results.appendLine("R567_CURRENT_APK_FIXED_MATRIX="+(if(matrixPassed && integrationPassed)"PASS" else "FAIL"))
                    }
                    if(storageReceipt!=null){
                        val home=migrationStage.checkedHome(app)
                        require(R593StorageReceipt.read(home)==storageReceipt)
                        R593StorageReceipt.requireScope(storageReceipt,home.name,after.getValue("STUDIO_APK"),
                            R540MigrationStage.existingStageIds(app),R549MixedGeneration.read(home)!=null)
                        results.appendLine("R594_STORAGE_RECEIPT_SHA256="+R593StorageReceipt.digest(storageReceipt))
                        results.appendLine("R594_STORAGE_POLICY="+R593StorageReceipt.POLICY)
                    }
                    results.appendLine("APPFORGE_R540_CANDIDATE_EVIDENCE_END")
                    if(matrixPassed && integrationPassed){
                        R540BuildEvidenceBinding.requireMatchingDiagnostic(results.toString(),migrationStage.checkedHome(app).name,after)
                        if(!historicalRequalification)migrationStage.recordGenerationReferences(app,after)
                    }
                    if(r608!=null && hybrid==null)onStage("BASE_CLOSE")
                    if(export!=null && matrixPassed && integrationPassed && (r608==null || hybrid!=null)){
                        onStage("ARTIFACT_EXPORT")
                        R540BuildEvidenceBinding.requireMatchingDiagnostic(results.toString(),migrationStage.checkedHome(app).name,after)
                        val archive=export.publish(results.toString())
                        // Preserve checkpoints until the independently verified
                        // archive AND its diagnostic report are durable.
                        if(!historicalRequalification)migrationStage.recordEvidence(app,results.toString())
                        saved?.clearAfterPublication()
                        val marker="APPFORGE_R540_CANDIDATE_EVIDENCE_END"
                        results.insert(results.lastIndexOf(marker),"R541_EXPORT=READY\nR548_EXPORT_READBACK=PASS\nR541_EXPORT_FILE="+archive.name+"\nR541_EXPORT_BYTES="+archive.length()+"\n"+
                            (if(historicalRequalification)"R567_EXPORT_NAMESPACE=r567-requalification-v1/r541-artifact-exports\n" else ""))
                    } else {
                        if(!historicalRequalification)migrationStage.recordEvidence(app,results.toString())
                        if(matrixPassed && integrationPassed && !historicalRequalification)saved?.clearAfterPublication()
                    }
                } else results.appendLine("APPFORGE_R539_OFFLINE_EVIDENCE_END")
                results.toString()
                } finally {export?.close();integrationRoot?.deleteRecursively()}
                } finally {packedTrial?.close()}
            }
        } finally {
            networks.unregisterNetworkCallback(callback)
        }
    }

    /** Explicit current-APK donor probe. Only app-authored fixtures in disposable
     * copies; never rewrite the donor's original full evidence or checkpoints. */
    internal suspend fun runDonorProbe(context:Context,stage:R540MigrationStage,
        onStage:(String)->Unit,onResult:(OfflineModuleId,String)->Unit,checkpoint:()->Unit,
        progress:(Int,Int)->Unit):String{
        check(BuildConfig.DEBUG)
        val app=context.applicationContext
        val networks=requireNotNull(app.getSystemService(ConnectivityManager::class.java))
        val reconnected=AtomicBoolean(false)
        val callback=object:ConnectivityManager.NetworkCallback(){
            override fun onAvailable(network:Network){reconnected.set(true)}
        }
        val job=currentCoroutineContext()
        fun offline(){
            job.ensureActive();checkpoint()
            check(!reconnected.get() && networks.allNetworks.isEmpty()){"R541_NETWORK_ON"}
        }
        networks.registerNetworkCallback(NetworkRequest.Builder().clearCapabilities().build(),callback)
        try{
            offline()
            return BuildModuleUsage.mutationLease().use{
                stage.requireUnselected(app)
                onStage("R549_SCRATCH_RECOVERY")
                R549ScratchLifecycle.beforeCandidateOperation(app,::offline)
                val home=stage.checkedHome(app)
                onStage("R549_DONOR_PROBE_INPUTS")
                require(R549MixedGeneration.read(home)==null){"R549_NESTED_DONOR_UNSUPPORTED"}
                val old=requireNotNull(R549UpdateTransaction.read(home)){"R549_DONOR_JOURNAL_MISSING"}
                val baseline=requireNotNull(R549EngineInputPlan.read(home,old.identity)){"R549_DONOR_PLAN_MISSING"}
                val prior=requireNotNull(R549ReferenceResolver.readReport(home)){"R549_DONOR_REPORT_MISSING"}
                val donorEvidence=requireNotNull(R552DonorBaseline.read(home,old,baseline,prior)){"R549_DONOR_LEDGER_MISSING"}
                val ledger=donorEvidence.ledger
                val current=R549UpdateTransaction.identity(app,::offline)
                require(current.apk!=old.identity.apk){"R549_DONOR_PROBE_REQUIRES_NEW_APK"}
                val plan=R549EngineInputPlan.capture(app,current,::offline)
                val audit=R549DonorAudit.inspect(old,baseline,plan,::offline,
                    guestReady={owner->IsolatedModuleInstallerV3.ready(app,owner,migrationStage=stage)},
                    sharedReady={owner->OfflineBuildPackManager.moduleReady(app,owner)})
                val resolved=R549ReferenceResolver.resolve(old,baseline,ledger,prior,plan,audit,::offline,
                    partialHtmlOnly=donorEvidence.partialHtmlOnly,currentSeal={owner->stage.stableDigest(app,owner,::offline)})
                val targets=R549DonorProbe.targets(resolved)
                require(targets.isNotEmpty()){"R549_DONOR_PROBE_NO_MATCH"}
                val seals=ledger.refs.filter{it.owner in targets}.associate{it.owner to it.seal}
                fun verify(){
                    offline();stage.requireUnselected(app)
                    require(R549UpdateTransaction.identity(app,::offline)==current){"R549_DONOR_PROBE_APK_CHANGED"}
                    require(R549EngineInputPlan.capture(app,current,::offline)==plan){"R549_DONOR_PROBE_INPUTS_CHANGED"}
                    require(R549UpdateTransaction.read(home)==old && R549EngineInputPlan.read(home,old.identity)==baseline &&
                        R549ReferenceResolver.readReport(home)==prior &&
                        R552DonorBaseline.read(home,old,baseline,prior)==donorEvidence){"R549_DONOR_PROBE_METADATA_CHANGED"}
                    for((owner,seal) in seals){
                        offline()
                        require(stage.stableDigest(app,owner,::offline)==seal){"R549_DONOR_PROBE_SEAL_CHANGED"}
                    }
                }
                verify()
                val report=StringBuilder("APPFORGE_R549_DONOR_PROBE_V1\n")
                report.appendLine("DONOR_STAGE="+home.name)
                report.appendLine("DONOR_APK="+old.identity.apk)
                report.appendLine("CURRENT_APK="+current.apk)
                report.appendLine("CURRENT_RELEASE="+current.manifest)
                report.appendLine("CURRENT_SIGNATURE="+current.signature)
                report.appendLine("CURRENT_SEQUENCE="+current.sequence)
                for(row in resolved)report.appendLine("R549_RESOLVED_"+row.owner.name+"="+row.status.name)
                for((owner,seal) in seals){
                    report.appendLine("R549_DONOR_SEAL_"+owner.name+"="+seal)
                    report.appendLine("R549_CURRENT_INPUT_"+owner.name+"="+plan.rows.single{it.owner==owner}.digest)
                }
                report.append(R88ProjectMatrix.run(app,canceled=::offline,selected=targets,strictOffline=true,
                    migrationStage=stage,onStage={onStage("BUILD_"+it.name)},onResult=onResult,
                    onArtifact={_,file,_,_->R548ArtifactAudit.inspect(file,::offline).forEach{report.appendLine(it)}}){done,total->progress(done*9/total,10)})
                report.appendLine("R552_DONOR_BASELINE="+(if(donorEvidence.partialHtmlOnly)"PARTIAL_HTML_ONLY" else "FULL"))
                onStage("R549_DONOR_PROBE_FINAL_VERIFY")
                verify()
                val passed=R549DonorProbe.passed(targets,report.toString())
                report.appendLine("R549_DONOR_PROBE="+(if(passed)"PASS" else "FAIL"))
                report.appendLine("R549_DONOR_ORIGINALS_UNCHANGED=PASS")
                report.appendLine("R540_BUILD_MATRIX=NOT_RUN")
                report.appendLine("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN")
                report.appendLine("R540_ACTIVATION=NOT_AUTHORIZED")
                report.appendLine("ROOT_REUSE=NOT_AUTHORIZED")
                if(passed){
                    val binding=R549DonorProbeReceipt.binding(old,ledger,prior,plan,resolved)
                    R549DonorProbeReceipt.record(home,binding,report.toString())
                    report.appendLine("R549_DONOR_PROBE_RECEIPT=RECORDED")
                }
                progress(10,10)
                report.toString()
            }
        }finally{networks.unregisterNetworkCallback(callback)}
    }

    /** Fixed Python-only evidence; independent archive, no promotion authority. */
    internal suspend fun runPythonOnly(context:Context,stage:R540MigrationStage,
        onStage:(String)->Unit,onResult:(OfflineModuleId,String)->Unit,checkpoint:()->Unit,
        normalPython:Boolean=false,progress:(Int,Int)->Unit):String {
        check(BuildConfig.DEBUG)
        val app=context.applicationContext
        val networks=requireNotNull(app.getSystemService(ConnectivityManager::class.java))
        val reconnected=AtomicBoolean(false)
        val callback=object:ConnectivityManager.NetworkCallback(){
            override fun onAvailable(network:Network){reconnected.set(true)}
        }
        val job=currentCoroutineContext()
        fun offline(){
            job.ensureActive();checkpoint()
            check(!reconnected.get() && networks.allNetworks.isEmpty()){"R541_NETWORK_ON"}
        }
        networks.registerNetworkCallback(NetworkRequest.Builder().clearCapabilities().build(),callback)
        try{
            offline()
            return BuildModuleUsage.mutationLease().use {
                stage.requireUnselected(app)
                onStage("R549_SCRATCH_RECOVERY")
                R549ScratchLifecycle.beforeCandidateOperation(app,::offline)
                val target=OfflineModuleId.PYTHON_ANDROID
                fun inputs():Map<String,String>{
                    val root=stage.stableDigest(app,target,::offline)
                    offline()
                    return mapOf(target.name to root,"STUDIO_APK" to VerifiedModuleDownload.sha(File(app.applicationInfo.sourceDir)))
                }
                onStage("TARGET_INPUT_VERIFY")
                val before=inputs()
                val id=stage.checkedHome(app).name
                R541ArtifactExport(R541ArtifactExport.directory(app.noBackupFilesDir),id,::offline,pythonOnly=true).use {export->
                    val report=StringBuilder("APPFORGE_R541_TARGETED_PYTHON_V1\nR540_STAGE="+id+"\n")
                    report.appendLine("R553_PYTHON_FIXTURE="+(if(normalPython)"NORMAL" else "ISOLATED_DIAGNOSTIC"))
                    report.append(R88ProjectMatrix.run(app,canceled=::offline,selected=setOf(target),strictOffline=true,
                        migrationStage=stage,normalPythonOnly=normalPython,onStage={onStage("BUILD_"+it.name)},onResult=onResult,
                        onArtifact={owner,file,size,sha->
                            require(owner==target)
                            if(file.extension=="apk")require(com.android.apksig.ApkVerifier.Builder(file).build().verify().isVerified){"R541_PYTHON_APK_SIGNATURE"}
                            export.add(owner,file,size,sha)
                        }){done,_->progress(done*7,10)})
                    onStage("TARGET_FINAL_INPUT_VERIFY")
                    val after=inputs()
                    require(before==after){"R541_TARGET_INPUT_CHANGED"}
                    stage.requireUnselected(app)
                    after.toSortedMap().forEach{(key,value)->report.appendLine("R541_TARGET_INPUT_"+key+"="+value)}
                    report.appendLine("R541_TARGET_ROOTS_UNCHANGED=PASS")
                    val passed=report.lineSequence().count{it.startsWith("PYTHON_ANDROID PROJECT=PASS ")}==1
                    report.appendLine("R541_PYTHON_BUILD="+(if(passed)"PASS" else "FAIL"))
                    report.appendLine("R540_BUILD_MATRIX=NOT_RUN")
                    report.appendLine("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN")
                    report.appendLine("R540_STABLE_CLOSURE=NOT_VERIFIED")
                    report.appendLine("R540_ACTIVATION=NOT_AUTHORIZED")
                    if(passed){
                        val archive=export.publish(report.toString())
                        report.appendLine("R541_EXPORT=READY")
                        report.appendLine("R541_EXPORT_FILE="+archive.name)
                        report.appendLine("R541_EXPORT_BYTES="+archive.length())
                        progress(10,10)
                    }
                    report.toString()
                }
            }
        }finally{networks.unregisterNetworkCallback(callback)}
    }

    /** Focused SDK58 acceptance. No full matrix record or activation authority.
     * Retain only the two fixed Expo outputs; full acceptance still owns the 15-output archive. */
    internal suspend fun runExpoOnly(context:Context,stage:R540MigrationStage,
        onStage:(String)->Unit,onResult:(OfflineModuleId,String)->Unit,checkpoint:()->Unit,
        progress:(Int,Int)->Unit):String {
        check(BuildConfig.DEBUG)
        val app=context.applicationContext
        val networks=requireNotNull(app.getSystemService(ConnectivityManager::class.java))
        val reconnected=AtomicBoolean(false)
        val callback=object:ConnectivityManager.NetworkCallback(){
            override fun onAvailable(network:Network){reconnected.set(true)}
        }
        val job=currentCoroutineContext()
        fun offline(){
            job.ensureActive();checkpoint()
            check(!reconnected.get() && networks.allNetworks.isEmpty()){"R541_NETWORK_ON"}
        }
        networks.registerNetworkCallback(NetworkRequest.Builder().clearCapabilities().build(),callback)
        try{
            offline()
            return BuildModuleUsage.mutationLease().use{
                stage.requireUnselected(app)
                onStage("R549_SCRATCH_RECOVERY")
                R549ScratchLifecycle.beforeCandidateOperation(app,::offline)
                val target=OfflineModuleId.EXPO_REACT_NATIVE
                val hybrid=if(stage.checkedHome(app).name==R603StorageRetirement.KEEP){
                    R605BRust.available()
                    R605BRust.probe(app.cacheDir,::offline)
                    R609Build(stage,true)
                }else null
                fun inputs():Map<String,String>{
                    val root=if(hybrid==null)stage.stableDigest(app,target,::offline) else {
                        val family=requireNotNull(stage.checkedHome(app).parentFile)
                        RuntimeMutationLock.acquire(family).use{
                            val profile=R606Profile(hybrid.backend(app,target))
                            stage.stableInventoryTrial(app,target,::offline,profile,null).digest
                        }
                    }
                    offline()
                    return mapOf(target.name to root,"STUDIO_APK" to VerifiedModuleDownload.sha(File(app.applicationInfo.sourceDir)))
                }
                onStage("TARGET_INPUT_VERIFY")
                val before=inputs()
                R541ArtifactExport(R541ArtifactExport.directory(app.noBackupFilesDir),stage.checkedHome(app).name,::offline,expoOnly=true).use{export->
                    val report=StringBuilder("APPFORGE_R547_TARGETED_EXPO_V1\nR540_STAGE="+stage.checkedHome(app).name+"\n")
                    report.appendLine("R613_EXPO_ROUTE="+(if(hybrid==null)"LEGACY" else "HYBRID")+" FULL_MATRIX=NOT_RUN")
                    suspend fun buildExpo()=R88ProjectMatrix.run(app,canceled=::offline,selected=setOf(target),strictOffline=true,
                        migrationStage=stage,onStage={onStage("BUILD_"+it.name)},onResult=onResult,
                        onArtifact={owner,file,size,sha->
                            require(owner==target)
                            if(file.extension=="apk")require(com.android.apksig.ApkVerifier.Builder(file).build().verify().isVerified){"R554_EXPO_APK_SIGNATURE"}
                            export.add(owner,file,size,sha)
                        }){done,_->progress(done*7,10)}
                    val result=if(hybrid==null)buildExpo() else kotlinx.coroutines.withContext(hybrid){buildExpo()}
                    report.append(result)
                    onStage("TARGET_FINAL_INPUT_VERIFY")
                    val after=inputs()
                    require(before==after){"R541_TARGET_INPUT_CHANGED"}
                    stage.requireUnselected(app)
                    after.toSortedMap().forEach{(key,value)->report.appendLine("R541_TARGET_INPUT_"+key+"="+value)}
                    report.appendLine("R541_TARGET_ROOTS_UNCHANGED=PASS")
                    val passed=report.lineSequence().count{it.startsWith("EXPO_REACT_NATIVE PROJECT=PASS ")}==1
                    report.appendLine("R547_EXPO_BUILD="+(if(passed)"PASS" else "FAIL"))
                    report.appendLine("R540_BUILD_MATRIX=NOT_RUN")
                    report.appendLine("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN")
                    report.appendLine("R540_STABLE_CLOSURE=NOT_VERIFIED")
                    report.appendLine("R540_ACTIVATION=NOT_AUTHORIZED")
                    if(passed){
                        onStage("ARTIFACT_EXPORT")
                        val archive=export.publish(report.toString())
                        report.appendLine("R541_EXPORT=READY")
                        report.appendLine("R548_EXPORT_READBACK=PASS")
                        report.appendLine("R541_EXPORT_FILE="+archive.name)
                        report.appendLine("R541_EXPORT_BYTES="+archive.length())
                        progress(10,10)
                    }
                    report.toString()
                }
            }
        }finally{networks.unregisterNetworkCallback(callback)}
    }

    /** A separate, deliberately non-promotable checkpoint. Only rebuild two
     * fixed inputs and the two Android probes; never overwrite full evidence. */
    internal suspend fun runIntegrationOnly(context:Context,stage:R540MigrationStage,
        onStage:(String)->Unit,onResult:(OfflineModuleId,String)->Unit,checkpoint:()->Unit,
        progress:(Int,Int)->Unit):String {
        check(BuildConfig.DEBUG)
        val app=context.applicationContext
        val networks=requireNotNull(app.getSystemService(ConnectivityManager::class.java))
        val reconnected=AtomicBoolean(false)
        val callback=object:ConnectivityManager.NetworkCallback(){
            override fun onAvailable(network:Network){reconnected.set(true)}
        }
        val job=currentCoroutineContext()
        fun offline(){
            job.ensureActive();checkpoint()
            check(!reconnected.get() && networks.allNetworks.isEmpty()){"R541_NETWORK_ON"}
        }
        networks.registerNetworkCallback(NetworkRequest.Builder().clearCapabilities().build(),callback)
        try {
            offline()
            return BuildModuleUsage.mutationLease().use {
                stage.requireUnselected(app)
                onStage("R549_SCRATCH_RECOVERY")
                R549ScratchLifecycle.beforeCandidateOperation(app,::offline)
                val targets=setOf(OfflineModuleId.NODE_WEB,OfflineModuleId.RUST_ANDROID_NDK)
                val owners=targets+OfflineModuleId.ANDROID_CORE
                fun inputs():Map<String,String> {
                    val roots=owners.associate{it.name to stage.stableDigest(app,it,::offline)}
                    offline()
                    return roots+("STUDIO_APK" to VerifiedModuleDownload.sha(File(app.applicationInfo.sourceDir)))
                }
                onStage("TARGET_INPUT_VERIFY")
                val before=inputs()
                val id=stage.checkedHome(app).name
                val root=java.nio.file.Files.createTempDirectory(RecoveryPathAnchor.checkedAndroidPath(app.cacheDir).toPath(),"r541-target-").toFile()
                try {
                    R541ArtifactExport(R541ArtifactExport.directory(app.noBackupFilesDir),id,::offline,targeted=true).use exportScope@{export->
                        val report=StringBuilder("APPFORGE_R541_TARGETED_INTEGRATION_V1\nR540_STAGE="+id+"\n")
                        report.append(R88ProjectMatrix.run(app,canceled=::offline,selected=targets,strictOffline=true,
                            migrationStage=stage,onStage={onStage("BUILD_"+it.name)},onResult=onResult,
                            onArtifact={owner,file,size,sha->
                                export.add(owner,file,size,sha)
                                R541AndroidIntegration.capture(root,owner,file,size,sha,::offline)
                            }){done,_->progress(done,10)})
                        val passed=report.lineSequence().filter{it.matches(Regex("[A-Z_]+ PROJECT=PASS .+"))}.map{it.substringBefore(' ')}.toList()
                        require(passed.size==2 && passed.toSet()==targets.map{it.name}.toSet()){"R541_TARGET_INPUT_BUILD"}
                        onStage("ANDROID_INTEGRATION")
                        val rows=try {
                            R541AndroidIntegration.build(app,stage,root,::offline,
                                log={report.appendLine(it)},onArtifact={owner,file,size,sha->export.add(owner,file,size,sha)})
                        }catch(e:CancellationException){throw e}
                         catch(e:Exception){
                            offline()
                            report.appendLine("R541_INTEGRATION_BUILD=FAIL")
                            report.appendLine("R541_INTEGRATION_FAILURE="+e.javaClass.simpleName+" "+(e.message?.takeIf{it.matches(Regex("R541_[A-Z0-9_]+"))}?:"UNSPECIFIED"))
                            report.appendLine("R540_BUILD_MATRIX=NOT_RUN")
                            report.appendLine("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN")
                            report.appendLine("R540_ACTIVATION=NOT_AUTHORIZED")
                            return@exportScope report.toString()
                        }
                        rows.forEach{report.appendLine(it)}
                        progress(8,10)
                        onStage("TARGET_FINAL_INPUT_VERIFY")
                        val after=inputs()
                        require(before==after){"R541_TARGET_INPUT_CHANGED"}
                        after.toSortedMap().forEach{(key,value)->report.appendLine("R541_TARGET_INPUT_"+key+"="+value)}
                        report.appendLine("R541_TARGET_ROOTS_UNCHANGED=PASS")
                        report.appendLine("R541_INTEGRATION_BUILD=PASS")
                        report.appendLine("R540_BUILD_MATRIX=NOT_RUN")
                        report.appendLine("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN")
                        report.appendLine("R540_STABLE_CLOSURE=NOT_VERIFIED")
                        report.appendLine("R540_ACTIVATION=NOT_AUTHORIZED")
                        val archive=export.publish(report.toString())
                        report.appendLine("R541_EXPORT=READY")
                        report.appendLine("R541_EXPORT_FILE="+archive.name)
                        report.appendLine("R541_EXPORT_BYTES="+archive.length())
                        progress(10,10)
                        report.toString()
                    }
                }finally{root.deleteRecursively()}
            }
        }finally{networks.unregisterNetworkCallback(callback)}
    }
}
