package com.appforge.studio.build

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/** Atomic selection metadata only. No build dispatch or approval policy is wired here.
 * The caller must hold the app mutation lease and independently verify the complete
 * generation and its evidence. Legacy is null; rollback never deletes a root. */
internal class R540SelectionStore(private val parent:File,private val rehearsal:Boolean=false) {
    internal data class Ref(val stage:String,val proofSha256:String)
    internal data class State(val revision:Long,val current:Ref?,val previous:Ref?)
    private val pointer=File(parent,if(rehearsal)"r549-selection-rehearsal-v1.txt" else "selection-v1.txt")
    private val header=if(rehearsal)"R549_SELECTION_REHEARSAL_V1" else "R540_SELECTION_V1"
    private val stagePattern=Regex("stage-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val hashPattern=Regex("[0-9a-f]{64}")

    private fun checkParent() {
        RecoveryPathAnchor.check(parent)
        require(parent.isDirectory && parent.name=="r540-migration-v1")
        RecoveryPathAnchor.check(pointer)
    }
    private fun checkRef(ref:Ref) {
        require(stagePattern.matches(ref.stage) && hashPattern.matches(ref.proofSha256))
        val root=File(parent,ref.stage)
        RecoveryPathAnchor.check(root)
        require(Files.isDirectory(root.toPath(),LinkOption.NOFOLLOW_LINKS))
    }
    private fun encode(ref:Ref?):String=ref?.let{it.stage+" "+it.proofSha256} ?: "LEGACY"
    private fun decode(text:String):Ref? {
        if(text=="LEGACY")return null
        val fields=text.split(' ')
        require(fields.size==2)
        return Ref(fields[0],fields[1]).also(::checkRef)
    }
    private fun bytes(state:State)=listOf(header,state.revision.toString(),
        encode(state.current),encode(state.previous)).joinToString("\n",postfix="\n").toByteArray(Charsets.UTF_8)

    /** A missing pointer is the initial legacy state; a damaged pointer is not. */
    fun read():State {
        checkParent()
        if(!Files.exists(pointer.toPath(),LinkOption.NOFOLLOW_LINKS))return State(0,null,null)
        require(Files.isRegularFile(pointer.toPath(),LinkOption.NOFOLLOW_LINKS) && pointer.length() in 1..1024)
        val raw=pointer.readBytes()
        val lines=raw.toString(Charsets.UTF_8).split('\n')
        require(lines.size==5 && lines[0]==header && lines[4].isEmpty())
        val revision=lines[1].toLong()
        require(revision>0)
        val state=State(revision,decode(lines[2]),decode(lines[3]))
        require((state.current?.stage!=state.previous?.stage ||
            (rehearsal && state.current==null && state.previous==null)) && raw.contentEquals(bytes(state)))
        return state
    }

    private fun write(state:State,beforeRename:()->Unit) {
        val temp=Files.createTempFile(parent.toPath(),".selection-",".part").toFile()
        try {
            FileOutputStream(temp).use{it.write(bytes(state));it.fd.sync()}
            beforeRename()
            RecoveryPathAnchor.check(pointer)
            Files.move(temp.toPath(),pointer.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            RuntimeFileClone.sync(parent,true)
        } finally {Files.deleteIfExists(temp.toPath())}
    }

    /** Compare-and-swap prevents stale UI or a second process from changing selection.
     * No implicit acceptance: verify is required and must throw on any failed gate. */
    fun select(candidate:Ref,expectedRevision:Long,userApproved:Boolean,
        verify:(Ref)->Unit,beforeRename:()->Unit={}):State =
        selectLocked(candidate,expectedRevision,userApproved,null,verify,beforeRename)

    /** Diagnostic-only borrowed family lease; production callers cannot use it. */
    internal fun selectRehearsal(candidate:Ref,expectedRevision:Long,userApproved:Boolean,
        lease:RuntimeMutationLock.Lease,verify:(Ref)->Unit,beforeRename:()->Unit={}):State {
        check(rehearsal)
        return selectLocked(candidate,expectedRevision,userApproved,lease,verify,beforeRename)
    }
    private fun selectLocked(candidate:Ref,expectedRevision:Long,userApproved:Boolean,
        lease:RuntimeMutationLock.Lease?,verify:(Ref)->Unit,beforeRename:()->Unit):State {
        check(userApproved)
        checkParent()
        return (lease?.borrow(parent)?:RuntimeMutationLock.acquire(parent)).use {
            val old=read()
            require(old.revision==expectedRevision && old.current?.stage!=candidate.stage &&
                old.previous?.stage!=candidate.stage)
            checkRef(candidate)
            verify(candidate)
            val next=State(Math.addExact(old.revision,1),candidate,old.current)
            write(next,beforeRename)
            require(read()==next)
            next
        }
    }

    /** Restore the prior selection, not a newly asserted integrity seal. */
    fun rollback(expectedRevision:Long,userApproved:Boolean,
        verify:(Ref?)->Unit,beforeRename:()->Unit={}):State =
        rollbackLocked(expectedRevision,userApproved,null,verify,beforeRename)

    internal fun rollbackRehearsal(expectedRevision:Long,userApproved:Boolean,
        lease:RuntimeMutationLock.Lease,verify:(Ref?)->Unit,beforeRename:()->Unit={}):State {
        check(rehearsal)
        return rollbackLocked(expectedRevision,userApproved,lease,verify,beforeRename)
    }
    /** Explicitly release an archived diagnostic rollback reference only.
     * Never use for production; revision remains monotonic. Caller archives
     * and verifies the former receipt before changing the pointer. */
    internal fun releaseRehearsalPrevious(expected:State,userApproved:Boolean,
        lease:RuntimeMutationLock.Lease,archiveAndVerify:(Ref)->Unit):State{
        check(rehearsal && userApproved)
        checkParent()
        return lease.borrow(parent).use{
            val old=read()
            require(old==expected && old.current==null && old.previous!=null){"R573_REHEARSAL_CHANGED"}
            val ref=requireNotNull(old.previous)
            archiveAndVerify(ref)
            require(read()==old)
            val next=State(Math.addExact(old.revision,1),null,null)
            write(next){}
            require(read()==next)
            next
        }
    }

    private fun rollbackLocked(expectedRevision:Long,userApproved:Boolean,
        lease:RuntimeMutationLock.Lease?,verify:(Ref?)->Unit,beforeRename:()->Unit):State {
        check(userApproved)
        checkParent()
        return (lease?.borrow(parent)?:RuntimeMutationLock.acquire(parent)).use {
            val old=read()
            require(old.revision>0 && old.revision==expectedRevision)
            verify(old.previous)
            val next=State(Math.addExact(old.revision,1),old.previous,old.current)
            write(next,beforeRename)
            require(read()==next)
            next
        }
    }
}
