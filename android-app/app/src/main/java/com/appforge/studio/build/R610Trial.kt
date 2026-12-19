package com.appforge.studio.build

import java.io.File
import java.util.zip.ZipFile
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Only two fixed offline arms share this diagnostic ledger. Never a trust source. */
internal class R610Trial:AbstractCoroutineContextElement(Key){
    companion object Key:CoroutineContext.Key<R610Trial>{
        fun choose(workers:Int,thermal:Int,available:Long?,low:Boolean?,pss:Long):R606Backend=when{
            low!=false || available==null || available<2048L*1024*1024 ||
                thermal !in 0..2 || pss<=0 || pss>=512L*1024 || workers<2 -> R606Backend.RUST1
            workers<4 || thermal==2 || pss>=384L*1024 || available<4096L*1024*1024 -> R606Backend.RUST2
            else -> R606Backend.RUST4
        }

        fun payload(file:File,sha:String,check:()->Unit):String{
            if(file.extension !in setOf("apk","aab"))return sha
            val md=java.security.MessageDigest.getInstance("SHA-256")
            val buffer=ByteArray(65536)
            ZipFile(file).use{z->
                require(z.size() in 1..50000)
                val rows=z.entries().asSequence().filterNot{
                    it.isDirectory || it.name.matches(Regex("META-INF/([^/]+[.](RSA|DSA|EC|SF)|MANIFEST[.]MF)",RegexOption.IGNORE_CASE))
                }.sortedBy{it.name}.toList()
                require(rows.isNotEmpty())
                var bytes=0L
                var prior:String?=null
                for(entry in rows){
                    check()
                    require(entry.name!=prior && entry.size>=0)
                    prior=entry.name
                    bytes=Math.addExact(bytes,entry.size)
                    require(bytes<=1024L*1024*1024)
                    val name=entry.name.toByteArray(Charsets.UTF_8)
                    md.update(java.nio.ByteBuffer.allocate(12).putInt(name.size).putLong(entry.size).array())
                    md.update(name)
                    var count=0L
                    z.getInputStream(entry).use{stream->
                        while(true){
                            check()
                            val n=stream.read(buffer)
                            if(n<0)break
                            count+=n
                            require(count<=entry.size)
                            md.update(buffer,0,n)
                        }
                    }
                    require(count==entry.size)
                }
            }
            return md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
        }
    }
    private val sizes=linkedMapOf<String,Long>()
    private val reference=linkedMapOf<String,String>()
    private val compared=hashSetOf<String>()
    private val changed=mutableListOf<String>()
    private var baselineMs=0L
    private var hybridMs=0L
    fun record(hybrid:Boolean,id:OfflineModuleId,file:File,sha:String,check:()->Unit){
        val start=System.nanoTime()
        val key=id.name+"/"+file.name
        val content=payload(file,sha,check)
        if(key in R548EngineSpec.exportPaths) sizes[(if(hybrid)"HYBRID" else "BASELINE")+" FILE="+key]=file.length()
        if(!hybrid){
            require(reference.put(key,content)==null)
            baselineMs+=(System.nanoTime()-start)/1000000
        }else{
            require(compared.add(key))
            if(reference.getValue(key)!=content)changed.add(key)
            hybridMs+=(System.nanoTime()-start)/1000000
        }
    }
    fun report():String{
        require(reference.keys==R548EngineSpec.exportPaths && reference.size==15 && compared==reference.keys){"R610_ARTIFACT_SET_CHANGED"}
        return "R610_CONTENT SET=15/15 MATCH="+(15-changed.size)+" DIFFERENT="+changed.size+
            " REVIEW="+changed.joinToString(",").ifEmpty{"NONE"}+
            " BASE_AUDIT_MS=$baselineMs HYBRID_AUDIT_MS=$hybridMs APK_AAB=NON_SIGNATURE_PAYLOAD OTHER=RAW APK_EXE_EXECUTION=NOT_RUN"+
            sizes.entries.joinToString(""){(key,size)->"\nARTIFACT_SIZE ARM=$key BYTES=$size"}
    }
}
