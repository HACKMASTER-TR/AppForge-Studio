package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/** Reversible namespace retirement, NOT a deletion or a storage saving.
 * Keep both path-bound candidates intact. A persistent plan and atomic
 * same-filesystem renames permit recovery in either direction after process
 * death. Shared objects remain protected by the existing unknown-dir GC gate. */
internal object R574RetirementHolding {
    private const val HOLD=".r574-retirement-holding-v1"
    private const val PLAN="plan.txt"
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val sha=Regex("[0-9a-f]{64}")
    private val order=listOf(R573RetirementPlan.LEAF,R573RetirementPlan.DONOR)
    private val metadata=listOf("r549-update-transaction-v1.txt","r560-recovery-transaction-v1.txt",
        "r562-complete-recovery-transaction-v1.txt","r549-engine-inputs-v1.txt",
        "r549-generation-references-v1.txt","r549-mixed-generation-v1.txt","offline-build-evidence.txt")
    internal data class Plan(val apk:String,val export:String,val revision:Long,val fingerprints:Map<String,String>,val treeSeals:Map<String,String>,val relocatable:Boolean=false)
    internal fun encode(p:Plan):String{
        require(sha.matches(p.apk) && p.apk!=R564StorageAudit.APK && sha.matches(p.export) && p.revision>=0)
        require(p.fingerprints.keys==order.toSet() && p.fingerprints.values.all{sha.matches(it)} &&
            p.treeSeals.keys==order.toSet() && p.treeSeals.values.all{sha.matches(it)})
        return (listOf(if(p.relocatable)"R602_HOLD_V3" else "R575_HOLD_V2",p.apk,p.export,p.revision.toString())+
            order.map{it+" "+p.fingerprints.getValue(it)+" "+p.treeSeals.getValue(it)}).joinToString("\n",postfix="\n")
    }
    internal fun decode(text:String):Plan{
        val l=text.split('\n')
        require(l.size==7 && l.first() in setOf("R575_HOLD_V2","R602_HOLD_V3") && l.last().isEmpty())
        val rows=l.subList(4,6).map{it.split(' ').also{f->require(f.size==3)}}
        val p=Plan(l[1],l[2],l[3].toLong(),rows.associate{it[0] to it[1]},rows.associate{it[0] to it[2]},l.first()=="R602_HOLD_V3")
        require(encode(p)==text)
        return p
    }
    /** A valid interrupted operation has an exact prefix held. Restore in reverse. */
    internal fun remaining(held:Set<String>,restore:Boolean):List<String>{
        require(held==order.take(held.size).toSet()){"R574_HOLD_ORDER_INVALID"}
        return if(restore)order.take(held.size).asReversed() else order.drop(held.size)
    }
    internal fun holding(family:File)=File(family,HOLD).also{RecoveryPathAnchor.check(it)}
    internal fun requireNoHold(family:File){
        R603StorageRetirement.requireNoHold(family)
        require(!Files.exists(holding(family).toPath(),nf)){"R574_RESTORE_HELD_CANDIDATES_FIRST"}
    }
    private fun directory(f:File):Boolean{
        RecoveryPathAnchor.check(f)
        if(!Files.exists(f.toPath(),nf))return false
        require(Files.isDirectory(f.toPath(),nf)){"R574_NOT_DIRECTORY"}
        return true
    }
    private fun fingerprint(root:File,check:()->Unit):String{
        require(directory(root) && root.name in order)
        val rows=metadata.map{name->
            check()
            val file=File(root,name)
            RecoveryPathAnchor.check(file)
            val digest=if(!Files.exists(file.toPath(),nf))"ABSENT" else {
                require(Files.isRegularFile(file.toPath(),nf) && file.length() in 1..2L*1024*1024)
                R525Digest.FileHasher().sha(file,check)
            }
            name+" "+digest
        }
        require(rows.first().endsWith(" ABSENT").not()){"R574_JOURNAL_REQUIRED"}
        return R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256")
            .digest(rows.joinToString("\n",postfix="\n").toByteArray(Charsets.UTF_8)))
    }
    internal fun read(hold:File):Plan{
        val file=File(hold,PLAN);RecoveryPathAnchor.check(file)
        require(Files.isRegularFile(file.toPath(),nf) && file.length() in 1..4096)
        return decode(file.readText(Charsets.UTF_8))
    }
    private fun publish(hold:File,p:Plan){
        require(hold.listFiles()?.isEmpty()==true)
        val file=File(hold,PLAN)
        val temp=Files.createTempFile(hold.toPath(),".r574-plan-",".part").toFile()
        try{
            FileOutputStream(temp).use{it.write(encode(p).toByteArray(Charsets.UTF_8));it.fd.sync()}
            require(!Files.exists(file.toPath(),nf))
            Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(hold,true)
            require(read(hold)==p)
        }finally{Files.deleteIfExists(temp.toPath())}
    }
    internal fun observed(family:File,hold:File,p:Plan,check:()->Unit):Set<String>{
        require(directory(hold))
        require(hold.listFiles()?.all{it.name==PLAN || it.name in order}==true){"R574_UNKNOWN_HOLD_ENTRY"}
        require(read(hold)==p)
        val held=linkedSetOf<String>()
        for(id in order){
            val source=File(family,id);val dest=File(hold,id)
            val live=directory(source);val saved=directory(dest)
            require(live!=saved){"R574_STAGE_LOCATION_AMBIGUOUS"}
            require(fingerprint(if(live)source else dest,check)==p.fingerprints.getValue(id)){"R574_METADATA_CHANGED"}
            if(saved)held.add(id)
        }
        remaining(held,false)
        return held
    }
    /** Called under app mutation lease, outside the family lease. The
     * digest binds the exact detached plan, never a prior matrix. */
    internal fun detachedProof(app:Context,check:()->Unit):String?{
        val family=requireNotNull(R540MigrationStage.reopen(app,R564StorageAudit.STAGE).checkedHome(app).parentFile)
        return RuntimeMutationLock.acquire(family).use{
            val hold=holding(family)
            if(!directory(hold))return@use null
            require(!Files.exists(File(family,R576FinalRetirement.PROGRESS).toPath(),nf)){"R576_PARTIAL_RETIREMENT_PROTECTED"}
            val p=read(hold)
            val held=observed(family,hold,p,check)
            require(held==order.toSet() && R540MigrationStage.existingStageIds(app)==listOf(R564StorageAudit.STAGE)){"R576_FULL_DETACH_REQUIRED"}
            val prod=R540SelectionStore(family).read();val trial=R540SelectionStore(family,rehearsal=true).read()
            require(prod.current==null && prod.previous==null && trial.current==null && trial.previous==null && trial.revision==p.revision)
            planHash(p)
        }
    }
    internal fun planHash(p:Plan)=R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256").digest(encode(p).toByteArray(Charsets.UTF_8)))
    internal fun treeProof(p:Plan,root:File,check:()->Unit={}):R575TreeProof.Proof=
        if(p.relocatable)R575TreeProof.scanRelocatable(root,check) else R575TreeProof.scan(root,check)

    internal data class LegacyReceipt(val plan:Plan,val observed:Map<String,String>,val relocation:Map<String,String>)
    internal fun encodeLegacy(r:LegacyReceipt):String{
        require(!r.plan.relocatable && r.observed.keys==order.toSet() && r.relocation.keys==order.toSet())
        require(r.observed.values.all{sha.matches(it)} && r.relocation.values.all{sha.matches(it)})
        require(order.any{r.observed.getValue(it)!=r.plan.treeSeals.getValue(it)})
        return "R602_LEGACY_RESTORE_V1\n"+encode(r.plan)+order.joinToString("\n",postfix="\n"){
            it+" "+r.observed.getValue(it)+" "+r.relocation.getValue(it)
        }
    }
    internal fun decodeLegacy(raw:String):LegacyReceipt{
        val l=raw.split('\n')
        require(l.size==10 && l.first()=="R602_LEGACY_RESTORE_V1" && l.last().isEmpty())
        val p=decode(l.subList(1,7).joinToString("\n",postfix="\n"))
        val rows=l.subList(7,9).map{it.split(' ').also{row->require(row.size==3)}}
        return LegacyReceipt(p,rows.associate{it[0] to it[1]},rows.associate{it[0] to it[2]}).also{
            require(encodeLegacy(it)==raw)
        }
    }

    // An old V2 plan did not record the original root mtime. Its mismatch
    // cannot be certified away. Explicit restore only, preserving the old
    // plan and observed hashes in a durable receipt outside the holding area.
    // The receipt is NOT a deletion, reuse or old-content-equivalence proof.
    private fun legacyReceipt(app:Context,p:Plan,family:File,hold:File,held:Set<String>,
        check:()->Unit,progress:(String)->Unit):LegacyReceipt{
        val parent=RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir)
        val file=File(parent,"r602-legacy-restore-"+planHash(p)+".txt")
        RecoveryPathAnchor.check(file)
        fun readReceipt():LegacyReceipt{
            require(Files.isRegularFile(file.toPath(),nf) && file.length() in 1..8192)
            return decodeLegacy(file.readText(Charsets.UTF_8)).also{require(it.plan==p)}
        }
        if(Files.exists(file.toPath(),nf))return readReceipt()
        require(held.isNotEmpty())
        val observed=order.associateWith{id->
            progress("R602_LEGACY_HASH_"+id)
            R575TreeProof.scan(File(if(id in held)hold else family,id),check).sha
        }
        require(order.filter{observed.getValue(it)!=p.treeSeals.getValue(it)}.let{
            it.isNotEmpty() && held.containsAll(it)
        }){"R602_MISMATCH_NOT_LIMITED_TO_HELD_STAGES"}
        val relocation=order.associateWith{id->
            progress("R602_RELOCATION_HASH_"+id)
            R575TreeProof.scanRelocatable(File(if(id in held)hold else family,id),check).sha
        }
        val receipt=LegacyReceipt(p,observed,relocation)
        val tmp=Files.createTempFile(parent.toPath(),".r602-legacy-",".part").toFile()
        try{
            FileOutputStream(tmp).use{it.write(encodeLegacy(receipt).toByteArray(Charsets.UTF_8));it.fd.sync()}
            require(!Files.exists(file.toPath(),nf))
            Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(parent,true)
            require(readReceipt()==receipt)
        }finally{Files.deleteIfExists(tmp.toPath())}
        return receipt
    }

    internal fun run(context:Context,restore:Boolean,approved:Boolean,check:()->Unit={},progress:(String)->Unit={},
        recoverLegacy:Boolean=false):String{
        require(BuildConfig.DEBUG && approved && (!recoverLegacy || restore))
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            R549ScratchLifecycle.requireNoDiagnosticScratch(app)
            val proof=if(restore)null else R573CurrentAcceptance.verifyUnderMutation(app,check,progress)
            val keep=R540MigrationStage.reopen(app,R564StorageAudit.STAGE).checkedHome(app)
            val family=requireNotNull(keep.parentFile)
            RuntimeMutationLock.acquire(family).use familyLease@{
                val prod=R540SelectionStore(family)
                val trial=R540SelectionStore(family,rehearsal=true)
                val production=prod.read();val rehearsal=trial.read()
                require(production.current==null && production.previous==null &&
                    rehearsal.current==null && rehearsal.previous==null){"R574_RELEASE_REFERENCES_FIRST"}
                require(R549MixedGeneration.read(keep)==null)
                val hold=holding(family)
                val exists=directory(hold)
                val intent=File(family,R576FinalRetirement.INTENT).also{RecoveryPathAnchor.check(it)}
                require(!Files.exists(File(family,R576FinalRetirement.PROGRESS).toPath(),nf) &&
                    (restore || !Files.exists(intent.toPath(),nf))){"R576_RETIREMENT_IN_PROGRESS_OR_FINAL"}
                // Empty directory can be left by a crash before the plan publication.
                // No rename has occurred until a durable plan exists.
                if(restore && exists && hold.listFiles()?.isEmpty()==true){
                    require(R540MigrationStage.existingStageIds(app).toSet()==order.toSet()+keep.name)
                    Files.delete(hold.toPath());RuntimeFileClone.sync(family,true)
                    return@familyLease "R574_HOLD_RESTORE=EMPTY_CONTAINER_REMOVED\nDELETE=NO\nPRODUCTION_ACTIVATION=NO\n"
                }
                val p=if(exists)read(hold) else{
                    require(!restore){"R574_HOLD_NOT_FOUND"}
                    val current=requireNotNull(proof)
                    val ids=R540MigrationStage.existingStageIds(app)
                    val homes=ids.associateWith{R540MigrationStage.reopen(app,it).checkedHome(app)}
                    val routes=homes.mapValues{R549MixedGeneration.read(it.value)}
                    require(R573RetirementPlan.order(ids,routes.mapNotNull{(id,r)->r?.let{id to it.donor}}.toMap(),
                        production,rehearsal)==order)
                    val journals=homes.mapValues{requireNotNull(R549UpdateTransaction.read(it.value))}
                    require(journals.values.all{it.completed==R548EngineSpec.installOrder})
                    val r=requireNotNull(routes.getValue(R573RetirementPlan.LEAF))
                    val j=journals.getValue(R573RetirementPlan.LEAF)
                    require(r.apk==j.identity.apk && r.release==j.identity.manifest &&
                        r.signature==j.identity.signature && r.sequence==j.identity.sequence)
                    val next=Plan(current.apk,current.sha,rehearsal.revision,
                        order.associateWith{fingerprint(homes.getValue(it),check)},
                        order.associateWith{progress("R602_HASH_"+it);R575TreeProof.scanRelocatable(homes.getValue(it),check).sha},relocatable=true)
                    require(hold.mkdir());RuntimeFileClone.sync(family,true)
                    publish(hold,next);next
                }
                if(!restore){
                    val current=requireNotNull(proof)
                    require(p.apk==current.apk && p.export==current.sha){"R574_CURRENT_PROOF_CHANGED_RESTORE_FIRST"}
                    require(p.revision==rehearsal.revision)
                }
                fun validate():Set<String>{
                    check()
                    require(prod.read()==production && trial.read()==rehearsal &&
                        R549MixedGeneration.read(keep)==null)
                    val held=observed(family,hold,p,check)
                    require(R540MigrationStage.existingStageIds(app).toSet()==(order.toSet()-held)+keep.name)
                    R549ScratchLifecycle.requireNoDiagnosticScratch(app)
                    return held
                }
                var held=validate()
                if(recoverLegacy){
                    require(!p.relocatable && p.revision==rehearsal.revision && !Files.exists(intent.toPath(),nf)){
                        "R602_LEGACY_RESTORE_SCOPE"
                    }
                    val receipt=legacyReceipt(app,p,family,hold,held,check,progress)
                    for(id in order){
                        progress("R602_VERIFY_"+id)
                        require(R575TreeProof.scanRelocatable(File(if(id in held)hold else family,id),check).sha==
                            receipt.relocation.getValue(id)){"R602_RECOVERY_CONTENT_CHANGED"}
                    }
                    for(id in remaining(held,true)){
                        progress("R602_RESTORE_"+id)
                        val src=File(hold,id);val dst=File(family,id)
                        require(validate()==held && directory(src) && !directory(dst))
                        Files.move(src.toPath(),dst.toPath(),StandardCopyOption.ATOMIC_MOVE)
                        RuntimeFileClone.sync(hold,true);RuntimeFileClone.sync(family,true)
                        held=validate()
                        require(R575TreeProof.scanRelocatable(dst,check).sha==receipt.relocation.getValue(id)){
                            "R602_RECOVERY_CONTENT_CHANGED"
                        }
                    }
                    require(held.isEmpty() && validate().isEmpty() && hold.listFiles()?.map{it.name}==listOf(PLAN))
                    Files.delete(File(hold,PLAN).toPath());RuntimeFileClone.sync(hold,true)
                    Files.delete(hold.toPath());RuntimeFileClone.sync(family,true)
                    return@familyLease buildString{
                        appendLine("R602_LEGACY_RESTORE=PASS")
                        appendLine("R602_OLD_PLAN_SHA256="+planHash(p))
                        order.forEach{id->appendLine("R602_STAGE="+id+" OLD="+p.treeSeals.getValue(id)+
                            " OBSERVED="+receipt.observed.getValue(id)+" RELOCATION="+receipt.relocation.getValue(id))}
                        appendLine("R602_LEGACY_EQUIVALENCE=NOT_ESTABLISHED")
                        appendLine("R602_RESTORE_SNAPSHOT_CONTENT=PASS")
                        appendLine("R602_LIVE_STAGES=3")
                        appendLine("R602_FRESH_R567_REQUIRED=YES")
                        appendLine("R602_PERMANENT_RETIREMENT_AUTHORIZED=NO")
                        appendLine("DELETE=NO")
                        appendLine("PRODUCTION_ACTIVATION=NO")
                    }
                }
                // Verify every tree before making any additional move, including
                // an already held prefix from a prior interrupted attempt.
                for(id in order){
                    progress("R575_VERIFY_"+id)
                    val root=File(if(id in held)hold else family,id)
                    require(treeProof(p,root,check).sha==p.treeSeals.getValue(id)){"R575_HELD_CONTENT_CHANGED STAGE="+id+" LOCATION="+(if(id in held)"HELD" else "LIVE")}
                }
                // A preview alone is not a destructive journal. Explicit
                // restoration invalidates the preview only after full proof.
                if(restore && Files.exists(intent.toPath(),nf)){
                    require(Files.isRegularFile(intent.toPath(),nf) && intent.length() in 1..1024)
                    val approved=R576FinalRetirement.decode(intent.readText(Charsets.UTF_8))
                    require(approved.plan==planHash(p))
                    Files.delete(intent.toPath());RuntimeFileClone.sync(family,true)
                }
                for(id in remaining(held,restore)){
                    progress((if(restore)"R574_RESTORE_" else "R574_HOLD_")+id)
                    val src=File(if(restore)hold else family,id)
                    val dst=File(if(restore)family else hold,id)
                    require(validate()==held && directory(src) && !directory(dst))
                    Files.move(src.toPath(),dst.toPath(),StandardCopyOption.ATOMIC_MOVE)
                    RuntimeFileClone.sync(hold,true);RuntimeFileClone.sync(family,true)
                    held=validate()
                    require(treeProof(p,dst,check).sha==p.treeSeals.getValue(id)){"R575_HELD_CONTENT_CHANGED STAGE="+id+" LOCATION=AFTER_MOVE"}
                }
                require(held==(if(restore)emptySet<String>() else order.toSet()))
                if(restore){
                    require(hold.listFiles()?.map{it.name}==listOf(PLAN))
                    Files.delete(File(hold,PLAN).toPath())
                    Files.delete(hold.toPath());RuntimeFileClone.sync(family,true)
                }
                buildString{
                    appendLine("R574_HOLD_"+(if(restore)"RESTORE" else "DETACH")+"=PASS")
                    appendLine("R574_HELD_STAGES="+held.size+"/2")
                    appendLine("R574_LIVE_STAGES="+R540MigrationStage.existingStageIds(app).size)
                    appendLine("R574_METADATA_FINGERPRINTS=PASS")
                    appendLine("R574_HELD_ROOT_CONTENT_REHASH=PASS")
                    appendLine("R602_HOLD_PROOF="+(if(p.relocatable)"RELOCATABLE_V2" else "LEGACY_V1"))
                    appendLine("R574_PHYSICAL_SAVINGS=NONE_EXPECTED")
                    appendLine("R574_GC_WHILE_HELD=BLOCKED")
                    appendLine("R574_PERMANENT_RETIREMENT=NOT_AUTHORIZED")
                    appendLine("DELETE=NO")
                    appendLine("PRODUCTION_ACTIVATION=NO")
                }
            }
        }
    }
}
