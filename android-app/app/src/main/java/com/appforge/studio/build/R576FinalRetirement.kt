package com.appforge.studio.build

import android.content.Context
import android.provider.Settings
import com.appforge.studio.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermission

/** Permanent retirement of exactly two detached historical stage trees.
 * A fresh post-detachment full matrix, full-tree seals, later boot and
 * explicit operator runtime attestation/consent are mandatory. Never
 * delete shared CAS, the retained stage, user projects or exported ZIPs.
 * Interrupted partial payloads fail closed; no name-based resume. */
internal object R576FinalRetirement {
    internal const val INTENT="r576-retirement-intent-v1.txt"
    internal const val PROGRESS="r576-retirement-progress-v1.txt"
    private val order=listOf(R573RetirementPlan.LEAF,R573RetirementPlan.DONOR)
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val sha=Regex("[a-f0-9]{64}")
    internal data class Intent(val apk:String,val export:String,val plan:String,val boot:Int)
    internal fun encode(p:Intent):String{
        require(listOf(p.apk,p.export,p.plan).all{sha.matches(it)} && p.apk!=R564StorageAudit.APK && p.boot>=0)
        return listOf("R576_INTENT_V1",p.apk,p.export,p.plan,p.boot.toString()).joinToString("\n",postfix="\n")
    }
    internal fun decode(raw:String):Intent{
        val l=raw.split('\n')
        require(l.size==6 && l.first()=="R576_INTENT_V1" && l.last().isEmpty())
        return Intent(l[1],l[2],l[3],l[4].toInt()).also{require(encode(it)==raw)}
    }
    internal data class Progress(val intent:Intent,val removed:Int,val complete:Boolean=false)
    internal fun journalText(p:Progress):String{
        require(p.removed in 0..2 && (!p.complete || p.removed==2))
        return "R576_ERASE_V1\n"+encode(p.intent)+(if(p.complete)"COMPLETE" else if(p.removed==0)"STARTED" else "REMOVED="+p.removed)+"\n"
    }
    internal fun journalDecode(raw:String):Progress{
        val l=raw.split('\n')
        require(l.size==8 && l.first()=="R576_ERASE_V1" && l.last().isEmpty())
        val i=decode(l.subList(1,6).joinToString("\n",postfix="\n"))
        val state=l[6]
        val p=when(state){
            "STARTED"->Progress(i,0)
            "REMOVED=1"->Progress(i,1)
            "REMOVED=2"->Progress(i,2)
            "COMPLETE"->Progress(i,2,true)
            else->error("R577_JOURNAL_INVALID")
        }
        require(journalText(p)==raw)
        return p
    }
    /** A crash can occur after one full unlink traversal and before its
     * journal update. Never infer that more than that one stage was removed. */
    internal fun remaining(p:Progress,absent:Set<String>):List<String>{
        require(absent==order.take(absent.size).toSet() &&
            absent.size>=p.removed && absent.size<=minOf(2,p.removed+1) &&
            (!p.complete || absent.size==2)){"R577_ERASE_STATE_AMBIGUOUS"}
        return order.drop(absent.size)
    }
    internal fun readProgress(file:File):Progress?{
        RecoveryPathAnchor.check(file)
        if(!Files.exists(file.toPath(),nf))return null
        require(Files.isRegularFile(file.toPath(),nf) && file.length() in 1..2048)
        return journalDecode(file.readText(Charsets.UTF_8))
    }
    internal fun read(file:File):Intent?{
        RecoveryPathAnchor.check(file)
        if(!Files.exists(file.toPath(),nf))return null
        require(Files.isRegularFile(file.toPath(),nf) && file.length() in 1..1024)
        return decode(file.readText(Charsets.UTF_8))
    }
    private fun write(file:File,value:String,replace:Boolean=false){
        RecoveryPathAnchor.check(file)
        val parent=requireNotNull(file.parentFile)
        val tmp=Files.createTempFile(parent.toPath(),".r576-",".part").toFile()
        try{
            FileOutputStream(tmp).use{it.write(value.toByteArray(Charsets.UTF_8));it.fd.sync()}
            if(!replace)require(!Files.exists(file.toPath(),nf))
            if(replace)Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            else Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(parent,true)
            require(file.readText()==value)
        }finally{Files.deleteIfExists(tmp.toPath())}
    }
    internal fun requireFreshProof(proof:R573CurrentAcceptance.Proof,p:R574RetirementHolding.Plan){
        require(proof.apk==p.apk && proof.sha!=p.export && proof.detached==R574RetirementHolding.planHash(p)){"R576_RUN_FRESH_R567_WHILE_DETACHED"}
    }
    private fun erase(root:File,check:()->Unit){
        RecoveryPathAnchor.check(root)
        require(root.name in order && Files.isDirectory(root.toPath(),nf))
        Files.walkFileTree(root.toPath(),object:SimpleFileVisitor<Path>(){
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{
                check();require(attrs.isDirectory && !Files.isSymbolicLink(dir))
                val mode=Files.getPosixFilePermissions(dir,nf).toMutableSet()
                mode.add(PosixFilePermission.OWNER_WRITE);mode.add(PosixFilePermission.OWNER_EXECUTE)
                Files.setPosixFilePermissions(dir,mode)
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                check();require(attrs.isRegularFile || attrs.isSymbolicLink)
                Files.delete(file);return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir:Path,error:java.io.IOException?):FileVisitResult{
                if(error!=null)throw error
                check();Files.delete(dir);return FileVisitResult.CONTINUE
            }
        })
        RuntimeFileClone.sync(requireNotNull(root.parentFile),true)
    }
    internal fun run(context:Context,apply:Boolean,approved:Boolean,check:()->Unit={},progress:(String)->Unit={}):String{
        require(BuildConfig.DEBUG && (!apply || approved))
        val app=context.applicationContext
        val before=R553StorageOptimization.appSize(app)
        val result=BuildModuleUsage.mutationLease().use{
            R549ScratchLifecycle.requireNoDiagnosticScratch(app)
            val keep=R540MigrationStage.reopen(app,R564StorageAudit.STAGE).checkedHome(app)
            val family=requireNotNull(keep.parentFile)
            val pinned=RuntimeMutationLock.acquire(family).use{
                val intent=read(File(family,INTENT))
                val previous=readProgress(File(family,PROGRESS))
                require(previous==null || (apply && approved && previous.intent==intent)){"R577_EXPLICIT_RECOVERY_REQUIRED"}
                if(apply)requireNotNull(intent){"R576_PREVIEW_REQUIRED"} else null
            }
            val proof=R573CurrentAcceptance.verifyUnderMutation(app,check,progress,expectedSha=pinned?.export)
            val report=RuntimeMutationLock.acquire(family).use familyLease@{
                val hold=R574RetirementHolding.holding(family)
                val intentFile=File(family,INTENT);val journal=File(family,PROGRESS)
                RecoveryPathAnchor.check(journal)
                val previous=readProgress(journal)
                if(previous!=null)require(apply && approved){"R577_EXPLICIT_RECOVERY_REQUIRED"}
                val prod=R540SelectionStore(family);val trial=R540SelectionStore(family,rehearsal=true)
                val production=prod.read();val rehearsal=trial.read()
                require(production.current==null && production.previous==null && rehearsal.current==null && rehearsal.previous==null)
                require(R540MigrationStage.existingStageIds(app)==listOf(keep.name) && R549MixedGeneration.read(keep)==null)
                val old=read(intentFile)
                require(!apply || old==pinned){"R592_APPROVED_INTENT_CHANGED"}
                val boot=Settings.Global.getInt(app.contentResolver,"boot_count",-1)
                require(boot>=0)
                if(previous!=null){
                    require(previous.intent==old && previous.intent.apk==proof.apk &&
                        previous.intent.export==proof.sha && previous.intent.plan==proof.detached &&
                        boot>previous.intent.boot){"R577_RECOVERY_PROOF_CHANGED"}
                }
                // A completed journal is written before the plan/container
                // cleanup. Recover this tiny metadata-only tail without
                // touching a stage or any unknown entry.
                if(previous?.complete==true){
                    if(Files.exists(hold.toPath(),nf)){
                        require(Files.isDirectory(hold.toPath(),nf))
                        val entries=requireNotNull(hold.list()).toSet()
                        require(entries.isEmpty() || entries==setOf("plan.txt")){"R577_UNKNOWN_HOLD_ENTRY"}
                        if(entries.isNotEmpty()){
                            val plan=R574RetirementHolding.read(hold)
                            requireFreshProof(proof,plan)
                            require(R574RetirementHolding.planHash(plan)==previous.intent.plan)
                            Files.delete(File(hold,"plan.txt").toPath());RuntimeFileClone.sync(hold,true)
                        }
                        Files.delete(hold.toPath());RuntimeFileClone.sync(family,true)
                    }
                    return@familyLease "R577_RECOVERY=COMPLETE_METADATA_ONLY\nR576_REMOVED_STAGES=2\nDELETE=NO_NEW_PAYLOAD\nPRODUCTION_ACTIVATION=NO\n"
                }
                val p=R574RetirementHolding.read(hold)
                requireFreshProof(proof,p)
                require(rehearsal.revision==p.revision)
                fun liveUnchanged(){
                    check()
                    require(R540MigrationStage.existingStageIds(app)==listOf(keep.name) &&
                        prod.read()==production && trial.read()==rehearsal && R549MixedGeneration.read(keep)==null &&
                        R574RetirementHolding.read(hold)==p)
                    R549ScratchLifecycle.requireNoDiagnosticScratch(app)
                }
                liveUnchanged()
                val pending=if(previous==null){
                    require(R574RetirementHolding.observed(family,hold,p,check)==order.toSet())
                    order
                }else{
                    require(R574RetirementHolding.planHash(p)==previous.intent.plan)
                    require(hold.list()?.all{it=="plan.txt" || it in order}==true){"R577_UNKNOWN_HOLD_ENTRY"}
                    val absent=order.filterNot{id->
                        val root=File(hold,id);RecoveryPathAnchor.check(root)
                        Files.exists(root.toPath(),nf)
                    }.toSet()
                    remaining(previous,absent)
                }
                val hashes=pending.associateWith{id->
                    progress("R576_VERIFY_"+id)
                    R574RetirementHolding.treeProof(p,File(hold,id),check).also{require(it.sha==p.treeSeals.getValue(id))}
                }
                val intent=Intent(proof.apk,proof.sha,R574RetirementHolding.planHash(p),boot)
                var removed=order.size-pending.size
                val removedBefore=removed
                if(!apply){
                    // Replacing a preview is explicit; never replace an erase journal.
                    liveUnchanged()
                    write(intentFile,encode(intent),replace=old!=null)
                }else{
                    val approvedIntent=requireNotNull(old){"R576_PREVIEW_REQUIRED"}
                    require(approvedIntent.copy(boot=boot)==intent && boot>approvedIntent.boot){"R576_PREVIEW_CHANGED_OR_REBOOT_REQUIRED"}
                    liveUnchanged()
                    write(journal,journalText(Progress(approvedIntent,removed)),replace=previous!=null)
                    for(id in pending){
                        liveUnchanged()
                        val root=File(hold,id)
                        progress("R576_RECHECK_"+id)
                        require(R574RetirementHolding.treeProof(p,root,check)==hashes.getValue(id)){"R576_TREE_CHANGED"}
                        // The durable STARTED marker prevents automatic re-entry
                        // if the process dies during an irreversible traversal.
                        progress("R576_ERASE_"+id)
                        erase(root,check);removed++
                        write(journal,journalText(Progress(approvedIntent,removed)),replace=true)
                    }
                    liveUnchanged()
                    require(hold.listFiles()?.map{it.name}==listOf("plan.txt"))
                    write(journal,journalText(Progress(approvedIntent,2,true)),replace=true)
                    Files.delete(File(hold,"plan.txt").toPath())
                    Files.delete(hold.toPath());RuntimeFileClone.sync(family,true)
                }
                buildString{
                    appendLine("R576_RETIREMENT_"+(if(apply)"APPLY" else "PREVIEW")+"=PASS")
                    appendLine("R576_CURRENT_DETACHED_MATRIX=10/10")
                    appendLine("R576_CURRENT_EXPORT=15/15")
                    appendLine("R576_RUNTIME="+(if(apply)"OPERATOR_ATTESTED" else "NOT_ATTESTED"))
                    appendLine("R576_TREE_COUNT=2")
                    appendLine("R576_LOGICAL_BYTES="+hashes.values.sumOf{it.bytes})
                    appendLine("R576_REMOVED_STAGES="+removed)
                    appendLine("R577_RECOVERED_ALREADY_ABSENT="+removedBefore)
                    appendLine("R577_REMOVED_THIS_RUN="+(removed-removedBefore))
                    appendLine("R576_BOOT="+boot)
                    appendLine("R576_SHARED_CAS=PROTECTED")
                    appendLine("DELETE="+(if(apply)"YES_OLD_STAGES_ONLY" else "NO"))
                    appendLine("PRODUCTION_ACTIVATION=NO")
                }
            }
            if(apply)R564StorageAudit.historicalUnderMutation(app,R564StorageAudit.STAGE,check,progress)
            report
        }
        val after=R553StorageOptimization.appSize(app)
        return result+"R576_HISTORICAL_POSTCHECK="+(if(apply)"PASS" else "NOT_RUN")+"\nR576_APP_TOTAL_BEFORE="+(before?.total?:"UNKNOWN")+
            "\nR576_APP_TOTAL_AFTER="+(after?.total?:"UNKNOWN")+"\n"
    }
}
