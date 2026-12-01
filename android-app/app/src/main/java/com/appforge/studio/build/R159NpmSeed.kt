package com.appforge.studio.build

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Base64
import org.json.JSONObject

/** Only app-shipped lockfile integrity pins; never retain project or Gradle
 * state. Workspaces are disposable; each retained tarball is independently
 * verified before publication and again before reuse. */
internal object R159NpmSeed {
    private const val LIMIT=384L*1024*1024
    private const val PACKAGE_LIMIT=128L*1024*1024
    private val nofollow=LinkOption.NOFOLLOW_LINKS
    data class Seed(val store:File,val workspace:File,val keys:Set<String>,val initialBytes:Long)
    private fun directory(f:File):File {
        RecoveryPathAnchor.check(f)
        if(!f.exists())require(f.mkdir())
        require(Files.isDirectory(f.toPath(),nofollow))
        return f
    }
    /** Accept only the known Android platform alias, not arbitrary symlink workspaces. */
    internal fun seedDirectory(workspace:File,platformPath:(File)->File=RecoveryPathAnchor::androidPlatformPath):File =
        directory(File(platformPath(workspace),"r159-npm-seed"))
    internal fun key(integrity:String):String {
        require(integrity.matches(Regex("sha512-[A-Za-z0-9+/]{86}==")))
        return Base64.getDecoder().decode(integrity.removePrefix("sha512-")).joinToString(""){"%02x".format(it.toInt() and 255)}+".tgz"
    }
    internal fun valid(file:File,name:String,canceled:()->Unit={}):Boolean {
        RecoveryPathAnchor.check(file)
        if(!name.matches(Regex("[0-9a-f]{128}[.]tgz"))||!Files.isRegularFile(file.toPath(),nofollow)||file.length() !in 1..PACKAGE_LIMIT)return false
        val md=MessageDigest.getInstance("SHA-512")
        file.inputStream().use{input->
            val buf=ByteArray(128*1024)
            var count=0L
            while(true){canceled();val n=input.read(buf);if(n<0)break;count+=n;if(count>PACKAGE_LIMIT)return false;md.update(buf,0,n)}
            if(count!=file.length())return false
        }
        return md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}+".tgz"==name
    }
    fun prepare(app:Context,workspace:File,canceled:()->Unit={}):Seed {
        val lock=JSONObject(app.assets.open("device-build/r88-expo-package-lock.json").bufferedReader().use{it.readText()})
        require(lock.getInt("lockfileVersion")==3)
        val packages=lock.getJSONObject("packages")
        val keys=packages.keys().asSequence().filter{it.isNotEmpty()}.map{key(packages.getJSONObject(it).getString("integrity"))}.toSet()
        require(keys.size in 1..1000)
        val store=directory(File(RecoveryPathAnchor.androidPlatformPath(app.noBackupFilesDir),"r159-expo-npm-seed-v1"))
        val guest=seedDirectory(workspace)
        var used=0L
        for(f in requireNotNull(store.listFiles()).sortedBy{it.name}){
            canceled()
            if(f.name !in keys||!valid(f,f.name,canceled))continue
            if(f.length()>LIMIT-used)continue
            val out=File(guest,f.name)
            Files.copy(f.toPath(),out.toPath())
            require(valid(out,f.name,canceled))
            used+=out.length()
        }
        return Seed(store,guest,keys,used)
    }
    fun persist(seed:Seed,canceled:()->Unit={}):String {
        var used=0L;var count=0;var added=0L
        // Include all existing bytes (even unknown files) in the admission budget.
        for(f in requireNotNull(seed.store.listFiles())){canceled();require(Files.isRegularFile(f.toPath(),nofollow));used=Math.addExact(used,f.length())}
        for(f in requireNotNull(seed.workspace.listFiles()).sortedBy{it.name}){
            canceled()
            if(f.name !in seed.keys||!valid(f,f.name,canceled))continue
            val out=File(seed.store,f.name);RecoveryPathAnchor.check(out)
            if(Files.exists(out.toPath(),nofollow))continue
            if(f.length()>LIMIT-used||seed.store.usableSpace<f.length()+64L*1024*1024)continue
            val tmp=Files.createTempFile(seed.store.toPath(),".r159-",".part").toFile()
            try {
                FileOutputStream(tmp).use{target->f.inputStream().use{it.copyTo(target,128*1024)};target.fd.sync()}
                require(valid(tmp,f.name,canceled))
                canceled()
                Files.move(tmp.toPath(),out.toPath(),StandardCopyOption.ATOMIC_MOVE)
                RuntimeFileClone.sync(seed.store,true)
                used+=out.length();added+=out.length();count++
            }finally{Files.deleteIfExists(tmp.toPath())}
        }
        return "R159_NPM_SEED=PASS NEW_PACKAGES="+count+" ADDED_BYTES="+added+" RETAINED_BYTES="+used+" REUSED_INPUT_BYTES="+seed.initialBytes
    }
}
