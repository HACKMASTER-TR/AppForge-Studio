package com.appforge.studio.build

import java.io.*
import java.nio.file.*
import java.util.zip.ZipFile

/** Immutable archive sources are moved, not copied, to the CAS-owned namespace.
 * A reference is a bounded descriptor; original byte length and digest are
 * always checked by R91PackedObject. Original source archives are never evicted.
 * All operations are under the caller's CAS and application mutation leases. */
internal object R129ZipSource {
    internal const val WHOLE_ARCHIVE="@APPFORGE_WHOLE_ARCHIVE_V1@"
    private val magic="AFZ12901".toByteArray(Charsets.US_ASCII)
    private val shaPattern=Regex("[a-f0-9]{64}")
    private val nofollow=LinkOption.NOFOLLOW_LINKS
    data class Item(val file:File,val size:Long,val sha:String)
    private data class Ref(val archive:String,val name:String,val size:Long)
    private fun regular(f:File)=Files.isRegularFile(f.toPath(),nofollow)
    private fun dir(cas:File)=File(cas,"zip-sources-v1").also{RecoveryPathAnchor.check(it)}
    fun retainedPath(cas:File,sha:String):File {
        require(shaPattern.matches(sha))
        return File(dir(cas),sha+".archive").also{RecoveryPathAnchor.check(it)}
    }
    fun isReference(f:File):Boolean=regular(f) && f.length() in 83L..4200L &&
        f.inputStream().use{it.readNBytes(8).contentEquals(magic)}
    private fun parse(f:File,size:Long):Ref {
        RecoveryPathAnchor.check(f)
        require(isReference(f))
        return DataInputStream(f.inputStream()).use{input->
            require(input.readNBytes(8).contentEquals(magic))
            val sha=String(input.readNBytes(64),Charsets.US_ASCII)
            require(shaPattern.matches(sha))
            val bytes=input.readLong();require(bytes==size && size in 1..2L*1024*1024*1024)
            val n=input.readUnsignedShort()
            require(n in 1..4096 && f.length()==82L+n)
            val name=String(input.readNBytes(n),Charsets.UTF_8)
            require(name.toByteArray(Charsets.UTF_8).size==n && input.read()==-1)
            Ref(sha,name,bytes)
        }
    }
    internal fun referencedArchive(f:File,size:Long):String? =
        if(isReference(f))parse(f,size).archive else null

    /** Only within one locked, synchronous restore/verification phase.
     * A stream closes its entry, not the shared ZIP; the session closes all
     * archives. No archive handle is retained across a guest shell run. */
    internal class Session:Closeable {
        private val archives=linkedMapOf<File,ZipFile>()
        private val tarIndexes=linkedMapOf<Pair<File,Boolean>,R229TarSource.Index>()
        private var tarBytes=0L
        var tarOpens=0;private set
        private var closed=false
        // This session is synchronous and never shared across guest execution.
        private var reusableDecodeBuffer:ByteArray?=null
        internal fun decodeBuffer():ByteArray {
            check(!closed)
            return reusableDecodeBuffer ?: ByteArray(128*1024).also{reusableDecodeBuffer=it}
        }
        var opens=0;private set
        fun archive(file:File):ZipFile {
            check(!closed)
            return archives.getOrPut(file){
                require(archives.size<64){"R169_ZIP_SESSION_BOUND"}
                ZipFile(file).also{opens++}
            }
        }
        fun tar(archive:File,ref:R229TarSource.Ref,canceled:()->Unit={}):ZipFile {
            check(!closed)
            val index=tarIndexes.getOrPut(archive to ref.xz){
                require(tarIndexes.size<8 && tarBytes<3L*1024*1024*1024){"R229_SESSION_BOUND"}
                val expected=archive.name.removeSuffix(".archive")
                require(shaPattern.matches(expected) && VerifiedModuleDownload.sha(archive)==expected){"R229_ARCHIVE_PIN"}
                val limit=minOf(2L*1024*1024*1024,3L*1024*1024*1024-tarBytes)
                val result=R229TarSource.index(archive,ref.xz,limit,canceled)
                tarBytes+=result.file.length();tarOpens++
                result
            }
            return index.zip
        }
        override fun close() {
            if(closed)return
            closed=true
            reusableDecodeBuffer=null
            var failure:IOException?=null
            for(zip in archives.values)try{zip.close()}catch(e:IOException){if(failure==null)failure=e else failure?.addSuppressed(e)}
            archives.clear()
            for(index in tarIndexes.values)try{index.close()}catch(e:IOException){if(failure==null)failure=e else failure?.addSuppressed(e)}
            tarIndexes.clear()
            failure?.let{throw it}
        }
    }
    fun open(f:File,size:Long,session:Session?=null,canceled:()->Unit={}):InputStream {
        val ref=parse(f,size)
        val objects=requireNotNull(f.parentFile)
        require(objects.name=="objects")
        val archive=retainedPath(requireNotNull(objects.parentFile),ref.archive)
        require(regular(archive))
        if(ref.name==WHOLE_ARCHIVE) {
            require(archive.length()==size){"R139_ARCHIVE_LENGTH"}
            return archive.inputStream()
        }
        val tarRef=R229TarSource.parse(ref.name)
        if(tarRef!=null){
            if(session==null)return R229TarSource.open(archive,tarRef,size)
            val zip=session.tar(archive,tarRef,canceled)
            val entry=requireNotNull(zip.getEntry(tarRef.ordinal.toString()))
            require(!entry.isDirectory&&entry.size==size)
            return zip.getInputStream(entry)
        }
        val zip=session?.archive(archive)?:ZipFile(archive)
        try {
            val entry=requireNotNull(zip.getEntry(ref.name))
            require(!entry.isDirectory && entry.size==size)
            val stream=zip.getInputStream(entry)
            if(session!=null)return stream
            return object:FilterInputStream(stream){
                override fun close(){try{super.close()}finally{zip.close()}}
            }
        }catch(e:Throwable){if(session==null)zip.close();throw e}
    }
    fun retain(cas:File,source:File,sha:String):File {
        RecoveryPathAnchor.check(source)
        val target=retainedPath(cas,sha)
        require(regular(source) && VerifiedModuleDownload.sha(source)==sha){"R129_ARCHIVE_PIN"}
        if(source==target)return target
        require(source.parentFile==File(requireNotNull(cas.parentFile),"shared-tool-archives-v1"))
        require(source.name==sha+".archive")
        val base=dir(cas)
        if(!base.exists())require(base.mkdir())
        require(Files.isDirectory(base.toPath(),nofollow))
        if(Files.exists(target.toPath(),nofollow)){
            require(regular(target)&&VerifiedModuleDownload.sha(target)==sha)
            // Preserve a pre-existing independent cache copy; never delete it implicitly.
            return target
        }
        RuntimeFileClone.sync(source)
        Files.move(source.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
        RuntimeFileClone.sync(base,true);RuntimeFileClone.sync(requireNotNull(source.parentFile),true)
        require(regular(target)&&VerifiedModuleDownload.sha(target)==sha)
        return target
    }
    // Preserve the pre-R229 trailing-lambda and positional callback API.
    fun replace(item:Item,archive:File,archiveSha:String,entryName:String,canceled:()->Unit={}):Long =
        replace(item,archive,archiveSha,entryName,canceled,null)
    fun replace(item:Item,archive:File,archiveSha:String,entryName:String,canceled:()->Unit={},session:Session?):Long {
        val objects=requireNotNull(item.file.parentFile);val cas=requireNotNull(objects.parentFile)
        require(objects.name=="objects" && item.file.name==item.sha && shaPattern.matches(item.sha))
        require(archive==retainedPath(cas,archiveSha) && regular(archive))
        require(R91PackedObject.valid(item.file,item.size,item.sha))
        if(isReference(item.file))return 0
        if(entryName==WHOLE_ARCHIVE)require(item.sha==archiveSha && archive.length()==item.size){"R139_WHOLE_ARCHIVE_IDENTITY"}
        val name=entryName.toByteArray(Charsets.UTF_8);require(name.size in 1..4096)
        val before=item.file.length()
        if(before<=82L+name.size+4096)return 0
        val tmp=File(objects,"."+item.sha+".r129.part");RecoveryPathAnchor.check(tmp)
        if(Files.exists(tmp.toPath(),nofollow)){require(regular(tmp));Files.delete(tmp.toPath())}
        try {
            FileOutputStream(tmp).use{raw->
                val out=DataOutputStream(raw)
                out.write(magic);out.write(archiveSha.toByteArray(Charsets.US_ASCII));out.writeLong(item.size)
                out.writeShort(name.size);out.write(name);out.flush();raw.fd.sync()
            }
            // Build a TAR index with the real cancellation callback before
            // entering valid(), whose boolean contract catches exceptions.
            val tarRef=R229TarSource.parse(entryName)
            if(tarRef!=null && session!=null)session.tar(archive,tarRef,canceled)
            require(R91PackedObject.valid(tmp,item.size,item.sha,session=session)){"R129_ENTRY_SHA"}
            canceled()
            require(R91PackedObject.valid(item.file,item.size,item.sha))
            Files.move(tmp.toPath(),item.file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            RuntimeFileClone.sync(objects,true)
            return before-item.file.length()
        }finally{Files.deleteIfExists(tmp.toPath())}
    }
    /** Restore all must remove the original object descriptors first.
     * Return each retained verified source to its original cache location. */
    fun returnArchives(cas:File,shared:File,canceled:()->Unit={}) {
        val base=dir(cas);if(!base.exists())return
        val objects=File(cas,"objects")
        require(requireNotNull(objects.listFiles()).none{isReference(it)}){"R129_LIVE_REFERENCES"}
        RecoveryPathAnchor.check(shared)
        if(!shared.exists())require(shared.mkdir())
        require(Files.isDirectory(shared.toPath(),nofollow))
        for(source in requireNotNull(base.listFiles())) {
            canceled();require(regular(source)&&source.name.matches(Regex("[a-f0-9]{64}[.]archive")))
            val sha=source.name.removeSuffix(".archive")
            require(VerifiedModuleDownload.sha(source)==sha)
            val dest=File(shared,source.name);RecoveryPathAnchor.check(dest)
            if(Files.exists(dest.toPath(),nofollow)){
                require(regular(dest)&&VerifiedModuleDownload.sha(dest)==sha)
                RuntimeFileClone.sync(dest);RuntimeFileClone.sync(shared,true)
                Files.delete(source.toPath())
            }else{
                RuntimeFileClone.sync(source)
                Files.move(source.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE)
                RuntimeFileClone.sync(shared,true)
            }
            RuntimeFileClone.sync(base,true)
        }
    }
}
