package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import android.content.Context

/** R544 read-only planner over explicitly selected sealed owner inventories.
 * Never follows links, changes seals, deduplicates live inodes or removes files.
 * Estimated savings are not measured filesystem usage. */
internal object R544StoragePlan {
    data class Item(val owner:OfflineModuleId,val relative:String,val digest:String,
        val logical:Long,val allocated:Long,val inode:String,val protectedEvidence:Boolean=false)
    data class Summary(val logical:Long,val uniqueAllocated:Long,val unknownAllocated:Int,
        val duplicateLogicalUpperBound:Long,val candidateGroups:Int)
    fun summarize(items:List<Item>,protectedInodes:Set<String> = items.filter{it.protectedEvidence}.map{it.inode}.toSet()):Summary {
        require(items.size<=1000000)
        require(items.all{it.logical>=0 && it.allocated>=-1 && it.inode.isNotBlank() &&
            it.digest.matches(Regex("[a-f0-9]{64}"))})
        require(items.map{it.owner to it.relative}.distinct().size==items.size)
        val measured=items.filter{!it.protectedEvidence && it.inode !in protectedInodes}
        val byInode=measured.groupBy{it.inode}
        require(byInode.values.all{v->v.all{it.logical==v.first().logical && it.digest==v.first().digest && it.allocated==v.first().allocated}})
        val unique=byInode.values.map{it.first()}
        // An inode with mixed reviewed/unreviewed aliases is not eligible.
        // Do not let inventory traversal order change the savings estimate.
        val groups=byInode.values.filter{aliases->aliases.all{
            it.logical>=1024L*1024 && R259ReviewedTools.category(it.relative,it.digest,it.logical)!=null
        }}.map{it.first()}
            .groupBy{it.digest to it.logical}.values.filter{it.size>1}
        return Summary(measured.fold(0L){a,b->Math.addExact(a,b.logical)},
            unique.filter{it.allocated>=0}.fold(0L){a,b->Math.addExact(a,b.allocated)},
            unique.count{it.allocated<0},groups.fold(0L){a,g->Math.addExact(a,Math.multiplyExact(g.first().logical,(g.size-1).toLong()))},groups.size)
    }
    /** Explicitly requested diagnostic only; use the existing family lease
     * and original stage seals. The stage may be selected or rollback, but
     * neither can be modified by this read-only inspection. */
    fun stageReport(context:Context,stageId:String,canceled:()->Unit={}):String {
        check(com.appforge.studio.BuildConfig.DEBUG)
        val stage=R540MigrationStage.reopen(context,stageId)
        val home=stage.checkedHome(context)
        return BuildModuleUsage.mutationLease().use {
            RuntimeMutationLock.acquire(requireNotNull(home.parentFile)).use {
                val selection=R540SelectionStore(home.parentFile!!).read()
                val stages=R540MigrationStage.existingStageIds(context)
                val all=ArrayList<Item>()
                val ownerIds=ArrayList<OfflineModuleId>()
                val projected=linkedMapOf<OfflineModuleId,R549ToolProjection.Plan>()
                for(id in R540MigrationStage.order.filter{it !in setOf(OfflineModuleId.FAST_HTML,OfflineModuleId.WINDOWS_PORTABLE)}){
                    canceled()
                    val root=stage.rootForEvidence(context,id)
                    // Reuse the exact already verified inventory. The independent
                    // post-inspection seal check below is still mandatory.
                    val snapshot=stage.stableInventory(context,id,canceled)
                    val expected=snapshot.digest
                    val inventory=snapshot.entries
                    R549ToolProjection.read(root)?.let{projected[id]=it}
                    val protected=IsolatedModuleInstallerV3.protectedEvidencePaths(id).flatMap{rel->
                        val f=File(root,rel).canonicalFile
                        require(f.toPath().startsWith(root.toPath()))
                        listOf(rel,f.relativeTo(root).invariantSeparatorsPath)
                    }.toSet()
                    val items=inspect(id,root,inventory,protected,canceled)
                    all.addAll(items);require(all.size<=1000000)
                    ownerIds.add(id)
                    require(stage.stableDigest(context,id,canceled)==expected){"R544_STAGE_SEAL_CHANGED"}
                }
                require(R540SelectionStore(home.parentFile!!).read()==selection){"R544_SELECTION_CHANGED"}
                val protectedInodes=all.filter{it.protectedEvidence}.map{it.inode}.toSet()
                val byOwner=all.groupBy{it.owner}
                val owners=ownerIds.associateWith{id->summarize(byOwner[id].orEmpty(),protectedInodes)}
                val result=summarize(all,protectedInodes)
                val references=R548ToolReferencePlan.analyze(all,protectedInodes,canceled)
                val archives=R548ArchiveRetentionReview.report(RecoveryPathAnchor.checkedAndroidPath(context.noBackupFilesDir),
                    R70SharedArchives.pins(context),stages,selection,canceled)
                val projectedRetention=R549ReferenceCensus.report(context,stages,selection,canceled)
                require(R540MigrationStage.existingStageIds(context)==stages &&
                    R540SelectionStore(home.parentFile!!).read()==selection){"R548_STAGE_SET_CHANGED"}
                buildString {
                    appendLine("APPFORGE_R544_STORAGE_V1")
                    appendLine("STAGE="+stageId)
                    appendLine("SCOPE=UNPROTECTED_SEALED_ROOT_REGULAR_FILES")
                    appendLine("PROTECTED_INODES_EXCLUDED="+protectedInodes.size)
                    appendLine("EXTERNAL_HARDLINKS=NOT_MEASURED")
                    appendLine("OWNERS="+owners.size+"/8")
                    for((id,v) in owners)appendLine("OWNER="+id.name+" LOGICAL="+v.logical+" ALLOCATED="+v.uniqueAllocated+" UNKNOWN="+v.unknownAllocated)
                    appendLine("LOGICAL_BYTES="+result.logical)
                    appendLine("KNOWN_ALLOCATED_BYTES="+result.uniqueAllocated)
                    appendLine("UNKNOWN_ALLOCATED_INODES="+result.unknownAllocated)
                    appendLine("DUPLICATE_LOGICAL_UPPER_BOUND="+result.duplicateLogicalUpperBound)
                    appendLine("DUPLICATE_GROUPS="+result.candidateGroups)
                    appendLine("REFLINK_SHARED_EXTENTS=NOT_MEASURED")
                    val projectedEntries=projected.values.flatMap{it.entries.values}
                    appendLine("R549_PROJECTED_PATHS="+projectedEntries.size+" LOGICAL_BYTES="+projectedEntries.sumOf{it.size}+
                        " REFERENCED_UNIQUE_LOGICAL_BYTES="+projectedEntries.distinctBy{it.digest}.sumOf{it.size})
                    for((owner,plan) in projected)appendLine("R549_PROJECTED_OWNER="+owner.name+" FILES="+plan.entries.size+
                        " LOGICAL_BYTES="+plan.entries.values.sumOf{it.size})
                    appendLine("R549_PROJECTED_STORE_SCOPE=REFERENCED_OBJECTS_ONLY GC=DISABLED")
                    references.lines().forEach{appendLine(it)}
                    archives.forEach{appendLine(it)}
                    projectedRetention.forEach{appendLine(it)}
                    appendLine("USER_DATA_MUTATION=NO")
                    appendLine("ROOT_MUTATION=NO")
                    appendLine("ACTIVATION=NO")
                    appendLine("R544_STORAGE=PASS")
                }
            }
        }
    }

    /** Caller must hold family mutation lease and pass only already verified roots.
     * Every file is re-identified from the sealed inventory; no project storage. */
    fun inspect(owner:OfflineModuleId,root:File,inventory:Map<String,RuntimeGenerationStore.Entry>,
        protected:Set<String>,canceled:()->Unit={}):List<Item> {
        RecoveryPathAnchor.check(root)
        val result=ArrayList<Item>()
        for((relative,e) in inventory){
            canceled()
            if(e.kind!="file")continue
            val f=File(root,relative)
            RecoveryPathAnchor.check(f)
            require(f.absoluteFile.toPath().normalize().startsWith(root.absoluteFile.toPath()))
            val attrs=Files.readAttributes(f.toPath(),BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
            require(attrs.isRegularFile && attrs.size()==e.size)
            val key=requireNotNull(attrs.fileKey()).toString()
            val allocated=RuntimeFileClone.allocatedBytes(f.path)
            result.add(Item(owner,relative,e.digest,e.size,allocated,key,relative in protected))
        }
        return result
    }
}
