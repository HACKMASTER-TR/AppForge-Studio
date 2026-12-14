package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.zip.ZipFile

/** Reversible storage only. The pip cache layout is not a public API.
 * Recognize a narrow default-cache layout if present; do not assume it
 * is present on a device or change pip's cache/index/installation policy. */
internal object R555PythonWheelContent {
    private val path=Regex("root/[.]cache/pip/wheels/[a-f0-9]{2}/[a-f0-9]{2}/[a-f0-9]{2}/[a-f0-9]{56}/[A-Za-z0-9_.+-]{1,220}[.]whl")
    private val nf=LinkOption.NOFOLLOW_LINKS
    internal fun eligible(relative:String,e:RuntimeGenerationStore.Entry):Boolean=
        e.kind=="file" && !e.executable && e.size in 4096L..2L*1024*1024*1024 &&
            e.digest.matches(Regex("[a-f0-9]{64}")) && path.matches(relative)

    /** Check archive shape and the exact sealed SHA-256. This is not a
     * wheel installer, RECORD verification or ABI compatibility decision. */
    internal fun requireContent(relative:String,file:File,e:RuntimeGenerationStore.Entry,check:()->Unit={}){
        require(eligible(relative,e))
        RecoveryPathAnchor.check(file)
        require(Files.isRegularFile(file.toPath(),nf) && file.length()==e.size)
        require(R525Digest.FileHasher().sha(file,check)==e.digest){"R555_WHEEL_CONTENT_IDENTITY"}
        ZipFile(file).use{zip->
            require(zip.size() in 3..100000)
            val names=HashSet<String>()
            val info=HashSet<String>()
            val entries=zip.entries()
            while(entries.hasMoreElements()){
                check()
                val entry=entries.nextElement()
                val name=entry.name
                val normalized=name.removeSuffix("/")
                require(normalized.isNotEmpty() && !normalized.startsWith("/") &&
                    '\\' !in normalized && ':' !in normalized &&
                    normalized.split('/').none{it.isEmpty() || it=="." || it==".."} &&
                    names.add(normalized)){"R555_WHEEL_PATH"}
                if(!entry.isDirectory && name.endsWith(".dist-info/WHEEL") &&
                    name.count{it=='/'}==1)info.add(name.substringBefore('/'))
            }
            require(info.size==1){"R555_WHEEL_METADATA"}
            val prefix=info.single()
            for(name in listOf("WHEEL","METADATA","RECORD")){
                val entry=requireNotNull(zip.getEntry(prefix+"/"+name)){"R555_WHEEL_METADATA"}
                require(!entry.isDirectory && entry.size>0)
            }
        }
    }
}
