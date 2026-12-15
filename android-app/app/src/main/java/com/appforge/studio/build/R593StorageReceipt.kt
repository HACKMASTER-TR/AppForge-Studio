package com.appforge.studio.build

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/** Durable scope for an explicitly requested clean storage migration.
 * This records preparation policy, not physical acceptance or activation. */
internal object R593StorageReceipt {
    const val POLICY="R588_SHARED_PAYLOAD_V2"
    private const val NAME="r593-storage-policy-v1.txt"
    private val stageId=Regex("stage-[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
    private val hash=Regex("[a-f0-9]{64}")
    private val nf=LinkOption.NOFOLLOW_LINKS
    internal data class Record(val stage:String,val apk:String,val preserved:List<String>,val beforeBytes:Long)
    internal fun encode(r:Record):String{
        require(stageId.matches(r.stage) && hash.matches(r.apk) && r.beforeBytes>0)
        require(r.preserved.size in 1..2 && r.preserved==r.preserved.distinct().sorted() &&
            r.stage !in r.preserved && r.preserved.all{stageId.matches(it)})
        return (listOf("R593_STORAGE_V1",POLICY,r.stage,r.apk,r.beforeBytes.toString())+r.preserved)
            .joinToString("\n",postfix="\n")
    }
    internal fun decode(raw:String):Record{
        val l=raw.split('\n')
        require(l.size in 7..8 && l[0]=="R593_STORAGE_V1" && l[1]==POLICY && l.last().isEmpty())
        return Record(l[2],l[3],l.subList(5,l.lastIndex),l[4].toLong()).also{require(encode(it)==raw)}
    }
    internal fun digest(r:Record):String=R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256")
        .digest(encode(r).toByteArray(Charsets.UTF_8)))
    private fun marker(home:File)=File(home,NAME).also{RecoveryPathAnchor.check(home);RecoveryPathAnchor.check(it)}
    internal fun read(home:File):Record?{
        val f=marker(home)
        if(!Files.exists(f.toPath(),nf))return null
        require(Files.isRegularFile(f.toPath(),nf) && f.length() in 1..2048)
        return decode(f.readText(Charsets.UTF_8)).also{require(it.stage==home.name)}
    }
    internal fun publish(home:File,r:Record){
        require(home.name==r.stage && read(home)==null)
        val dest=marker(home)
        val tmp=Files.createTempFile(home.toPath(),".r593-",".part").toFile()
        try{
            FileOutputStream(tmp).use{it.write(encode(r).toByteArray(Charsets.UTF_8));it.fd.sync()}
            require(!Files.exists(dest.toPath(),nf))
            Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(home,true)
            require(read(home)==r)
        }finally{Files.deleteIfExists(tmp.toPath())}
    }
    internal fun requireScope(r:Record,stage:String,apk:String,existing:List<String>,mixed:Boolean){
        require(r.stage==stage && r.apk==apk && existing== (r.preserved+stage).sorted() &&
            !mixed){"R593_CLEAN_MIGRATION_SCOPE_CHANGED"}
    }
    internal fun report(r:Record,after:Long?):String=
        "R593_STORAGE_POLICY="+POLICY+"\nR593_STORAGE_CANDIDATE="+r.stage+
            "\nR593_PRESERVED_STAGES="+r.preserved.joinToString(",")+
            "\nR593_MIXED_ROOT_REUSE=NO\nR593_APP_TOTAL_BEFORE="+r.beforeBytes+
            "\nR593_APP_TOTAL_AFTER_PREPARATION="+(after?.toString()?:"UNKNOWN")+
            "\nR593_PHYSICAL_SAVINGS=NOT_MEASURED\nR593_STORAGE_ACCEPTANCE=NOT_RUN\n"
}
