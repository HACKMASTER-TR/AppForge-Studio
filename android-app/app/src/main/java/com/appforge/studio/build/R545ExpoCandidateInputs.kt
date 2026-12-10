package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

/** APK-authenticated research inputs, restricted to an unselected candidate.
 * The original signer authenticates the APK; this is not a new R2 catalog.
 * Passing the local export smoke is not native build or production admission. */
internal object R545ExpoCandidateInputs {
    const val ASSET="r545-expo-candidate"
    const val PREFIX="opt/appforge-device/r545-expo-candidate"
    val gradleArchive=R68PinnedAndroidArchives.Archive("gradle-9.4.1-bin.zip",
        "https://services.gradle.org/distributions/gradle-9.4.1-bin.zip",
        "2ab2958f2a1e51120c326cad6f385153bb11ee93b3c216c5fccebfdfbb7ec6cb",137878901L)
    private const val NATIVE_RECEIPT="opt/appforge-device/isolated-v3/r545-expo-native-build.txt"
    private const val NATIVE_PROOF="R545_EXPO58_DEVICE_NATIVE_BUILD=PASS\nRUNTIME_INVOCATION=NOT_RUN\nACTIVATION=NO\n"
    private const val RECEIPT="opt/appforge-device/isolated-v3/r545-expo-local-export.txt"
    private const val PROOF="R545_EXPO58_LOCAL_METRO_HERMES=PASS\nNATIVE_BUILD=NOT_RUN\nACTIVATION=NO\n"
    data class Pin(val path:String,val bytes:Long,val sha:String)
    val pins=listOf(
        Pin("expo/package-lock.json",245676L,"85159d872725b27e112e32dd51d4aacccb535e31135daf9eb74211dd1499b5d0"),
        Pin("expo/package.json",241L,"ee47b1972801d8d11b74a09f30ebd1e45ed1d9b045fe364673c8341e17ccb3c2"),
        Pin("expo/provenance.json",3647L,"db89ed0125ee1ee13d4047cc2540405ff678f0d39231492e1e98b95d8725cf98"),
        Pin("expo/vendor/babel-core-7.29.17-appforge.1.tgz",192846L,"ed4454118b4c9321fded5da82e7ace6adf7248e8b947eecb76cfcf5bfd8fbf5c"),
        Pin("hermes/LICENSE",1088L,"da6d3703ed11cbe42bd212c725957c98da23cbff1998c05fa4b3d976d1a58e93"),
        Pin("hermes/hermesc",3777216L,"65ea56af989daf47db511db8070ff032cae9ef33b7a1d89f0a55462c2e0a643e"),
        Pin("hermes/source-pin.json",648L,"13e84dda0a1d59e9e3a56da53fc36dd783afb057183643a7bd45f26cc810afcf")
    )
    private val nf=LinkOption.NOFOLLOW_LINKS
    internal fun checkStream(input:InputStream,pin:Pin,out:OutputStream?=null,check:()->Unit={}){
        val hash=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(64*1024)
        var bytes=0L
        while(true){
            check()
            val count=input.read(buffer)
            if(count<0)break
            require(count>0){"R545_EXPO_ASSET_STALLED"}
            bytes=Math.addExact(bytes,count.toLong())
            require(bytes<=pin.bytes){"R545_EXPO_ASSET_SIZE:"+pin.path}
            hash.update(buffer,0,count);out?.write(buffer,0,count)
        }
        require(bytes==pin.bytes && R525Digest.hex(hash.digest())==pin.sha){"R545_EXPO_ASSET_INTEGRITY:"+pin.path}
    }
    fun preflight(app:Context,check:()->Unit={}){
        check(BuildConfig.DEBUG)
        for(pin in pins)app.assets.open("$ASSET/${pin.path}").use{checkStream(it,pin,check=check)}
    }
    private fun prefix(root:File)=RecoveryPathAnchor.checkedAndroidPath(File(root,PREFIX))
    private fun verifyFiles(root:File,check:()->Unit={}){
        val base=prefix(root)
        for(pin in pins){
            val file=RecoveryPathAnchor.checkedAndroidPath(File(base,pin.path))
            require(Files.isRegularFile(file.toPath(),nf) && file.length()==pin.bytes)
            Files.newInputStream(file.toPath(),nf).use{checkStream(it,pin,check=check)}
        }
    }
    internal fun requireInterruptedInputs(root:File,check:()->Unit={}){
        verifyFiles(root,check)
        for(relative in listOf(RECEIPT,NATIVE_RECEIPT,"opt/appforge-device/isolated-v3/receipt.json")){
            val f=RecoveryPathAnchor.checkedAndroidPath(File(root,relative))
            require(!Files.exists(f.toPath(),nf)){"R545_EXPO_RETRY_ALREADY_ATTESTED"}
        }
    }
    fun stage(app:Context,root:File,check:()->Unit={}){
        preflight(app,check)
        val base=prefix(root)
        require(!Files.exists(base.toPath(),nf) && base.mkdir()){"R545_EXPO_STAGE_EXISTS"}
        for(pin in pins){
            check()
            val dest=RecoveryPathAnchor.checkedAndroidPath(File(base,pin.path))
            require(dest.parentFile!!.isDirectory || dest.parentFile!!.mkdirs())
            RecoveryPathAnchor.check(dest)
            require(!Files.exists(dest.toPath(),nf))
            // Owned new candidate namespace only; failure retains the stage.
            Files.newOutputStream(dest.toPath(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use{out->
                app.assets.open("$ASSET/${pin.path}").use{checkStream(it,pin,out,check)}
            }
            RuntimeFileClone.sync(dest)
        }
        verifyFiles(root,check)
    }
    fun recordLocalExport(root:File){
        verifyFiles(root)
        val marker=RecoveryPathAnchor.checkedAndroidPath(File(root,RECEIPT))
        require(marker.parentFile!!.isDirectory || marker.parentFile!!.mkdirs())
        Files.newOutputStream(marker.toPath(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use{it.write(PROOF.toByteArray(Charsets.UTF_8))}
        RuntimeFileClone.sync(marker)
        requireLocalExport(root)
    }
    fun recordNativeBuild(root:File){
        requireLocalExport(root)
        val marker=RecoveryPathAnchor.checkedAndroidPath(File(root,NATIVE_RECEIPT))
        Files.newOutputStream(marker.toPath(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use{it.write(NATIVE_PROOF.toByteArray(Charsets.UTF_8))}
        RuntimeFileClone.sync(marker)
        requireNativeBuild(root)
    }
    fun requireNativeBuild(root:File){
        requireLocalExport(root)
        val marker=RecoveryPathAnchor.checkedAndroidPath(File(root,NATIVE_RECEIPT))
        require(Files.isRegularFile(marker.toPath(),nf) && marker.length()==NATIVE_PROOF.length.toLong() && marker.readText()==NATIVE_PROOF){"R545_EXPO_NATIVE_BUILD_REQUIRED"}
    }
    fun requireLocalExport(root:File){
        verifyFiles(root)
        val marker=RecoveryPathAnchor.checkedAndroidPath(File(root,RECEIPT))
        require(Files.isRegularFile(marker.toPath(),nf) && marker.length()==PROOF.length.toLong() && marker.readText()==PROOF){"R545_EXPO_LOCAL_EXPORT_REQUIRED"}
    }
}
