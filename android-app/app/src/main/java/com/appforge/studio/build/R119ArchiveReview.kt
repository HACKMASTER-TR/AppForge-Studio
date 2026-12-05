package com.appforge.studio.build

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Read-only archive overlap measurement. A byte match is not permission to
 * remove a source archive; ZIP entry names never become filesystem paths. */
internal object R119ArchiveReview {
    private val evidence=setOf(
        "opt/appforge-device/jdk-17/bin/java",
        "opt/appforge-device/android-sdk/build-tools/36.0.0/aapt2",
        "opt/appforge-device/node-26.14.0/bin/node",
        "opt/appforge-device/node-22.23.3/bin/node",
        "opt/appforge-device/rust-1.100.1/bin/cargo",
        "opt/appforge-device/rust-1.100.1/bin/rustc",
        "opt/appforge-device/rust-1.85.1/bin/cargo",
        "opt/appforge-device/rust-1.85.1/bin/rustc",
        "opt/appforge-device/android-sdk/cmake/3.22.1/bin/cmake"
    )
    fun directEvidence(relative:String):Boolean=relative in evidence
    data class Result(val matches:Set<String>,val readBytes:Long,val incomplete:Boolean,val entryNames:Map<String,String> = emptyMap())
    internal fun compareZip(archive:File,expected:Map<String,Long>,budget:Long,canceled:()->Unit={}):Result {
        RecoveryPathAnchor.check(archive)
        require(budget>=0 && archive.isFile)
        require(expected.keys.all{it.matches(Regex("[a-f0-9]{64}"))})
        val lengths=expected.values.toHashSet()
        val matches=linkedSetOf<String>()
        val names=linkedMapOf<String,String>()
        var read=0L;var incomplete=false;var entries=0
        ZipFile(archive).use{zip->
            val it=zip.entries()
            val buffer=ByteArray(128*1024)
            while(it.hasMoreElements()) {
                canceled()
                if(++entries>100_000){incomplete=true;break}
                val entry=it.nextElement()
                if(entry.isDirectory || entry.size !in lengths || entry.size<=0)continue
                if(entry.size>budget-read){incomplete=true;continue}
                val md=MessageDigest.getInstance("SHA-256")
                var nread=0L
                zip.getInputStream(entry).use{input->
                    while(true) {
                        canceled()
                        val n=input.read(buffer)
                        if(n<0)break
                        nread+=n;read+=n
                        require(nread<=entry.size && read<=budget){"R119_ZIP_EXPANSION"}
                        md.update(buffer,0,n)
                    }
                }
                require(nread==entry.size){"R119_ZIP_SIZE"}
                val sha=md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
                if(expected[sha]==entry.size){matches.add(sha);if(entry.name.toByteArray(Charsets.UTF_8).size<=4096)names.putIfAbsent(sha,entry.name)}
            }
        }
        return Result(matches,read,incomplete,names)
    }
}
