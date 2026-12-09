package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

/** R544 read-only planner over explicitly selected sealed owner inventories.
 * Never follows links, changes seals, deduplicates live inodes or removes files.
 * Estimated savings are not measured filesystem usage. */
internal object R544StoragePlan {
    data class Item(val owner:OfflineModuleId,val relative:String,val digest:String,
        val logical:Long,val allocated:Long,val inode:String)
    data class Summary(val logical:Long,val uniqueAllocated:Long,val unknownAllocated:Int,
        val duplicateLogicalUpperBound:Long,val candidateGroups:Int)
    fun summarize(items:List<Item>):Summary {
        require(items.size<=1000000)
        require(items.all{it.logical>=0 && it.allocated>=-1 && it.inode.isNotBlank() &&
            it.digest.matches(Regex("[a-f0-9]{64}"))})
        require(items.map{it.owner to it.relative}.distinct().size==items.size)
        val byInode=items.groupBy{it.inode}
        require(byInode.values.all{v->v.all{it.logical==v.first().logical && it.digest==v.first().digest && it.allocated==v.first().allocated}})
        val unique=byInode.values.map{it.first()}
        val groups=unique.filter{it.logical>=1024L*1024 && R259ReviewedTools.category(it.relative,it.digest,it.logical)!=null}
            .groupBy{it.digest to it.logical}.values.filter{it.size>1}
        return Summary(items.fold(0L){a,b->Math.addExact(a,b.logical)},
            unique.filter{it.allocated>=0}.fold(0L){a,b->Math.addExact(a,b.allocated)},
            unique.count{it.allocated<0},groups.fold(0L){a,g->Math.addExact(a,Math.multiplyExact(g.first().logical,(g.size-1).toLong()))},groups.size)
    }
    /** Caller must hold family mutation lease and pass only already verified roots.
     * Every file is re-identified from the sealed inventory; no project storage. */
    fun inspect(owner:OfflineModuleId,root:File,inventory:Map<String,RuntimeGenerationStore.Entry>,
        protected:Set<String>,canceled:()->Unit={}):List<Item> {
        RecoveryPathAnchor.check(root)
        val result=ArrayList<Item>()
        for((relative,e) in inventory){
            canceled()
            if(e.kind!="file" || relative in protected)continue
            val f=File(root,relative)
            RecoveryPathAnchor.check(f)
            require(f.absoluteFile.toPath().normalize().startsWith(root.absoluteFile.toPath()))
            val attrs=Files.readAttributes(f.toPath(),BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
            require(attrs.isRegularFile && attrs.size()==e.size)
            val key=requireNotNull(attrs.fileKey()).toString()
            val allocated=RuntimeFileClone.allocatedBytes(f.path)
            result.add(Item(owner,relative,e.digest,e.size,allocated,key))
        }
        return result
    }
}
