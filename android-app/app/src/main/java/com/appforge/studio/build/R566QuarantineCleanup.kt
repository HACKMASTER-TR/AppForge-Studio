package com.appforge.studio.build

import android.content.Context
import android.provider.Settings
import com.appforge.studio.BuildConfig
import com.appforge.studio.terminal.LinuxArchitecture
import java.io.File
import java.io.FileOutputStream
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermission
import org.json.JSONObject

/** Narrow retirement of interrupted, unselected R563 owner copies only.
 * A persisted exact preview plus a later boot and explicit consent are required.
 * Verified/unknown quarantine, donor roots, user projects and CAS are untouched.
 * An interrupted traversal leaves the receipt until payload removal finishes. */
internal object R566QuarantineCleanup {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val name=Regex("r545-expo-quarantine-[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
    private val sha=Regex("[a-f0-9]{64}")
    private const val PLAN="r575-interrupted-quarantine-plan-v2.txt"
    internal data class Row(val name:String,val owner:OfflineModuleId,val markerSha:String,val bytes:Long,val treeSha:String)
    internal data class Plan(val apk:String,val boot:Int,val rows:List<Row>)
    internal fun encode(p:Plan):String{
        require(sha.matches(p.apk) && p.boot>=0 && p.rows.size in 1..32)
        require(p.rows.map{it.name}==p.rows.map{it.name}.distinct().sorted())
        require(p.rows.all{name.matches(it.name) && sha.matches(it.markerSha) && sha.matches(it.treeSha) && it.bytes>=0 &&
            R548EngineSpec.get(it.owner).boundary==R548EngineSpec.Boundary.SEALED_GUEST})
        return (listOf("R575_QUARANTINE_PLAN_V2",p.apk,p.boot.toString())+
            p.rows.map{it.name+" "+it.owner.name+" "+it.markerSha+" "+it.bytes+" "+it.treeSha}).joinToString("\n",postfix="\n")
    }
    internal fun decode(raw:String):Plan{
        val l=raw.split('\n')
        require(l.size in 5..36 && l.first()=="R575_QUARANTINE_PLAN_V2" && l.last().isEmpty())
        val p=Plan(l[1],l[2].toInt(),l.subList(3,l.lastIndex).map{
            val f=it.split(' ');require(f.size==5)
            Row(f[0],OfflineModuleId.valueOf(f[1]),f[2],f[3].toLong(),f[4])
        })
        require(encode(p)==raw)
        return p
    }
    internal fun requireLaterBoot(preview:Int,now:Int){
        require(preview>=0 && now>preview){"R566_REBOOT_REQUIRED_AFTER_PREVIEW"}
    }
    private fun boot(app:Context)=Settings.Global.getInt(app.contentResolver,"boot_count",-1).also{
        require(it>=0){"R566_BOOT_ID_UNAVAILABLE"}
    }
    private fun target(home:File,n:String):File{
        require(home.name==R564StorageAudit.STAGE && name.matches(n))
        return File(home,n).also{RecoveryPathAnchor.check(it);require(it.parentFile==home)}
    }
    private fun marker(home:File,q:File,owner:OfflineModuleId):File{
        val base=File(home,"isolated-modules-v1/"+owner.name.lowercase(java.util.Locale.ROOT))
        val root=R540PathStableGeneration.open(home,owner,LinuxArchitecture.ARM64).root
        val rel=base.toPath().relativize(File(root.parentFile,".r540-path-stable-v1.json").toPath())
        require(!rel.startsWith(".."))
        return q.toPath().resolve(rel).toFile().also{RecoveryPathAnchor.check(it)}
    }
    internal fun receipt(home:File,q:File,owner:OfflineModuleId,check:()->Unit):Pair<File,String>?{
        val m=marker(home,q,owner)
        if(!Files.isRegularFile(m.toPath(),nf) || m.length() !in 1..8192)return null
        val raw=m.readBytes()
        val obj=runCatching{JSONObject(raw.toString(Charsets.UTF_8))}.getOrNull()?:return null
        val root=R540PathStableGeneration.open(home,owner,LinuxArchitecture.ARM64).root
        val ok=runCatching{
            obj.keys().asSequence().toSet()==setOf("schema","stage","owner","architecture","root","state","digest") &&
            obj.getInt("schema")==1 && obj.getString("stage")==home.name && obj.getString("owner")==owner.name &&
            obj.getString("architecture")==LinuxArchitecture.ARM64.id && obj.getString("root")==root.absolutePath &&
            obj.getString("state")=="PREPARING" && obj.getString("digest").isEmpty()
        }.getOrDefault(false)
        if(!ok)return null
        check()
        require(m.readBytes().contentEquals(raw))
        return m to R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256").digest(raw))
    }
    private fun planFile(home:File)=File(home,PLAN).also{RecoveryPathAnchor.check(it)}
    private fun read(home:File):Plan?{
        val f=planFile(home)
        if(!Files.exists(f.toPath(),nf))return null
        require(Files.isRegularFile(f.toPath(),nf) && f.length() in 1..16384)
        return decode(f.readText())
    }
    private fun publish(home:File,p:Plan,previous:Plan?){
        require(read(home)==previous)
        val tmp=Files.createTempFile(home.toPath(),".r566-plan-",".part").toFile()
        try{
            FileOutputStream(tmp).use{it.write(encode(p).toByteArray(Charsets.UTF_8));it.fd.sync()}
            require(read(home)==previous)
            Files.move(tmp.toPath(),planFile(home).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            RuntimeFileClone.sync(home,true)
            require(read(home)==p)
        }finally{Files.deleteIfExists(tmp.toPath())}
    }
    /** No FOLLOW_LINKS; preserve receipt and its ancestors during payload walk.
     * If a crash happens after final receipt removal, unknown remnants fail
     * closed on retry rather than being deleted by name. */
    private fun erase(q:File,m:File,check:()->Unit){
        RecoveryPathAnchor.check(q);RecoveryPathAnchor.check(m)
        require(Files.isDirectory(q.toPath(),nf) && m.toPath().startsWith(q.toPath()) &&
            Files.isRegularFile(m.toPath(),nf))
        Files.walkFileTree(q.toPath(),object:SimpleFileVisitor<Path>(){
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{
                check();require(attrs.isDirectory && !Files.isSymbolicLink(dir))
                val mode=Files.getPosixFilePermissions(dir,nf).toMutableSet()
                mode.add(PosixFilePermission.OWNER_WRITE);mode.add(PosixFilePermission.OWNER_EXECUTE)
                Files.setPosixFilePermissions(dir,mode)
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                check();if(file!=m.toPath())Files.delete(file)
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir:Path,error:java.io.IOException?):FileVisitResult{
                if(error!=null)throw error
                if(!m.toPath().startsWith(dir))Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
        var dir=m.parentFile!!
        var child=m
        while(true){
            require(dir.listFiles()?.map{it.name}==listOf(child.name)){"R566_UNEXPECTED_REMAINDER"}
            if(dir==q)break
            child=dir;dir=dir.parentFile!!
        }
        Files.delete(m.toPath())
        dir=m.parentFile!!
        while(true){
            Files.delete(dir.toPath())
            if(dir==q)break
            dir=dir.parentFile!!
        }
        RuntimeFileClone.sync(q.parentFile!!,true)
    }
    internal fun run(context:Context,apply:Boolean,approved:Boolean,check:()->Unit={},progress:(String)->Unit={}):String{
        require(BuildConfig.DEBUG && (!apply || approved))
        val app=context.applicationContext
        val before=R553StorageOptimization.appSize(app)
        val result=BuildModuleUsage.mutationLease().use{
            val acceptance=if(apply)R573CurrentAcceptance.verifyUnderMutation(app,check,progress) else null
            R564StorageAudit.historicalUnderMutation(app,R564StorageAudit.STAGE,check,progress)
            R549ScratchLifecycle.requireNoDiagnosticScratch(app)
            val stage=R540MigrationStage.reopen(app,R564StorageAudit.STAGE)
            val home=stage.checkedHome(app)
            val family=requireNotNull(home.parentFile)
            RuntimeMutationLock.acquire(family).use{
                stage.requireUnselected(app)
                val prod=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                require(listOfNotNull(rehearsal.current,rehearsal.previous).none{it.stage==home.name})
                val ids=R540MigrationStage.existingStageIds(app)
                val old=requireNotNull(R549UpdateTransaction.read(home))
                val current=R549UpdateTransaction.identity(app,check)
                R564StorageAudit.requireBaseline(old,current)
                require(R549MixedGeneration.read(home)==null)
                val now=boot(app)
                val existing=read(home)
                fun unchanged(){
                    check()
                    require(R540MigrationStage.existingStageIds(app)==ids &&
                        R540SelectionStore(family).read()==prod &&
                        R540SelectionStore(family,rehearsal=true).read()==rehearsal &&
                        R549UpdateTransaction.read(home)==old && R549MixedGeneration.read(home)==null)
                    R549ScratchLifecycle.requireNoDiagnosticScratch(app)
                }
                val rows=if(apply)requireNotNull(existing){"R566_PREVIEW_REQUIRED"}.rows else {
                    val found=mutableListOf<Row>()
                    val names=Files.newDirectoryStream(home.toPath()).use{stream->
                        stream.map{it.fileName.toString()}.filter{name.matches(it)}.sorted()
                    }
                    for(n in names){
                        check()
                        val q=target(home,n)
                        if(!Files.isDirectory(q.toPath(),nf))continue
                        val known=R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}
                            .mapNotNull{spec->receipt(home,q,spec.id,check)?.let{spec.id to it.second}}
                        val pair=known.singleOrNull()?:continue
                        require(pair.first in old.completed &&
                            IsolatedModuleInstallerV3.ready(app,pair.first,migrationStage=stage))
                        R549MixedGeneration.requireNotReferenced(home,pair.first)
                        progress("R575_HASH_"+n)
                        val tree=R575TreeProof.scan(q,check)
                        found.add(Row(n,pair.first,pair.second,tree.bytes,tree.sha))
                    }
                    if(found.isNotEmpty()){
                        unchanged();publish(home,Plan(current.apk,now,found),existing)
                    }else if(existing!=null){
                        unchanged();require(read(home)==existing)
                        Files.delete(planFile(home).toPath());RuntimeFileClone.sync(home,true)
                    }
                    found
                }
                val p=read(home)
                if(p!=null)require(p.apk==current.apk)
                var removed=0;var absent=0
                if(apply){
                    requireNotNull(p)
                    require(acceptance?.apk==current.apk)
                    requireLaterBoot(p.boot,now)
                    // Verify all surviving targets before any payload deletion.
                    for(row in rows){
                        val q=target(home,row.name)
                        require(Files.exists(q.toPath(),nf)){"R575_TARGET_MISSING_REPREVIEW"}
                        require(Files.isDirectory(q.toPath(),nf))
                        require(receipt(home,q,row.owner,check)?.second==row.markerSha){"R566_RECEIPT_CHANGED"}
                        require(IsolatedModuleInstallerV3.ready(app,row.owner,migrationStage=stage))
                        R549MixedGeneration.requireNotReferenced(home,row.owner)
                        progress("R575_VERIFY_"+row.name)
                        val tree=R575TreeProof.scan(q,check)
                        require(tree.sha==row.treeSha && tree.bytes==row.bytes){"R575_CONTENT_CHANGED_REPREVIEW"}
                    }
                    for(row in rows){
                        unchanged()
                        val q=target(home,row.name)
                        require(Files.exists(q.toPath(),nf)){"R575_TARGET_MISSING_REPREVIEW"}
                        val r=requireNotNull(receipt(home,q,row.owner,check))
                        require(r.second==row.markerSha)
                        val tree=R575TreeProof.scan(q,check)
                        require(tree.sha==row.treeSha && tree.bytes==row.bytes){"R575_CONTENT_CHANGED_REPREVIEW"}
                        progress("RETIRE_"+row.owner.name)
                        erase(q,r.first,check);removed++
                    }
                    unchanged();require(read(home)==p)
                    Files.delete(planFile(home).toPath());RuntimeFileClone.sync(home,true)
                }
                unchanged()
                buildString{
                    appendLine("R566_QUARANTINE_"+(if(apply)"APPLY" else "PREVIEW")+"=PASS")
                    appendLine("R566_PREVIEW_COUNT="+rows.size)
                    appendLine("R566_PREVIEW_LOGICAL_BYTES="+rows.sumOf{it.bytes})
                    appendLine("R566_PREVIEW_BOOT="+(p?.boot?:now))
                    appendLine("R566_CURRENT_BOOT="+now)
                    rows.forEach{appendLine("R566_TARGET="+it.name+" OWNER="+it.owner.name+" LOGICAL_BYTES="+it.bytes+" TREE_SHA256="+it.treeSha)}
                    appendLine("R566_REMOVED_THIS_RUN="+removed)
                    appendLine("R566_ALREADY_ABSENT="+absent)
                    appendLine("R566_VERIFIED_UNKNOWN_DONOR_QUARANTINE=PROTECTED")
                    appendLine("R575_FULL_TREE_PROOF="+(if(rows.isEmpty())"NOT_APPLICABLE" else "PASS"))
                    appendLine("R566_STAGE_RETIREMENT=NOT_RUN")
                    appendLine("DELETE="+(if(removed>0)"YES_INTERRUPTED_QUARANTINE_ONLY" else "NO"))
                    appendLine("PRODUCTION_ACTIVATION=NO")
                }
            }
        }
        R564StorageAudit.historical(app,R564StorageAudit.STAGE,check,progress)
        val after=R553StorageOptimization.appSize(app)
        return result+"R566_HISTORICAL_POSTCHECK=PASS\nR566_APP_TOTAL_BEFORE="+(before?.total?:"UNKNOWN")+
            "\nR566_APP_TOTAL_AFTER="+(after?.total?:"UNKNOWN")+"\nR566_CURRENT_APK_ACCEPTANCE="+(if(apply)"FIXED_MATRIX_10_15_PASS" else "NOT_RUN")+"\n"
    }
}
