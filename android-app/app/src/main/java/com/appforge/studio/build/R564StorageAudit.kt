package com.appforge.studio.build

import android.content.Context
import android.content.pm.PackageManager
import com.appforge.studio.BuildConfig
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest

/** Read-only migration gate for the exact accepted R563 device baseline.
 * Historical evidence must never enter current-APK selection, resume or dispatch.
 * No root rewrite, archive deletion, quarantine retirement or activation. */
internal object R564StorageAudit {
    const val STAGE="stage-e9181d7e-3715-4fd7-ada9-f8804373441f"
    const val APK="9a9a99f12b3e8f2c34cc9d290bc879ae0c0c0fc83431e783d5fb4fd736eede05"
    const val REPORT="51c489bc8125053ba44757c8a60fc0c3c7843918de8f7ca45b604886100187d1"
    const val EXPORT="R541-stage-e9181d7e-3715-4fd7-ada9-f8804373441f-90773154-1a76-4e66-b3f3-5d4d86ab1ff7.zip"
    const val EXPORT_SHA="8d28c6426bc17d1508c8c8b66e591e7a6bce28359e213e4b364a62b28e57e3c0"
    const val EXPORT_BYTES=487163559L
    private const val SIGNER="f04693e62080489f41554ff357bab0789bf87b864aa8c5a9927279667de9d91b"
    private val nf=LinkOption.NOFOLLOW_LINKS

    internal fun requireBaseline(old:R549UpdateTransaction.Record,current:R549UpdateTransaction.Identity){
        require(old.stage==STAGE && old.identity.apk==APK &&
            old.completed==R548EngineSpec.installOrder &&
            current.copy(apk=APK)==old.identity){"R564_HISTORICAL_INPUTS_CHANGED"}
    }

    internal fun requireHistoricalEnginePlan(prior:R549EngineInputPlan.Plan,observed:R549EngineInputPlan.Plan){
        val changed=R549EngineInputPlan.compare(prior,observed).filterValues{
            it==R549EngineInputPlan.Difference.OBSERVED_INPUT_CHANGED
        }.keys
        require(prior==observed){
            "R601_HISTORICAL_ENGINE_INPUTS_CHANGED OWNERS="+changed.joinToString(","){it.name}+
                " POLICY="+R549EngineInputPlan.R563_STORAGE_POLICY
        }
    }

    internal fun historical(context:Context,id:String,check:()->Unit,progress:(String)->Unit):String=
        BuildModuleUsage.mutationLease().use{historicalUnderMutation(context,id,check,progress)}

    /** Caller holds the application-wide mutation lease. The family lease is
     * acquired here; the result is observation only, not a transaction rebind. */
    @Suppress("DEPRECATION")
    internal fun historicalUnderMutation(context:Context,id:String,check:()->Unit,progress:(String)->Unit,
        ownedWebScratch:File?=null,onVerified:(Map<String,String>,String)->Unit={_,_->}):String{
        require(id==STAGE){"R564_EXACT_ACCEPTED_STAGE_REQUIRED"}
        val app=context.applicationContext
        R549ScratchLifecycle.requireNoDiagnosticScratch(app,ownedWebScratch)
            val stage=R540MigrationStage.reopen(app,id)
            val home=stage.checkedHome(app)
            val family=requireNotNull(home.parentFile)
            return RuntimeMutationLock.acquire(family).use{
                val stages=R540MigrationStage.existingStageIds(app)
                val active=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                val old=requireNotNull(R549UpdateTransaction.read(home))
                val current=R549UpdateTransaction.identity(app,check)
                requireBaseline(old,current)
                val signing=requireNotNull(app.packageManager.getPackageInfo(app.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES).signingInfo)
                require(R525Digest.hex(MessageDigest.getInstance("SHA-256")
                    .digest(signing.apkContentsSigners.single().toByteArray()))==SIGNER){"R564_ORIGINAL_SIGNER_REQUIRED"}
                require(R549MixedGeneration.read(home)==null){"R564_BASELINE_MUST_BE_LOCAL"}
                val prior=requireNotNull(R549EngineInputPlan.read(home,old.identity))
                // Reproduce the exact historical preparation policy. The
                // unchanged runtime pins, original identity, ledger, root seals,
                // signer, report and 15-output export still require exact matches.
                requireHistoricalEnginePlan(prior,
                    R549EngineInputPlan.captureHistoricalR563(app,current,check).copy(apk=APK))
                val report=requireNotNull(R549ReferenceResolver.readReport(home))
                require(R525Digest.hex(MessageDigest.getInstance("SHA-256")
                    .digest(report.toByteArray(Charsets.UTF_8)))==REPORT){"R564_HISTORICAL_REPORT_MISMATCH"}
                val inputs=linkedMapOf<String,String>()
                for(spec in R548EngineSpec.all){
                    check();progress("HISTORICAL_"+spec.id.name)
                    when(spec.boundary){
                        R548EngineSpec.Boundary.BUNDLED->{
                            TemplateIntegrity.requireBundled(app,setOf("html-apk-template.apk","html-aab-template.aab"))
                            inputs["HTML_APK"]=TemplateIntegrity.expected(app,"html-apk-template.apk")
                            inputs["HTML_AAB"]=TemplateIntegrity.expected(app,"html-aab-template.aab")
                        }
                        R548EngineSpec.Boundary.VERIFIED_WINDOWS_HOST->
                            inputs["WINDOWS_HOST"]=VerifiedModuleDownload.sha(WindowsPortableHostStore.requireVerifiedHost(app))
                        R548EngineSpec.Boundary.SEALED_GUEST->{
                            require(IsolatedModuleInstallerV3.ready(app,spec.id,migrationStage=stage))
                            inputs["ROOT_"+spec.id.name]=stage.stableInventory(app,spec.id,check).digest
                        }
                    }
                }
                inputs["STUDIO_APK"]=APK
                R540BuildEvidenceBinding.requireMatchingDiagnostic(report,id,inputs)
                require(report.lineSequence().filter{it.startsWith("R541_INTEGRATION_BUILD=")}.toList()==
                    listOf("R541_INTEGRATION_BUILD=PASS"))
                require(R549GenerationReferences.read(home)==R549GenerationReferences.expected(old,prior,inputs))
                progress("HISTORICAL_EXPORT")
                val dir=File(RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir),"r541-artifact-exports")
                val archive=File(dir,EXPORT)
                RecoveryPathAnchor.check(dir);RecoveryPathAnchor.check(archive)
                require(Files.isRegularFile(archive.toPath(),nf) && archive.length()==EXPORT_BYTES)
                R541ArtifactExport.verifyPrepared(archive,R559AcceptanceCheckpoint.artifactProof(report),report,check)
                require(R525Digest.FileHasher().sha(archive,check)==EXPORT_SHA)
                check()
                require(R549UpdateTransaction.read(home)==old && R549EngineInputPlan.read(home,old.identity)==prior &&
                    R549MixedGeneration.read(home)==null && R549ReferenceResolver.readReport(home)==report &&
                    R549GenerationReferences.read(home)==R549GenerationReferences.expected(old,prior,inputs) &&
                    R540MigrationStage.existingStageIds(app)==stages &&
                    R540SelectionStore(family).read()==active && R540SelectionStore(family,rehearsal=true).read()==rehearsal &&
                    R549UpdateTransaction.identity(app,check)==current)
                R549ScratchLifecycle.requireNoDiagnosticScratch(app,ownedWebScratch)
                onVerified(inputs.toMap(),current.apk)
                buildString{
                    appendLine("R564_HISTORICAL_R563_BASELINE=PASS")
                    appendLine("R601_HISTORICAL_STORAGE_POLICY="+R549EngineInputPlan.R563_STORAGE_POLICY)
                    appendLine("R601_CURRENT_STORAGE_POLICY="+R557StorageMigration.POLICY)
                    appendLine("R601_HISTORICAL_ENGINE_INPUTS=EXACT_MATCH")
                    appendLine("R564_STAGE="+id)
                    appendLine("R564_HISTORICAL_APK_SHA256="+APK)
                    appendLine("R564_CURRENT_APK_SHA256="+current.apk)
                    appendLine("R564_HISTORICAL_REPORT_SHA256="+REPORT)
                    appendLine("R564_HISTORICAL_EXPORT_SHA256="+EXPORT_SHA)
                    appendLine("R564_HISTORICAL_MATRIX=10/10")
                    appendLine("R564_HISTORICAL_EXPORT=15/15")
                    appendLine("R564_CURRENT_APK_ACCEPTANCE=NOT_RUN")
                    appendLine("R564_OPERATOR_RUNTIME_OBSERVATION=SEPARATE")
                }
            }
    }

    /** Sequential read-only snapshots; not a deletion transaction or an
     * atomic combined census. Every component acquires its own existing lease. */
    internal fun run(context:Context,id:String,check:()->Unit={},progress:(String)->Unit={}):String{
        require(BuildConfig.DEBUG)
        val baseline=historical(context,id,check,progress)
        check();progress("FOOTPRINT")
        val footprint=R553StorageFootprint.run(context,check){progress("FOOTPRINT_"+it)}
        check();progress("RETIREMENT")
        val retirement=R558RetirementReview.run(context,id,check,progress)
        check();progress("QUARANTINE_OWNERSHIP")
        val quarantine=R565QuarantineReview.run(context,check)
        check();progress("SHARED_CONTENT")
        val shared=R555SharedEnginePlan.run(context,check,progress)
        return buildString{
            appendLine("R564_STORAGE_AUDIT=COMPLETE")
            appendLine("R564_SNAPSHOT_SCOPE=SEQUENTIAL_READ_ONLY")
            appendLine("R564_NORMAL_BASELINE_BYTES=33000000000 SOURCE=OPERATOR_ESTIMATE")
            appendLine("R564_STORAGE_TARGET_BYTES="+R553StorageOptimization.TARGET)
            append(baseline);appendLine();append(footprint);appendLine();append(retirement);appendLine();append(quarantine);appendLine();append(shared);appendLine()
            appendLine("R564_RETIREMENT_AUTHORIZED=NO")
            appendLine("R564_ROOT_REUSE_AUTHORIZED=NO")
            appendLine("R564_STORAGE_SAVINGS=NOT_MEASURED")
            appendLine("DELETE=NO")
            appendLine("PRODUCTION_ACTIVATION=NO")
        }
    }
}
