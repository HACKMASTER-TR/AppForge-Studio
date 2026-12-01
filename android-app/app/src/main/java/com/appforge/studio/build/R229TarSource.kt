package com.appforge.studio.build

import java.io.*
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream

/** TAR references identify an ordinal, never a pathname. The pinned original
 * archive is immutable. A short-lived session converts regular entries into a
 * temporary indexed ZIP (no compression work, no filesystem extraction).
 * Original CAS length and SHA are still checked on every read by R91. */
internal object R229TarSource {
    private const val GZ="@APPFORGE_TAR_GZ_V1@/"
    private const val XZ="@APPFORGE_TAR_XZ_V1@/"
    private const val MAX=2L*1024*1024*1024
    data class Ref(val xz:Boolean,val ordinal:Int)
    fun name(archiveName:String,ordinal:Int):String {
        require(ordinal in 1..100000)
        val prefix=when{
            archiveName.endsWith(".tar.xz")->XZ
            archiveName.endsWith(".tar.gz")||archiveName.endsWith(".tgz")->GZ
            else->error("R229_TAR_FORMAT")
        }
        return prefix+ordinal
    }
    fun parse(name:String):Ref? {
        val xz=name.startsWith(XZ)
        if(!xz&&!name.startsWith(GZ))return null
        val n=name.removePrefix(if(xz)XZ else GZ)
        require(n.matches(Regex("[1-9][0-9]{0,5}")) && n.toInt() in 1..100000)
        return Ref(xz,n.toInt())
    }
    private fun expanded(archive:File,xz:Boolean):InputStream {
        RecoveryPathAnchor.check(archive)
        require(Files.isRegularFile(archive.toPath(),LinkOption.NOFOLLOW_LINKS))
        val raw=archive.inputStream().buffered()
        try{return if(xz)XZInputStream(raw,R139TarReview.archiveMemoryLimitKiB()) else GZIPInputStream(raw,128*1024)}
        catch(e:Throwable){raw.close();throw e}
    }
    private fun regular(e:org.apache.commons.compress.archivers.tar.TarArchiveEntry)=
        e.isFile&&!e.isSymbolicLink&&!e.isLink&&!e.isSparse&&e.size>0
    /** A non-session caller may access a single entry without temporary files. */
    fun open(archive:File,ref:Ref,size:Long):InputStream {
        val tar=TarArchiveInputStream(R139TarReview.Budget(expanded(archive,ref.xz),MAX,{}))
        try{
            var n=0
            while(true){
                val e=tar.nextTarEntry?:error("R229_ENTRY_MISSING")
                if(++n==ref.ordinal){
                    require(regular(e)&&e.size==size){"R229_ENTRY_SIZE"}
                    return tar
                }
                require(n<100000)
            }
        }catch(e:Throwable){tar.close();throw e}
    }
    internal class Index(val file:File,val zip:ZipFile):Closeable{
        override fun close(){try{zip.close()}finally{Files.deleteIfExists(file.toPath())}}
    }
    fun index(archive:File,xz:Boolean,limit:Long,canceled:()->Unit={}):Index {
        require(limit in 1..MAX)
        val tmp=RecoveryPathAnchor.androidPlatformPath(File(requireNotNull(System.getProperty("java.io.tmpdir")){"R229_TEMP_DIRECTORY"}))
        RecoveryPathAnchor.check(tmp)
        require(tmp.isDirectory && tmp.usableSpace>limit+64L*1024*1024){"R229_TEMP_SPACE"}
        // App cache only; a process death cannot publish a replacement from this file.
        val stage=Files.createTempFile(tmp.toPath(),"appforge-r229-",".zip").toFile()
        try{
            val source=R139TarReview.Budget(expanded(archive,xz),limit,canceled)
            TarArchiveInputStream(source).use{tar->
                ZipOutputStream(stage.outputStream().buffered()).use{out->
                    out.setLevel(0)
                    var ordinal=0;val buf=ByteArray(128*1024)
                    while(true){
                        canceled()
                        val e=tar.nextTarEntry?:break
                        require(++ordinal<=100000){"R229_ENTRY_LIMIT"}
                        if(!regular(e))continue
                        require(e.size<=limit-source.count){"R229_EXPANSION"}
                        out.putNextEntry(ZipEntry(ordinal.toString()))
                        var nread=0L
                        while(true){
                            canceled();val n=tar.read(buf);if(n<0)break
                            nread+=n;require(nread<=e.size);out.write(buf,0,n)
                        }
                        require(nread==e.size);out.closeEntry()
                    }
                }
            }
            require(stage.length()<=limit+16L*1024*1024)
            return Index(stage,ZipFile(stage))
        }catch(e:Throwable){Files.deleteIfExists(stage.toPath());throw e}
    }
}
