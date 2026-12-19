package com.appforge.studio.build

import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** JNI entry only for explicit R605B/R605C diagnostics; never for production dispatch, installers or GC. */
internal object R605BRust {
    internal data class Result(val digest:String,val entries:Int,val bytes:Long)
    private var loaded=false
    private external fun nativeInventory(path:ByteArray,workers:Int):String
    private external fun nativeInventoryWire(path:ByteArray,workers:Int):ByteArray?
    // Resolve all required JNI symbols before the first sample.
    @Synchronized internal fun probe(parent:File,check:()->Unit){
        val dir=java.nio.file.Files.createTempDirectory(parent.toPath(),"r610-").toRealPath().toFile()
        val probes=(1..4).map{dir.toPath().resolve("probe-$it")}
        try{
            probes.forEachIndexed{i,p->java.nio.file.Files.write(p,byteArrayOf(i.toByte()),java.nio.file.StandardOpenOption.CREATE_NEW)}
            val expected=RuntimeGenerationStore(dir).acceptanceInventory(check)
            for(backend in listOf(R606Backend.RUST1,R606Backend.RUST2,R606Backend.RUST4))
                require(fullInventory(dir,check,R606Profile(backend))==expected){"R610_NATIVE_PARITY"}
        }catch(e:LinkageError){throw IllegalStateException("R610_NATIVE_LINK",e)}
        finally{
            probes.forEach{java.nio.file.Files.deleteIfExists(it)}
            java.nio.file.Files.delete(dir.toPath())
        }
    }
    private external fun nativeVisit(path:ByteArray,workers:Int,sink:java.util.function.Consumer<java.nio.ByteBuffer>):Boolean
    private external fun nativeReset()
    private external fun nativeCancel()
    private fun load(){
        if(!loaded){
            try{System.loadLibrary("appforge_r605b")}
            catch(e:LinkageError){throw IllegalStateException("R605B_NATIVE_LOAD_FAILED",e)}
            loaded=true
        }
    }
    @Synchronized internal fun available(){load()}
    private fun <T> scanNative(workers:Int,check:()->Unit,native:()->T):T{
        require(workers in setOf(1,2,4,8))
        check();load();nativeReset()
        val done=AtomicBoolean(false)
        val canceled=AtomicReference<Throwable?>(null)
        val watcher=Thread({
            while(!done.get()){
                try{check()}
                catch(e:Throwable){canceled.set(e);nativeCancel();break}
                try{Thread.sleep(100L)}catch(_:InterruptedException){break}
            }
        },"r605b-cancel")
        watcher.isDaemon=true
        watcher.start()
        val raw=try{
            native()
        }catch(e:LinkageError){
            throw IllegalStateException("R605B_NATIVE_LINK_FAILED",e)
        }finally{
            done.set(true);watcher.interrupt();watcher.join()
        }
        canceled.get()?.let{throw it}
        check()
        return raw
    }
    @Synchronized internal fun scan(root:File,workers:Int,check:()->Unit):Result{
        val raw=scanNative(workers,check){nativeInventory(root.absolutePath.toByteArray(Charsets.UTF_8),workers)}
        val match=requireNotNull(Regex("OK ([0-9a-f]{64}) ([0-9]{1,6}) ([0-9]{1,19})").matchEntire(raw)){
            "R605B_NATIVE_SCAN_REJECTED"
        }
        return Result(match.groupValues[1],match.groupValues[2].toInt(),match.groupValues[3].toLong()).also{
            require(it.entries in 1..250000 && it.bytes>=0)
        }
    }
    @Synchronized internal fun fullInventory(root:File,check:()->Unit,profile:R606Profile):Map<String,RuntimeGenerationStore.Entry>{
        val workers=profile.backend.workers
        var result:Map<String,RuntimeGenerationStore.Entry>?=null
        val ok=scanNative(workers,check){
            nativeVisit(root.absolutePath.toByteArray(Charsets.UTF_8),workers,java.util.function.Consumer<java.nio.ByteBuffer> { buffer ->
                profile.mark("SCAN_JNI")
                result=R605CInventoryWire.decodeBuffer(buffer,profile,check)
                profile.mark("DECODE")
            })
        }
        require(ok){"R610_NATIVE_INVENTORY_REJECTED"}
        return requireNotNull(result)
    }
}
