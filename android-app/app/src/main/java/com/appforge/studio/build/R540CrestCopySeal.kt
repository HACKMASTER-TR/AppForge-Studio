package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.LinkOption

/**
 * Unpublished Crest research copies only. This adapter authenticates the old
 * raw R87 seal first, verifies the exact allowed link projection, and does not
 * rewrite any generation seal. A disposable copy is deleted on any failure.
 * No production dispatcher or legacy generation transaction uses this adapter.
 */
internal object R540CrestCopySeal {
    internal data class Proof(val sourceSeal:String,val projectedDigest:String,val rebased:Int)
    private val nofollow=LinkOption.NOFOLLOW_LINKS

    private fun checkedRoot(root:File):java.nio.file.Path {
        RecoveryPathAnchor.check(root)
        val path=root.toPath()
        require(path.isAbsolute && path==path.normalize() && Files.isDirectory(path,nofollow))
        require(path==path.toRealPath()){"R540_CREST_NONCANONICAL_ROOT"}
        return path
    }

    /** Called exclusively on a stopped, independently owned R87 scratch clone
     * from its locked verified-copy callback, never an active or rollback root. */
    internal fun verifyAndRebase(source:File,clone:File,seal:String,canceled:()->Unit={}):Proof {
        val original=checkedRoot(source)
        val copy=checkedRoot(clone)
        require(original!=copy && !original.startsWith(copy) && !copy.startsWith(original))
        require(seal.matches(Regex("[0-9a-f]{64}")))
        val store=RuntimeGenerationStore(clone)
        val before=store.acceptanceInventory(canceled)
        require(store.treeDigest(before)==seal){"R540_CREST_RAW_SEAL_MISMATCH"}
        val sourceStore=original.resolve(".l2s")
        val cloneStore=copy.resolve(".l2s")
        require(before[".l2s"]?.kind=="directory")
        val expected=before.toMutableMap()
        val groups=mutableMapOf<String,Int>()
        for((relative,entry) in before){
            canceled()
            if(entry.kind!="link")continue
            val old=Paths.get(entry.digest)
            val parent=old.parent
            if(old.isAbsolute && parent==sourceStore){
                require(old==old.normalize())
                val name=old.fileName.toString()
                val data=".l2s/"+name
                require(name.matches(Regex("\\.l2s\\.(0|[1-9][0-9]{0,19})")) &&
                    before[data]?.kind=="file" && !relative.startsWith(".l2s/")){"R540_CREST_BACKING_INVALID"}
                groups[name]=(groups[name]?:0)+1
                expected[relative]=entry.copy(digest=cloneStore.resolve(name).toString())
            }else{
                // Legacy per-directory emulation and unknown host aliases
                // are not covered by this central-store research contract.
                require(parent?.fileName?.toString()!=".l2s" &&
                    old.fileName?.toString()?.startsWith(".l2s.")!=true &&
                    !(old.isAbsolute && (old.normalize().startsWith(original) || old.normalize().startsWith(copy)))){"R540_CREST_FOREIGN_LINK"}
            }
        }
        require(groups.isNotEmpty()){"R540_CREST_NO_GROUPS"}
        for((name,count) in groups){
            canceled()
            val prefix=".l2s/"+name+"."
            val markers=before.filterKeys{it.startsWith(prefix)}
            require(markers.size==1 && markers.values.single().kind=="file" &&
                markers.keys.single()==prefix+count.toString().padStart(4,'0')){"R540_CREST_GROUP_COUNT_MISMATCH"}
            val data=".l2s/"+name
            require(Files.isRegularFile(original.resolve(data),nofollow) &&
                Files.isRegularFile(copy.resolve(data),nofollow) &&
                !Files.isSameFile(original.resolve(data),copy.resolve(data))){"R540_CREST_SHARED_BACKING"}
        }
        canceled()
        val count=L2sRebase.rebase(copy,listOf(original))
        require(count==groups.values.sum()){"R540_CREST_REBASE_COUNT"}
        val actual=store.acceptanceInventory(canceled)
        require(actual==expected){"R540_CREST_PROJECTION_MISMATCH"}
        return Proof(seal,store.treeDigest(actual),count)
    }

    /** Use the real R87 journaled or disposable materializer. No raw callback
     * receives an unrebased Crest tree. .l2s objects are retained, never packed
     * by this research adapter. Existing legacy methods remain untouched. */
    internal suspend fun <T> withVerifiedCopy(root:File,cas:File,plan:R87PersistentContent.Plan,scratch:File,
        fast:Boolean,canceled:()->Unit={},action:suspend(File,File,Proof)->T):T {
        require(plan.entries.keys.none{it==".l2s"||it.startsWith(".l2s/")}){"R540_CREST_STORE_PACK_FORBIDDEN"}
        val checked:suspend(File,File)->T={clone,workspace->
            val proof=verifyAndRebase(root,clone,plan.seal,canceled)
            action(clone,workspace,proof)
        }
        return if(fast)R87PersistentContent.withDisposableCopy(root,cas,plan,scratch,canceled,action=checked)
        else R87PersistentContent.withRestoredCopy(root,cas,plan,scratch,canceled,action=checked)
    }
}
