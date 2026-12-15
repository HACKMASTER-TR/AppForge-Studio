package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxShellEngine
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile
import java.nio.file.Files
import java.nio.file.LinkOption

/** Fixed Expo58/RN0.88 JNI bridge, not a JSI or embedded Python claim.
 * Python data is produced offline by R579. Native Rust comes from a
 * fresh NDK30 fixture. Expo builds on its independent verified root. */
internal object R586ExpoBridge {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val scripts=listOf("r545-expo-candidate-smoke.sh","r545-expo-native-candidate.sh",
        "r545-expo-native-prebuild.cjs","r545-expo-admit.cjs","r545-hermes-arm64-admit.cjs",
        "r545-hermes-arm64-pin.json","r545-hermes-guest-smoke.sh","r547-hermes-icu.sh",
        "R547ExpoArchiveCheck.java","r199-expo-build-tools.init.gradle","r586-expo-bridge.cjs")
    private fun asset(app:Context,name:String,dest:File){
        RecoveryPathAnchor.check(dest)
        require(!Files.exists(dest.toPath(),nf))
        app.assets.open("device-build/"+name).use{input->dest.outputStream().use{input.copyTo(it)}}
    }
    internal fun replaceOnce(text:String,from:String,to:String):String{
        require(text.indexOf(from)>=0 && text.indexOf(from)==text.lastIndexOf(from)){"R586_FIXTURE_ANCHOR"}
        return text.replace(from,to)
    }
    internal fun rows(so:String,soSize:Long,apk:String,apkSize:Long,aab:String,aabSize:Long):List<String>{
        require(listOf(so,apk,aab).all{it.matches(Regex("[a-f0-9]{64}"))} && listOf(soSize,apkSize,aabSize).all{it>0})
        return listOf("R586_EXPO_RUST_PYTHON=BUILD_PAYLOAD_PASS",
            "R586_EXPO_RUST_SO_SHA256="+so+" BYTES="+soSize,
            "R586_EXPO_APK_SHA256="+apk+" BYTES="+apkSize,
            "R586_EXPO_AAB_SHA256="+aab+" BYTES="+aabSize,
            "R586_EXPO_RUNTIME=NOT_RUN","R586_JSI_RUNTIME=NOT_RUN","R586_EMBEDDED_PYTHON_RUNTIME=NOT_RUN")
    }
    internal suspend fun run(app:Context,stage:R540MigrationStage,root:File,pythonData:String,check:()->Unit,progress:(String)->Unit):List<String>{
        require(pythonData.matches(Regex("""\{"node_sha256":"[a-f0-9]{64}","wasm_sha256":"[a-f0-9]{64}","value":42\}""")))
        val library=File(root,"r586-rust.so")
        var libraryHash=""
        progress("R586_FRESH_RUST_NDK")
        val report=R88ProjectMatrix.run(app,canceled=check,selected=setOf(OfflineModuleId.RUST_ANDROID_NDK),
            strictOffline=true,migrationStage=stage,recordCompilerTail=false,
            onArtifact={owner,file,size,sha->
                require(owner==OfflineModuleId.RUST_ANDROID_NDK && file.name=="r88-output.so" &&
                    size==file.length() && R88ProjectMatrix.validOutput(file,owner))
                require(!Files.exists(library.toPath(),nf))
                file.copyTo(library)
                require(R525Digest.FileHasher().sha(library,check)==sha)
                libraryHash=sha
            })
        require(report.lineSequence().count{it.startsWith("RUST_ANDROID_NDK PROJECT=PASS ORIGINAL_SEAL=PASS ")}==1 &&
            libraryHash.isNotEmpty()){"R586_RUST_PRODUCER"}
        progress("R586_EXPO58_NATIVE_CONSUMER")
        val apk=File(root,"r586-expo.apk")
        val aab=File(root,"r586-expo.aab")
        val dataSha=R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256").digest(pythonData.toByteArray(Charsets.UTF_8)))
        R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.EXPO_REACT_NATIVE,check,migrationStage=stage){clone,workspace->
            R545ExpoCandidateInputs.requireNativeBuild(clone)
            val runtime=File(workspace,"runtime").apply{require(mkdir())}
            for(name in scripts)asset(app,name,File(runtime,name))
            asset(app,"r586-expo-index.js",File(runtime,"r545-expo-matrix-index.js"))
            asset(app,"r541-jni/com/appforge/r88/Native.java",File(runtime,"Native.java"))
            val lib=File(runtime,"libr88.so")
            library.copyTo(lib)
            require(R525Digest.FileHasher().sha(lib,check)==libraryHash)
            File(runtime,"r586-data.json").writeText(pythonData,Charsets.UTF_8)
            // All changes are to the fresh scratch scripts. Installed assets,
            // dependency locks, existing fixture and sealed roots are unchanged.
            for(name in listOf("r545-expo-candidate-smoke.sh","r545-expo-native-candidate.sh","r545-expo-native-prebuild.cjs")){
                val file=File(runtime,name)
                val original=file.readText()
                require(original.contains("com.appforge.r88offline"))
                file.writeText(original.replace("com.appforge.r88offline","com.appforge.r586.expo"))
            }
            val smoke=File(runtime,"r545-expo-candidate-smoke.sh")
            smoke.writeText(replaceOnce(smoke.readText(),"cp /workspace/runtime/r545-expo-matrix-index.js index.js",
                "cp /workspace/runtime/r545-expo-matrix-index.js index.js\n    cp /workspace/runtime/r586-data.json r586-data.json"))
            val native=File(runtime,"r545-expo-native-candidate.sh")
            native.writeText(replaceOnce(native.readText(),"node /workspace/runtime/r545-expo-native-prebuild.cjs",
                "node /workspace/runtime/r545-expo-native-prebuild.cjs\nnode /workspace/runtime/r586-expo-bridge.cjs"))
            val command="APPFORGE_DEVICE_OFFLINE=1 APPFORGE_R540_TERMUX_CANDIDATE=1 APPFORGE_R545_MATRIX_EXPORT=1 "+
                R546DeviceResources.prefix(app)+" /bin/sh /workspace/runtime/r545-expo-candidate-smoke.sh offline"
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r586-expo-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="R586_EXPO_BRIDGE_STAGED=PASS"} &&
                result.output.lineSequence().any{it.startsWith("R545_EXPO58_DEVICE_NATIVE_BUILD=PASS MODE=offline")}){"R586_EXPO_BUILD_FAILED"}
            for((src,dest) in listOf(File(workspace,"r88-output.apk") to apk,File(workspace,"r539-output.aab") to aab)){
                val prefix=if(dest==aab)"base/" else ""
                require(Files.isRegularFile(src.toPath(),nf) && !Files.exists(dest.toPath(),nf))
                ZipFile(src).use{zip->
                    fun exact(name:String,size:Long,sha:String){
                        val matches=zip.entries().asSequence().filter{it.name==prefix+name}.take(2).toList()
                        require(matches.size==1 && matches.single().size==size &&
                            zip.getInputStream(matches.single()).use{R541ArtifactExport.digest(it,size,check)}==sha)
                    }
                    exact("lib/arm64-v8a/libr88.so",library.length(),libraryHash)
                    exact("assets/r586-data.json",pythonData.toByteArray(Charsets.UTF_8).size.toLong(),dataSha)
                }
                if(dest==apk){
                    require(R88ProjectMatrix.validOutput(src,OfflineModuleId.EXPO_REACT_NATIVE,true))
                    require(com.android.apksig.ApkVerifier.Builder(src).build().verify().isVerified)
                }
                R548ArtifactAudit.inspect(src,check)
                val sha=R525Digest.FileHasher().sha(src,check)
                src.copyTo(dest)
                require(R525Digest.FileHasher().sha(dest,check)==sha)
            }
        }
        require(R525Digest.FileHasher().sha(library,check)==libraryHash)
        return rows(libraryHash,library.length(),R525Digest.FileHasher().sha(apk,check),apk.length(),
            R525Digest.FileHasher().sha(aab,check),aab.length())
    }
}
