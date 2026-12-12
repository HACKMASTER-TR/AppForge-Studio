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
 * Candidate-only GC eligibility, deliberately review-only in this APK.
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

    private fun references(app:Context,family:File,stages:List<String>,check:()->Unit):Set<String>{
        val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(android.os.Build.SUPPORTED_ABIS.toList()))
        val owners=R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}.map{it.id}
        val cas=R549ToolProjection.directory(app)
        val refs=linkedSetOf<String>()
        val markers=hashSetOf<Path>()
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
                    val donor=R540PathStableGeneration.open(File(family,route.donor),owner,arch)
                    require(donor.verifiedDigest(check)==ref.seal){"R549_GC_DONOR_SEAL_CHANGED"}
                    continue
                }
                val inventory=g.verifiedInventory(check)
                val projected=R549ToolProjection.verify(g.root,cas,inventory.entries,check)
                if(projected!=null){
                    markers.add(File(g.root,MARKER).toPath())
                    refs.addAll(projected.entries.values.map{it.digest})
                    require(refs.size<=1000000)
                }
            }
            require(stage.listFiles()?.none{it.name.startsWith("r545-expo-quarantine-")}==true){"R549_GC_QUARANTINE_PROTECTED"}
        }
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
    internal fun review(context:Context,check:()->Unit={}):String{
        check(BuildConfig.DEBUG)
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            R549ScratchLifecycle.requireNoDiagnosticScratch(app)
            val stages=R540MigrationStage.existingStageIds(app)
            require(stages.isNotEmpty()){"R549_GC_NO_STAGES"}
            val family=requireNotNull(R540MigrationStage.reopen(app,stages.first()).checkedHome(app).parentFile)
            RuntimeMutationLock.acquire(family).use{
                val active=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                require(listOfNotNull(active.current,active.previous,rehearsal.current,rehearsal.previous).all{it.stage in stages})
                val refs=references(app,family,stages,check)
                val result=plan(R549ToolProjection.directory(app),refs,check)
                require(R540MigrationStage.existingStageIds(app)==stages &&
                    R540SelectionStore(family).read()==active && R540SelectionStore(family,rehearsal=true).read()==rehearsal)
                R549ScratchLifecycle.requireNoDiagnosticScratch(app)
                buildString{
                    appendLine("R549_GC_REVIEW=PASS")
                    appendLine("R549_GC_SCOPE=CANDIDATE_RAW_TOOL_OBJECTS_ONLY")
                    appendLine("R549_GC_STAGES_PROTECTED="+stages.size)
                    appendLine("R549_GC_REFERENCED_PROTECTED="+result.protected)
                    appendLine("R549_GC_UNKNOWN_PROTECTED="+result.unknown)
                    appendLine("R549_GC_ELIGIBLE_OBJECTS="+result.candidates.size)
                    appendLine("R549_GC_ELIGIBLE_LOGICAL_BYTES="+result.candidates.sumOf{it.bytes})
                    appendLine("R549_GC_SHARED_ARCHIVES=PROTECTED")
                    appendLine("R549_GC_DELETION=DISABLED")
                    appendLine("DELETE=NO")
                }
            }
        }
    }
}
