package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.model.ProjectDraft
import com.appforge.studio.terminal.LinuxShellEngine
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID
import java.util.zip.ZipFile

/** Real PyO3 Rust Android producer and independent Chaquopy consumer.
 * Fixed source and exact local pins only. No network or production activation. */
internal object R583Pyo3Integration {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val sourceNames=listOf("Cargo.toml","Cargo.lock","src/lib.rs","main.py","appforge-rust-python.json")
    private val helpers=listOf("rust-python.py","rust-python-target-v1.json","rust-android.py",
        "rust-android-target-v1.json","rust-project.py","rust-layout.py","rust-git.py","rust-vendor.py","install-rust-module.py")
    private fun asset(app:Context,path:String,file:File){
        require(file.parentFile!!.isDirectory || file.parentFile!!.mkdirs())
        RecoveryPathAnchor.check(file)
        require(!Files.exists(file.toPath(),nf))
        app.assets.open("device-build/"+path).use{input->file.outputStream().use{input.copyTo(it)}}
    }
    private fun copyAssetTree(app:Context,path:String,dest:File){
        val children=app.assets.list("device-build/"+path).orEmpty()
        if(children.isEmpty())asset(app,path,dest) else{
            require(dest.isDirectory || dest.mkdir())
            for(child in children)copyAssetTree(app,path+"/"+child,File(dest,child))
        }
    }
    private fun copy(source:File,dest:File,hash:String,check:()->Unit){
        RecoveryPathAnchor.check(source);RecoveryPathAnchor.check(dest)
        require(Files.isRegularFile(source.toPath(),nf) && !Files.exists(dest.toPath(),nf))
        check();source.copyTo(dest)
        require(R525Digest.FileHasher().sha(dest,check)==hash)
    }
    internal fun resultRows(moduleSha:String,moduleBytes:Long,apkSha:String,apkBytes:Long):List<String>{
        require(listOf(moduleSha,apkSha).all{it.matches(Regex("[a-f0-9]{64}"))} && moduleBytes>0 && apkBytes>0)
        return listOf("R583_PYO3_ANDROID=BUILD_PAYLOAD_PASS",
            "R583_PYO3_MODULE_SHA256="+moduleSha+" BYTES="+moduleBytes,
            "R583_PYO3_APK_SHA256="+apkSha+" BYTES="+apkBytes,
            "R583_PYO3_ANDROID_RUNTIME=NOT_RUN")
    }
    internal suspend fun run(app:Context,stage:R540MigrationStage,root:File,check:()->Unit,progress:(String)->Unit):List<String>{
        val home=RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir)
        val crateHome=File(home,"rust-crates-v1")
        val crateFiles=R508Pyo3Seed.pins.map{pin->
            val f=R455LocalArtifact.select(listOf(File(crateHome,pin.filename)),pin.sha,R508Pyo3Seed.MAX_BYTES)
                ?:return listOf("R583_PYO3_ANDROID=BLOCKED_LOCAL_CRATE_MISSING")
            pin to f
        }
        val source=File(root,"r583-source").apply{require(mkdir())}
        for(name in sourceNames)asset(app,"r583-pyo3/"+name,File(source,name))
        val pythonPin=File(root,"r583-python-link.zip")
        val shared=R70SharedArchives.objectFile(R70SharedArchives.directory(home),R507PythonInputs.SHA)
        val cached=R455LocalArtifact.select(listOf(shared,File(crateHome,R507PythonInputs.NAME)),R507PythonInputs.SHA,R507PythonInputs.MAX_BYTES)
        progress("R583_PYTHON_LINK_INPUT")
        val linkReady=if(cached!=null){
            copy(cached,pythonPin,R507PythonInputs.SHA,check);true
        }else R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.PYTHON_ANDROID,check,migrationStage=stage){clone,_->
            val pin=R507PythonInputs.find(clone)
            if(pin==null)false else{copy(pin,pythonPin,R507PythonInputs.SHA,check);true}
        }
        if(!linkReady)return listOf("R583_PYO3_ANDROID=BLOCKED_LOCAL_PYTHON_LINK_MISSING")
        progress("R583_RUST_ANDROID_PYO3")
        R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.RUST_ANDROID_NDK,check,migrationStage=stage){clone,workspace->
            R545Ndk30Install.requireInstalled(app,clone)
            val local=R455LocalArtifact.select(listOf(File(clone,R460RustAndroidTarget.RELATIVE)),R460RustAndroidTarget.SHA,R460RustAndroidTarget.MAX_BYTES)
            requireNotNull(local){"R583_RUST_ANDROID_STD_MISSING"}
            val runtime=File(workspace,"runtime").apply{require(mkdir())}
            for(name in helpers)asset(app,name,File(runtime,name))
            val project=File(workspace,"source").apply{require(mkdir())}
            for(name in sourceNames)asset(app,"r583-pyo3/"+name,File(project,name))
            val cache=File(workspace,"crate-cache").apply{require(mkdir())}
            for((pin,file) in crateFiles)copy(file,File(cache,pin.filename),pin.sha,check)
            copy(pythonPin,File(cache,R507PythonInputs.NAME),R507PythonInputs.SHA,check)
            val command="""set -eu
                export PATH=/opt/appforge-device/rust-1.100.1/bin:/usr/sbin:/usr/bin:/sbin:/bin
                export CARGO_NET_OFFLINE=true APPFORGE_R532_STABLE_NATIVE_PATH=1
                mkdir -p /workspace/cargo-home
                export CARGO_HOME=/workspace/cargo-home
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-vendor.py vendor /workspace/source --cache /workspace/crate-cache --output /workspace/vendor --offline-metadata-consent
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-python.py --prepare-target --prefix /workspace/compiler --base-prefix /opt/appforge-device/rust-1.100.1 --cache /opt/appforge-device/cache
                linker=${'/usr/bin/python3.12 -I -S -c 'import runpy,pathlib; print(runpy.run_path("/workspace/runtime/rust-android.py")["select_linker"](pathlib.Path("/opt/appforge-device/android-sdk"),True))')
                test "${' = /opt/appforge-device/r543-ndk30/bin/aarch64-linux-android26-clang
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-python.py /workspace/source --prefix /workspace/compiler --linker "$linker" --vendor /workspace/vendor --cache /workspace/crate-cache --source-execution-consent --export
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-vendor.py verify /workspace/source --cache /workspace/crate-cache --output /workspace/vendor --offline-metadata-consent
                echo R583_PYO3_BUILD_PASS
            """.trimIndent()
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-rust-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="R583_PYO3_BUILD_PASS"}){"R583_PYO3_BUILD_FAILED"}
            val draft=ProjectDraft(importedFolder=project.path,sourceBuildEngine="python-android")
            RustProjectPolicy.requirePackageable(draft)
            val out=File(source,"appforge-rust").apply{require(mkdir())}
            for(name in listOf("appforge_native.so","artifacts.json")){
                val file=File(project,"appforge-rust/"+name)
                copy(file,File(out,name),R525Digest.FileHasher().sha(file,check),check)
            }
        }
        val draft=ProjectDraft(importedFolder=source.path,sourceBuildEngine="python-android")
        RustProjectPolicy.requirePackageable(draft)
        val module=File(source,"appforge-rust/appforge_native.so")
        val moduleSha=R525Digest.FileHasher().sha(module,check)
        val moduleDest=File(root,"r583-appforge-native.so")
        copy(module,moduleDest,moduleSha,check)
        progress("R583_CHAQUOPY_CONSUMER")
        val apkDest=File(root,"r583-pyo3.apk")
        R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.PYTHON_ANDROID,check,migrationStage=stage){clone,workspace->
            val runtime=File(workspace,"runtime").apply{require(mkdir())}
            asset(app,"prepare-offline-pack.sh",File(runtime,"prepare-offline-pack.sh"))
            val template=File(runtime,"python-template")
            copyAssetTree(app,"python-template",template)
            R543PythonCandidate.prepareTemplate(runtime,R543PythonCandidate.version(clone))
            val gradle=File(template,"app/build.gradle.kts")
            val old=gradle.readText()
            require(old.count{it=='\u0000'}==0 && old.contains("applicationId = \"com.appforge.pythonruntime\""))
            gradle.writeText(old.replace("applicationId = \"com.appforge.pythonruntime\"","applicationId = \"com.appforge.r583.pyo3\"")
                .replace("\"arm64-v8a\",\n                \"x86_64\"","\"arm64-v8a\""))
            val main=File(template,"app/src/main/python/main.py")
            main.writeText("import appforge_native\ndef main():\n    answer = appforge_native.answer()\n    assert answer == 42\n    return 'R583_PYO3_RESULT_42'\n")
            RustProjectPolicy.stagePythonModule(draft,template)
            val command="APPFORGE_DEVICE_OFFLINE=1 APPFORGE_R540_TERMUX_CANDIDATE=1 "+R546DeviceResources.prefix(app)+
                " /bin/sh /workspace/runtime/prepare-offline-pack.sh python"
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-python-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="APPFORGE_OFFLINE_PYTHON_PREWARM=PASS"}){"R583_PYTHON_PACKAGE_FAILED"}
            val apk=File(workspace,".appforge-offline-prewarm/python/app/build/outputs/apk/debug").listFiles().orEmpty()
                .single{it.isFile && it.extension=="apk"}
            require(R88ProjectMatrix.validOutput(apk,OfflineModuleId.PYTHON_ANDROID))
            require(com.android.apksig.ApkVerifier.Builder(apk).build().verify().isVerified)
            RustProjectPolicy.verifyPythonPackage(draft,"apk",apk)
            ZipFile(apk).use{zip->require(zip.getEntry("lib/arm64-v8a/libpython3.12.so")?.size?.let{it>0}==true)}
            R548ArtifactAudit.inspect(apk,check)
            copy(apk,apkDest,R525Digest.FileHasher().sha(apk,check),check)
        }
        require(R525Digest.FileHasher().sha(module,check)==moduleSha)
        return resultRows(moduleSha,moduleDest.length(),R525Digest.FileHasher().sha(apkDest,check),apkDest.length())
    }
}
}(/usr/bin/python3.12 -I -S -c 'import runpy,pathlib; print(runpy.run_path("/workspace/runtime/rust-android.py")["select_linker"](pathlib.Path("/opt/appforge-device/android-sdk"),True))')
                test "$linker" = /opt/appforge-device/r543-ndk30/bin/aarch64-linux-android26-clang
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-python.py /workspace/source --prefix /workspace/compiler --linker "$linker" --vendor /workspace/vendor --cache /workspace/crate-cache --source-execution-consent --export
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-vendor.py verify /workspace/source --cache /workspace/crate-cache --output /workspace/vendor --offline-metadata-consent
                echo R583_PYO3_BUILD_PASS
            """.trimIndent()
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-rust-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="R583_PYO3_BUILD_PASS"}){"R583_PYO3_BUILD_FAILED"}
            val draft=ProjectDraft(importedFolder=project.path,sourceBuildEngine="python-android")
            RustProjectPolicy.requirePackageable(draft)
            val out=File(source,"appforge-rust").apply{require(mkdir())}
            for(name in listOf("appforge_native.so","artifacts.json")){
                val file=File(project,"appforge-rust/"+name)
                copy(file,File(out,name),R525Digest.FileHasher().sha(file,check),check)
            }
        }
        val draft=ProjectDraft(importedFolder=source.path,sourceBuildEngine="python-android")
        RustProjectPolicy.requirePackageable(draft)
        val module=File(source,"appforge-rust/appforge_native.so")
        val moduleSha=R525Digest.FileHasher().sha(module,check)
        val moduleDest=File(root,"r583-appforge-native.so")
        copy(module,moduleDest,moduleSha,check)
        progress("R583_CHAQUOPY_CONSUMER")
        val apkDest=File(root,"r583-pyo3.apk")
        R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.PYTHON_ANDROID,check,migrationStage=stage){clone,workspace->
            val runtime=File(workspace,"runtime").apply{require(mkdir())}
            asset(app,"prepare-offline-pack.sh",File(runtime,"prepare-offline-pack.sh"))
            val template=File(runtime,"python-template")
            copyAssetTree(app,"python-template",template)
            R543PythonCandidate.prepareTemplate(runtime,R543PythonCandidate.version(clone))
            val gradle=File(template,"app/build.gradle.kts")
            val old=gradle.readText()
            require(old.count{it=='\u0000'}==0 && old.contains("applicationId = \"com.appforge.pythonruntime\""))
            gradle.writeText(old.replace("applicationId = \"com.appforge.pythonruntime\"","applicationId = \"com.appforge.r583.pyo3\"")
                .replace("\"arm64-v8a\",\n                \"x86_64\"","\"arm64-v8a\""))
            val main=File(template,"app/src/main/python/main.py")
            main.writeText("import appforge_native\ndef main():\n    answer = appforge_native.answer()\n    assert answer == 42\n    return 'R583_PYO3_RESULT_42'\n")
            RustProjectPolicy.stagePythonModule(draft,template)
            val command="APPFORGE_DEVICE_OFFLINE=1 APPFORGE_R540_TERMUX_CANDIDATE=1 "+R546DeviceResources.prefix(app)+
                " /bin/sh /workspace/runtime/prepare-offline-pack.sh python"
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-python-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="APPFORGE_OFFLINE_PYTHON_PREWARM=PASS"}){"R583_PYTHON_PACKAGE_FAILED"}
            val apk=File(workspace,".appforge-offline-prewarm/python/app/build/outputs/apk/debug").listFiles().orEmpty()
                .single{it.isFile && it.extension=="apk"}
            require(R88ProjectMatrix.validOutput(apk,OfflineModuleId.PYTHON_ANDROID))
            require(com.android.apksig.ApkVerifier.Builder(apk).build().verify().isVerified)
            RustProjectPolicy.verifyPythonPackage(draft,"apk",apk)
            ZipFile(apk).use{zip->require(zip.getEntry("lib/arm64-v8a/libpython3.12.so")?.size?.let{it>0}==true)}
            R548ArtifactAudit.inspect(apk,check)
            copy(apk,apkDest,R525Digest.FileHasher().sha(apk,check),check)
        }
        require(R525Digest.FileHasher().sha(module,check)==moduleSha)
        return resultRows(moduleSha,moduleDest.length(),R525Digest.FileHasher().sha(apkDest,check),apkDest.length())
    }
}
}linker" = /opt/appforge-device/r543-ndk30/bin/aarch64-linux-android26-clang
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-python.py /workspace/source --prefix /workspace/compiler --linker "${' --vendor /workspace/vendor --cache /workspace/crate-cache --source-execution-consent --export
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-vendor.py verify /workspace/source --cache /workspace/crate-cache --output /workspace/vendor --offline-metadata-consent
                echo R583_PYO3_BUILD_PASS
            """.trimIndent()
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-rust-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="R583_PYO3_BUILD_PASS"}){"R583_PYO3_BUILD_FAILED"}
            val draft=ProjectDraft(importedFolder=project.path,sourceBuildEngine="python-android")
            RustProjectPolicy.requirePackageable(draft)
            val out=File(source,"appforge-rust").apply{require(mkdir())}
            for(name in listOf("appforge_native.so","artifacts.json")){
                val file=File(project,"appforge-rust/"+name)
                copy(file,File(out,name),R525Digest.FileHasher().sha(file,check),check)
            }
        }
        val draft=ProjectDraft(importedFolder=source.path,sourceBuildEngine="python-android")
        RustProjectPolicy.requirePackageable(draft)
        val module=File(source,"appforge-rust/appforge_native.so")
        val moduleSha=R525Digest.FileHasher().sha(module,check)
        val moduleDest=File(root,"r583-appforge-native.so")
        copy(module,moduleDest,moduleSha,check)
        progress("R583_CHAQUOPY_CONSUMER")
        val apkDest=File(root,"r583-pyo3.apk")
        R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.PYTHON_ANDROID,check,migrationStage=stage){clone,workspace->
            val runtime=File(workspace,"runtime").apply{require(mkdir())}
            asset(app,"prepare-offline-pack.sh",File(runtime,"prepare-offline-pack.sh"))
            val template=File(runtime,"python-template")
            copyAssetTree(app,"python-template",template)
            R543PythonCandidate.prepareTemplate(runtime,R543PythonCandidate.version(clone))
            val gradle=File(template,"app/build.gradle.kts")
            val old=gradle.readText()
            require(old.count{it=='\u0000'}==0 && old.contains("applicationId = \"com.appforge.pythonruntime\""))
            gradle.writeText(old.replace("applicationId = \"com.appforge.pythonruntime\"","applicationId = \"com.appforge.r583.pyo3\"")
                .replace("\"arm64-v8a\",\n                \"x86_64\"","\"arm64-v8a\""))
            val main=File(template,"app/src/main/python/main.py")
            main.writeText("import appforge_native\ndef main():\n    answer = appforge_native.answer()\n    assert answer == 42\n    return 'R583_PYO3_RESULT_42'\n")
            RustProjectPolicy.stagePythonModule(draft,template)
            val command="APPFORGE_DEVICE_OFFLINE=1 APPFORGE_R540_TERMUX_CANDIDATE=1 "+R546DeviceResources.prefix(app)+
                " /bin/sh /workspace/runtime/prepare-offline-pack.sh python"
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-python-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="APPFORGE_OFFLINE_PYTHON_PREWARM=PASS"}){"R583_PYTHON_PACKAGE_FAILED"}
            val apk=File(workspace,".appforge-offline-prewarm/python/app/build/outputs/apk/debug").listFiles().orEmpty()
                .single{it.isFile && it.extension=="apk"}
            require(R88ProjectMatrix.validOutput(apk,OfflineModuleId.PYTHON_ANDROID))
            require(com.android.apksig.ApkVerifier.Builder(apk).build().verify().isVerified)
            RustProjectPolicy.verifyPythonPackage(draft,"apk",apk)
            ZipFile(apk).use{zip->require(zip.getEntry("lib/arm64-v8a/libpython3.12.so")?.size?.let{it>0}==true)}
            R548ArtifactAudit.inspect(apk,check)
            copy(apk,apkDest,R525Digest.FileHasher().sha(apk,check),check)
        }
        require(R525Digest.FileHasher().sha(module,check)==moduleSha)
        return resultRows(moduleSha,moduleDest.length(),R525Digest.FileHasher().sha(apkDest,check),apkDest.length())
    }
}
}(/usr/bin/python3.12 -I -S -c 'import runpy,pathlib; print(runpy.run_path("/workspace/runtime/rust-android.py")["select_linker"](pathlib.Path("/opt/appforge-device/android-sdk"),True))')
                test "$linker" = /opt/appforge-device/r543-ndk30/bin/aarch64-linux-android26-clang
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-python.py /workspace/source --prefix /workspace/compiler --linker "$linker" --vendor /workspace/vendor --cache /workspace/crate-cache --source-execution-consent --export
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-vendor.py verify /workspace/source --cache /workspace/crate-cache --output /workspace/vendor --offline-metadata-consent
                echo R583_PYO3_BUILD_PASS
            """.trimIndent()
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-rust-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="R583_PYO3_BUILD_PASS"}){"R583_PYO3_BUILD_FAILED"}
            val draft=ProjectDraft(importedFolder=project.path,sourceBuildEngine="python-android")
            RustProjectPolicy.requirePackageable(draft)
            val out=File(source,"appforge-rust").apply{require(mkdir())}
            for(name in listOf("appforge_native.so","artifacts.json")){
                val file=File(project,"appforge-rust/"+name)
                copy(file,File(out,name),R525Digest.FileHasher().sha(file,check),check)
            }
        }
        val draft=ProjectDraft(importedFolder=source.path,sourceBuildEngine="python-android")
        RustProjectPolicy.requirePackageable(draft)
        val module=File(source,"appforge-rust/appforge_native.so")
        val moduleSha=R525Digest.FileHasher().sha(module,check)
        val moduleDest=File(root,"r583-appforge-native.so")
        copy(module,moduleDest,moduleSha,check)
        progress("R583_CHAQUOPY_CONSUMER")
        val apkDest=File(root,"r583-pyo3.apk")
        R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.PYTHON_ANDROID,check,migrationStage=stage){clone,workspace->
            val runtime=File(workspace,"runtime").apply{require(mkdir())}
            asset(app,"prepare-offline-pack.sh",File(runtime,"prepare-offline-pack.sh"))
            val template=File(runtime,"python-template")
            copyAssetTree(app,"python-template",template)
            R543PythonCandidate.prepareTemplate(runtime,R543PythonCandidate.version(clone))
            val gradle=File(template,"app/build.gradle.kts")
            val old=gradle.readText()
            require(old.count{it=='\u0000'}==0 && old.contains("applicationId = \"com.appforge.pythonruntime\""))
            gradle.writeText(old.replace("applicationId = \"com.appforge.pythonruntime\"","applicationId = \"com.appforge.r583.pyo3\"")
                .replace("\"arm64-v8a\",\n                \"x86_64\"","\"arm64-v8a\""))
            val main=File(template,"app/src/main/python/main.py")
            main.writeText("import appforge_native\ndef main():\n    answer = appforge_native.answer()\n    assert answer == 42\n    return 'R583_PYO3_RESULT_42'\n")
            RustProjectPolicy.stagePythonModule(draft,template)
            val command="APPFORGE_DEVICE_OFFLINE=1 APPFORGE_R540_TERMUX_CANDIDATE=1 "+R546DeviceResources.prefix(app)+
                " /bin/sh /workspace/runtime/prepare-offline-pack.sh python"
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-python-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="APPFORGE_OFFLINE_PYTHON_PREWARM=PASS"}){"R583_PYTHON_PACKAGE_FAILED"}
            val apk=File(workspace,".appforge-offline-prewarm/python/app/build/outputs/apk/debug").listFiles().orEmpty()
                .single{it.isFile && it.extension=="apk"}
            require(R88ProjectMatrix.validOutput(apk,OfflineModuleId.PYTHON_ANDROID))
            require(com.android.apksig.ApkVerifier.Builder(apk).build().verify().isVerified)
            RustProjectPolicy.verifyPythonPackage(draft,"apk",apk)
            ZipFile(apk).use{zip->require(zip.getEntry("lib/arm64-v8a/libpython3.12.so")?.size?.let{it>0}==true)}
            R548ArtifactAudit.inspect(apk,check)
            copy(apk,apkDest,R525Digest.FileHasher().sha(apk,check),check)
        }
        require(R525Digest.FileHasher().sha(module,check)==moduleSha)
        return resultRows(moduleSha,moduleDest.length(),R525Digest.FileHasher().sha(apkDest,check),apkDest.length())
    }
}
}linker" --vendor /workspace/vendor --cache /workspace/crate-cache --source-execution-consent --export
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-vendor.py verify /workspace/source --cache /workspace/crate-cache --output /workspace/vendor --offline-metadata-consent
                echo R583_PYO3_BUILD_PASS
            """.trimIndent()
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-rust-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="R583_PYO3_BUILD_PASS"}){"R583_PYO3_BUILD_FAILED"}
            val draft=ProjectDraft(importedFolder=project.path,sourceBuildEngine="python-android")
            RustProjectPolicy.requirePackageable(draft)
            val out=File(source,"appforge-rust").apply{require(mkdir())}
            for(name in listOf("appforge_native.so","artifacts.json")){
                val file=File(project,"appforge-rust/"+name)
                copy(file,File(out,name),R525Digest.FileHasher().sha(file,check),check)
            }
        }
        val draft=ProjectDraft(importedFolder=source.path,sourceBuildEngine="python-android")
        RustProjectPolicy.requirePackageable(draft)
        val module=File(source,"appforge-rust/appforge_native.so")
        val moduleSha=R525Digest.FileHasher().sha(module,check)
        val moduleDest=File(root,"r583-appforge-native.so")
        copy(module,moduleDest,moduleSha,check)
        progress("R583_CHAQUOPY_CONSUMER")
        val apkDest=File(root,"r583-pyo3.apk")
        R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.PYTHON_ANDROID,check,migrationStage=stage){clone,workspace->
            val runtime=File(workspace,"runtime").apply{require(mkdir())}
            asset(app,"prepare-offline-pack.sh",File(runtime,"prepare-offline-pack.sh"))
            val template=File(runtime,"python-template")
            copyAssetTree(app,"python-template",template)
            R543PythonCandidate.prepareTemplate(runtime,R543PythonCandidate.version(clone))
            val gradle=File(template,"app/build.gradle.kts")
            val old=gradle.readText()
            require(old.count{it=='\u0000'}==0 && old.contains("applicationId = \"com.appforge.pythonruntime\""))
            gradle.writeText(old.replace("applicationId = \"com.appforge.pythonruntime\"","applicationId = \"com.appforge.r583.pyo3\"")
                .replace("\"arm64-v8a\",\n                \"x86_64\"","\"arm64-v8a\""))
            val main=File(template,"app/src/main/python/main.py")
            main.writeText("import appforge_native\ndef main():\n    answer = appforge_native.answer()\n    assert answer == 42\n    return 'R583_PYO3_RESULT_42'\n")
            RustProjectPolicy.stagePythonModule(draft,template)
            val command="APPFORGE_DEVICE_OFFLINE=1 APPFORGE_R540_TERMUX_CANDIDATE=1 "+R546DeviceResources.prefix(app)+
                " /bin/sh /workspace/runtime/prepare-offline-pack.sh python"
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-python-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="APPFORGE_OFFLINE_PYTHON_PREWARM=PASS"}){"R583_PYTHON_PACKAGE_FAILED"}
            val apk=File(workspace,".appforge-offline-prewarm/python/app/build/outputs/apk/debug").listFiles().orEmpty()
                .single{it.isFile && it.extension=="apk"}
            require(R88ProjectMatrix.validOutput(apk,OfflineModuleId.PYTHON_ANDROID))
            require(com.android.apksig.ApkVerifier.Builder(apk).build().verify().isVerified)
            RustProjectPolicy.verifyPythonPackage(draft,"apk",apk)
            ZipFile(apk).use{zip->require(zip.getEntry("lib/arm64-v8a/libpython3.12.so")?.size?.let{it>0}==true)}
            R548ArtifactAudit.inspect(apk,check)
            copy(apk,apkDest,R525Digest.FileHasher().sha(apk,check),check)
        }
        require(R525Digest.FileHasher().sha(module,check)==moduleSha)
        return resultRows(moduleSha,moduleDest.length(),R525Digest.FileHasher().sha(apkDest,check),apkDest.length())
    }
}
}(/usr/bin/python3.12 -I -S -c 'import runpy,pathlib; print(runpy.run_path("/workspace/runtime/rust-android.py")["select_linker"](pathlib.Path("/opt/appforge-device/android-sdk"),True))')
                test "${' = /opt/appforge-device/r543-ndk30/bin/aarch64-linux-android26-clang
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-python.py /workspace/source --prefix /workspace/compiler --linker "$linker" --vendor /workspace/vendor --cache /workspace/crate-cache --source-execution-consent --export
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-vendor.py verify /workspace/source --cache /workspace/crate-cache --output /workspace/vendor --offline-metadata-consent
                echo R583_PYO3_BUILD_PASS
            """.trimIndent()
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-rust-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="R583_PYO3_BUILD_PASS"}){"R583_PYO3_BUILD_FAILED"}
            val draft=ProjectDraft(importedFolder=project.path,sourceBuildEngine="python-android")
            RustProjectPolicy.requirePackageable(draft)
            val out=File(source,"appforge-rust").apply{require(mkdir())}
            for(name in listOf("appforge_native.so","artifacts.json")){
                val file=File(project,"appforge-rust/"+name)
                copy(file,File(out,name),R525Digest.FileHasher().sha(file,check),check)
            }
        }
        val draft=ProjectDraft(importedFolder=source.path,sourceBuildEngine="python-android")
        RustProjectPolicy.requirePackageable(draft)
        val module=File(source,"appforge-rust/appforge_native.so")
        val moduleSha=R525Digest.FileHasher().sha(module,check)
        val moduleDest=File(root,"r583-appforge-native.so")
        copy(module,moduleDest,moduleSha,check)
        progress("R583_CHAQUOPY_CONSUMER")
        val apkDest=File(root,"r583-pyo3.apk")
        R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.PYTHON_ANDROID,check,migrationStage=stage){clone,workspace->
            val runtime=File(workspace,"runtime").apply{require(mkdir())}
            asset(app,"prepare-offline-pack.sh",File(runtime,"prepare-offline-pack.sh"))
            val template=File(runtime,"python-template")
            copyAssetTree(app,"python-template",template)
            R543PythonCandidate.prepareTemplate(runtime,R543PythonCandidate.version(clone))
            val gradle=File(template,"app/build.gradle.kts")
            val old=gradle.readText()
            require(old.count{it=='\u0000'}==0 && old.contains("applicationId = \"com.appforge.pythonruntime\""))
            gradle.writeText(old.replace("applicationId = \"com.appforge.pythonruntime\"","applicationId = \"com.appforge.r583.pyo3\"")
                .replace("\"arm64-v8a\",\n                \"x86_64\"","\"arm64-v8a\""))
            val main=File(template,"app/src/main/python/main.py")
            main.writeText("import appforge_native\ndef main():\n    answer = appforge_native.answer()\n    assert answer == 42\n    return 'R583_PYO3_RESULT_42'\n")
            RustProjectPolicy.stagePythonModule(draft,template)
            val command="APPFORGE_DEVICE_OFFLINE=1 APPFORGE_R540_TERMUX_CANDIDATE=1 "+R546DeviceResources.prefix(app)+
                " /bin/sh /workspace/runtime/prepare-offline-pack.sh python"
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-python-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="APPFORGE_OFFLINE_PYTHON_PREWARM=PASS"}){"R583_PYTHON_PACKAGE_FAILED"}
            val apk=File(workspace,".appforge-offline-prewarm/python/app/build/outputs/apk/debug").listFiles().orEmpty()
                .single{it.isFile && it.extension=="apk"}
            require(R88ProjectMatrix.validOutput(apk,OfflineModuleId.PYTHON_ANDROID))
            require(com.android.apksig.ApkVerifier.Builder(apk).build().verify().isVerified)
            RustProjectPolicy.verifyPythonPackage(draft,"apk",apk)
            ZipFile(apk).use{zip->require(zip.getEntry("lib/arm64-v8a/libpython3.12.so")?.size?.let{it>0}==true)}
            R548ArtifactAudit.inspect(apk,check)
            copy(apk,apkDest,R525Digest.FileHasher().sha(apk,check),check)
        }
        require(R525Digest.FileHasher().sha(module,check)==moduleSha)
        return resultRows(moduleSha,moduleDest.length(),R525Digest.FileHasher().sha(apkDest,check),apkDest.length())
    }
}
}linker" = /opt/appforge-device/r543-ndk30/bin/aarch64-linux-android26-clang
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-python.py /workspace/source --prefix /workspace/compiler --linker "${' --vendor /workspace/vendor --cache /workspace/crate-cache --source-execution-consent --export
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-vendor.py verify /workspace/source --cache /workspace/crate-cache --output /workspace/vendor --offline-metadata-consent
                echo R583_PYO3_BUILD_PASS
            """.trimIndent()
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-rust-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="R583_PYO3_BUILD_PASS"}){"R583_PYO3_BUILD_FAILED"}
            val draft=ProjectDraft(importedFolder=project.path,sourceBuildEngine="python-android")
            RustProjectPolicy.requirePackageable(draft)
            val out=File(source,"appforge-rust").apply{require(mkdir())}
            for(name in listOf("appforge_native.so","artifacts.json")){
                val file=File(project,"appforge-rust/"+name)
                copy(file,File(out,name),R525Digest.FileHasher().sha(file,check),check)
            }
        }
        val draft=ProjectDraft(importedFolder=source.path,sourceBuildEngine="python-android")
        RustProjectPolicy.requirePackageable(draft)
        val module=File(source,"appforge-rust/appforge_native.so")
        val moduleSha=R525Digest.FileHasher().sha(module,check)
        val moduleDest=File(root,"r583-appforge-native.so")
        copy(module,moduleDest,moduleSha,check)
        progress("R583_CHAQUOPY_CONSUMER")
        val apkDest=File(root,"r583-pyo3.apk")
        R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.PYTHON_ANDROID,check,migrationStage=stage){clone,workspace->
            val runtime=File(workspace,"runtime").apply{require(mkdir())}
            asset(app,"prepare-offline-pack.sh",File(runtime,"prepare-offline-pack.sh"))
            val template=File(runtime,"python-template")
            copyAssetTree(app,"python-template",template)
            R543PythonCandidate.prepareTemplate(runtime,R543PythonCandidate.version(clone))
            val gradle=File(template,"app/build.gradle.kts")
            val old=gradle.readText()
            require(old.count{it=='\u0000'}==0 && old.contains("applicationId = \"com.appforge.pythonruntime\""))
            gradle.writeText(old.replace("applicationId = \"com.appforge.pythonruntime\"","applicationId = \"com.appforge.r583.pyo3\"")
                .replace("\"arm64-v8a\",\n                \"x86_64\"","\"arm64-v8a\""))
            val main=File(template,"app/src/main/python/main.py")
            main.writeText("import appforge_native\ndef main():\n    answer = appforge_native.answer()\n    assert answer == 42\n    return 'R583_PYO3_RESULT_42'\n")
            RustProjectPolicy.stagePythonModule(draft,template)
            val command="APPFORGE_DEVICE_OFFLINE=1 APPFORGE_R540_TERMUX_CANDIDATE=1 "+R546DeviceResources.prefix(app)+
                " /bin/sh /workspace/runtime/prepare-offline-pack.sh python"
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-python-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="APPFORGE_OFFLINE_PYTHON_PREWARM=PASS"}){"R583_PYTHON_PACKAGE_FAILED"}
            val apk=File(workspace,".appforge-offline-prewarm/python/app/build/outputs/apk/debug").listFiles().orEmpty()
                .single{it.isFile && it.extension=="apk"}
            require(R88ProjectMatrix.validOutput(apk,OfflineModuleId.PYTHON_ANDROID))
            require(com.android.apksig.ApkVerifier.Builder(apk).build().verify().isVerified)
            RustProjectPolicy.verifyPythonPackage(draft,"apk",apk)
            ZipFile(apk).use{zip->require(zip.getEntry("lib/arm64-v8a/libpython3.12.so")?.size?.let{it>0}==true)}
            R548ArtifactAudit.inspect(apk,check)
            copy(apk,apkDest,R525Digest.FileHasher().sha(apk,check),check)
        }
        require(R525Digest.FileHasher().sha(module,check)==moduleSha)
        return resultRows(moduleSha,moduleDest.length(),R525Digest.FileHasher().sha(apkDest,check),apkDest.length())
    }
}
}linker" --vendor /workspace/vendor --cache /workspace/crate-cache --source-execution-consent --export
                /usr/bin/python3.12 -I -S /workspace/runtime/rust-vendor.py verify /workspace/source --cache /workspace/crate-cache --output /workspace/vendor --offline-metadata-consent
                echo R583_PYO3_BUILD_PASS
            """.trimIndent()
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-rust-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="R583_PYO3_BUILD_PASS"}){"R583_PYO3_BUILD_FAILED"}
            val draft=ProjectDraft(importedFolder=project.path,sourceBuildEngine="python-android")
            RustProjectPolicy.requirePackageable(draft)
            val out=File(source,"appforge-rust").apply{require(mkdir())}
            for(name in listOf("appforge_native.so","artifacts.json")){
                val file=File(project,"appforge-rust/"+name)
                copy(file,File(out,name),R525Digest.FileHasher().sha(file,check),check)
            }
        }
        val draft=ProjectDraft(importedFolder=source.path,sourceBuildEngine="python-android")
        RustProjectPolicy.requirePackageable(draft)
        val module=File(source,"appforge-rust/appforge_native.so")
        val moduleSha=R525Digest.FileHasher().sha(module,check)
        val moduleDest=File(root,"r583-appforge-native.so")
        copy(module,moduleDest,moduleSha,check)
        progress("R583_CHAQUOPY_CONSUMER")
        val apkDest=File(root,"r583-pyo3.apk")
        R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.PYTHON_ANDROID,check,migrationStage=stage){clone,workspace->
            val runtime=File(workspace,"runtime").apply{require(mkdir())}
            asset(app,"prepare-offline-pack.sh",File(runtime,"prepare-offline-pack.sh"))
            val template=File(runtime,"python-template")
            copyAssetTree(app,"python-template",template)
            R543PythonCandidate.prepareTemplate(runtime,R543PythonCandidate.version(clone))
            val gradle=File(template,"app/build.gradle.kts")
            val old=gradle.readText()
            require(old.count{it=='\u0000'}==0 && old.contains("applicationId = \"com.appforge.pythonruntime\""))
            gradle.writeText(old.replace("applicationId = \"com.appforge.pythonruntime\"","applicationId = \"com.appforge.r583.pyo3\"")
                .replace("\"arm64-v8a\",\n                \"x86_64\"","\"arm64-v8a\""))
            val main=File(template,"app/src/main/python/main.py")
            main.writeText("import appforge_native\ndef main():\n    answer = appforge_native.answer()\n    assert answer == 42\n    return 'R583_PYO3_RESULT_42'\n")
            RustProjectPolicy.stagePythonModule(draft,template)
            val command="APPFORGE_DEVICE_OFFLINE=1 APPFORGE_R540_TERMUX_CANDIDATE=1 "+R546DeviceResources.prefix(app)+
                " /bin/sh /workspace/runtime/prepare-offline-pack.sh python"
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r583-python-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=3_600_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="APPFORGE_OFFLINE_PYTHON_PREWARM=PASS"}){"R583_PYTHON_PACKAGE_FAILED"}
            val apk=File(workspace,".appforge-offline-prewarm/python/app/build/outputs/apk/debug").listFiles().orEmpty()
                .single{it.isFile && it.extension=="apk"}
            require(R88ProjectMatrix.validOutput(apk,OfflineModuleId.PYTHON_ANDROID))
            require(com.android.apksig.ApkVerifier.Builder(apk).build().verify().isVerified)
            RustProjectPolicy.verifyPythonPackage(draft,"apk",apk)
            ZipFile(apk).use{zip->require(zip.getEntry("lib/arm64-v8a/libpython3.12.so")?.size?.let{it>0}==true)}
            R548ArtifactAudit.inspect(apk,check)
            copy(apk,apkDest,R525Digest.FileHasher().sha(apk,check),check)
        }
        require(R525Digest.FileHasher().sha(module,check)==moduleSha)
        return resultRows(moduleSha,moduleDest.length(),R525Digest.FileHasher().sha(apkDest,check),apkDest.length())
    }
}
