package com.appforge.studio.build

import android.content.Context
import android.os.Build
import com.appforge.studio.terminal.LinuxArchitecture
import java.nio.file.StandardCopyOption
import java.io.FileOutputStream
import com.appforge.studio.BuildConfig
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * R540 staging capability, never used by normal project dispatch.
 * All candidate roots are new private directories. The active isolation tree,
 * original R87 catalog and existing rollback generations are never renamed.
 * A failed candidate is retained; this class deliberately has no publish API.
 */
internal class R540MigrationStage private constructor(private val home:File) {
    fun checkedHome(context:Context):File {
        val appHome=RecoveryPathAnchor.checkedAndroidPath(context.applicationContext.noBackupFilesDir)
        val parent=File(appHome,"r540-migration-v1")
        RecoveryPathAnchor.check(home)
        require(home.isDirectory && home.absoluteFile.parentFile==parent &&
            home.name.matches(Regex("stage-[0-9a-f-]{36}"))){"R540_STAGE_PATH_INVALID"}
        require(Files.isDirectory(parent.toPath(),LinkOption.NOFOLLOW_LINKS))
        return home
    }

    /** Allow only the path-stable PREPARING root of this exact candidate owner.
     * The dependency's own identity does not authorize running in another root. */
    internal fun requireInstallationRoot(context:Context,owner:OfflineModuleId,
        module:OfflineModuleId,rootfs:File) {
        val home=checkedHome(context)
        require(R549MixedGeneration.read(home)?.refs?.none{it.owner==owner}!=false){"R549_REFERENCED_OWNER_READ_ONLY"}
        require(owner in order && owner !in setOf(OfflineModuleId.FAST_HTML,OfflineModuleId.WINDOWS_PORTABLE))
        require(module in ModuleIsolationV1.request(owner).dependencyOrder)
        val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(Build.SUPPORTED_ABIS.toList()))
        val active=IsolatedModuleRuntimeV2.layout(home,owner,arch).linux.rootfsDirectory
        require(rootfs==active){"R540_INSTALL_ROOT_NOT_OWNED"}
        R540PathStableGeneration.open(home,owner,arch).requirePreparing()
    }

    /** Accepted or rollback generations cannot be changed by diagnostic preparation/evidence. */
    internal fun requireUnselected(context:Context) {
        val stage=checkedHome(context)
        val state=R540SelectionStore(requireNotNull(stage.parentFile)).read()
        require(state.current?.stage!=stage.name && state.previous?.stage!=stage.name){"R540_SELECTED_STAGE_PROTECTED"}
    }

    internal fun rootForEvidence(context:Context,id:OfflineModuleId):File {
        require(id in order && id !in setOf(OfflineModuleId.FAST_HTML,OfflineModuleId.WINDOWS_PORTABLE))
        val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(Build.SUPPORTED_ABIS.toList()))
        val origin=evidenceOrigin(context,id)
        require(IsolatedModuleInstallerV3.ready(context,id,migrationStage=origin)){"R540_CANDIDATE_RECEIPT_INVALID"}
        val root=IsolatedModuleRuntimeV2.layout(origin.checkedHome(context),id,arch).linux.rootfsDirectory
        RecoveryPathAnchor.check(root)
        require(!R87PersistentContent.hasMarker(root)){"R540_CANDIDATE_PACKED_UNSUPPORTED"}
        return root
    }

    /** A mixed diagnostic candidate routes only to an independently verified
     * original owner. No nested donor routing and no mutation of donor roots. */
    private fun evidenceOrigin(context:Context,id:OfflineModuleId,canceled:()->Unit={},
        onVerified:(R540PathStableGeneration.VerifiedInventory)->Unit={}):R540MigrationStage{
        val home=checkedHome(context)
        val mixed=R549MixedGeneration.read(home)?:return this
        val ref=mixed.refs.singleOrNull{it.owner==id}?:return this
        val journal=requireNotNull(R549UpdateTransaction.read(home))
        require(journal.identity.apk==mixed.apk && journal.identity.manifest==mixed.release &&
            journal.identity.signature==mixed.signature && journal.identity.sequence==mixed.sequence)
        val donor=reopen(context,mixed.donor)
        require(R549MixedGeneration.read(donor.checkedHome(context))==null){"R549_NESTED_DONOR_UNSUPPORTED"}
        require(IsolatedModuleInstallerV3.ready(context,id,migrationStage=donor)){"R549_REFERENCED_OWNER_NOT_READY"}
        val verified=donor.localInventory(context,id,canceled)
        require(verified.digest==ref.seal){"R549_REFERENCED_OWNER_SEAL_CHANGED"}
        require(R549MixedGeneration.read(home)==mixed)
        canceled()
        onVerified(verified)
        return donor
    }

    internal fun stableDigest(context:Context,id:OfflineModuleId,canceled:()->Unit={}):String =
        stableInventory(context,id,canceled).digest

    internal fun stableInventory(context:Context,id:OfflineModuleId,canceled:()->Unit={}):R540PathStableGeneration.VerifiedInventory {
        // Reuse only the full inventory computed by this exact call.
        // No persistent cache, timestamp-based shortcut or cross-phase reuse.
        val home=checkedHome(context)
        val route=R549MixedGeneration.read(home)
        var donorInventory:R540PathStableGeneration.VerifiedInventory?=null
        val origin=evidenceOrigin(context,id,canceled){donorInventory=it}
        val ref=route?.refs?.singleOrNull{it.owner==id}
        val verified=if(ref!=null){
            require(origin!==this)
            requireNotNull(donorInventory){"R553_DONOR_INVENTORY_REQUIRED"}.also{
                require(it.digest==ref.seal){"R549_REFERENCED_OWNER_SEAL_CHANGED"}
            }
        }else{
            require(origin===this && donorInventory==null){"R553_INVENTORY_ROUTE_CHANGED"}
            localInventory(context,id,canceled)
        }
        canceled()
        require(R549MixedGeneration.read(home)==route){"R549_MIXED_ROUTE_CHANGED"}
        return verified
    }

    private fun localInventory(context:Context,id:OfflineModuleId,canceled:()->Unit={},
        objects:R553SharedVerificationSession?=null,profile:R606Profile?=null):R540PathStableGeneration.VerifiedInventory {
        val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(Build.SUPPORTED_ABIS.toList()))
        val generation=R540PathStableGeneration.open(checkedHome(context),id,arch)
        val verified=if(profile!=null)generation.verifiedInventoryTrial(canceled,profile) else generation.verifiedInventory(canceled)
        if(objects==null){
            R549ArchiveProjection.verify(context,generation.root,canceled)
            profile?.mark("ARCHIVE")
            R549ToolProjection.verify(context,generation.root,verified.entries,canceled)
            profile?.mark("CAS")
        }else{
            R549ArchiveProjection.verifyInSession(context,generation.root,canceled,objects)
            R549ToolProjection.verifyInSession(context,generation.root,verified.entries,canceled,objects)
        }
        return verified
    }

    // Path only. The clone lock must be held before the full trialReady pass.
    internal fun r609ScratchSource(context:Context,id:OfflineModuleId):File{
        val home=checkedHome(context)
        requireUnselected(context)
        require(home.name==R603StorageRetirement.KEEP && R549MixedGeneration.read(home)==null)
        require(evidenceOrigin(context,id)===this)
        val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(Build.SUPPORTED_ABIS.toList()))
        return R540PathStableGeneration.open(home,id,arch).root
    }

    internal fun r609LocalInventory(context:Context,id:OfflineModuleId,canceled:()->Unit,
        profile:R606Profile):R540PathStableGeneration.VerifiedInventory{
        val home=checkedHome(context)
        requireUnselected(context)
        require(home.name==R603StorageRetirement.KEEP && R549MixedGeneration.read(home)==null)
        val verified=localInventory(context,id,canceled,profile=profile)
        canceled()
        require(R549MixedGeneration.read(home)==null)
        requireUnselected(context)
        return verified
    }

    /** Read-only candidate-only trial of the existing full verification pipeline.
     * Callers must hold the app mutation lease and family lock. No donor, no selected root. */
    internal fun stableInventoryTrial(context:Context,id:OfflineModuleId,canceled:()->Unit,profile:R606Profile,
        repeatProfile:R606Profile?):R540PathStableGeneration.VerifiedInventory{
        requireUnselected(context)
        val home=checkedHome(context)
        require(R549MixedGeneration.read(home)==null){"R605C_MIXED_ROOT_UNSUPPORTED"}
        require(id in order && id !in setOf(OfflineModuleId.FAST_HTML,OfflineModuleId.WINDOWS_PORTABLE))
        val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(Build.SUPPORTED_ABIS.toList()))
        require(evidenceOrigin(context,id)===this)
        profile.mark("ROUTING")
        val (root,first)=IsolatedModuleInstallerV3.trialReady(context,id,this,profile,canceled)
        require(root==IsolatedModuleRuntimeV2.layout(checkedHome(context),id,arch).linux.rootfsDirectory)
        RecoveryPathAnchor.check(root)
        require(!R87PersistentContent.hasMarker(root)){"R540_CANDIDATE_PACKED_UNSUPPORTED"}
        val state=R540SelectionStore(requireNotNull(home.parentFile),rehearsal=true).read()
        require(state.current?.stage!=home.name && state.previous?.stage!=home.name){"R605C_REHEARSAL_ROOT_PROTECTED"}
        profile.mark("ROUTE_GUARDS")
        val verified=if(repeatProfile==null) first else {
            repeatProfile.mark("FIRST_PASS")
            R607Verification.run(context,R540PathStableGeneration.open(checkedHome(context),id,arch),
                canceled,repeatProfile).also{
                require(it.digest==first.digest && it.entries==first.entries){"R607_REPEAT_CHANGED"}
            }
        }
        requireUnselected(context)
        require(R549MixedGeneration.read(home)==null && R540SelectionStore(requireNotNull(home.parentFile),rehearsal=true).read()==state){"R605C_ROUTE_CHANGED"}
        return verified
    }

    /** Exact inputs for the fixed build matrix, including the installed test APK.
     * Caller holds the mutation lease. Full root inventories are verified, never resealed. */
    internal fun evidenceInputs(context:Context,canceled:()->Unit={}):Map<String,String> {
        val app=context.applicationContext
        val inputs=linkedMapOf<String,String>()
        val objects=R553SharedVerificationSession()
        val transaction=R549UpdateTransaction.read(checkedHome(app))
        val verifiedPlan=transaction?.let{
            R549UpdateTransaction.requireCompleteIdentity(it,R549UpdateTransaction.identity(app,canceled))
            R549EngineInputPlan.requireCurrent(checkedHome(app),it.identity){
                R549EngineInputPlan.capture(app,it.identity,canceled)
            }
        }
        val mixed=R549MixedGeneration.read(checkedHome(app))
        // Local roots are verified first. Routed roots are verified once
        // together at the final mixed-route gate, not once per call site.
        val references=mixed?.refs.orEmpty().associateBy{it.owner}
        require(references.size==mixed?.refs.orEmpty().size)
        for(id in order) {
            canceled()
            when(id) {
                OfflineModuleId.FAST_HTML -> {
                    TemplateIntegrity.requireBundled(app,setOf("html-apk-template.apk","html-aab-template.aab"))
                    inputs["HTML_APK"]=TemplateIntegrity.expected(app,"html-apk-template.apk")
                    inputs["HTML_AAB"]=TemplateIntegrity.expected(app,"html-aab-template.aab")
                }
                OfflineModuleId.WINDOWS_PORTABLE -> {
                    val host=WindowsPortableHostStore.requireVerifiedHost(app)
                    inputs["WINDOWS_HOST"]=VerifiedModuleDownload.sha(host)
                }
                else -> {
                    // Do not emit an unverified donor seal. The final gate
                    // adds reference rows only after full donor verification.
                    if(id !in references){
                        require(R549MixedGeneration.read(checkedHome(app))==mixed)
                        inputs["ROOT_"+id.name]=localInventory(app,id,canceled,objects).digest
                    }
                }
            }
        }
        canceled()
        // The original signed APK contains the scripts, catalogs and bundled templates
        // exercised by this matrix. Changing APK invalidates this diagnostic proof.
        val apk=File(app.applicationInfo.sourceDir)
        require(Files.isRegularFile(apk.toPath(),LinkOption.NOFOLLOW_LINKS) && apk.length()>0)
        require(app.applicationInfo.splitSourceDirs.isNullOrEmpty()){"R540_SPLIT_APK_EVIDENCE_UNSUPPORTED"}
        inputs["STUDIO_APK"]=VerifiedModuleDownload.sha(apk)
        canceled()
        if(transaction!=null){
            require(inputs.getValue("STUDIO_APK")==transaction.identity.apk){"R549_UPDATE_APK_CHANGED"}
            require(R549UpdateTransaction.read(checkedHome(app))==transaction){"R549_UPDATE_RECORD_CHANGED"}
            require(R549EngineInputPlan.read(checkedHome(app),transaction.identity)==verifiedPlan){"R549_ENGINE_INPUT_PLAN_CHANGED"}
            R549UpdateTransaction.requireCompleteIdentity(transaction,R549UpdateTransaction.identity(app,canceled))
            require(R549MixedGeneration.read(checkedHome(app))==mixed){"R549_MIXED_ROUTE_CHANGED"}
            if(mixed!=null){
                val checkedReferences=verifyMixedWithObjects(app,requireNotNull(verifiedPlan),canceled,objects)
                require(checkedReferences==references.keys){"R553_REFERENCE_PROOF_SET_CHANGED"}
                for((owner,reference) in references){
                    canceled()
                    require(inputs.put("ROOT_"+owner.name,reference.seal)==null)
                }
            }else R549GenerationReferences.verifyIfPresent(checkedHome(app),transaction,requireNotNull(verifiedPlan),inputs)
        }else require(mixed==null){"R553_MIXED_JOURNAL_REQUIRED"}
        require(inputs.keys==R540BuildEvidenceBinding.keys)
        return inputs
    }

    /** Persist only local path-bound references from the independently checked
     * final matrix inputs. Caller holds the mutation lease. No execution routing. */
    internal fun recordGenerationReferences(context:Context,inputs:Map<String,String>){
        requireUnselected(context)
        val home=checkedHome(context)
        // V1 local-only ledger cannot describe mixed origins. Do not create
        // a misleading donor ledger for a mixed stage.
        if(R549MixedGeneration.read(home)!=null)return
        val journal=R549UpdateTransaction.read(home)?:return
        val plan=requireNotNull(R549EngineInputPlan.read(home,journal.identity))
        R549GenerationReferences.record(home,journal,plan,inputs)
    }

    /** Re-derive the complete route from the donor's exact current receipt.
     * A missing/changed route never silently falls back to a different root. */
    private fun verifyMixed(app:Context,plan:R549EngineInputPlan.Plan,check:()->Unit={}):Set<OfflineModuleId> =
        verifyMixedWithObjects(app,plan,check,R553SharedVerificationSession())

    private fun verifyMixedWithObjects(app:Context,plan:R549EngineInputPlan.Plan,check:()->Unit,
        objects:R553SharedVerificationSession):Set<OfflineModuleId>{
        val home=checkedHome(app)
        val route=R549MixedGeneration.read(home)?:return emptySet()
        val donor=reopen(app,route.donor)
        val donorHome=donor.checkedHome(app)
        require(R549MixedGeneration.read(donorHome)==null){"R549_NESTED_DONOR_UNSUPPORTED"}
        val old=requireNotNull(R549UpdateTransaction.read(donorHome))
        val baseline=requireNotNull(R549EngineInputPlan.read(donorHome,old.identity))
        val prior=requireNotNull(R549ReferenceResolver.readReport(donorHome))
        val donorEvidence=requireNotNull(R552DonorBaseline.read(donorHome,old,baseline,prior))
        val ledger=donorEvidence.ledger
        val audit=R549DonorAudit.inspect(old,baseline,plan,check,
            guestReady={owner->IsolatedModuleInstallerV3.ready(app,owner,migrationStage=donor)},
            sharedReady={owner->OfflineBuildPackManager.moduleReady(app,owner)})
        val resolved=R549ReferenceResolver.resolve(old,baseline,ledger,prior,plan,audit,check,
            partialHtmlOnly=donorEvidence.partialHtmlOnly,currentSeal={owner->donor.localInventory(app,owner,check,objects).digest})
        val binding=R549DonorProbeReceipt.binding(old,ledger,prior,plan,resolved)
        val probed=R549DonorProbeReceipt.review(donorHome,binding)
        require(R549MixedGeneration.expected(home.name,plan,ledger,probed)==route){"R549_MIXED_ROUTE_INVALID"}
        require(R549UpdateTransaction.read(donorHome)==old && R549EngineInputPlan.read(donorHome,old.identity)==baseline &&
            R549ReferenceResolver.readReport(donorHome)==prior &&
            R552DonorBaseline.read(donorHome,old,baseline,prior)==donorEvidence &&
            R549MixedGeneration.read(home)==route){"R549_MIXED_DONOR_CHANGED"}
        return probed
    }

    /** Read-only review of an existing diagnostic report, not an activation credential. */
    internal fun reviewBuildEvidence(context:Context,canceled:()->Unit={}):String {
        val parent=checkedHome(context)
        val report=File(parent,"offline-build-evidence.txt")
        RecoveryPathAnchor.check(report)
        require(Files.isRegularFile(report.toPath(),LinkOption.NOFOLLOW_LINKS) &&
            report.length() in 1..(2L*1024*1024))
        val bytes=report.readBytes()
        val inputs=evidenceInputs(context,canceled)
        val text=bytes.toString(Charsets.UTF_8)
        R540BuildEvidenceBinding.requireMatchingDiagnostic(text,parent.name,inputs)
        require(text.lineSequence().filter{it.startsWith("R541_INTEGRATION_BUILD=")}.toList()==listOf("R541_INTEGRATION_BUILD=PASS")){"R549_SELECTION_INTEGRATION_REQUIRED"}
        val route=R549MixedGeneration.read(parent)
        val routeLines=if(route==null)emptyList() else listOf("R549_MIXED_DONOR="+route.donor)+
            route.refs.map{"R549_MIXED_OWNER_"+it.owner.name+"="+it.seal}
        require(text.lineSequence().filter{it.startsWith("R549_MIXED_DONOR=") || it.startsWith("R549_MIXED_OWNER_")}.toList()==routeLines){"R549_SELECTION_ROUTE_MISMATCH"}
        canceled()
        require(R549MixedGeneration.read(parent)==route){"R549_SELECTION_ROUTE_CHANGED"}
        require(report.readBytes().contentEquals(bytes)){"R540_REPORT_CHANGED"}
        return java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
    }

    // A build report is an observation, not an activation permit. Publish only
    // complete bytes with one atomic rename; never modify the active selection.
    internal fun recordEvidence(context:Context,report:String) {
        requireUnselected(context)
        val parent=checkedHome(context)
        val target=File(parent,"offline-build-evidence.txt")
        val bytes=report.toByteArray(Charsets.UTF_8)
        require(bytes.size in 1..(2*1024*1024))
        RecoveryPathAnchor.check(target)
        val temp=Files.createTempFile(parent.toPath(),".evidence-",".part").toFile()
        try {
            FileOutputStream(temp).use{it.write(bytes);it.fd.sync()}
            Files.move(temp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            RuntimeFileClone.sync(parent,true)
        } finally {Files.deleteIfExists(temp.toPath())}
    }

    internal suspend fun verifyOffline(context:Context,onStage:(String)->Unit={},
        onResult:(OfflineModuleId,String)->Unit={_,_->},checkpoint:()->Unit={},retainArtifacts:Boolean=false,
        progress:(Int,Int)->Unit={_,_->}):String =
        R539DeviceEvidence.runCandidate(context,this,progress,onStage,onResult,checkpoint,retainArtifacts)

    companion object {
        internal val order=R548EngineSpec.installOrder

        internal fun reopen(context:Context,id:String):R540MigrationStage {
            require(id.matches(Regex("stage-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))){"R540_STAGE_ID_INVALID"}
            val parent=File(RecoveryPathAnchor.checkedAndroidPath(context.applicationContext.noBackupFilesDir),"r540-migration-v1")
            return R540MigrationStage(File(parent,id)).also{it.checkedHome(context)}
        }

        /** Enumerate only direct, strictly named private stage directories.
         * Unknown entries never authorize a new installation or cleanup. */
        internal fun existingStageIds(context:Context):List<String> {
            val parent=File(RecoveryPathAnchor.checkedAndroidPath(context.applicationContext.noBackupFilesDir),"r540-migration-v1")
            RecoveryPathAnchor.check(parent)
            if(!Files.exists(parent.toPath(),LinkOption.NOFOLLOW_LINKS))return emptyList()
            require(Files.isDirectory(parent.toPath(),LinkOption.NOFOLLOW_LINKS))
            return requireNotNull(parent.listFiles()).filter{it.name.startsWith("stage-")}.map{
                reopen(context,it.name).checkedHome(context).name
            }.sorted()
        }

        // Read-only display metadata, not a readiness or selection credential.
        internal fun expoStageLabel(context:Context,id:String):String=runCatching{
            val home=reopen(context,id).checkedHome(context)
            val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(Build.SUPPORTED_ABIS.toList()))
            val generation=R540PathStableGeneration.open(home,OfflineModuleId.EXPO_REACT_NATIVE,arch)
            val base=File(home,"isolated-modules-v1/expo_react_native")
            RecoveryPathAnchor.check(base)
            if(!Files.exists(base.toPath(),LinkOption.NOFOLLOW_LINKS))return@runCatching "Expo henüz yok"
            val state=generation.preservationRecordState()
            val native=runCatching{R545ExpoCandidateInputs.requireNativeBuild(generation.root)}.isSuccess
            val record=File(generation.root.parentFile,".r540-path-stable-v1.json")
            val stamp=java.text.SimpleDateFormat("dd.MM HH:mm:ss",java.util.Locale.ROOT).format(java.util.Date(record.lastModified()))
            "Expo: "+state+(if(native)" / SDK58 kanıtı var" else " / SDK58 kanıtı yok")+" / "+stamp
        }.getOrDefault("Expo kaydı korumalı veya okunamadı")

        // Bound unselected diagnostic generations. Selected current/previous
        // remain protected and don't consume the diagnostic allowance.
        // Never erase an existing stage to make room for a new one.
        internal fun requireFreshStageBudget(stages:List<String>,selection:R540SelectionStore.State){
            require(stages.distinct().size==stages.size)
            val retained=listOfNotNull(selection.current?.stage,selection.previous?.stage).toSet()
            require(stages.containsAll(retained)){"R549_STAGE_SELECTION_MISSING"}
            require(stages.count{it !in retained}<2){"R549_STAGE_BUDGET_EXHAUSTED"}
        }

        internal fun requireFreshStageBudget(context:Context,stages:List<String>){
            val family=File(RecoveryPathAnchor.checkedAndroidPath(context.applicationContext.noBackupFilesDir),"r540-migration-v1")
            RecoveryPathAnchor.check(family)
            val selection=if(Files.exists(family.toPath(),LinkOption.NOFOLLOW_LINKS))
                R540SelectionStore(family).read() else R540SelectionStore.State(0,null,null)
            requireFreshStageBudget(stages,selection)
        }

        private fun create(context:Context):R540MigrationStage {
            val appHome=RecoveryPathAnchor.checkedAndroidPath(context.applicationContext.noBackupFilesDir)
            val parent=File(appHome,"r540-migration-v1")
            RecoveryPathAnchor.check(parent)
            if(!parent.exists())require(parent.mkdir())
            require(Files.isDirectory(parent.toPath(),LinkOption.NOFOLLOW_LINKS))
            val home=File(parent,"stage-"+UUID.randomUUID())
            RecoveryPathAnchor.check(home)
            require(home.mkdir()){"R540_STAGE_CREATE_FAILED"}
            return R540MigrationStage(home)
        }

        /**
         * Staging only: explicit module-center consent is mandatory. The UI must
         * not expose this until the release catalog and full-matrix gates exist.
         * Shared pinned archive caches may acquire verified objects, but no
         * active module receives a new root or receipt from this operation.
         */
        suspend fun prepareAll(context:Context,userApproved:Boolean,sdkConsent:Boolean,
            control:DownloadControl=DownloadControl(),resumeStageId:String?=null,
            freshStageSnapshot:List<String>?=null,
            retryInterruptedExpo:Boolean=false,
            storageMigration:Boolean=false,
            onStep:(String)->Unit={},onProgress:(ModuleProgress)->Unit={}):R540MigrationStage {
            require(!retryInterruptedExpo || (resumeStageId!=null && freshStageSnapshot==null)){"R545_EXPO_RETRY_EXPLICIT_RESUME_REQUIRED"}
            require(!storageMigration || (resumeStageId==null && freshStageSnapshot!=null && !retryInterruptedExpo)){"R557_EXPLICIT_FRESH_MIGRATION_REQUIRED"}
            check(BuildConfig.DEBUG && userApproved && sdkConsent){"R540_EXPLICIT_CONSENT_REQUIRED"}
            require(order.size==10 && order.toSet()==OfflineModules.all.map{it.id}.toSet())
            val app=context.applicationContext
            val job=currentCoroutineContext()
            onStep("MUTATION_LEASE")
            return BuildModuleUsage.mutationLease().use {
                job.ensureActive();control.checkpoint()
                onStep("R549_SCRATCH_RECOVERY")
                R549ScratchLifecycle.beforeCandidateOperation(app,{job.ensureActive();control.checkpoint()}){line->
                    onProgress(ModuleProgress(OfflineModuleId.LINUX_RUNTIME,UUID.randomUUID().toString(),ModulePhase.PREPARING,detail=line))
                }
                // Verify the original signed APT release before creating a candidate.
                // This is not evidence of a new R540 distribution being published.
                onStep("TERMUX_NATIVE_PREFLIGHT")
                com.appforge.studio.terminal.R540PackagedTermux.open(app).use { }
                onStep("SIGNED_RELEASE")
                V9R2ReleaseStore.load(app)
                onStep("DELTA_REVERIFY")
                R540ArchivePrefetch.requireVerified(app){job.ensureActive();control.checkpoint()}
                onStep("STAGE_RESUME")
                val existing=existingStageIds(app)
                R574RetirementHolding.requireNoHold(File(RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir),"r540-migration-v1"))
                require(freshStageSnapshot==null || (resumeStageId==null && existing==freshStageSnapshot && existing.isNotEmpty())){"R540_STAGE_CHOICE_CHANGED"}
                val resume=if(resumeStageId!=null) {
                    require(resumeStageId in existing){"R540_STAGE_RESUME_NOT_FOUND"}
                    reopen(app,resumeStageId).also { stage ->
                        val selection=R540SelectionStore(stage.checkedHome(app).parentFile!!).read()
                        val candidateId=stage.checkedHome(app).name
                        require(selection.current?.stage!=candidateId && selection.previous?.stage!=candidateId){"R540_SELECTED_STAGE_PROTECTED"}
                    }
                } else {
                    if(storageMigration)R557StorageMigration.requireExtraSlot(app,existing)
                    else requireFreshStageBudget(app,existing)
                    require(existing.isEmpty() || freshStageSnapshot!=null){"R540_EXISTING_STAGE_REQUIRES_EXPLICIT_RESUME"}
                    if(existing.isNotEmpty()) {
                        // Validate the selection pointer, but never change it or any old stage.
                        R540SelectionStore(reopen(app,existing.first()).checkedHome(app).parentFile!!).read()
                    }
                    null
                }
                onStep("R549_UPDATE_IDENTITY")
                val updateIdentity=R549UpdateTransaction.identity(app){job.ensureActive();control.checkpoint()}
                // Legacy unjournaled candidates retain their old admission path;
                // never invent an identity for an already prepared root.
                if(resume!=null && retryInterruptedExpo){
                    onStep("R560_INTERRUPTED_RECOVERY_IDENTITY")
                    R560InterruptedRecovery.rebindIfNeeded(app,resume,updateIdentity){job.ensureActive();control.checkpoint()}
                }
                val storageReceipt=resume?.let{R593StorageReceipt.read(it.checkedHome(app))}
                if(storageReceipt!=null){
                    val home=requireNotNull(resume).checkedHome(app)
                    R593StorageReceipt.requireScope(storageReceipt,home.name,updateIdentity.apk,existing,
                        R549MixedGeneration.read(home)!=null)
                }
                var updateRecord=resume?.let{R549UpdateTransaction.requireResume(it.checkedHome(app),updateIdentity)}
                if(resume==null){
                    R549UpdateTransaction.requireDistinctIdentity(existing.mapNotNull{
                        R549UpdateTransaction.read(reopen(app,it).checkedHome(app))
                    },updateIdentity)
                }
                // Check the persisted inputs before any network or owner reuse.
                val resumePlan=updateRecord?.let{
                    R549EngineInputPlan.requireCurrent(requireNotNull(resume).checkedHome(app),updateIdentity){
                        R549EngineInputPlan.capture(app,updateIdentity){job.ensureActive();control.checkpoint()}
                    }
                }
                // A complete identical journal is not enough: independently
                // check all owners again. No tool acquisition or new root
                // creation is needed when every existing owner is still ready.
                val resumedRoute=resume?.let{R549MixedGeneration.read(it.checkedHome(app))}
                val resumedRefs=if(resume!=null && resumedRoute!=null)
                    resume.verifyMixed(app,requireNotNull(resumePlan)){job.ensureActive();control.checkpoint()} else emptySet()
                require(resumedRefs==resumedRoute?.refs.orEmpty().map{it.owner}.toSet()){"R553_RESUME_ROUTE_SET_CHANGED"}
                if(resume!=null && updateRecord?.completed==order){
                    onStep("R549_VERIFY_EXISTING_COMPLETE")
                    for(id in order){
                        job.ensureActive();control.checkpoint()
                        val ready=if(id==OfflineModuleId.FAST_HTML || id==OfflineModuleId.WINDOWS_PORTABLE)
                            OfflineBuildPackManager.moduleReady(app,id)
                        // Exact referenced owners have already passed the
                        // current mixed-route gate under this mutation lease.
                        else if(id in resumedRefs)true
                        else IsolatedModuleInstallerV3.ready(app,id,migrationStage=resume)
                        require(ready){"R549_PREVIOUSLY_COMPLETED_OWNER_INVALID:"+id.name}
                        onStep("REUSE_VERIFIED_"+id.name)
                    }
                    R549UpdateTransaction.requireCompleteIdentity(requireNotNull(updateRecord),
                        R549UpdateTransaction.identity(app){job.ensureActive();control.checkpoint()})
                    require(R549UpdateTransaction.read(resume.checkedHome(app))==updateRecord)
                    require(R549EngineInputPlan.read(resume.checkedHome(app),updateIdentity)==resumePlan){"R549_ENGINE_INPUT_PLAN_CHANGED"}
                    require(R549MixedGeneration.read(resume.checkedHome(app))==resumedRoute){"R549_MIXED_ROUTE_CHANGED"}
                    onStep("R549_EXISTING_COMPLETE_NO_INSTALL")
                    return@use resume
                }
                // The host is an independently pinned shared prerequisite, not
                // a candidate guest root. Acquire it under explicit unified
                // consent before expensive guest installation. Never replace
                // an unverified existing final host (store enforces this).
                onStep("PREPARE_WINDOWS_PORTABLE")
                job.ensureActive();control.checkpoint()
                if(!OfflineBuildPackManager.moduleReady(app,OfflineModuleId.WINDOWS_PORTABLE)){
                    val operation=UUID.randomUUID().toString()
                    DownloadNetwork.configure(app)
                    DownloadNetwork.prepareJournal()
                    WindowsPortableHostStore.install(app,onBytes={event->
                        job.ensureActive();control.checkpoint()
                        onProgress(event.copy(operationId=operation,acquisitionPending=true))
                    },onProgress={message->
                        job.ensureActive();control.checkpoint()
                        onProgress(ModuleProgress(OfflineModuleId.WINDOWS_PORTABLE,operation,ModulePhase.INSTALLING,
                            detail=message,acquisitionPending=true))
                    })
                }
                job.ensureActive();control.checkpoint()
                require(OfflineBuildPackManager.moduleReady(app,OfflineModuleId.WINDOWS_PORTABLE)){
                    "R549_WINDOWS_PORTABLE_NOT_READY"
                }
                onStep("R545_NDK30_SIGNED_PREFLIGHT")
                R545Ndk30Install.authorize(app)
                onStep("R545_EXPO_DEBUG_ASSET_PREFLIGHT")
                R545ExpoCandidateInputs.preflight(app){job.ensureActive();control.checkpoint()}
                onStep("R545_ARCHIVE_CAS")
                val compact=R70SharedArchives.migrateInstalled(app,canceled={job.ensureActive();control.checkpoint()})
                onProgress(ModuleProgress(OfflineModuleId.LINUX_RUNTIME,java.util.UUID.randomUUID().toString(),ModulePhase.PREPARING,
                    detail="R545 reviewed archive CAS moved="+compact.moved+" redundant="+compact.redundant+" logicalBytes="+compact.logicalRemoved))
                onStep("SIGNED_APT")
                R540ArchivePrefetch.prepareSignedApt(app,control,onProgress)
                onStep("R545_NDK30_SIGNED_OBJECTS")
                R545Ndk30Install.prefetch(app,control,onProgress)
                onStep("STATIC_TOOL_PINS")
                R540ArchivePrefetch.prepareAdditionalPins(app,control,onProgress)
                onStep("ROOTFS_PYO3")
                R540ArchivePrefetch.prepareRootfsAndPyo3(app,control,onProgress)
                job.ensureActive();control.checkpoint()
                onStep("STAGE_CREATE")
                require(existingStageIds(app)==existing){"R540_STAGE_CHOICE_CHANGED"}
                if(resume==null){
                    if(storageMigration)R557StorageMigration.requireExtraSlot(app,existing)
                    else requireFreshStageBudget(app,existing)
                }
                require(R549UpdateTransaction.identity(app){job.ensureActive();control.checkpoint()}==updateIdentity){
                    "R549_UPDATE_INPUTS_CHANGED_PRESERVE_STAGE"
                }
                val migrationBefore=if(storageMigration)requireNotNull(R553StorageOptimization.appSize(app)){
                    "R593_STORAGE_STATS_UNAVAILABLE"
                }.total else null
                val candidate=resume ?: create(app)
                val candidateHome=candidate.checkedHome(app)
                val migrationReceipt=if(storageMigration){
                    val receipt=R593StorageReceipt.Record(candidateHome.name,updateIdentity.apk,existing,requireNotNull(migrationBefore))
                    R593StorageReceipt.publish(candidateHome,receipt)
                    receipt
                }else storageReceipt
                if(migrationReceipt!=null)R593StorageReceipt.requireScope(migrationReceipt,candidateHome.name,
                    updateIdentity.apk,existingStageIds(app),R549MixedGeneration.read(candidateHome)!=null)
                var expectedPlan=resumePlan
                var referencedOwners=resumedRefs
                if(resume==null){
                    // A static pin comparison is informative only. The existing
                    // acquisition paths still verify each object before reuse.
                    val previous=existing.singleOrNull()?.takeUnless{storageMigration}?.let{
                        R549UpdateTransaction.read(reopen(app,it).checkedHome(app))
                    }
                    if(previous!=null){
                        val delta=R549UpdateTransaction.delta(previous.identity,updateIdentity)
                        onProgress(ModuleProgress(OfflineModuleId.LINUX_RUNTIME,UUID.randomUUID().toString(),ModulePhase.PREPARING,
                            detail="R549 static delta retained="+delta.retained+" added="+delta.added+
                                " removedProtected="+delta.removed+" addedKnownBytes="+delta.addedKnownBytes+" addedUnknown="+delta.addedUnknown))
                    }
                    val plan=R549EngineInputPlan.capture(app,updateIdentity){job.ensureActive();control.checkpoint()}
                    val donor=previous?.let{reopen(app,it.stage)}
                    val baseline=previous?.let{R549EngineInputPlan.read(requireNotNull(donor).checkedHome(app),it.identity)}
                    val audit=R549DonorAudit.inspect(previous,baseline,plan,
                        check={job.ensureActive();control.checkpoint()},
                        guestReady={owner->IsolatedModuleInstallerV3.ready(app,owner,migrationStage=requireNotNull(donor))},
                        sharedReady={owner->OfflineBuildPackManager.moduleReady(app,owner)})
                    if(previous!=null){
                        val donorHome=requireNotNull(donor).checkedHome(app)
                        require(R549UpdateTransaction.read(donorHome)==previous){"R549_DONOR_JOURNAL_CHANGED"}
                        require(R549EngineInputPlan.read(donorHome,previous.identity)==baseline){"R549_DONOR_PLAN_CHANGED"}
                    }
                    val donorHome=donor?.checkedHome(app)
                    val donorReport=donorHome?.let{R549ReferenceResolver.readReport(it)}
                    val donorEvidence=donorHome?.let{R552DonorBaseline.read(it,previous,baseline,donorReport)}
                    val donorLedger=donorEvidence?.ledger
                    val resolved=R549ReferenceResolver.resolve(previous,baseline,donorLedger,donorReport,plan,audit,
                        check={job.ensureActive();control.checkpoint()},
                        partialHtmlOnly=donorEvidence?.partialHtmlOnly==true,
                        currentSeal={owner->requireNotNull(donor).stableDigest(app,owner){job.ensureActive();control.checkpoint()}})
                    if(donorHome!=null){
                        require(R549UpdateTransaction.read(donorHome)==previous){"R549_DONOR_JOURNAL_CHANGED"}
                        require(R549EngineInputPlan.read(donorHome,requireNotNull(previous).identity)==baseline){"R549_DONOR_PLAN_CHANGED"}
                        require(R549ReferenceResolver.readReport(donorHome)==donorReport){"R549_DONOR_REPORT_CHANGED"}
                        require(R552DonorBaseline.read(donorHome,previous,baseline,donorReport)==donorEvidence){"R549_DONOR_REFERENCES_CHANGED"}
                    }
                    val probed=if(previous!=null && donorHome!=null && donorLedger!=null && donorReport!=null &&
                        previous.identity.apk!=plan.apk && R549DonorProbe.targets(resolved).isNotEmpty()){
                        val binding=R549DonorProbeReceipt.binding(previous,donorLedger,donorReport,plan,resolved)
                        R549DonorProbeReceipt.review(donorHome,binding)
                    }else emptySet()
                    for(row in resolved){
                        onProgress(ModuleProgress(row.owner,UUID.randomUUID().toString(),ModulePhase.PREPARING,
                            detail="R549 reference resolution="+row.status.name+
                                " CURRENT_APK_PROBE="+(if(row.owner in probed)"PASS" else "NOT_VERIFIED")+
                                " ROOT_REUSE=NOT_AUTHORIZED"))
                    }
                    updateRecord=R549UpdateTransaction.begin(candidateHome,updateIdentity)
                    R549EngineInputPlan.record(candidateHome,updateIdentity,plan)
                    expectedPlan=plan
                    require(!storageMigration || probed.isEmpty()){"R557_OLD_ROOT_REUSE_FORBIDDEN"}
                    if(probed.isNotEmpty()){
                        val route=R549MixedGeneration.expected(candidateHome.name,plan,requireNotNull(donorLedger),probed)
                        R549MixedGeneration.record(candidateHome,route)
                        referencedOwners=candidate.verifyMixed(app,plan){job.ensureActive();control.checkpoint()}
                    }
                }else if(updateRecord!=null){
                    require(R549EngineInputPlan.read(candidateHome,updateIdentity)==expectedPlan){"R549_ENGINE_INPUT_PLAN_CHANGED"}
                }
                fun recordReady(id:OfflineModuleId){
                    updateRecord=updateRecord?.let{R549UpdateTransaction.completeOwner(candidateHome,it,id)}
                }
                for(id in order) {
                    onStep("INSTALL_"+id.name)
                    job.ensureActive();control.checkpoint()
                    if(id==OfflineModuleId.FAST_HTML || id==OfflineModuleId.WINDOWS_PORTABLE) {
                        // Bundled HTML and the now preflighted pinned host; no latest-version claim.
                        require(OfflineBuildPackManager.moduleReady(app,id)){"R540_EXISTING_BUNDLED_OR_HOST_NOT_READY_"+id.name}
                    } else {
                        if(id in referencedOwners){
                            // The mixed route was freshly verified when it
                            // was admitted. Final mixed verification below
                            // still runs after the remaining installations.
                            val route=requireNotNull(R549MixedGeneration.read(candidateHome))
                            require(route.refs.map{it.owner}.toSet()==referencedOwners){"R553_PREPARATION_ROUTE_SET_CHANGED"}
                            require(route.refs.single{it.owner==id}.stage==route.donor)
                            recordReady(id)
                            onStep("R549_REFERENCE_SKIP_"+id.name)
                            onProgress(ModuleProgress(id,UUID.randomUUID().toString(),ModulePhase.PREPARING,
                                detail="R549 OWNER_INSTALL_SKIPPED ORIGINAL_GENERATION=VERIFIED DIAGNOSTIC_ONLY"))
                            continue
                        }
                        // Existing complete owners are already fully seal-verified by ready().
                        // No install, copy, or repeated compilation on a resumed stage.
                        if(resume!=null && IsolatedModuleInstallerV3.ready(app,id,migrationStage=candidate)){
                            recordReady(id)
                            onStep("REUSE_VERIFIED_"+id.name)
                            continue
                        }
                        require(updateRecord?.completed?.contains(id)!=true){"R549_PREVIOUSLY_COMPLETED_OWNER_INVALID"}
                        if(retryInterruptedExpo && id==OfflineModuleId.EXPO_REACT_NATIVE){
                            onStep("R545_EXPO_PRESERVE_INTERRUPTED")
                            onProgress(ModuleProgress(id,UUID.randomUUID().toString(),ModulePhase.PREPARING,detail="Expo aday kaydı kontrol ediliyor; etkin ortam değişmeyecek."))
                            R545ExpoRetry.preserveInterrupted(app,candidate){job.ensureActive();control.checkpoint()}
                            onStep("INSTALL_"+id.name)
                        }else if(retryInterruptedExpo && IsolatedModuleInstallerV3.hasProtectedCandidate(app,id,candidate)){
                            onStep("R560_PRESERVE_INTERRUPTED_"+id.name)
                            R560InterruptedRecovery.preserve(app,candidate,id){job.ensureActive();control.checkpoint()}
                            onStep("INSTALL_"+id.name)
                        }
                        IsolatedModuleInstallerV3.installSelected(app,id,sdkConsent,control,
                            migrationStage=candidate,onProgress=onProgress)
                        require(IsolatedModuleInstallerV3.ready(app,id,migrationStage=candidate)){"R540_CANDIDATE_NOT_READY_"+id.name}
                    }
                    recordReady(id)
                }
                require(updateRecord==null || updateRecord?.completed==order){"R549_UPDATE_INCOMPLETE"}
                if(updateRecord!=null){
                    R549UpdateTransaction.requireCompleteIdentity(requireNotNull(updateRecord),
                        R549UpdateTransaction.identity(app){job.ensureActive();control.checkpoint()})
                    require(R549UpdateTransaction.read(candidateHome)==updateRecord)
                    require(R549EngineInputPlan.read(candidateHome,updateIdentity)==expectedPlan){"R549_ENGINE_INPUT_PLAN_CHANGED"}
                }
                if(referencedOwners.isNotEmpty())require(candidate.verifyMixed(app,requireNotNull(expectedPlan)){
                    job.ensureActive();control.checkpoint()
                }==referencedOwners){"R549_MIXED_ROUTE_CHANGED"}
                if(migrationReceipt!=null){
                    require(R593StorageReceipt.read(candidateHome)==migrationReceipt)
                    R593StorageReceipt.requireScope(migrationReceipt,candidateHome.name,updateIdentity.apk,
                        existingStageIds(app),R549MixedGeneration.read(candidateHome)!=null)
                    onStep("R593_CLEAN_STORAGE_SCOPE_VERIFIED")
                }
                onStep("R549_PREPARATION_JOURNAL_COMPLETE")
                candidate // not ACTIVE, not a full offline acceptance result
            }
        }
    }
}
