package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.LinkOption

/**
 * R540 research-only bridge to the actual R87 storage materializers.
 * Termux central two-hop chains are distinct from Crest's inode format.
 * Authenticate raw source seal, require independent backing files, then
 * verify the exact projected inventory. Never rewrite legacy seals or
 * route production commands to an unpublished scratch copy.
 */
internal object R540TermuxCopySeal {
    internal data class Proof(val sourceSeal:String,val projectedDigest:String,val rebased:Int)
    private val nofollow=LinkOption.NOFOLLOW_LINKS
    private fun checkedRoot(root:File):java.nio.file.Path {
        RecoveryPathAnchor.check(root)
        val path=root.toPath()
        require(path.isAbsolute && path==path.normalize() && Files.isDirectory(path,nofollow))
        require(path==path.toRealPath()){"R540_TERMUX_NONCANONICAL_ROOT"}
        return path
    }

    internal fun verifyAndRebase(source:File,clone:File,seal:String,canceled:()->Unit={},
        expectedRaw:Map<String,RuntimeGenerationStore.Entry>?=null,fast:R609Scratch?=null):Proof {
        val original=checkedRoot(source)
        val copy=checkedRoot(clone)
        require(original!=copy && !original.startsWith(copy) && !copy.startsWith(original))
        require(seal.matches(Regex("[0-9a-f]{64}")))
        val store=RuntimeGenerationStore(clone)
        val before=fast?.inventory(clone,canceled)?:store.acceptanceInventory(canceled)
        require(store.treeDigest(before)==seal){"R540_TERMUX_RAW_SEAL_MISMATCH"}
        if(expectedRaw!=null)require(before==expectedRaw){"R78B_CLONE_MISMATCH"}
        val sourceStore=original.resolve(".l2s")
        val cloneStore=copy.resolve(".l2s")
        require(before[".l2s"]?.kind=="directory")
        val expected=if(fast==null)before.toMutableMap() else mutableMapOf<String,RuntimeGenerationStore.Entry>()
        var changed=0
        for((relative,entry) in before){
            canceled()
            if(relative.startsWith(".l2s/") && entry.kind=="file"){
                require(Files.isRegularFile(original.resolve(relative),nofollow) &&
                    Files.isRegularFile(copy.resolve(relative),nofollow) &&
                    !Files.isSameFile(original.resolve(relative),copy.resolve(relative))){"R540_TERMUX_SHARED_BACKING"}
            }
            if(entry.kind!="link")continue
            val old=Paths.get(entry.digest)
            if(old.isAbsolute && old.parent==sourceStore){
                require(old==old.normalize() && old.fileName.toString().startsWith(".l2s."))
                expected[relative]=entry.copy(digest=cloneStore.resolve(old.fileName).toString())
                changed++
            }else{
                require(old.parent?.fileName?.toString()!=".l2s" &&
                    old.fileName?.toString()?.startsWith(".l2s.")!=true &&
                    !(old.isAbsolute && (old.normalize().startsWith(original) || old.normalize().startsWith(copy)))){"R540_TERMUX_FOREIGN_LINK"}
            }
        }
        require(changed>0){"R540_TERMUX_NO_LINKS"}
        canceled()
        // Exact group shape, member counts and foreign targets checked by
        // the same Java implementation used in physical Research 3.
        val count=TermuxLinkRebase.rebase(copy,listOf(original))
        require(count==changed){"R540_TERMUX_REBASE_COUNT"}
        val actual=fast?.inventory(clone,canceled)?:store.acceptanceInventory(canceled)
        require(if(fast==null)actual==expected else R610Layers.matches(before,expected,actual,true,canceled)){"R540_TERMUX_PROJECTION_MISMATCH"}
        fast?.bind(clone,actual)
        return Proof(seal,store.treeDigest(actual),count)
    }

    internal suspend fun <T> withVerifiedCopy(root:File,cas:File,plan:R87PersistentContent.Plan,scratch:File,
        fast:Boolean,canceled:()->Unit={},action:suspend(File,File,Proof)->T):T {
        require(plan.entries.keys.none{it==".l2s"||it.startsWith(".l2s/")}){"R540_TERMUX_STORE_PACK_FORBIDDEN"}
        val checked:suspend(File,File)->T={clone,workspace->
            val proof=verifyAndRebase(root,clone,plan.seal,canceled)
            action(clone,workspace,proof)
        }
        return if(fast)R87PersistentContent.withDisposableCopy(root,cas,plan,scratch,canceled,action=checked)
        else R87PersistentContent.withRestoredCopy(root,cas,plan,scratch,canceled,action=checked)
    }
}
