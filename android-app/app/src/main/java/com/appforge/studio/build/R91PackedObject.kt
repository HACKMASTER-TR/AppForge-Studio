package com.appforge.studio.build

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Object name remains original SHA-256. Raw objects have their original length;
 * strictly smaller gzip objects decode to the exact original length and SHA.
 * A same-directory atomic replace publishes only a fully verified encoding. */
internal object R91PackedObject {
    private fun regular(f:File):Boolean=Files.isRegularFile(f.toPath(),LinkOption.NOFOLLOW_LINKS)
    private fun gzip(f:File):Boolean=f.inputStream().use{it.read()==0x1f && it.read()==0x8b}
    internal fun decodedInput(f:File,size:Long,session:R129ZipSource.Session?=null,canceled:()->Unit={}):java.io.InputStream = when {
        f.length()==size->f.inputStream()
        gzip(f)->GZIPInputStream(f.inputStream(),128*1024)
        R209XzCodec.isXz(f)->org.tukaani.xz.XZInputStream(f.inputStream().buffered(),65536)
        R99Codec.isBzip(f)->org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream(f.inputStream(),true)
        R109Blocks.isManifest(f)->R109Blocks.open(f,size)
        R129ZipSource.isReference(f)->R129ZipSource.open(f,size,session,canceled)
        else->error("R99_UNKNOWN_CODEC")
    }
    private fun decode(f:File,size:Long,sha:String,out:OutputStream?=null,canceled:()->Unit={},session:R129ZipSource.Session?=null) {
        require(regular(f) && f.length() in 1..size && sha.matches(Regex("[a-f0-9]{64}")))
        val digest=MessageDigest.getInstance("SHA-256")
        val input=decodedInput(f,size,session,canceled)
        var total=0L
        input.use {
            val buf=session?.decodeBuffer() ?: ByteArray(128*1024)
            while(true) {
                canceled()
                val n=it.read(buf)
                if(n<0)break
                total=Math.addExact(total,n.toLong())
                require(total<=size){"R91_OBJECT_EXPANSION"}
                digest.update(buf,0,n);out?.write(buf,0,n)
            }
        }
        require(total==size && R525Digest.hex(digest.digest())==sha){"R91_OBJECT_SHA"}
    }
    fun valid(f:File,size:Long,sha:String,hash:Boolean=true,session:R129ZipSource.Session?=null,canceled:()->Unit={}):Boolean=runCatching {
        if(size==0L) return@runCatching regular(f) && f.length()==0L && (!hash || VerifiedModuleDownload.sha(f)==sha)
        require(regular(f) && f.length() in 1..size)
        if(f.length()<size)require(gzip(f)||R99Codec.isBzip(f)||R209XzCodec.isXz(f)||R109Blocks.isManifest(f)||R129ZipSource.isReference(f))
        if(hash)decode(f,size,sha,canceled=canceled,session=session)
        true
    }.getOrDefault(false)
    fun materialize(f:File,dest:File,size:Long,sha:String,session:R129ZipSource.Session?=null,canceled:()->Unit={}) {
        require(!Files.exists(dest.toPath(),LinkOption.NOFOLLOW_LINKS))
        if(f.length()==size) {
            require(valid(f,size,sha))
            RuntimeFileClone.copy(f.toPath(),dest.toPath(),false)
        } else FileOutputStream(dest).use{out->decode(f,size,sha,out,canceled,session);out.fd.sync()}
    }
    /** Only for a never-published scratch tree: exact bytes, independent
     * file, no durable fsync. Full inventory gate before any execution. */
    internal fun materializeDisposable(f:File,dest:File,size:Long,sha:String,session:R129ZipSource.Session,canceled:()->Unit={}) {
        require(!Files.exists(dest.toPath(),LinkOption.NOFOLLOW_LINKS))
        try {
            Files.newOutputStream(dest.toPath(),java.nio.file.StandardOpenOption.CREATE_NEW,java.nio.file.StandardOpenOption.WRITE).use{out->
                if(size==0L)require(valid(f,size,sha)) else decode(f,size,sha,out,canceled,session)
            }
        }catch(e:Throwable){Files.deleteIfExists(dest.toPath());throw e}
    }
    fun compress(f:File,size:Long,sha:String,canceled:()->Unit={}):Long =
        compressWithPolicy(f,size,sha,1024L*1024,false,canceled)

    /** Explicit candidate-only high-ratio policy, using the identical gzip
     * decoder and atomic publish contract. Legacy callers keep their budget. */
    internal fun compressCandidate(f:File,size:Long,sha:String,canceled:()->Unit={}):Long =
        compressWithPolicy(f,size,sha,128L*1024,true,canceled)

    /** Small candidate CAS objects only; preserve the legacy policy.
     * The same 4 KiB minimum encoded reduction and full readback apply. */
    internal fun compressSmallCandidate(f:File,size:Long,sha:String,canceled:()->Unit={}):Long =
        compressWithPolicy(f,size,sha,16L*1024,true,canceled)

    private fun compressWithPolicy(f:File,size:Long,sha:String,minimum:Long,maximize:Boolean,canceled:()->Unit):Long {
        RecoveryPathAnchor.check(f)
        require(regular(f))
        if(size<minimum || f.length()<size)return 0
        require(f.length()==size)
        // Use the throwing verifier inside the transaction so cancellation
        // is never converted into a false integrity result by valid().
        decode(f,size,sha,canceled=canceled)
        val parent=requireNotNull(f.parentFile)
        val tmp=File(parent,".r91-"+sha+".part")
        RecoveryPathAnchor.check(tmp)
        if(Files.exists(tmp.toPath(),LinkOption.NOFOLLOW_LINKS)){require(regular(tmp));Files.delete(tmp.toPath())}
        try {
            require(parent.usableSpace>size+64L*1024*1024){"R91_COMPRESSION_SPACE"}
            FileOutputStream(tmp).use{raw->
                val stream=if(maximize)object:GZIPOutputStream(raw,128*1024){
                    init{def.setLevel(java.util.zip.Deflater.BEST_COMPRESSION)}
                }else GZIPOutputStream(raw,128*1024)
                stream.use{zip->
                    f.inputStream().use{input->
                        val buf=ByteArray(128*1024)
                        while(true){canceled();val n=input.read(buf);if(n<0)break;zip.write(buf,0,n)}
                    }
                    zip.finish();zip.flush();raw.fd.sync()
                }
            }
            val gain=size-tmp.length()
            // Candidate pass retains even modest gains, with a minimum
            // 4 KiB logical reduction. This is not a physical block claim.
            if(gain<(if(maximize)4096L else maxOf(65536L,size/10)))return 0
            decode(tmp,size,sha,canceled=canceled)
            canceled()
            decode(f,size,sha,canceled=canceled)
            Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            RuntimeFileClone.sync(parent,true)
            return gain
        } finally {Files.deleteIfExists(tmp.toPath())}
    }
}
