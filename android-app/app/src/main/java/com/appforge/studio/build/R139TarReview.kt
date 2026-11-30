package com.appforge.studio.build

import java.io.*
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream

/** Bounded read-only TAR review. No extraction, link traversal or archive
 * mutation. XZ is optional: no new dependency is fetched by the local build. */
internal object R139TarReview {
    data class Result(val matches:Set<String>,val bytes:Long,val partial:Boolean,val unavailable:Boolean=false)
    private class Limit:IOException()
    private class Budget(input:InputStream,val max:Long,val checkpoint:()->Unit):FilterInputStream(input) {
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
        val raw=archive.inputStream().buffered()
        val expanded=try {
            when {
                name.endsWith(".tar.gz")||name.endsWith(".tgz")->GZIPInputStream(raw,128*1024)
                name.endsWith(".tar.xz")->{
                    // Tukaani XZ may not be part of the pinned offline APK dependencies.
                    val cls=Class.forName("org.tukaani.xz.XZInputStream")
                    cls.getConstructor(InputStream::class.java,Int::class.javaPrimitiveType!!).newInstance(raw,65536) as InputStream
                }
                else->error("R139_TAR_FORMAT")
            }
        }catch(e:ClassNotFoundException){raw.close();return Result(emptySet(),0,true,true)}
         catch(e:NoClassDefFoundError){raw.close();return Result(emptySet(),0,true,true)}
         catch(e:Throwable){raw.close();throw e}
        val bounded=Budget(expanded,budget,canceled)
        val sizes=expected.values.toHashSet()
        val matches=linkedSetOf<String>();var partial=false;var entries=0
        try {
            TarArchiveInputStream(bounded).use{tar->
                val buf=ByteArray(128*1024)
                while(true){
                    canceled()
                    val entry=tar.nextTarEntry?:break
                    if(++entries>100_000){partial=true;break}
                    if(!entry.isFile||entry.isSymbolicLink||entry.isLink||entry.size !in sizes||entry.size<=0)continue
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
                    if(expected[sha]==bytes)matches.add(sha)
                }
            }
        }catch(e:Limit){partial=true}
        return Result(matches,bounded.count,partial)
    }
}
