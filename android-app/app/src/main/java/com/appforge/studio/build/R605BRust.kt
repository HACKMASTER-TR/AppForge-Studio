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
        require(workers in setOf(1,4,8))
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
        val raw=scanNative(workers,check){nativeInventoryWire(root.absolutePath.toByteArray(Charsets.UTF_8),workers)}
        profile.mark("SCAN_JNI")
        return R605CInventoryWire.decodeProfile(requireNotNull(raw){"R605C_NATIVE_INVENTORY_REJECTED"},profile,check).also{profile.mark("DECODE")}
    }
}
