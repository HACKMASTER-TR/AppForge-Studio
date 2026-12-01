package com.appforge.studio.build

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream

/** Lossless CAS-only optimization. A bounded trial of preset 3, no new
 * persistent object format beyond standard XZ, no rollback or archive deletion.
 * The caller holds the CAS mutation lease and verifies all original seals. */
internal object R209XzCodec {
    private val magic=byteArrayOf(0xfd.toByte(),0x37,0x7a,0x58,0x5a,0x00)
    private val nofollow=LinkOption.NOFOLLOW_LINKS
    fun isXz(f:File):Boolean=Files.isRegularFile(f.toPath(),nofollow) &&
        f.length()>=magic.size && f.inputStream().use{it.readNBytes(magic.size).contentEquals(magic)}
    internal fun recompress(f:File,size:Long,sha:String,canceled:()->Unit={}):Long {
        RecoveryPathAnchor.check(f)
        require(size in 256L*1024..64L*1024*1024 && Files.isRegularFile(f.toPath(),nofollow))
        val before=f.length()
        require(R91PackedObject.valid(f,size,sha,canceled=canceled))
        if((before<size && (isXz(f)||R129ZipSource.isReference(f)||R109Blocks.isManifest(f))) || before<65536L)return 0
        val parent=requireNotNull(f.parentFile)
        require(parent.usableSpace>size+64L*1024*1024){"R209_SPACE"}
        val tmp=File(parent,".r209-"+sha+".part")
        RecoveryPathAnchor.check(tmp)
        if(Files.exists(tmp.toPath(),nofollow)){require(Files.isRegularFile(tmp.toPath(),nofollow));Files.delete(tmp.toPath())}
        try {
            val options=LZMA2Options(3)
            require(options.encoderMemoryUsage<=65536 && options.decoderMemoryUsage<=65536){"R209_MEMORY"}
            val md=MessageDigest.getInstance("SHA-256")
            var total=0L
            FileOutputStream(tmp).use{raw->
                XZOutputStream(raw,options).use{out->
                    R91PackedObject.decodedInput(f,size).use{input->
                        val buf=ByteArray(128*1024)
                        while(true){
                            canceled();val n=input.read(buf);if(n<0)break
                            total+=n;require(total<=size)
                            md.update(buf,0,n);out.write(buf,0,n)
                        }
                    }
                    // XZOutputStream rejects flush() after finish().
                    // The underlying file stream stays open until use closes it.
                    out.finish()
                    raw.flush()
                    raw.fd.sync()
                }
            }
            require(total==size && md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}==sha){"R209_SOURCE_SHA"}
            val gain=before-tmp.length()
            if(gain<maxOf(32768L,before/50))return 0
            require(tmp.length()<size && R91PackedObject.valid(tmp,size,sha,canceled=canceled)){"R209_XZ_VERIFY"}
            canceled()
            require(R91PackedObject.valid(f,size,sha,canceled=canceled)){"R209_SOURCE_CHANGED"}
            Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            RuntimeFileClone.sync(parent,true)
            return gain
        }finally{Files.deleteIfExists(tmp.toPath())}
    }
    fun optimize(items:List<R109Blocks.Item>,canceled:()->Unit={}):String {
        var inspected=0;var input=0L;var saved=0L;var changed=0
        for(item in items.sortedByDescending{it.file.length()}){
            canceled()
            if(inspected>=128)break
            if(item.size !in 256L*1024..64L*1024*1024 || item.size>512L*1024*1024-input || item.file.length()<65536L)continue
            if(item.file.length()<item.size && (isXz(item.file)||R129ZipSource.isReference(item.file)||R109Blocks.isManifest(item.file)))continue
            inspected++;input+=item.size
            val gain=recompress(item.file,item.size,item.sha,canceled)
            if(gain>0){changed++;saved+=gain}
        }
        return "R209_XZ=PASS EXAMINED="+inspected+" INPUT_BYTES="+input+" OBJECTS="+changed+" STORED_BYTES_SAVED="+saved
    }
}
