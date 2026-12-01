package com.appforge.studio.build

import java.io.*
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream

/** Bounded read-only TAR review. No extraction, link traversal or archive
 * mutation. XZ decoding uses the explicit Java codec dependency. */
internal object R139TarReview {
    data class Result(val matches:Set<String>,val bytes:Long,val partial:Boolean,val unavailable:Boolean=false,
        val memoryNeededKiB:Int=0,val memoryLimitKiB:Int=0,val ordinals:Map<String,Int> = emptyMap())
    // Never request unbounded XZ memory. Keep 64 MiB of heap headroom.
    internal fun archiveMemoryLimitKiB(maxHeap:Long,usedHeap:Long):Int =
        ((maxHeap-usedHeap-64L*1024*1024).coerceIn(0L,128L*1024*1024)/1024L).toInt()
    internal fun archiveMemoryLimitKiB():Int {
        val rt=Runtime.getRuntime()
        return archiveMemoryLimitKiB(rt.maxMemory(),rt.totalMemory()-rt.freeMemory())
    }
    private class Limit:IOException()
    internal class Budget(input:InputStream,val max:Long,val checkpoint:()->Unit):FilterInputStream(input) {
        var count=0L
        override fun read():Int {
            checkpoint()
            if(count>=max)throw Limit()
            return super.read().also{if(it>=0)count++}
        }
        override fun read(b:ByteArray,off:Int,len:Int):Int {
            if(len==0)return 0
            checkpoint()
            if(count>=max)throw Limit()
            val n=super.read(b,off,minOf(len.toLong(),max-count).toInt())
            if(n>0)count+=n
            return n
        }
        override fun skip(n:Long):Long {
            var remaining=n
            val buf=ByteArray(32768)
            while(remaining>0) {
                val k=read(buf,0,minOf(remaining,buf.size.toLong()).toInt())
                if(k<0)break
                remaining-=k
            }
            return n-remaining
        }
    }
    fun compare(archive:File,name:String,expected:Map<String,Long>,budget:Long,canceled:()->Unit={}):Result {
        RecoveryPathAnchor.check(archive);require(archive.isFile && budget>0)
        val memoryLimit=if(name.endsWith(".tar.xz"))archiveMemoryLimitKiB() else 0
        val raw=archive.inputStream().buffered()
        val expanded=try {
            when {
                name.endsWith(".tar.gz")||name.endsWith(".tgz")->GZIPInputStream(raw,128*1024)
                name.endsWith(".tar.xz")->{
                    org.tukaani.xz.XZInputStream(raw,memoryLimit)
                }
                else->error("R139_TAR_FORMAT")
            }
        }catch(e:ClassNotFoundException){raw.close();return Result(emptySet(),0,true,true)}
         catch(e:NoClassDefFoundError){raw.close();return Result(emptySet(),0,true,true)}
         catch(e:org.tukaani.xz.MemoryLimitException){raw.close();return Result(emptySet(),0,true,false,e.memoryNeeded,e.memoryLimit)}
         catch(e:Throwable){raw.close();throw e}
        val bounded=Budget(expanded,budget,canceled)
        val sizes=expected.values.toHashSet()
        val matches=linkedSetOf<String>();val ordinals=linkedMapOf<String,Int>();var partial=false;var entries=0;var needed=0;var applied=memoryLimit
        try {
            TarArchiveInputStream(bounded).use{tar->
                val buf=ByteArray(128*1024)
                while(true){
                    canceled()
                    val entry=tar.nextTarEntry?:break
                    if(++entries>100_000){partial=true;break}
                    if(!entry.isFile||entry.isSymbolicLink||entry.isLink||entry.isSparse||entry.size !in sizes||entry.size<=0)continue
                    if(entry.size>budget-bounded.count){partial=true;break}
                    val md=MessageDigest.getInstance("SHA-256");var bytes=0L
                    while(true){
                        canceled();val n=tar.read(buf)
                        if(n<0)break
                        bytes+=n;require(bytes<=entry.size){"R139_TAR_EXPANSION"}
                        md.update(buf,0,n)
                    }
                    require(bytes==entry.size){"R139_TAR_SIZE"}
                    val sha=md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
                    if(expected[sha]==bytes){matches.add(sha);ordinals.putIfAbsent(sha,entries)}
                }
            }
        }catch(e:Limit){partial=true}
         catch(e:org.tukaani.xz.MemoryLimitException){partial=true;needed=e.memoryNeeded;applied=e.memoryLimit}
        return Result(matches,bounded.count,partial,false,needed,applied,ordinals)
    }
}
