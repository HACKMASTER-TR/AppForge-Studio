package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Read-only final measurement and build/export binding. This is not
 * physical execution, retirement consent or production authorization. */
internal object R559AcceptanceCheckpoint {
    private val sha="[a-f0-9]{64}"
    internal fun artifactProof(report:String):Map<String,Pair<Long,String>>{
        val rows=report.lineSequence().toList()
        val proof=linkedMapOf<String,Pair<Long,String>>()
        for(spec in R548EngineSpec.all){
            val owner=spec.id.name
            val row=rows.single{it.startsWith(owner+" PROJECT=")}
            require(row.startsWith(owner+" PROJECT=PASS "))
            for(name in spec.matrixOutputs){
                val pattern=if(name=="r539-output.aab")
                    Regex("(?:^| )AAB_BYTES=([1-9][0-9]*) AAB_SHA256=($sha)(?= |$)")
                else Regex("(?:^| )ARTIFACT="+Regex.escape(name)+" BYTES=([1-9][0-9]*) SHA256=($sha)(?= |$)")
                val match=pattern.findAll(row).single()
                proof[owner+"/"+name]=match.groupValues[1].toLong() to match.groupValues[2]
            }
            for(name in spec.integrationOutputs){
                val path=owner+"/"+name
                val prefix="R541_INTEGRATION_ARTIFACT="+path+" "
                val value=rows.single{it.startsWith(prefix)}.removePrefix(prefix)
                val match=requireNotNull(Regex("BYTES=([1-9][0-9]*) SHA256=($sha)").matchEntire(value))
                proof[path]=match.groupValues[1].toLong() to match.groupValues[2]
            }
        }
        require(proof.keys==R548EngineSpec.exportPaths)
        require(proof.values.all{it.first in 1..1024L*1024*1024})
        require(proof.values.sumOf{it.first}<=4L*1024*1024*1024)
        return proof
    }
    internal fun targetStatus(before:Long?,after:Long?):String{
        if(before==null || after==null)return "UNKNOWN"
        require(before>=0 && after>=0)
        return if(before<=R553StorageOptimization.TARGET && after<=R553StorageOptimization.TARGET)"MET"
            else if(before>R553StorageOptimization.TARGET && after>R553StorageOptimization.TARGET)"NOT_MET"
            else "INCONSISTENT_REMEASURE"
    }
    internal fun run(context:Context,stageId:String,check:()->Unit={},progress:(String)->Unit={}):String{
        require(BuildConfig.DEBUG)
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            R549ScratchLifecycle.requireNoDiagnosticScratch(app)
            val stage=R540MigrationStage.reopen(app,stageId)
            val home=stage.checkedHome(app)
            val family=requireNotNull(home.parentFile)
            RuntimeMutationLock.acquire(family).use{
                val stages=R540MigrationStage.existingStageIds(app)
                val active=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                val before=R553StorageOptimization.appSize(app)
                val journal=requireNotNull(R549UpdateTransaction.read(home))
                require(journal.completed==R548EngineSpec.installOrder)
                progress("VERIFY_CURRENT_MATRIX")
                val reportSha=stage.reviewBuildEvidence(app,check)
                val report=requireNotNull(R549ReferenceResolver.readReport(home))
                require(R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(report.toByteArray(Charsets.UTF_8)))==reportSha)
                val storageReceipt=R593StorageReceipt.read(home)
                if(storageReceipt!=null){
                    R593StorageReceipt.requireScope(storageReceipt,stageId,journal.identity.apk,stages,
                        R549MixedGeneration.read(home)!=null)
                    R594StorageAcceptance.requireReceipt(report,storageReceipt)
                }
                val proof=artifactProof(report)
                val dir=File(RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir),"r541-artifact-exports")
                RecoveryPathAnchor.check(dir)
                require(Files.isDirectory(dir.toPath(),LinkOption.NOFOLLOW_LINKS)){"R559_EXPORT_REQUIRED"}
                val pattern=Regex("R541-"+Regex.escape(stageId)+"-[0-9a-f-]{36}[.]zip")
                val archive=dir.listFiles().orEmpty().filter{
                    pattern.matches(it.name) && Files.isRegularFile(it.toPath(),LinkOption.NOFOLLOW_LINKS)
                }.sortedWith(compareByDescending<File>{it.lastModified()}.thenByDescending{it.name}).firstOrNull()
                    ?:error("R559_FULL_EXPORT_REQUIRED")
                progress("VERIFY_15_OUTPUTS")
                R541ArtifactExport.verifyPrepared(archive,proof,report,check)
                val archiveSha=R525Digest.FileHasher().sha(archive,check)
                val storageRows=if(storageReceipt!=null){
                    progress("R594_VERIFY_PROJECTED_OBJECTS")
                    R594StorageAcceptance.census(app,home,check)
                }else emptyList()
                check()
                require(R593StorageReceipt.read(home)==storageReceipt)
                require(R549ReferenceResolver.readReport(home)==report &&
                    R549UpdateTransaction.read(home)==journal &&
                    R540MigrationStage.existingStageIds(app)==stages &&
                    R540SelectionStore(family).read()==active &&
                    R540SelectionStore(family,rehearsal=true).read()==rehearsal)
                R549ScratchLifecycle.requireNoDiagnosticScratch(app)
                val after=R553StorageOptimization.appSize(app)
                buildString{
                    appendLine("R559_ACCEPTANCE_CHECKPOINT=PASS")
                    appendLine("R559_STAGE="+stageId)
                    appendLine("R559_STUDIO_APK_SHA256="+journal.identity.apk)
                    appendLine("R559_BUILD_EVIDENCE_SHA256="+reportSha)
                    appendLine("R559_EXPORT_NAME="+archive.name)
                    appendLine("R559_EXPORT_SHA256="+archiveSha)
                    appendLine("R559_EXPORT_BYTES="+archive.length())
                    appendLine("R559_MATRIX=10/10")
                    appendLine("R559_EXPORT_INTEGRITY=15/15")
                    appendLine("R559_APP_TOTAL_BEFORE="+(before?.total?:"UNKNOWN"))
                    appendLine("R559_APP_TOTAL_AFTER="+(after?.total?:"UNKNOWN"))
                    appendLine("R559_TARGET_BYTES="+R553StorageOptimization.TARGET)
                    appendLine("R559_STORAGE_TARGET="+targetStatus(before?.total,after?.total))
                    appendLine("R559_RETAINED_STAGES="+stages.size)
                    if(storageReceipt!=null){
                        appendLine("R594_STORAGE_CANDIDATE_BUILD_EXPORT=PASS")
                        appendLine("R594_STORAGE_RECEIPT_SHA256="+R593StorageReceipt.digest(storageReceipt))
                        appendLine("R594_PRE_MIGRATION_APP_TOTAL="+storageReceipt.beforeBytes)
                        storageRows.forEach{appendLine(it)}
                        appendLine("R594_FINAL_SINGLE_STAGE_STORAGE_ACCEPTANCE=NOT_RUN")
                    }
                    appendLine("R559_ANDROID_RUNTIME=NOT_VERIFIED")
                    appendLine("R559_WINDOWS_RUNTIME=NOT_VERIFIED")
                    appendLine("R559_RETIREMENT_AUTHORIZED=NO")
                    appendLine("DELETE=NO")
                    appendLine("PRODUCTION_ACTIVATION=NO")
                }
            }
        }
    }
}
