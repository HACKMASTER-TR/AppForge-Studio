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
            it.inode.isNotBlank() && R259ReviewedTools.category(it.relative,it.sha,it.bytes)==it.category})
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
    enum class Mode { STORAGE, NATIVE, EXPO, FULL }
    suspend fun run(app:Context,canceled:()->Unit={},mode:Mode=Mode.FULL,progress:(Int,Int)->Unit={_,_->}):String {
        val log=StringBuilder("AppForge R240–R269 — combined verified storage optimization\n")
        log.appendLine("R269_MODE="+mode.name)
        val total=when(mode){Mode.STORAGE->4;Mode.NATIVE,Mode.EXPO->2;Mode.FULL->8}
        val before=app.noBackupFilesDir.usableSpace
        try {
            if(mode==Mode.STORAGE) {
                log.append(R109Blocks.inventory(app.noBackupFilesDir,canceled))
                progress(1,total)
                log.append(R139StorageProbe.sample(app,"BEFORE",canceled))
                log.append(R87PersistentContent.extendForR89(app,canceled,r259=true))
                progress(2,total)
                log.append(R87PersistentContent.rootfsCacheForR249(app,canceled))
                log.appendLine("R269_ROLLBACK_REPACK=NOT_REPEATED; TAR_RESCAN=NOT_REPEATED")
                progress(3,total)
                log.append(R109Blocks.inventory(app.noBackupFilesDir,canceled))
                log.append(R139StorageProbe.sample(app,"AFTER",canceled))
            }
            log.appendLine("ROLLBACK_COPIES=UNCHANGED; TAR_ENTRY_REFERENCES=RETAINED; ZSTD=NOT_APPLIED; R109_BLOCK_TRIAL=NOT_REPEATED; XZ_TRIAL=NOT_REPEATED")
        } catch(e:CancellationException){throw e}
          catch(e:Exception){
            val safe=e.message?.takeIf{it.matches(Regex("R(87|89|91|99|109|119|129|139|209|219|229|239|249|259|269)_[A-Z0-9_]+"))}?:"UNSPECIFIED"
            log.appendLine("R89_EXTENSION=FAIL TYPE="+e.javaClass.simpleName+" REASON="+safe)
            log.appendLine("FINAL_CANDIDATE=BLOCKED; RECOVERY=R87_RESUME_OR_RESTORE; MAIN_PROMOTION=NO")
            return log.toString()
        }
        val projects=when(mode) {
            Mode.STORAGE->"R129_PROJECT_MATRIX=NOT_RUN\n"
            Mode.NATIVE->R88ProjectMatrix.run(app,canceled,selected=setOf(OfflineModuleId.EXPO_REACT_NATIVE),nativeOnly=true){n,_->progress(n,total)}
            Mode.EXPO->R88ProjectMatrix.run(app,canceled,selected=setOf(OfflineModuleId.EXPO_REACT_NATIVE)){n,_->progress(n,total)}
            Mode.FULL->R88ProjectMatrix.run(app,canceled){n,_->progress(n,total)}
        }
        log.append(projects)
        canceled()
        // A targeted check must never authorize full acceptance.
        if(mode==Mode.EXPO || mode==Mode.NATIVE) {
            log.appendLine("FINAL_CANDIDATE=REVIEW_REQUIRED; STORAGE_SCAN=NOT_RUN; MAIN_PROMOTION=NO")
            progress(total,total)
            return log.toString()
        }
        try {
            val report=R69StorageInventory.scan(File(app.applicationInfo.dataDir),canceled)
            log.appendLine("PRIVATE_DATA_LOGICAL_BYTES="+report.logicalBytes+" ALLOCATED_BLOCK_SUM="+(report.allocatedBlockSum?.toString()?:"UNKNOWN"))
            log.appendLine("SCAN_COMPLETE="+(!report.incomplete)+" UNKNOWN_INODE="+report.identityUnknown+" SKIPPED="+report.skipped)
            log.appendLine("REMAINING_DUPLICATE_GROUPS="+report.duplicateGroups+" REMAINING_LOGICAL_EXCESS="+report.logicalExtraBytes)
            for(group in report.duplicates) {
                log.appendLine("R90_RESIDUAL SHA256="+group.sha256+" BYTES_PER_FILE="+group.bytesPerFile+" COPIES="+group.copies+" LOGICAL_EXCESS="+group.logicalExtraBytes)
                val namespaces=group.evidence.groupingBy{it.namespace}.eachCount().toSortedMap()
                log.appendLine("R219_RESIDUAL_NAMESPACE SHA256="+group.sha256+" COPIES_SHOWN="+group.evidence.size+" GROUP_COPIES="+group.copies+" NAMESPACES="+namespaces.entries.joinToString(","){it.key+":"+it.value})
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
            log.appendLine("FINAL_CANDIDATE="+(if(mode==Mode.FULL&&projectGate(projects)&&packed==7&&status=="PASS")"PASS" else "REVIEW_REQUIRED"))
            log.appendLine("SCOPE=PRIVATE_DATA_NOT_APK_OR_EXTERNAL_FILES; BLOCK_SUM_MAY_OVERLAP; AUTO_BUILD_DISPATCH=NOT_TESTED; TARGET_DEVICE_EXECUTION=NOT_TESTED; MAIN_PROMOTION=NO")
            progress(total,total)
        } catch(e:CancellationException){throw e}
          catch(e:Exception){log.appendLine("R89_MEASUREMENT=FAIL TYPE="+e.javaClass.simpleName+"\nFINAL_CANDIDATE=REVIEW_REQUIRED; MAIN_PROMOTION=NO")}
        return log.toString()
    }
}
