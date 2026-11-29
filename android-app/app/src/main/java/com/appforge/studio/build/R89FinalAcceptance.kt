package com.appforge.studio.build

import android.content.Context
import kotlinx.coroutines.CancellationException
import java.io.File

/** R89 adds only bounded duplicate regular files under R79's reviewed tool
 * namespaces. Actual disk measurement and full fixture matrix remain gates.
 * No blanket cache clearing, link substitution or automatic main promotion. */
internal object R89FinalAcceptance {
    const val TARGET_BYTES=6_000_000_000L
    data class Addition(val sha:String,val bytes:Long,val copies:List<R79R86Integrated.Candidate>,val reuse:Boolean) {
        val gain:Long get()=Math.multiplyExact(bytes,(copies.map{it.inode}.distinct().size-(if(reuse)0 else 1)).toLong())
    }
    internal fun select(candidates:List<R79R86Integrated.Candidate>,referenced:Map<String,Long>,existing:Map<OfflineModuleId,Int>,
        maxPaths:Int=10000,maxNewObjects:Int=2000,maxOwnerEntries:Int=8192):List<Addition> {
        require(candidates.size<=60000 && maxPaths>=0 && maxNewObjects>=0 && maxOwnerEntries in 1..8192)
        require(existing.values.all{it in 0..maxOwnerEntries})
        require(candidates.map{it.owner to it.relative}.distinct().size==candidates.size)
        require(candidates.all{it.bytes in 65536L..(2L*1024*1024*1024) && it.sha.matches(Regex("[a-f0-9]{64}")) &&
            it.inode.isNotBlank() && R79R86Integrated.category(it.relative)==it.category})
        val groups=candidates.groupBy{it.sha to it.bytes}.map{(k,items)->
            require(referenced[k.first]==null || referenced[k.first]==k.second)
            Addition(k.first,k.second,items,referenced[k.first]==k.second)
        }.filter{it.gain>0}.sortedWith(compareByDescending<Addition>{it.gain}.thenBy{it.sha})
        val result=mutableListOf<Addition>()
        val counts=existing.toMutableMap()
        var paths=0;var objects=0
        for(g in groups) {
            if(g.copies.size>maxPaths-paths || (!g.reuse && objects>=maxNewObjects))continue
            val extra=g.copies.groupingBy{it.owner}.eachCount()
            if(extra.any{(id,n)->n>maxOwnerEntries-(counts[id]?:0)})continue
            result.add(g);paths+=g.copies.size
            if(!g.reuse)objects++
            extra.forEach{(id,n)->counts[id]=(counts[id]?:0)+n}
        }
        return result
    }
    internal fun storageGate(logical:Long,incomplete:Boolean,identityUnknown:Boolean):String =
        if(incomplete || identityUnknown)"UNKNOWN" else if(logical<=TARGET_BYTES)"PASS" else "ABOVE_TARGET"
    internal fun projectGate(report:String):Boolean =
        report.lineSequence().count{it=="R88=PASS PROJECTS=7/7 PACKED_AVAILABLE=7/7"}==1 &&
        R76AptStorageReview.owners.all{id->report.lineSequence().count{it.startsWith(id.name+" PROJECT=PASS PACKED_ORIGINAL=PASS ARTIFACT=")}==1}
    suspend fun run(app:Context,canceled:()->Unit={},progress:(Int,Int)->Unit={_,_->}):String {
        val log=StringBuilder("AppForge R92–R99 — six GB integrated candidate\n")
        val before=app.noBackupFilesDir.usableSpace
        try {
            log.append(R87PersistentContent.extendForR89(app,canceled,progress={n,_->progress(n,18)},additionalPass=true,r91=true,r99=true))
            log.append(R87PersistentContent.recompressForR99(app,canceled))
            progress(8,18)
            val shared=R70SharedArchives.migrateInstalled(app,canceled)
            log.appendLine("R99_TOOL_ARCHIVES=MIGRATED MOVED="+shared.moved+" REDUNDANT="+shared.redundant+" LOGICAL_REMOVED="+shared.logicalRemoved+" SKIPPED="+shared.skipped)
            progress(9,18)
            val broker=R72BrokerArchives.migrateInstalled(app,canceled)
            log.appendLine("R99_BROKER_ARCHIVES=MIGRATED MOVED="+broker.moved+" REDUNDANT="+broker.redundant+" LOGICAL_REMOVED="+broker.logicalRemoved+" SKIPPED="+broker.skipped)
            progress(10,18)
            log.appendLine("ROLLBACK_COPIES=UNCHANGED; BLOCK_DEDUP=NOT_APPLIED; XZ_ZSTD=NOT_APPLIED")
        } catch(e:CancellationException){throw e}
          catch(e:Exception){
            val safe=e.message?.takeIf{it.matches(Regex("R(87|89|91|99)_[A-Z0-9_]+"))}?:"UNSPECIFIED"
            log.appendLine("R89_EXTENSION=FAIL TYPE="+e.javaClass.simpleName+" REASON="+safe)
            log.appendLine("FINAL_CANDIDATE=BLOCKED; RECOVERY=R87_RESUME_OR_RESTORE; MAIN_PROMOTION=NO")
            return log.toString()
        }
        val projects=R88ProjectMatrix.run(app,canceled){n,_->progress(10+n,18)}
        log.append(projects)
        canceled()
        try {
            val report=R69StorageInventory.scan(File(app.applicationInfo.dataDir),canceled)
            log.appendLine("PRIVATE_DATA_LOGICAL_BYTES="+report.logicalBytes+" ALLOCATED_BLOCK_SUM="+(report.allocatedBlockSum?.toString()?:"UNKNOWN"))
            log.appendLine("SCAN_COMPLETE="+(!report.incomplete)+" UNKNOWN_INODE="+report.identityUnknown+" SKIPPED="+report.skipped)
            log.appendLine("REMAINING_DUPLICATE_GROUPS="+report.duplicateGroups+" REMAINING_LOGICAL_EXCESS="+report.logicalExtraBytes)
            for(group in report.duplicates) {
                log.appendLine("R90_RESIDUAL SHA256="+group.sha256+" BYTES_PER_FILE="+group.bytesPerFile+" COPIES="+group.copies+" LOGICAL_EXCESS="+group.logicalExtraBytes)
                for(e in group.evidence.take(6))log.appendLine("R90_RESIDUAL_PATH OWNER="+e.owner+" CATEGORY="+e.category+" PATH="+e.relativePath.take(320))
            }
            for(row in report.byOwner)log.appendLine("OWNER="+row.name+" BYTES="+row.bytes+" FILES="+row.files)
            for(row in report.byCategory)log.appendLine("CATEGORY="+row.name+" BYTES="+row.bytes+" FILES="+row.files)
            val status=storageGate(report.logicalBytes,report.incomplete,report.identityUnknown)
            log.appendLine("TARGET_BYTES="+TARGET_BYTES+" PRIVATE_LOGICAL_TARGET="+status+" REMAINING_BYTES="+(report.logicalBytes-TARGET_BYTES).coerceAtLeast(0))
            log.appendLine("FREE_BEFORE="+before+" FREE_AFTER="+app.noBackupFilesDir.usableSpace+" FREE_DELTA="+(app.noBackupFilesDir.usableSpace-before))
            val packed=R76AptStorageReview.owners.count{R87PersistentContent.packedAvailable(app,it)}
            log.appendLine("FINAL_PACKED_AVAILABLE="+packed+"/7")
            log.appendLine("PERMANENT_EXPO_RUST_SEED=NOT_TESTED; R2_DISTRIBUTION=NOT_TESTED; SIX_GB_SCOPE=IDLE_PRIVATE_LOGICAL_BYTES")
            log.appendLine("FINAL_CANDIDATE="+(if(projectGate(projects)&&packed==7&&status=="PASS")"PASS" else "REVIEW_REQUIRED"))
            log.appendLine("SCOPE=PRIVATE_DATA_NOT_APK_OR_EXTERNAL_FILES; BLOCK_SUM_MAY_OVERLAP; AUTO_BUILD_DISPATCH=NOT_TESTED; TARGET_DEVICE_EXECUTION=NOT_TESTED; MAIN_PROMOTION=NO")
            progress(18,18)
        } catch(e:CancellationException){throw e}
          catch(e:Exception){log.appendLine("R89_MEASUREMENT=FAIL TYPE="+e.javaClass.simpleName+"\nFINAL_CANDIDATE=REVIEW_REQUIRED; MAIN_PROMOTION=NO")}
        return log.toString()
    }
}
