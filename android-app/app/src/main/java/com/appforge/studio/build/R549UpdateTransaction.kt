package com.appforge.studio.build

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * OTA-inspired, candidate-only transaction journal. APK and signed release
 * identity bind the entire preparation. Completed rows are observations, not
 * authority: every resumed owner must still pass the existing READY checks.
 * A pin delta describes static archive identities only, not a complete
 * dependency graph, installed-root reuse, activation or deletion permission.
 * Caller holds the app-wide mutation lease.
 */
internal object R549UpdateTransaction {
    private val hash=Regex("[0-9a-f]{64}")
    private val stageName=Regex("stage-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val nf=LinkOption.NOFOLLOW_LINKS
    private const val RECORD="r549-update-transaction-v1.txt"
    private const val MAX=512L*1024
    internal data class Identity(val apk:String,val manifest:String,val signature:String,val sequence:Long,
        val pins:List<R70SharedArchives.Pin>)
    internal data class Record(val stage:String,val identity:Identity,val completed:List<OfflineModuleId>)
    internal data class Delta(val retained:Int,val added:Int,val removed:Int,val addedKnownBytes:Long,val addedUnknown:Int)
    private fun sha(bytes:ByteArray)=R525Digest.hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    fun identity(app:Context,canceled:()->Unit={}):Identity{
        val release=V9R2ReleaseStore.load(app)
        val apk=File(app.applicationInfo.sourceDir)
        require(Files.isRegularFile(apk.toPath(),nf) && apk.length()>0 && app.applicationInfo.splitSourceDirs.isNullOrEmpty())
        val result=Identity(R525Digest.FileHasher().sha(apk,canceled),sha(release.manifest),
            sha(release.signature),release.sequence,R70SharedArchives.mergePins(R70SharedArchives.pins(app)).sortedBy{it.name})
        validate(result)
        return result
    }
    private fun validate(i:Identity){
        require(listOf(i.apk,i.manifest,i.signature).all{hash.matches(it)} && i.sequence>0)
        require(i.pins.isNotEmpty() && i.pins.size<=4096 && i.pins==R70SharedArchives.mergePins(i.pins).sortedBy{it.name})
    }
    internal fun delta(old:Identity,new:Identity):Delta{
        validate(old);validate(new)
        fun objects(i:Identity)=i.pins.groupBy{it.sha}.mapValues{(_,rows)->rows.mapNotNull{it.bytes}.distinct().singleOrNull()}
        val a=objects(old);val b=objects(new)
        for(key in a.keys.intersect(b.keys)){
            val x=a[key];val y=b[key]
            require(x==null || y==null || x==y){"R549_DELTA_LENGTH_CONFLICT"}
        }
        val added=b.filterKeys{it !in a}
        return Delta(a.keys.intersect(b.keys).size,added.size,a.keys.count{it !in b},
            added.values.filterNotNull().sum(),added.values.count{it==null})
    }
    private fun encode(r:Record):ByteArray{
        validate(r.identity)
        require(stageName.matches(r.stage) && r.completed==R548EngineSpec.installOrder.take(r.completed.size))
        val i=r.identity
        return buildList{
            add("APPFORGE_R549_UPDATE_TRANSACTION_V1");add(r.stage)
            add(i.apk);add(i.manifest);add(i.signature);add(i.sequence.toString())
            add(r.completed.joinToString(","){it.name})
            for(p in i.pins)add(listOf(p.name,p.sha,p.bytes?.toString()?:"-").joinToString("\t"))
        }.joinToString("\n",postfix="\n").toByteArray(Charsets.UTF_8).also{require(it.size.toLong()<=MAX)}
    }
    private fun file(home:File):File{
        RecoveryPathAnchor.check(home)
        require(home.isDirectory && stageName.matches(home.name) && home.parentFile?.name=="r540-migration-v1")
        return File(home,RECORD).also{RecoveryPathAnchor.check(it)}
    }
    private fun recoveryFile(home:File):File{
        file(home)
        return File(home,"r560-recovery-transaction-v1.txt").also{RecoveryPathAnchor.check(it)}
    }
    internal fun recoveryActive(home:File):Boolean=Files.exists(recoveryFile(home).toPath(),nf)
    internal fun readOriginal(home:File):Record?=readFile(home,file(home))
    private fun readBeforeCompleteRecovery(home:File):Record?{
        val original=readOriginal(home)
        if(!recoveryActive(home))return original
        val old=requireNotNull(original)
        val next=requireNotNull(readFile(home,recoveryFile(home)))
        R560InterruptedRecovery.requireBridge(old,next.identity)
        require(next.completed.take(old.completed.size)==old.completed){"R560_RECOVERY_COMPLETION_REGRESSION"}
        return next
    }
    private fun completeRecoveryFile(home:File):File{
        file(home)
        return File(home,"r562-complete-recovery-transaction-v1.txt").also{RecoveryPathAnchor.check(it)}
    }
    internal fun completeRecoveryActive(home:File):Boolean=Files.exists(completeRecoveryFile(home).toPath(),nf)
    internal fun read(home:File):Record?{
        val prior=readBeforeCompleteRecovery(home)
        if(!completeRecoveryActive(home))return prior
        val old=requireNotNull(prior)
        val next=requireNotNull(readFile(home,completeRecoveryFile(home)))
        R560InterruptedRecovery.requireCompleteBridge(requireNotNull(readOriginal(home)),old,next.identity)
        require(next.completed==old.completed){"R562_COMPLETION_CHANGED"}
        return next
    }
    private fun readFile(home:File,f:File):Record?{
        if(!Files.exists(f.toPath(),nf))return null
        require(Files.isRegularFile(f.toPath(),nf) && f.length() in 1..MAX)
        val raw=f.readBytes()
        val lines=raw.toString(Charsets.UTF_8).split('\n')
        require(lines.size in 9..4104 && lines[0]=="APPFORGE_R549_UPDATE_TRANSACTION_V1" && lines[1]==home.name && lines.last().isEmpty())
        val pins=lines.subList(7,lines.lastIndex).map{line->
            val parts=line.split('\t');require(parts.size==3)
            R70SharedArchives.Pin(parts[0],parts[1],if(parts[2]=="-")null else parts[2].toLong())
        }
        val completed=if(lines[6].isEmpty())emptyList() else lines[6].split(',').map{OfflineModuleId.valueOf(it)}
        val r=Record(lines[1],Identity(lines[2],lines[3],lines[4],lines[5].toLong(),pins),completed)
        require(raw.contentEquals(encode(r))){"R549_UPDATE_RECORD_INVALID"}
        return r
    }
    private fun write(home:File,expected:Record?,next:Record,beforeRename:()->Unit={},newRecovery:Boolean=false,completeRecovery:Boolean=false){
        require(!completeRecoveryActive(home)){"R562_COMPLETE_RECOVERY_IMMUTABLE"}
        val target=if(completeRecovery)completeRecoveryFile(home) else if(newRecovery || recoveryActive(home))recoveryFile(home) else file(home)
        if(newRecovery || completeRecovery)require(!Files.exists(target.toPath(),nf))
        require(read(home)==expected && next.stage==home.name){"R549_UPDATE_RECORD_CHANGED"}
        val tmp=Files.createTempFile(home.toPath(),".r549-update-",".part").toFile()
        try{
            FileOutputStream(tmp).use{it.write(encode(next));it.fd.sync()}
            beforeRename()
            require(read(home)==expected)
            if(newRecovery || completeRecovery){
                require(!Files.exists(target.toPath(),nf))
                Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
            }else Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            RuntimeFileClone.sync(home,true)
            require(read(home)==next)
        }finally{Files.deleteIfExists(tmp.toPath())}
    }
    /** Identical transactions must resume instead of duplicating a complete
     * or interrupted multi-GB stage. Missing legacy journals grant no reuse. */
    internal fun requireDistinctIdentity(existing:List<Record>,identity:Identity){
        validate(identity)
        require(existing.none{it.identity==identity}){"R549_IDENTICAL_UPDATE_RESUME_EXISTING"}
    }
    /** Journal is not a readiness credential. This is only a prerequisite
     * for the independent per-owner evidence checks that follow. */
    internal fun requireCompleteIdentity(record:Record,identity:Identity){
        require(record.identity==identity){"R549_UPDATE_INPUTS_CHANGED_PRESERVE_STAGE"}
        require(record.completed==R548EngineSpec.installOrder){"R549_UPDATE_INCOMPLETE"}
    }
    /** Caller has verified the exact recovery stage, signer, unchanged observed
     * inputs and every completed owner under both leases. Original journal stays. */
    internal fun rebindRecovery(home:File,old:Record,current:Identity):Record{
        require(!recoveryActive(home) && read(home)==old)
        R560InterruptedRecovery.requireBridge(old,current)
        val next=old.copy(identity=current)
        write(home,old,next,newRecovery=true)
        return next
    }
    internal fun rebindCompleteRecovery(home:File,old:Record,current:Identity):Record{
        require(!completeRecoveryActive(home) && read(home)==old)
        R560InterruptedRecovery.requireCompleteBridge(requireNotNull(readOriginal(home)),old,current)
        val next=old.copy(identity=current)
        write(home,old,next,completeRecovery=true)
        return next
    }
    internal fun begin(home:File,i:Identity):Record{
        val r=Record(home.name,i,emptyList())
        write(home,null,r)
        return r
    }
    /** Completed journal owners are permanently protected from preparation
     * and recovery writes in this generation, regardless of Studio APK.
     * A missing legacy journal grants no new authority: callers still need
     * their existing PREPARING, selection and ownership gates. */
    internal fun requireOwnerMutable(home:File,owner:OfflineModuleId){
        val record=read(home)
        require(record==null || owner !in record.completed){"R553_COMPLETED_ENGINE_READ_ONLY:"+owner.name}
    }
    internal fun requireResume(home:File,i:Identity):Record?{
        val r=read(home)?:return null // pre-journal candidate; no new authority
        require(r.identity==i){"R549_UPDATE_INPUTS_CHANGED_PRESERVE_STAGE"}
        return r
    }
    internal fun completeOwner(home:File,expected:Record,id:OfflineModuleId,beforeRename:()->Unit={}):Record{
        require(read(home)==expected)
        if(id in expected.completed)return expected
        require(R548EngineSpec.installOrder.getOrNull(expected.completed.size)==id){"R549_UPDATE_OWNER_ORDER"}
        val next=expected.copy(completed=expected.completed+id)
        write(home,expected,next,beforeRename)
        return next
    }
}
