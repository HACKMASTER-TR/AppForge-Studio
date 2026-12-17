package com.appforge.studio.build

import java.io.*
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Disposable prototype: one content-addressed compressed payload for sealed
 * guest roots. Existing projected tool objects are reused read-only, only
 * when their verified digest AND size match. Never changes a live root.
 */
internal object R604PackedPayload {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val hash=Regex("[a-f0-9]{64}")
    private val ownerName=Regex("[A-Z_]{1,40}")
    private const val MAX_MANIFEST=64*1024*1024
    internal data class Stats(val rawBytes:Long,val zipBytes:Long,val uniqueBytes:Long,
        val casBytes:Long,val objectCount:Int,val casCount:Int)
    internal data class Root(val name:String,val source:File,val seal:String,
        val entries:Map<String,RuntimeGenerationStore.Entry>)
    private data class Blob(val size:Long,val sha:String)

    private fun mode(e:RuntimeGenerationStore.Entry):Set<PosixFilePermission>{
        val result=e.permissions.split(',').filter{it.isNotEmpty()}.map{PosixFilePermission.valueOf(it)}.toSet()
        require(result.map{it.name}.sorted().joinToString(",")==e.permissions)
        return result
    }
    private fun validate(entries:Map<String,RuntimeGenerationStore.Entry>){
        require(entries.size in 1..250000 && entries[""]?.kind=="directory")
        for((path,e) in entries){
            if(path.isNotEmpty()){
                require(!path.startsWith("/") && path.split('/').none{it.isEmpty() || it=="." || it==".."} &&
                    '\u0000' !in path && '\\' !in path){"R604_PATH_INVALID"}
                require(entries[path.substringBeforeLast('/',"")]?.kind=="directory"){"R604_PARENT_NOT_DIRECTORY"}
            }
            when(e.kind){
                "file"->{require(e.size>=0 && hash.matches(e.digest));mode(e)}
                "directory"->{require(e.size==0L && e.digest.isEmpty());mode(e)}
                "link"->require(e.size==0L && e.digest.isNotEmpty() && '\u0000' !in e.digest && !e.executable && e.permissions.isEmpty())
                else->error("R604_ENTRY_KIND")
            }
        }
    }
    private fun manifest(name:String,seal:String,entries:Map<String,RuntimeGenerationStore.Entry>,cas:Map<String,Long>):ByteArray{
        require(ownerName.matches(name) && hash.matches(seal));validate(entries)
        val bytes=ByteArrayOutputStream()
        DataOutputStream(bytes).use{out->
            out.writeUTF("R604_PACK_V1");out.writeUTF(name);out.writeUTF(seal);out.writeInt(entries.size)
            for((path,e) in entries.toSortedMap()){
                out.writeUTF(path);out.writeUTF(e.kind);out.writeLong(e.size);out.writeUTF(e.digest)
                out.writeBoolean(e.executable);out.writeUTF(e.permissions)
                out.writeBoolean(e.kind=="file" && e.size>0L && cas[e.digest]==e.size)
                require(bytes.size()<=MAX_MANIFEST){"R604_MANIFEST_LIMIT"}
            }
        }
        return bytes.toByteArray()
    }
    private fun sha(bytes:ByteArray)=R525Digest.hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private fun copy(input:InputStream,output:OutputStream?,blob:Blob,buffer:ByteArray,check:()->Unit){
        val digest=MessageDigest.getInstance("SHA-256");var size=0L
        while(true){
            check();val n=input.read(buffer);if(n<0)break
            size=Math.addExact(size,n.toLong());require(size<=blob.size){"R604_EXPANSION"}
            digest.update(buffer,0,n);output?.write(buffer,0,n)
        }
        require(size==blob.size && R525Digest.hex(digest.digest())==blob.sha){"R604_PAYLOAD_HASH"}
    }
    private fun casInput(casRoot:File,blob:Blob):InputStream{
        require(hash.matches(blob.sha) && blob.size>0)
        val f=File(casRoot,blob.sha)
        require(Files.isRegularFile(f.toPath(),nf) && f.length() in 1..blob.size){"R604_CAS_MISSING"}
        val raw=Files.newInputStream(f.toPath(),nf)
        if(f.length()==blob.size)return raw
        try{return GZIPInputStream(raw,128*1024)}catch(e:Throwable){raw.close();throw e}
    }
    private fun entryInput(zip:ZipFile,name:String,size:Long):InputStream{
        val e=requireNotNull(zip.getEntry(name)){"R604_MISSING_ENTRY"}
        require(!e.isDirectory && e.size==size){"R604_ENTRY_SIZE"}
        return zip.getInputStream(e)
    }
    /** Caller owns destination scratch and verifies the source inventories. */
    internal fun create(archive:File,owners:List<String>,root:(String)->Root,
        casRoot:File,cas:Map<String,Long>,check:()->Unit={},progress:(String)->Unit={}):Stats{
        require(owners.isNotEmpty() && owners.distinct()==owners && owners.all{ownerName.matches(it)})
        require(!Files.exists(archive.toPath(),nf))
        val objects=linkedMapOf<String,Blob>()
        val borrowed=linkedMapOf<String,Blob>()
        val buffer=ByteArray(128*1024)
        var rawBytes=0L
        val manifests=linkedMapOf<String,Blob>()
        try{
            Files.newOutputStream(archive.toPath(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use{file->
                ZipOutputStream(BufferedOutputStream(file,128*1024)).use{zip->
                    zip.setLevel(6)
                    for(name in owners){
                        check();progress(name)
                        val r=root(name);require(r.name==name && Files.isDirectory(r.source.toPath(),nf))
                        val m=manifest(name,r.seal,r.entries,cas)
                        val key="manifests/"+name
                        zip.putNextEntry(ZipEntry(key));zip.write(m);zip.closeEntry()
                        manifests[key]=Blob(m.size.toLong(),sha(m))
                        for((path,e) in r.entries){
                            check();if(e.kind!="file")continue
                            rawBytes=Math.addExact(rawBytes,e.size)
                            val b=Blob(e.size,e.digest)
                            val previous=objects[e.digest]?:borrowed[e.digest]
                            if(previous!=null){require(previous==b);continue}
                            if(cas[e.digest]==e.size && e.size>0L){
                                casInput(casRoot,b).use{copy(it,null,b,buffer,check)}
                                borrowed[e.digest]=b
                            }else{
                                val source=r.source.toPath().resolve(path)
                                require(Files.isRegularFile(source,nf) && Files.size(source)==e.size)
                                zip.putNextEntry(ZipEntry("objects/"+e.digest))
                                Files.newInputStream(source,nf).use{copy(it,zip,b,buffer,check)}
                                zip.closeEntry();objects[e.digest]=b
                            }
                        }
                    }
                }
            }
            // Read every compressed byte object back from disk, not merely the
            // ZIP central directory. Names are exact; no additional members.
            ZipFile(archive).use{zip->
                val names=zip.entries().asSequence().map{it.name}.toList()
                val expected=manifests.keys+objects.keys.map{"objects/"+it}
                require(names.size==expected.size && names.toSet()==expected.toSet()){"R604_ARCHIVE_MEMBERS"}
                for((name,b) in manifests)entryInput(zip,name,b.size).use{copy(it,null,b,buffer,check)}
                for((digest,b) in objects)entryInput(zip,"objects/"+digest,b.size).use{copy(it,null,b,buffer,check)}
            }
            return Stats(rawBytes,archive.length(),objects.values.sumOf{it.size},
                borrowed.values.sumOf{it.size},objects.size,borrowed.size)
        }catch(e:Throwable){Files.deleteIfExists(archive.toPath());throw e}
    }

    /** Independent files, directories, POSIX modes and symlinks; no links
     * followed during writes. Caller must still run the existing seal gate. */
    internal fun restore(archive:File,name:String,seal:String,entries:Map<String,RuntimeGenerationStore.Entry>,
        dest:File,casRoot:File,cas:Map<String,Long>,check:()->Unit={}){
        val m=manifest(name,seal,entries,cas)
        require(!Files.exists(dest.toPath(),nf) && Files.isRegularFile(archive.toPath(),nf))
        val root=dest.toPath();val buffer=ByteArray(128*1024)
        ZipFile(archive).use{zip->
            entryInput(zip,"manifests/"+name,m.size.toLong()).use{copy(it,null,Blob(m.size.toLong(),sha(m)),buffer,check)}
            val dirs=entries.filterValues{it.kind=="directory"}.toSortedMap()
            for(path in dirs.keys){check();Files.createDirectory(if(path.isEmpty())root else root.resolve(path))}
            for((path,e) in entries){
                check();if(e.kind!="file")continue
                val target=root.resolve(path)
                val b=Blob(e.size,e.digest)
                val input=if(cas[e.digest]==e.size && e.size>0L)casInput(casRoot,b)
                    else entryInput(zip,"objects/"+e.digest,e.size)
                input.use{src->Files.newOutputStream(target,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use{out->
                    copy(src,out,b,buffer,check)
                }}
                Files.setPosixFilePermissions(target,mode(e))
            }
            for((path,e) in entries){check();if(e.kind=="link")Files.createSymbolicLink(root.resolve(path),Paths.get(e.digest))}
            for((path,e) in dirs.entries.toList().asReversed()){
                check();Files.setPosixFilePermissions(if(path.isEmpty())root else root.resolve(path),mode(e))
            }
        }
    }
}
