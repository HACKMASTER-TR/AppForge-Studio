package com.appforge.studio.build

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.storage.StorageManager
import com.appforge.studio.BuildConfig
import com.appforge.studio.terminal.LinuxArchitecture
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Re-encode exact existing content-addressed objects, never change a root,
 * manifest, reference, selection, archive or quarantine. Existing decoder
 * accepts raw and gzip under the same original SHA-256 identity. */
internal object R553StorageOptimization {
    const val TARGET=6_000_000_000L
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val sha=Regex("[0-9a-f]{64}")
    internal data class ObjectRef(val digest:String,val size:Long)
    internal data class Result(val examined:Int,val compressed:Int,val storedBefore:Long,val storedAfter:Long,
        val allocatedBefore:Long?,val allocatedAfter:Long?,val smallCompressed:Int=0)
    internal data class AppSize(val app:Long,val data:Long,val cache:Long){
        val total:Long get()=Math.addExact(app,data)
    }
    internal fun appSize(app:Context):AppSize?=runCatching{
        val manager=requireNotNull(app.getSystemService(StorageManager::class.java))
        val stats=requireNotNull(app.getSystemService(StorageStatsManager::class.java))
            .queryStatsForUid(manager.getUuidForPath(File(app.applicationInfo.dataDir)),app.applicationInfo.uid)
        AppSize(stats.appBytes,stats.dataBytes,stats.cacheBytes).also{
            require(it.app>=0 && it.data>=0 && it.cache>=0)
        }
    }.getOrNull()
    internal fun reencode(dir:File,refs:List<ObjectRef>,check:()->Unit={},progress:(Int,Int)->Unit={_,_->}):Result{
        RecoveryPathAnchor.check(dir)
        require(Files.isDirectory(dir.toPath(),nf))
        require(refs.size<=1_000_000 && refs.all{sha.matches(it.digest) && it.size in 1..(2L*1024*1024*1024)})
        val grouped=refs.groupBy{it.digest}
        require(grouped.values.all{v->v.all{it.size==v.first().size}}){"R553_OBJECT_SIZE_CONFLICT"}
        val objects=grouped.values.map{it.first()}.sortedByDescending{it.size}
        var before=0L;var after=0L;var allocatedBefore=0L;var allocatedAfter=0L
        var measured=true;var compressed=0;var smallCompressed=0
        for((index,ref) in objects.withIndex()){
            check()
            val file=File(dir,ref.digest)
            RecoveryPathAnchor.check(file)
            require(Files.isRegularFile(file.toPath(),nf)){"R553_OBJECT_INVALID"}
            check()
            val previous=file.length()
            before=Math.addExact(before,previous)
            val ab=RuntimeFileClone.allocatedBytes(file.path)
            if(ab<0)measured=false else allocatedBefore=Math.addExact(allocatedBefore,ab)
            // Do not modify hardlinked or unknown-link-count objects.
            if(previous==ref.size && ref.size>=128L*1024 && R549UbuntuContent.independent(file)){
                // The codec verifies the original before compression and
                // verifies both original and new encoding before publishing.
                val gain=R91PackedObject.compressCandidate(file,ref.size,ref.digest,check)
                if(gain>0){
                    compressed++
                    require(R91PackedObject.valid(file,ref.size,ref.digest,canceled=check)){"R553_OBJECT_POSTCHECK"}
                }
            }else if(previous==ref.size && ref.size in 16L*1024 until 128L*1024 && R549UbuntuContent.independent(file)){
                val gain=R91PackedObject.compressSmallCandidate(file,ref.size,ref.digest,check)
                if(gain>0){
                    compressed++;smallCompressed++
                    require(R91PackedObject.valid(file,ref.size,ref.digest,canceled=check)){"R553_OBJECT_POSTCHECK"}
                }
            }else{
                // Unchanged objects have one content verification.
                require(R91PackedObject.valid(file,ref.size,ref.digest,canceled=check)){"R553_OBJECT_INVALID"}
            }
            check()
            check()
            require(file.length()<=previous)
            after=Math.addExact(after,file.length())
            val aa=RuntimeFileClone.allocatedBytes(file.path)
            if(aa<0)measured=false else allocatedAfter=Math.addExact(allocatedAfter,aa)
            progress(index+1,objects.size)
        }
        return Result(objects.size,compressed,before,after,allocatedBefore.takeIf{measured},allocatedAfter.takeIf{measured},smallCompressed)
    }
    internal fun run(context:Context,approved:Boolean,check:()->Unit={},progress:(String)->Unit={}):String{
        require(BuildConfig.DEBUG && approved)
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            R549ScratchLifecycle.requireNoDiagnosticScratch(app)
            val ids=R540MigrationStage.existingStageIds(app)
            require(ids.isNotEmpty())
            val homes=ids.map{R540MigrationStage.reopen(app,it).checkedHome(app)}
            val family=requireNotNull(homes.first().parentFile)
            RuntimeMutationLock.acquire(family).use{
                val production=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(android.os.Build.SUPPORTED_ABIS.toList()))
                val cas=R549ToolProjection.directory(app)
                val plans=linkedMapOf<File,R549ToolProjection.Plan>()
                val refs=ArrayList<ObjectRef>()
                val before=appSize(app)
                val freeBefore=app.noBackupFilesDir.usableSpace
                for(home in homes){
                    check()
                    val journal=requireNotNull(R549UpdateTransaction.read(home))
                    require(journal.completed==R548EngineSpec.installOrder)
                    val route=R549MixedGeneration.read(home)
                    if(route!=null)require(route.donor in ids)
                    for(spec in R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}){
                        check()
                        val generation=R540PathStableGeneration.open(home,spec.id,arch)
                        if(route?.refs?.any{it.owner==spec.id}==true){
                            require(!Files.exists(generation.root.toPath(),nf))
                            continue
                        }
                        progress("VERIFY_"+spec.id.name)
                        val inventory=generation.verifiedInventory(check)
                        // First bind manifest to the verified physical root.
                        // Content bytes are checked once per unique reference
                        // in reencode, not separately for every root.
                        val plan=R549ToolProjection.verifyManifest(generation.root,inventory.entries)?:continue
                        plans[generation.root]=plan
                        refs.addAll(plan.entries.values.map{ObjectRef(it.digest,it.size)})
                        require(refs.size<=1_000_000)
                    }
                }
                require(R540MigrationStage.existingStageIds(app)==ids && R540SelectionStore(family).read()==production &&
                    R540SelectionStore(family,rehearsal=true).read()==rehearsal)
                progress("COMPRESS")
                val result=reencode(cas,refs,check){done,total->progress("COMPRESS_"+done+"/"+total)}
                for((root,plan) in plans){check();require(R549ToolProjection.read(root)==plan)}
                require(R540MigrationStage.existingStageIds(app)==ids && R540SelectionStore(family).read()==production &&
                    R540SelectionStore(family,rehearsal=true).read()==rehearsal)
                R549ScratchLifecycle.requireNoDiagnosticScratch(app)
                val after=appSize(app)
                val freeAfter=app.noBackupFilesDir.usableSpace
                buildString{
                    appendLine("R553_STORAGE_OPTIMIZATION=PASS")
                    appendLine("R553_STORAGE_TARGET_BYTES="+TARGET)
                    appendLine("R553_STORAGE_SCOPE=VERIFIED_REFERENCED_CAS_OBJECTS_ONLY")
                    appendLine("R553_COMPRESSION_POLICY=GZIP_BEST_COMPRESSION_MIN_INPUT_131072_MIN_GAIN_4096")
                    appendLine("R578_SMALL_CAS_POLICY=GZIP_BEST_COMPRESSION_MIN_INPUT_16384_MIN_GAIN_4096")
                    appendLine("R578_SMALL_CAS_COMPRESSED="+result.smallCompressed)
                    appendLine("R553_OBJECTS_EXAMINED="+result.examined)
                    appendLine("R553_REFERENCE_COLLECTION=MANIFEST_AND_ROOT_SEAL")
                    appendLine("R553_OBJECT_VERIFICATION=UNIQUE_REENCODE_PASS")
                    appendLine("R553_UNCHANGED_OBJECT_CONTENT_CHECK=ONCE_OR_CODEC_PREFLIGHT")
                    appendLine("R553_CHANGED_ENCODING_POSTCHECK=REQUIRED")
                    appendLine("R553_OBJECTS_COMPRESSED="+result.compressed)
                    appendLine("R553_CAS_STORED_BYTES_BEFORE="+result.storedBefore)
                    appendLine("R553_CAS_STORED_BYTES_AFTER="+result.storedAfter)
                    appendLine("R553_CAS_STORED_BYTES_SAVED="+(result.storedBefore-result.storedAfter))
                    appendLine("R553_CAS_ALLOCATED_BEFORE="+(result.allocatedBefore?.toString()?:"UNKNOWN"))
                    appendLine("R553_CAS_ALLOCATED_AFTER="+(result.allocatedAfter?.toString()?:"UNKNOWN"))
                    appendLine("R553_APP_TOTAL_BEFORE="+(before?.total?.toString()?:"UNKNOWN"))
                    appendLine("R553_APP_TOTAL_AFTER="+(after?.total?.toString()?:"UNKNOWN"))
                    appendLine("R553_APP_DATA_AFTER="+(after?.data?.toString()?:"UNKNOWN"))
                    appendLine("R553_APP_CACHE_AFTER="+(after?.cache?.toString()?:"UNKNOWN"))
                    appendLine("R553_STORAGE_TARGET="+(if(after==null)"NOT_MEASURED" else if(after.total<=TARGET)"MET" else "NOT_MET"))
                    appendLine("R553_FREE_BEFORE="+freeBefore)
                    appendLine("R553_FREE_AFTER="+freeAfter)
                    appendLine("R553_FREE_DELTA_SCOPE=DEVICE_WIDE_NOT_ATTRIBUTABLE")
                    appendLine("R553_ROOT_MUTATION=NO")
                    appendLine("R553_QUARANTINE_MUTATION=NO")
                    appendLine("R553_GC=NOT_RUN")
                    appendLine("PRODUCTION_ACTIVATION=NO")
                }
            }
        }
    }
}
