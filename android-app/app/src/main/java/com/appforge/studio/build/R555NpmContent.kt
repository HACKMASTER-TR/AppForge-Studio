package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest

/** Only fixed npm cacache content objects, never index, tmp, locks, logs,
 * package metadata or installed node_modules. The SHA-512 filename is
 * independently checked before a fresh candidate may project the bytes. */
internal object R555NpmContent {
    private val path=Regex("opt/appforge-device/(npm-cache-v1|npm-cache-expo54-v1|r545-expo-candidate/npm-cache)/_cacache/content-v2/sha512/([0-9a-f]{2})/([0-9a-f]{2})/([0-9a-f]{124})")
    private val nf=LinkOption.NOFOLLOW_LINKS
    internal fun digest(relative:String):String?=path.matchEntire(relative)?.let{
        it.groupValues[2]+it.groupValues[3]+it.groupValues[4]
    }
    internal fun eligible(relative:String,e:RuntimeGenerationStore.Entry):Boolean=
        e.kind=="file" && !e.executable && e.size in 16L*1024..2L*1024*1024*1024 &&
            e.digest.matches(Regex("[a-f0-9]{64}")) && digest(relative)!=null

    internal fun requireContent(relative:String,file:File,e:RuntimeGenerationStore.Entry,check:()->Unit={}){
        require(eligible(relative,e))
        RecoveryPathAnchor.check(file)
        require(Files.isRegularFile(file.toPath(),nf) && file.length()==e.size)
        val sha512=MessageDigest.getInstance("SHA-512")
        val sha256=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(128*1024)
        var bytes=0L
        Files.newInputStream(file.toPath(),nf).use{input->
            while(true){
                check()
                val n=input.read(buffer)
                if(n<0)break
                require(n>0)
                bytes=Math.addExact(bytes,n.toLong())
                require(bytes<=e.size)
                sha512.update(buffer,0,n);sha256.update(buffer,0,n)
            }
        }
        require(bytes==e.size && R525Digest.hex(sha512.digest())==digest(relative) &&
            R525Digest.hex(sha256.digest())==e.digest){"R555_NPM_CONTENT_IDENTITY"}
    }
}
