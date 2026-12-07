package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.io.IOException

/** Bounded independent atomic channels; parallel resolvers must not erase each other's counters. */
internal class ExternalTelemetryChannels(
    private val primary:File,
    module:OfflineModuleId,
    operation:String
) {
    private val observer=ExternalDownloadTelemetry(module,operation)
    private val previous=mutableMapOf<String,String>()
    private data class Sample(val file:File,val modifiedMs:Long)
    // Capture each mutable filesystem key exactly once. TimSort must never
    // consult a live timestamp while comparing two entries.
    private val newest=compareByDescending<Sample>{it.modifiedMs}.thenBy{it.file.path}
    private val oldest=compareBy<Sample>{it.modifiedMs}.thenBy{it.file.path}
    private fun snapshot(file:File):Sample? = try {
        val attrs=Files.readAttributes(file.toPath(),BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
        if(attrs.isRegularFile && attrs.size() in 1L..2048L)Sample(file,attrs.lastModifiedTime().toMillis()) else null
    }catch(_:IOException){null}catch(_:SecurityException){null}
    private fun boundedRead(file:File):String? = try {
        // The atomic producer may replace or remove a file after the snapshot.
        // Enforce the actual read bound again, and never follow a leaf symlink.
        Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS).use { input ->
            val buffer=ByteArray(2049)
            var count=0
            while(count<buffer.size){
                val n=input.read(buffer,count,buffer.size-count)
                if(n<=0)break
                count+=n
            }
            if(count in 1..2048)String(buffer,0,count,Charsets.UTF_8) else null
        }
    }catch(_:IOException){null}catch(_:SecurityException){null}
    @Synchronized fun poll(now:Long):List<ModuleProgress> {
        val candidates=mutableListOf<Sample>()
        snapshot(primary)?.let{candidates.add(it)}
        for(suffix in listOf(".events",".apt-events")) {
            val directory=File(primary.path+suffix)
            if(Files.isSymbolicLink(directory.toPath()))continue
            val files=try{directory.listFiles().orEmpty()}catch(_:SecurityException){emptyArray<File>()}
            candidates.addAll(files.asSequence().filter {
                it.name.matches(Regex("[A-Za-z0-9_-]{1,160}[.]json"))
            }.mapNotNull(::snapshot).sortedWith(newest).take(128).toList())
        }
        val selected=candidates.sortedWith(newest).take(128).sortedWith(oldest)
        previous.keys.retainAll(selected.map{it.file.path}.toSet())
        val events=linkedSetOf<String>()
        for(sample in selected){
            val file=sample.file
            val text=boundedRead(file) ?: continue
            if(text!=previous[file.path]){previous[file.path]=text;events.add(text)}
        }
        return events.mapNotNull{observer.accept(it,now)}
    }
    companion object {
        /** Only private generated telemetry, never sources/cache/keys. No recursive deletion. */
        fun clear(primary:File) {
            require(!Files.isSymbolicLink(primary.toPath()))
            Files.deleteIfExists(primary.toPath())
            for(suffix in listOf(".events",".apt-events")) {
                val directory=File(primary.path+suffix)
                require(!Files.isSymbolicLink(directory.toPath()))
                directory.listFiles().orEmpty().filter {
                    it.name.matches(Regex("[A-Za-z0-9_-]{1,160}[.]json([.]part)?")) && !it.isDirectory
                }.forEach{Files.deleteIfExists(it.toPath())}
            }
        }
    }
}
