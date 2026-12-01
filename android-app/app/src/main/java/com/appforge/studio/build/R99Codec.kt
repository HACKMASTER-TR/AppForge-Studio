package com.appforge.studio.build

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream

/** Existing CAS identity is the SHA of the decoded data, never the encoding.
 * Compare bounded GZIP9 and BZIP2 encodings; replace only by measured gain
 * and a full original-length + digest verification. No new native dependency. */
internal object R99Codec {
    private fun regular(f:File)=Files.isRegularFile(f.toPath(),LinkOption.NOFOLLOW_LINKS)
    internal fun isBzip(f:File):Boolean=f.inputStream().use{it.read()==66 && it.read()==90 && it.read()==104}
    private fun encode(source:File,tmp:File,size:Long,bzip:Boolean,canceled:()->Unit={}) {
        require(!Files.exists(tmp.toPath(),LinkOption.NOFOLLOW_LINKS))
        FileOutputStream(tmp).use{raw->
            val encoder=if(bzip)BZip2CompressorOutputStream(raw,9)
            else object:GZIPOutputStream(raw,128*1024){init{def.setLevel(9)}}
            encoder.use{out->
                R91PackedObject.decodedInput(source,size).use{input->
                    val buf=ByteArray(128*1024);var total=0L
                    while(true){canceled();val n=input.read(buf);if(n<0)break
                        total+=n;require(total<=size);out.write(buf,0,n)}
                    require(total==size)
                }
                if(out is GZIPOutputStream)out.finish()
                else (out as BZip2CompressorOutputStream).finish()
                out.flush();raw.fd.sync()
            }
        }
    }
    private fun choose(source:File,dest:File,size:Long,sha:String,limit:Long,canceled:()->Unit):Long {
        RecoveryPathAnchor.check(source);RecoveryPathAnchor.check(dest)
        require(size in 256L*1024..2L*1024*1024*1024 && R91PackedObject.valid(source,size,sha))
        val parent=requireNotNull(dest.parentFile)
        require(parent.usableSpace>size*2+64L*1024*1024){"R99_CODEC_SPACE"}
        val gz=File(parent,".r99-"+sha+".gzip.part")
        val bz=File(parent,".r99-"+sha+".bzip.part")
        for(f in listOf(gz,bz)){RecoveryPathAnchor.check(f);if(Files.exists(f.toPath(),LinkOption.NOFOLLOW_LINKS)){require(regular(f));Files.delete(f.toPath())}}
        try {
            encode(source,gz,size,false,canceled)
            // BZIP2 is CPU-heavy; compare only on moderate-size objects.
            if(size<=16L*1024*1024 && gz.length()<=size*95/100)encode(source,bz,size,true,canceled)
            val best=listOf(gz,bz).filter{regular(it)}.minBy{it.length()}
            val savings=limit-best.length()
            if(savings<maxOf(32768L,limit/50))return 0
            require(best.length()<size && R91PackedObject.valid(best,size,sha)){"R99_CODEC_VERIFY"}
            canceled()
            require(R91PackedObject.valid(source,size,sha)){"R99_SOURCE_CHANGED"}
            if(Files.exists(dest.toPath(),LinkOption.NOFOLLOW_LINKS)) {
                require(Files.isSameFile(source.toPath(),dest.toPath())){"R99_DESTINATION_EXISTS"}
                Files.move(best.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            } else Files.move(best.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(parent,true)
            return dest.length()
        } finally {Files.deleteIfExists(gz.toPath());Files.deleteIfExists(bz.toPath())}
    }
    fun storeSmaller(source:File,dest:File,size:Long,sha:String,canceled:()->Unit={}):Long {
        require(source.absoluteFile!=dest.absoluteFile && regular(source) && source.length()==size)
        if(Files.exists(dest.toPath(),LinkOption.NOFOLLOW_LINKS)) {
            require(!Files.isSameFile(source.toPath(),dest.toPath()) && R91PackedObject.valid(dest,size,sha))
            return if(dest.length()<size)dest.length() else 0
        }
        return choose(source,dest,size,sha,size,canceled)
    }
    fun recompress(file:File,size:Long,sha:String,canceled:()->Unit={}):Long {
        val before=file.length()
        val result=choose(file,file,size,sha,before,canceled)
        return if(result==0L)0 else before-result
    }
}
