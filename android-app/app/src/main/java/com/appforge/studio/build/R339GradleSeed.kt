package com.appforge.studio.build

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Only the app-authored R88 fixture may publish this Gradle 8.14 dependency seed.
 * User builds receive independent copies; their code cannot change the seed through the guest.
 * No init scripts, transformed classes, daemons, credentials or project state are exported. */
internal object R339GradleSeed {
    private const val LIMIT=1536L*1024*1024
    private const val MAX_FILES=30000
    private const val PREFIX="modules-2/"
    private const val FOOJAY="files-2.1/org.gradle.toolchains.foojay-resolver-convention/org.gradle.toolchains.foojay-resolver-convention.gradle.plugin/0.5.0/"
    private val nofollow=LinkOption.NOFOLLOW_LINKS
    private fun store(app:Context)=File(RecoveryPathAnchor.androidPlatformPath(app.noBackupFilesDir),"r339-expo-gradle-814-seed-v1")
    internal fun allowed(path:String):Boolean {
        val parts=path.split('/')
        return parts.size>=2 && parts.all{it.isNotEmpty() && it!="." && it!=".." && !it.contains('\\')} &&
            (parts[0] in setOf("files-2.1","metadata-2.107","resources-2.1")) &&
            !parts.last().endsWith(".lock") && parts.last()!="gc.properties"
    }
    private fun digest(file:File,canceled:()->Unit):String {
        val md=MessageDigest.getInstance("SHA-256")
        file.inputStream().use{input->val b=ByteArray(128*1024);while(true){canceled();val n=input.read(b);if(n<0)break;md.update(b,0,n)}}
        return md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
    private fun regular(file:File):Boolean=Files.isRegularFile(file.toPath(),nofollow)
    private fun transfer(input:java.io.InputStream,out:java.io.OutputStream,limit:Long,canceled:()->Unit):Long {
        var total=0L;val b=ByteArray(128*1024)
        while(true){canceled();val n=input.read(b);if(n<0)break;total+=n;require(total<=limit){"R339_SEED_LIMIT"};out.write(b,0,n)}
        return total
    }
    fun prepare(app:Context,workspace:File,canceled:()->Unit={}):Boolean {
        val source=store(app);RecoveryPathAnchor.check(source)
        if(!Files.exists(source.toPath(),nofollow))return false
        val archive=File(source,"seed.zip");val seal=File(source,"sha256")
        RecoveryPathAnchor.check(archive);RecoveryPathAnchor.check(seal)
        require(regular(archive) && regular(seal) && seal.length()==64L && archive.length() in 1..LIMIT){"R339_GRADLE_SEED_INVALID"}
        require(digest(archive,canceled)==seal.readText()){"R339_GRADLE_SEED_HASH"}
        val target=File(RecoveryPathAnchor.androidPlatformPath(workspace),"r339-gradle-seed")
        RecoveryPathAnchor.check(target);require(target.mkdir())
        try {
            ZipFile(archive).use{zip->
                val entries=zip.entries().asSequence().toList()
                require(entries.size in 1..MAX_FILES && entries.any{it.name.startsWith(PREFIX+FOOJAY)})
                require(entries.map{it.name}.distinct().size==entries.size)
                var used=0L
                for(entry in entries){
                    canceled();require(!entry.isDirectory && entry.name.startsWith(PREFIX) && allowed(entry.name.removePrefix(PREFIX)))
                    require(entry.size in 0..(LIMIT-used) && target.usableSpace>entry.size+64L*1024*1024)
                    val output=File(target,entry.name);RecoveryPathAnchor.check(output)
                    require(output.parentFile!!.isDirectory || output.parentFile!!.mkdirs())
                    require(!Files.exists(output.toPath(),nofollow))
                    FileOutputStream(output).use{out->zip.getInputStream(entry).use{input->require(transfer(input,out,entry.size,canceled)==entry.size)}}
                    used+=entry.size
                }
            }
            return true
        } catch(t:Throwable){target.deleteRecursively();throw t}
    }
    /** Call exclusively after the fixed fixture has produced its validated offline APK. */
    fun persist(app:Context,clone:File,canceled:()->Unit={}):String {
        val destination=store(app);RecoveryPathAnchor.check(destination)
        if(Files.exists(destination.toPath(),nofollow))return "R339_GRADLE_SEED=ALREADY_PRESENT"
        val modules=File(clone,"root/.gradle-appforge/caches/modules-2");RecoveryPathAnchor.check(modules)
        if(!modules.isDirectory)return "R339_GRADLE_SEED=MODULE_CACHE_MISSING"
        val stage=Files.createTempDirectory(destination.parentFile!!.toPath(),".r339-").toFile()
        try {
            var count=0;var total=0L;var foojay=false
            val archive=File(stage,"seed.zip")
            FileOutputStream(archive).use{raw->
                ZipOutputStream(raw).use{zip->
                    zip.setLevel(1)
                    Files.walk(modules.toPath()).use{paths->paths.iterator().forEachRemaining{path->
                        canceled();require(!Files.isSymbolicLink(path)){"R339_SEED_SYMLINK"}
                        if(Files.isRegularFile(path,nofollow)){
                            val rel=modules.toPath().relativize(path).toString()
                            if(allowed(rel)){
                                val size=Files.size(path)
                                require(++count<=MAX_FILES && size in 0..(LIMIT-total) && stage.usableSpace>size+64L*1024*1024){"R339_SEED_LIMIT"}
                                zip.putNextEntry(ZipEntry(PREFIX+rel))
                                Files.newInputStream(path).use{input->require(transfer(input,zip,size,canceled)==size)}
                                zip.closeEntry();total+=size
                                if(rel.startsWith(FOOJAY))foojay=true
                            }
                        }else require(Files.isDirectory(path,nofollow))
                    }}
                    zip.finish();zip.flush();raw.fd.sync()
                }
            }
            if(!foojay || count==0)return "R339_GRADLE_SEED=FOOJAY_NOT_CAPTURED"
            require(archive.length() in 1..LIMIT)
            FileOutputStream(File(stage,"sha256")).use{it.write(digest(archive,canceled).toByteArray());it.fd.sync()}
            RuntimeFileClone.sync(stage,true)
            canceled()
            Files.move(stage.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(destination.parentFile!!,true)
            return "R339_GRADLE_SEED=PASS FILES=$count RAW_BYTES=$total STORED_BYTES="+File(destination,"seed.zip").length()
        }finally{stage.deleteRecursively()}
    }
}
