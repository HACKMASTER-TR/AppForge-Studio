package com.appforge.studio.build

import java.io.File
import java.util.concurrent.atomic.AtomicLong

internal enum class R607Arm(val backend:R606Backend) {
    JVM_DOUBLE(R606Backend.JVM1), JVM_SINGLE(R606Backend.JVM1), RUST4_SINGLE(R606Backend.RUST4);

    companion object {
        // Each arm occupies every position once per owner.
        fun order(owner:Int,round:Int):List<R607Arm>{
            require(owner in 0..2 && round in 1..3)
            val arms=values().toList().let{if(owner==1) it.reversed() else it}
            val start=(owner+round-1)%3
            return arms.drop(start)+arms.take(start)
        }
    }
}

/** Per sample, never a proof cache. Only aggregate counts leave the process. */
internal class R607Counts {
    var layerObserver:((String,String,Long)->Unit)?=null
    private val tools=HashSet<String>()
    private val archives=HashSet<String>()
    private var toolRefs=0
    private var toolChecks=0
    private var archiveChecks=0
    private var passes=0
    private var files=0
    private var bytes=0L
    private var firstFiles=0
    private val receipts=HashSet<String>()
    private var matches=0
    var receiptHashes=0
    var wireBytes=0
    var legacyWireBytes=0L
    fun receipt(relative:String){ receiptHashes++;receipts.add(relative) }
    fun inventory(entries:Map<String,RuntimeGenerationStore.Entry>){
        passes++
        for((path,e) in entries) if(e.kind=="file"){
            files++;bytes=Math.addExact(bytes,e.size)
            if(passes==1){ firstFiles++;if(path in receipts)matches++ }
        }
    }
    fun tool(digest:String,refs:Int){toolRefs+=refs;toolChecks++;tools.add(digest)}
    fun archive(digest:String){archiveChecks++;archives.add(digest)}
    fun report()="SCANS=$passes RAW_FILE_HASHES=$files RAW_LOGICAL_BYTES=$bytes RAW_REPEAT_PATH_HASHES="+
        (files-firstFiles)+" RECEIPT_HASHES=$receiptHashes RECEIPT_RAW_PATH_MATCHES="+matches+
        " TOOL_REFS=$toolRefs TOOL_CHECKS=$toolChecks TOOL_REPEAT_CHECKS="+(toolChecks-tools.size)+
        " ARCHIVE_CHECKS=$archiveChecks ARCHIVE_REPEAT_CHECKS="+(archiveChecks-archives.size)+
        " JNI_BYTES=$wireBytes AFI1_EQUIVALENT_BYTES=$legacyWireBytes"
}

internal class R607Probe(private val pss:()->Long) {
    var disk:File?=null
    private var initialFree=-1L
    private val minFree=AtomicLong(Long.MAX_VALUE)
    private fun free()=disk?.usableSpace?.takeIf{it>0}?:-1L
    private val peak=AtomicLong(-1)
    private val samples=AtomicLong()
    private fun sample(){
        val space=free()
        if(space>0)minFree.updateAndGet{minOf(it,space)}
        val v=pss()
        if(v>=0){ peak.updateAndGet{maxOf(it,v)};samples.incrementAndGet() }
    }
    private val poll=Thread({
        try{while(true){Thread.sleep(1000);sample()}}catch(_:InterruptedException){}
    },"r607-pss").apply{isDaemon=true}
    private fun io()=runCatching{
        File("/proc/self/io").readLines().associate{it.substringBefore(':') to it.substringAfter(':').trim().toLong()}
    }.getOrDefault(emptyMap())
    private fun ticks()=runCatching{
        // proc stat field 42 counts block I/O delay for this thread only.
        File("/proc/thread-self/stat").readText().substringAfterLast(") ").trim().split(' ')[39].toLong()
    }.getOrDefault(-1L)
    private var before=emptyMap<String,Long>()
    private var startTicks=-1L
    fun start(){initialFree=free();sample();before=io();startTicks=ticks();poll.start()}
    fun stop(){
        poll.interrupt()
        poll.join()
    }
    fun report():String{
        val end=ticks()
        val after=io()
        sample()
        val low=minFree.get().takeIf{it<Long.MAX_VALUE}?:-1L
        return "VOLUME_FREE_START=$initialFree VOLUME_FREE_MIN=$low VOLUME_FREE_END="+free()+
            " APP_RCHAR="+delta(before["rchar"],after["rchar"])+
            " APP_READ_BYTES="+delta(before["read_bytes"],after["read_bytes"])+
            " CALLER_BLKIO_TICKS="+delta(startTicks,end)+
            " APP_PSS_SAMPLED_MAX_KIB="+peak.get()+" PSS_SAMPLES="+samples.get()
    }
    companion object {
        fun delta(a:Long?,b:Long?)=if(a==null || b==null || a<0 || b<a) -1L else b-a
    }
}

internal object R607Verification {
    fun run(context:android.content.Context,generation:R540PathStableGeneration,
        check:()->Unit,profile:R606Profile):R540PathStableGeneration.VerifiedInventory{
        val verified=generation.verifiedInventoryTrial(check,profile)
        profile.mark("RECORD_RECHECK")
        R549ArchiveProjection.trial(context,generation.root,check,profile.counts,profile.objects)
        profile.mark("ARCHIVE")
        R549ToolProjection.verify(generation.root,R549ToolProjection.directory(context),
            verified.entries,check,objects=profile.objects,counts=profile.counts)
        profile.mark("CAS")
        return verified
    }
}
