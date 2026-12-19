package com.appforge.studio.build

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.Path
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.*

/** Only installed around the optimized half of an offline R609 run.
 * This element carries routing, never a mutable file or a reusable content proof. */
internal class R609Build(private val stage:R540MigrationStage,private val native:Boolean):
    AbstractCoroutineContextElement(Key) {
    companion object Key:CoroutineContext.Key<R609Build> {
        fun select(id:OfflineModuleId,available:Boolean,adaptive:R606Backend):R606Backend =
            if(!available || id==OfflineModuleId.NODE_WEB || id==OfflineModuleId.WINDOWS_NATIVE)
                R606Backend.JVM1 else adaptive
    }

    private val phases=mutableListOf<String>()
    fun phase(row:String){phases.add(row)}
    fun flush(name:String,log:(String)->Unit){
        phases.forEach{log("R610_VERIFY PHASE=$name "+it)}
        phases.clear()
    }
    fun backend(app:Context,id:OfflineModuleId)=select(id,native,R605CInventoryTrial.choose(app))
    fun requireStage(candidate:R540MigrationStage?){require(candidate===stage){"R609_STAGE_CHANGED"}}
    fun session(app:Context,id:OfflineModuleId,candidate:R540MigrationStage?):R609Scratch{
        requireStage(candidate)
        stage.requireUnselected(app)
        require(R549MixedGeneration.read(stage.checkedHome(app))==null)
        return R609Scratch(backend(app,id))
    }
}

internal class R609Scratch(val backend:R606Backend){
    private var rebased:Map<String,RuntimeGenerationStore.Entry>?=null
    private var bound:File?=null
    var duplicateDecodesAvoided=0
    fun inventory(root:File,check:()->Unit):Map<String,RuntimeGenerationStore.Entry>{
        check()
        return if(backend==R606Backend.JVM1)RuntimeGenerationStore(root).acceptanceInventory(check)
            else R605BRust.fullInventory(root,check,R606Profile(backend))
    }
    // Hand off only the post-rebase verification of this unpublished clone,
    // once, before any writes. The restored tree gets an independent full scan.
    fun bind(root:File,actual:Map<String,RuntimeGenerationStore.Entry>){
        require(bound==null)
        bound=root
        rebased=actual
    }
    fun take(root:File):Map<String,RuntimeGenerationStore.Entry>{
        require(root==bound)
        return requireNotNull(rebased).also{rebased=null}
    }
}

/** Only independent scratch files. Parents are provisioned before any links,
 * permissions restored bottom-up. Every worker is joined before cleanup. */
internal object R609Copy {
    suspend fun materialize(source:File,dest:File,entries:Map<String,RuntimeGenerationStore.Entry>,
        check:()->Unit,log:(String)->Unit){
        require(entries[""]?.kind=="directory" && entries.size<=250000)
        val src=source.toPath()
        val dst=dest.toPath()
        require(src==src.toRealPath() && dst.isAbsolute && dst==dst.normalize() &&
            dst.parent==dst.parent.toRealPath() && !dst.startsWith(src))
        val dirs=ArrayList<Path>()
        val files=ArrayList<Path>()
        val links=ArrayList<Path>()
        var bytes=0L
        for((name,e) in entries){
            check()
            val p=java.nio.file.Paths.get(name)
            require(!p.isAbsolute && p.normalize()==p && p.toString()==name && !p.startsWith(".."))
            if(name.isNotEmpty())require(entries[name.substringBeforeLast('/',"")]?.kind=="directory")
            when(e.kind){
                "directory"->dirs.add(p)
                "file"->{files.add(p);bytes=Math.addExact(bytes,e.size)}
                "link"->links.add(p)
                else->error("R609_UNSUPPORTED_ENTRY")
            }
        }
        val nf=LinkOption.NOFOLLOW_LINKS
        dirs.sortBy{if(it.toString().isEmpty())0 else it.nameCount}
        for(p in dirs){
            check()
            require(Files.isDirectory(src.resolve(p),nf))
            Files.createDirectory(dst.resolve(p))
        }
        val reflink=RuntimeFileClone.supported(dest.parentFile!!,false)
        val clones=java.util.concurrent.atomic.AtomicLong()
        val clonedBytes=java.util.concurrent.atomic.AtomicLong()
        // Two I/O workers at most. No queued task per file, no shared writable inode.
        coroutineScope {
            repeat(2){worker->
                launch(Dispatchers.IO){
                    for(i in worker until files.size step 2){
                        ensureActive()
                        check()
                        val p=files[i]
                        val a=src.resolve(p)
                        val b=dst.resolve(p)
                        val size=entries.getValue(p.toString()).size
                        if(i%128<2 || size>=16777216L)require(dest.usableSpace>size+67108864L){"R609_COPY_SPACE"}
                        require(Files.isRegularFile(a,nf))
                        if(reflink && size>=65536L){
                            if(RuntimeFileClone.copyScratch(a,b,true)){
                                clones.incrementAndGet();clonedBytes.addAndGet(size)
                            }
                        }else Files.copy(a,b,StandardCopyOption.COPY_ATTRIBUTES,nf)
                        require(Files.isRegularFile(b,nf) && Files.size(b)==size && !Files.isSameFile(a,b))
                    }
                }
            }
        }
        for(p in links){
            check()
            val target=Files.readSymbolicLink(src.resolve(p))
            require(target.toString()==entries.getValue(p.toString()).digest)
            Files.createSymbolicLink(dst.resolve(p),target)
        }
        for(p in dirs.asReversed()){
            check()
            Files.setPosixFilePermissions(dst.resolve(p),Files.getPosixFilePermissions(src.resolve(p),nf))
        }
        log("R609_COPY_WORKERS=2 FILES="+files.size+" LOGICAL_BYTES="+bytes+
            " COW_FILES="+clones.get()+" COW_LOGICAL_BYTES="+clonedBytes.get()+" PHYSICAL_SAVINGS=NOT_MEASURED")
    }
}
