package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/** Exact R563 device migration topology. Review and release the historical
 * rehearsal pointer only after the current APK's independent 15-output proof.
 * No root, stage, object or user data is deleted by this operation. */
internal object R573RetirementPlan {
    internal const val DONOR="stage-edca52b3-5ec5-4584-afb5-acccc75f4307"
    internal const val LEAF="stage-dce7cd5e-dff6-49f6-8793-b00a2c7e5133"
    private const val RECEIPT="r573-rehearsal-release-v1.txt"
    private val hash=Regex("[a-f0-9]{64}")
    private val nf=LinkOption.NOFOLLOW_LINKS
    internal fun order(stages:List<String>,routes:Map<String,String>,production:R540SelectionStore.State,
        rehearsal:R540SelectionStore.State):List<String>{
        require(stages.size==3 && stages.toSet()==setOf(R564StorageAudit.STAGE,DONOR,LEAF)){"R573_STAGE_SET_CHANGED"}
        require(routes==mapOf(LEAF to DONOR)){"R573_ROUTE_TOPOLOGY_CHANGED"}
        require(production.current==null && production.previous==null){"R573_PRODUCTION_PROTECTED"}
        require(rehearsal.current==null && (rehearsal.previous==null || rehearsal.previous.stage==LEAF)){"R573_REHEARSAL_PROTECTED"}
        return listOf(LEAF,DONOR)
    }
    internal fun receiptText(old:R540SelectionStore.State,proof:R573CurrentAcceptance.Proof):String{
        val prior=requireNotNull(old.previous)
        require(old.current==null && old.revision>0 && prior.stage==LEAF &&
            listOf(prior.proofSha256,proof.apk,proof.sha,proof.reportSha).all{hash.matches(it)})
        require(proof.apk!=R564StorageAudit.APK &&
            proof.name.matches(Regex("R541-"+Regex.escape(R564StorageAudit.STAGE)+"-[a-f0-9-]{36}[.]zip")))
        return listOf("R573_REHEARSAL_RELEASE_V1",old.revision.toString(),prior.stage,prior.proofSha256,
            proof.apk,proof.name,proof.sha,proof.reportSha,"PRODUCTION_ACTIVATION=NO").joinToString("\n",postfix="\n")
    }
    private fun archive(family:File,old:R540SelectionStore.State,proof:R573CurrentAcceptance.Proof){
        val target=File(family,RECEIPT)
        RecoveryPathAnchor.check(target)
        val bytes=receiptText(old,proof).toByteArray(Charsets.UTF_8)
        if(Files.exists(target.toPath(),nf)){
            require(Files.isRegularFile(target.toPath(),nf) && target.length()==bytes.size.toLong() &&
                target.readBytes().contentEquals(bytes)){"R573_RELEASE_RECEIPT_CHANGED"}
            return
        }
        val temp=Files.createTempFile(family.toPath(),".r573-rehearsal-",".part").toFile()
        try{
            FileOutputStream(temp).use{it.write(bytes);it.fd.sync()}
            require(!Files.exists(target.toPath(),nf))
            Files.move(temp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(family,true)
            require(target.readBytes().contentEquals(bytes))
        }finally{Files.deleteIfExists(temp.toPath())}
    }
    internal fun run(context:Context,release:Boolean,approved:Boolean,check:()->Unit={},progress:(String)->Unit={}):String{
        require(BuildConfig.DEBUG && (!release || approved))
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            R549ScratchLifecycle.requireNoDiagnosticScratch(app)
            val proof=R573CurrentAcceptance.verifyUnderMutation(app,check,progress)
            val ids=R540MigrationStage.existingStageIds(app)
            val homes=ids.associateWith{R540MigrationStage.reopen(app,it).checkedHome(app)}
            val family=requireNotNull(homes.getValue(R564StorageAudit.STAGE).parentFile)
            RuntimeMutationLock.acquire(family).use{lease->
                val prod=R540SelectionStore(family)
                val trial=R540SelectionStore(family,rehearsal=true)
                val production=prod.read()
                val rehearsal=trial.read()
                val journals=homes.mapValues{requireNotNull(R549UpdateTransaction.read(it.value))}
                require(journals.values.all{it.completed==R548EngineSpec.installOrder})
                val routes=homes.mapValues{R549MixedGeneration.read(it.value)}
                val retirementOrder=order(ids,routes.mapNotNull{(id,r)->r?.let{id to it.donor}}.toMap(),production,rehearsal)
                val route=requireNotNull(routes.getValue(LEAF))
                val j=journals.getValue(LEAF)
                require(route.apk==j.identity.apk && route.release==j.identity.manifest &&
                    route.signature==j.identity.signature && route.sequence==j.identity.sequence)
                // Validate that the historical rehearsal pointer still names
                // its original report. This is a metadata proof, not new execution.
                val oldReport=requireNotNull(R549ReferenceResolver.readReport(homes.getValue(LEAF)))
                val oldSha=R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256").digest(oldReport.toByteArray(Charsets.UTF_8)))
                rehearsal.previous?.let{require(it.proofSha256==oldSha){"R573_REHEARSAL_PROOF_CHANGED"}}
                fun unchanged(expected:R540SelectionStore.State){
                    check()
                    require(R540MigrationStage.existingStageIds(app)==ids && prod.read()==production && trial.read()==expected &&
                        homes.all{(id,h)->R549UpdateTransaction.read(h)==journals[id] &&
                            R549MixedGeneration.read(h)==routes[id]} &&
                        R549ReferenceResolver.readReport(homes.getValue(LEAF))==oldReport)
                    require(R549UpdateTransaction.identity(app,check).apk==proof.apk)
                    R549ScratchLifecycle.requireNoDiagnosticScratch(app)
                }
                val sizes=retirementOrder.associateWith{id->
                    progress("R573_MEASURE_"+id)
                    R69StorageInventory.scan(homes.getValue(id),canceled=check,hashDuplicates=false).also{
                        require(!it.incomplete && it.skipped==0L)
                    }.logicalBytes
                }
                unchanged(rehearsal)
                val next=if(release){
                    requireNotNull(rehearsal.previous){"R573_NO_REHEARSAL_REFERENCE"}
                    progress("R573_ARCHIVE_REHEARSAL")
                    trial.releaseRehearsalPrevious(rehearsal,true,lease){
                        unchanged(rehearsal);archive(family,rehearsal,proof)
                    }
                }else rehearsal
                unchanged(next)
                buildString{
                    appendLine("R573_RETIREMENT_PLAN=PASS")
                    appendLine("R573_CURRENT_APK="+proof.apk)
                    appendLine("R573_CURRENT_MATRIX=10/10")
                    appendLine("R573_CURRENT_EXPORT=15/15")
                    appendLine("R573_CURRENT_EXPORT_SHA256="+proof.sha)
                    appendLine("R573_CURRENT_RUNTIME=NOT_VERIFIED")
                    appendLine("R573_REHEARSAL_REFERENCE="+(if(next.previous==null)"RELEASED_OR_ABSENT" else "PROTECTED"))
                    appendLine("R573_REHEARSAL_REVISION="+next.revision)
                    retirementOrder.forEachIndexed{i,id->
                        appendLine("R573_ORDER="+(i+1)+" "+id+" LOGICAL_BYTES="+sizes.getValue(id)+
                            " STATUS="+(if(i==0 && next.previous==null)"REVIEW_ELIGIBLE" else if(i==0)"REHEARSAL_PROTECTED" else "REFERENCED_UNTIL_LEAF_RETIRED"))
                    }
                    appendLine("R573_REVIEW_LOGICAL_BYTES="+sizes.values.sum())
                    appendLine("R573_PHYSICAL_SAVINGS=NOT_MEASURED")
                    appendLine("R573_STAGE_RETIREMENT_AUTHORIZED=NO")
                    appendLine("DELETE=NO")
                    appendLine("PRODUCTION_ACTIVATION=NO")
                }
            }
        }
    }
}
