package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime

/** Synchronous, in-memory proof reuse within one quiescent evidence collection.
 * The caller holds the app mutation lease; never share across build phases,
 * process restarts, writes, or execution. Metadata is only a reuse guard,
 * not an independent content proof or a long-term immutability guarantee. */
internal class R553SharedVerificationSession {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private data class Key(val file:File,val digest:String,val logical:Long,val format:String)
    private data class Stamp(val inode:Any,val bytes:Long,val modified:FileTime,val changed:FileTime)
    private val proofs=HashMap<Key,Stamp>()
    private fun stamp(file:File):Stamp?{
        val a=Files.readAttributes(file.toPath(),BasicFileAttributes::class.java,nf)
        require(a.isRegularFile)
        val key=a.fileKey()?:return null
        val ctime=runCatching{Files.getAttribute(file.toPath(),"unix:ctime",nf) as? FileTime}.getOrNull()?:return null
        return Stamp(key,a.size(),a.lastModifiedTime(),ctime)
    }
    internal fun verify(file:File,digest:String,logical:Long,format:String,check:()->Unit={},proof:()->Unit){
        check();RecoveryPathAnchor.check(file)
        require(digest.matches(Regex("[a-f0-9]{64}")) && logical>0 && format in setOf("TOOL_RAW_OR_GZIP","ARCHIVE_RAW"))
        val key=Key(file.absoluteFile,digest,logical,format)
        val before=stamp(file)
        val previous=proofs[key]
        if(previous!=null){
            require(before==previous){"R553_SHARED_OBJECT_CHANGED"}
            check()
            return
        }
        proof()
        check()
        val after=stamp(file)
        require(before==after){"R553_SHARED_OBJECT_CHANGED"}
        // Unsupported identity/change-time metadata disables reuse.
        if(after!=null && proofs.size<100000)proofs[key]=after
    }
}
