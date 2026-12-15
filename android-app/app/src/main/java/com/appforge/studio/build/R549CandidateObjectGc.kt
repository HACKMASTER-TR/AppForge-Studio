package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import com.appforge.studio.terminal.LinuxArchitecture
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.FileVisitResult
import java.nio.file.attribute.BasicFileAttributes

/**
 * Candidate-only GC eligibility and explicitly confirmed, revalidated apply.
 * Never infer ownership of the shared archive store, legacy CAS, compressed
 * unknown objects, scratch, a partially installed stage or a quarantine.
 * Every retained stage is a root of reachability, not just selection.current.
 */
internal object R549CandidateObjectGc {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val digest=Regex("[0-9a-f]{64}")
    private const val MAX=2L*1024*1024*1024
    private const val MARKER=".r549-tool-projection-v1.json"
    internal data class ObjectRow(val sha:String,val bytes:Long)
    internal data class Plan(val candidates:List<ObjectRow>,val protected:Int,val unknown:Int)
    internal data class Preview(val stages:List<String>,val active:R540SelectionStore.State,
        val rehearsal:R540SelectionStore.State,val refs:Set<String>,val plan:Plan){
        val bytes:Long get()=plan.candidates.sumOf{it.bytes}
        fun report()=buildString{
            appendLine("R549_GC_REVIEW=PASS")
            appendLine("R549_GC_SCOPE=CANDIDATE_RAW_TOOL_OBJECTS_ONLY")
            appendLine("R549_GC_STAGES_PROTECTED="+stages.size)
            appendLine("R553_GC_ROOT_CENSUS=ONE_LOCAL_INVENTORY_PER_STAGE_OWNER")
            appendLine("R553_GC_DONOR_COMPARISON=FRESH_CENSUS_SEAL")
            appendLine("R553_GC_SHARED_CONTENT_SESSION=SCOPED")
            appendLine("R549_GC_REFERENCED_PROTECTED="+plan.protected)
            appendLine("R549_GC_UNKNOWN_PROTECTED="+plan.unknown)
            appendLine("R549_GC_ELIGIBLE_OBJECTS="+plan.candidates.size)
            appendLine("R549_GC_ELIGIBLE_LOGICAL_BYTES="+bytes)
            appendLine("R549_GC_SHARED_ARCHIVES=PROTECTED")
            appendLine("R549_GC_DELETION=EXPLICIT_CONFIRMATION_REQUIRED")
            appendLine("DELETE=NO")
        }
    }
    internal data class Removal(val objects:Int,val logicalBytes:Long)
    // Namespace-only inspection: never traverse, execute or trust interrupted roots.
    internal class QuarantineBlocked(val count:Int):IllegalArgumentException("R549_GC_QUARANTINE_PROTECTED"){
        fun report()="R549_GC_REVIEW=BLOCKED\nR549_GC_QUARANTINE_PROTECTED=YES\nR553_QUARANTINE_COUNT="+count+
            "\nR553_QUARANTINE_CONTENT=NOT_INSPECTED\nR549_GC_ELIGIBILITY=NOT_COMPUTED\nR549_GC_DELETION=BLOCKED\nDELETE=NO\nPRODUCTION_ACTIVATION=NO\n"
    }
    internal fun requireNoQuarantine(stages:List<File>,check:()->Unit={}){
        var count=0
        for(stage in stages){
            check();RecoveryPathAnchor.check(stage)
            require(Files.isDirectory(stage.toPath(),nf))
            Files.newDirectoryStream(stage.toPath()).use{entries->
                for(entry in entries){
                    check()
                    if(entry.fileName.toString().startsWith("r545-expo-quarantine-"))count=Math.addExact(count,1)
                }
            }
        }
        if(count>0)throw QuarantineBlocked(count)
    }
    internal fun plan(dir:File,refs:Set<String>,check:()->Unit={}):Plan{
        RecoveryPathAnchor.check(dir)
        require(refs.all{digest.matches(it)})
        if(!Files.exists(dir.toPath(),nf)){
            require(refs.isEmpty()){"R549_GC_MISSING_REFERENCES"}
            return Plan(emptyList(),0,0)
        }
        require(Files.isDirectory(dir.toPath(),nf))
        val candidates=ArrayList<ObjectRow>()
        val seen=hashSetOf<String>()
        var unknown=0;var count=0
        val hasher=R525Digest.FileHasher()
        Files.newDirectoryStream(dir.toPath()).use{items->
            for(p in items){
                check();require(++count<=100000)
                val name=p.fileName.toString()
                if(!digest.matches(name) || !Files.isRegularFile(p,nf)){unknown++;continue}
                if(name in refs){seen.add(name);continue}
                val file=p.toFile()
                RecoveryPathAnchor.check(file)
                val size=file.length()
                // Restrict eligibility to exact raw objects. Compressed or
                // corrupt objects have no trusted length here and stay protected.
                if(size !in 1..MAX || hasher.sha(file,check)!=name){unknown++;continue}
                candidates.add(ObjectRow(name,size))
            }
        }
        require(seen==refs){"R549_GC_MISSING_REFERENCES"}
        return Plan(candidates.sortedBy{it.sha},seen.size,unknown)
    }

    internal data class RootIdentity(val stage:String,val owner:OfflineModuleId)
    internal data class DonorClaim(val origin:RootIdentity,val seal:String)

    /** Only fresh, fully verified local inventories from this exact census
     * may satisfy a reference. No proof persists across preview/apply. */
    internal fun requireDonorClaims(local:Map<RootIdentity,String>,claims:List<DonorClaim>){
        for(claim in claims){
            require(digest.matches(claim.seal) && local[claim.origin]==claim.seal){"R549_GC_DONOR_SEAL_CHANGED"}
        }
    }

    private fun references(app:Context,family:File,stages:List<String>,check:()->Unit):Set<String>{
        val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(android.os.Build.SUPPORTED_ABIS.toList()))
        val owners=R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}.map{it.id}
        val cas=R549ToolProjection.directory(app)
        val refs=linkedSetOf<String>()
        val markers=hashSetOf<Path>()
        val localSeals=linkedMapOf<RootIdentity,String>()
        val donorClaims=ArrayList<DonorClaim>()
        val objects=R553SharedVerificationSession()
        val routes=stages.associateWith{id->R549MixedGeneration.read(R540MigrationStage.reopen(app,id).checkedHome(app))}
        for(id in stages){
            check()
            val stage=R540MigrationStage.reopen(app,id).checkedHome(app)
            val journal=requireNotNull(R549UpdateTransaction.read(stage)){"R549_GC_UNJOURNALED_STAGE"}
            require(journal.completed==R548EngineSpec.installOrder){"R549_GC_INCOMPLETE_STAGE"}
            requireNotNull(R549EngineInputPlan.read(stage,journal.identity)){"R549_GC_PLAN_MISSING"}
            val route=routes.getValue(id)
            if(route!=null){
                require(route.donor in stages && routes.getValue(route.donor)==null &&
                    route.apk==journal.identity.apk && route.release==journal.identity.manifest &&
                    route.signature==journal.identity.signature && route.sequence==journal.identity.sequence)
            }
            for(owner in owners){
                check()
                val g=R540PathStableGeneration.open(stage,owner,arch)
                val ref=route?.refs?.singleOrNull{it.owner==owner}
                if(ref!=null){
                    require(!Files.exists(g.root.toPath(),nf)){"R549_GC_REFERENCE_LOCAL_COLLISION"}
                    require(ref.stage==route.donor)
                    // Donor stage is part of the same protected stage census.
                    // Defer its seal comparison until all local roots have
                    // been verified once, independently of stage ordering.
                    donorClaims.add(DonorClaim(RootIdentity(route.donor,owner),ref.seal))
                    continue
                }
                val inventory=g.verifiedInventory(check)
                require(localSeals.put(RootIdentity(id,owner),inventory.digest)==null)
                val projected=R549ToolProjection.verify(g.root,cas,inventory.entries,check,objects)
                if(projected!=null){
                    markers.add(File(g.root,MARKER).toPath())
                    refs.addAll(projected.entries.values.map{it.digest})
                    require(refs.size<=1000000)
                }
            }
            require(stage.listFiles()?.none{it.name.startsWith("r545-expo-quarantine-")}==true){"R549_GC_QUARANTINE_PROTECTED"}
        }
        check()
        requireDonorClaims(localSeals,donorClaims)
        require(stages.all{id->R549MixedGeneration.read(R540MigrationStage.reopen(app,id).checkedHome(app))==routes.getValue(id)}){"R549_GC_ROUTE_CHANGED"}
        // Detect projection manifests anywhere else in the stage family;
        // do not follow guest symlinks or trust an unknown namespace.
        Files.newDirectoryStream(family.toPath()).use{children->
            for(child in children){
                check()
                if(Files.isDirectory(child,nf))require(child.fileName.toString() in stages){"R549_GC_UNKNOWN_STAGE"}
                else require(!Files.isSymbolicLink(child)){"R549_GC_UNKNOWN_STAGE"}
            }
        }
        var count=0
        val seen=hashSetOf<Path>()
        Files.walkFileTree(family.toPath(),object:SimpleFileVisitor<Path>(){
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{
                check();require(++count<=3000000)
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                check();require(++count<=3000000)
                if(file.fileName.toString()==MARKER){
                    require(attrs.isRegularFile && file in markers){"R549_GC_UNKNOWN_PROJECTION"}
                    seen.add(file)
                }
                return FileVisitResult.CONTINUE
            }
        })
        require(seen==markers)
        return refs
    }
    private fun <T> checked(context:Context,check:()->Unit,action:(File,Preview)->T):T{
        check(BuildConfig.DEBUG)
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            R549ScratchLifecycle.requireNoDiagnosticScratch(app)
            val stages=R540MigrationStage.existingStageIds(app)
            require(stages.isNotEmpty()){"R549_GC_NO_STAGES"}
            val family=requireNotNull(R540MigrationStage.reopen(app,stages.first()).checkedHome(app).parentFile)
            RuntimeMutationLock.acquire(family).use{
                // A held or interrupted retirement may still reference CAS
                // objects invisible to the live-stage enumeration.
                R574RetirementHolding.requireNoHold(family)
                val retirement=R576FinalRetirement.readProgress(File(family,R576FinalRetirement.PROGRESS))
                require(retirement==null || (retirement.complete &&
                    R576FinalRetirement.read(File(family,R576FinalRetirement.INTENT))==retirement.intent)){"R592_RETIREMENT_GC_BLOCKED"}
                val active=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                require(listOfNotNull(active.current,active.previous,rehearsal.current,rehearsal.previous).all{it.stage in stages})
                // Fail closed before expensive seal traversal; apply is equally blocked.
                requireNoQuarantine(stages.map{R540MigrationStage.reopen(app,it).checkedHome(app)},check)
                val refs=references(app,family,stages,check)
                val dir=R549ToolProjection.directory(app)
                val result=plan(dir,refs,check)
                require(R540MigrationStage.existingStageIds(app)==stages &&
                    R540SelectionStore(family).read()==active && R540SelectionStore(family,rehearsal=true).read()==rehearsal)
                R549ScratchLifecycle.requireNoDiagnosticScratch(app)
                check()
                action(dir,Preview(stages,active,rehearsal,refs,result))
            }
        }
    }
    internal fun preview(context:Context,check:()->Unit={}):Preview=checked(context,check){_,preview->preview}
    internal fun review(context:Context,check:()->Unit={}):String=preview(context,check).report()

    /** Internal primitive, used only under both leases after full reference
     * verification. Never accepts a path from a user or a clipboard report.
     * Validate the complete batch before the first unlink, and each object
     * again just before unlink. Partial cancellation only removes proven
     * unreferenced objects; a later apply requires a new preview. */
    internal fun removeReviewed(dir:File,refs:Set<String>,approved:Plan,userApproved:Boolean,
        check:()->Unit={},removed:(ObjectRow)->Unit={}):Removal{
        require(userApproved){"R549_GC_EXPLICIT_CONSENT_REQUIRED"}
        require(plan(dir,refs,check)==approved){"R549_GC_PREVIEW_CHANGED"}
        val hasher=R525Digest.FileHasher()
        fun verify(row:ObjectRow):File{
            check()
            require(digest.matches(row.sha) && row.sha !in refs && row.bytes in 1..MAX)
            val f=File(dir,row.sha)
            RecoveryPathAnchor.check(f)
            require(Files.isRegularFile(f.toPath(),nf) && f.length()==row.bytes &&
                hasher.sha(f,check)==row.sha){"R549_GC_OBJECT_CHANGED"}
            return f
        }
        for(row in approved.candidates)verify(row)
        var count=0
        var bytes=0L
        for(row in approved.candidates){
            val f=verify(row)
            check()
            Files.delete(f.toPath())
            count++
            bytes=Math.addExact(bytes,row.bytes)
            removed(row)
            RuntimeFileClone.sync(dir,true)
        }
        val after=plan(dir,refs,check)
        require(after==approved.copy(candidates=emptyList())){"R549_GC_POSTCHECK_CHANGED"}
        return Removal(count,bytes)
    }
    internal fun apply(context:Context,approved:Preview,userApproved:Boolean,check:()->Unit={},
        removed:(ObjectRow)->Unit={}):Removal{
        require(userApproved){"R549_GC_EXPLICIT_CONSENT_REQUIRED"}
        return checked(context,check){dir,current->
            require(current==approved){"R549_GC_PREVIEW_CHANGED"}
            require(dir.name==R549ToolProjection.DIRECTORY)
            removeReviewed(dir,current.refs,current.plan,true,check,removed)
        }
    }
}
