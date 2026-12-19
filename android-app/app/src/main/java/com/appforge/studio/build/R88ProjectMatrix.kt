package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxShellEngine
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException

/** Fixed app-authored offline projects. The live packed tree is never used
 * as a shell root; project mutation and dependency caches stay disposable. */
internal object R88ProjectMatrix {
    internal fun outputName(id:OfflineModuleId):String =
        R548EngineSpec.get(id).let{require(it.matrixShell){"R88_UNSUPPORTED"};it.matrixOutputs.first()}
    /** SDK58 accepts either upstream Hermes runtime name; legacy stays strict. */
    internal fun missingApkEntries(zip:ZipFile,id:OfflineModuleId,expo58:Boolean=false):List<String>{
        fun present(name:String)=zip.getEntry(name)?.let{!it.isDirectory && it.size>0}==true
        val required=mutableListOf("AndroidManifest.xml","classes.dex","resources.arsc")
        if(id==OfflineModuleId.EXPO_REACT_NATIVE){
            required.addAll(listOf("assets/index.android.bundle","lib/arm64-v8a/libexpo-modules-core.so","lib/arm64-v8a/libreactnative.so"))
            if(!expo58)required.add("lib/arm64-v8a/libhermes.so")
        }
        val missing=required.filterNot(::present).toMutableList()
        if(id==OfflineModuleId.EXPO_REACT_NATIVE && expo58 &&
            !present("lib/arm64-v8a/libhermes.so") && !present("lib/arm64-v8a/libhermesvm.so"))
            missing.add("lib/arm64-v8a/libhermes.so|libhermesvm.so")
        return missing
    }
    internal fun preparePythonFixture(root:File,runtime:File):String{
        val version=R543PythonCandidate.version(root)
        R543PythonCandidate.prepareTemplate(runtime,version)
        return version
    }
    internal fun validOutput(file:File,id:OfflineModuleId,expo58:Boolean=false):Boolean=runCatching {
        RecoveryPathAnchor.check(file)
        require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS) && file.length() in 1..(1024L*1024*1024))
        when(outputName(id)) {
            "r88-output.apk"->ZipFile(file).use{z->
                missingApkEntries(z,id,expo58).isEmpty()
            }
            "r88-output.html"->file.length()<=65536 && file.readText().contains("APPFORGE_R88_NODE_42")
            "r88-output.wasm"->file.inputStream().use{it.readNBytes(8).contentEquals(byteArrayOf(0,97,115,109,1,0,0,0))}
            "r88-output.so"->file.inputStream().use{input->val b=input.readNBytes(20);b.size==20 && b.sliceArray(0..5).contentEquals(byteArrayOf(127,69,76,70,2,1)) && b[16].toInt()==3 && b[17].toInt()==0 && (b[18].toInt() and 255)==183 && b[19].toInt()==0}
            "r88-output.exe"->java.io.RandomAccessFile(file,"r").use{f->
                require(f.length()>=128 && f.readUnsignedByte()==77 && f.readUnsignedByte()==90)
                f.seek(60);val offset=Integer.reverseBytes(f.readInt()).toLong()
                require(offset in 64..f.length()-24);f.seek(offset)
                f.readInt()==0x50450000 && f.readUnsignedByte()==0x64 && f.readUnsignedByte()==0x86
            }
            else->false
        }
    }.getOrDefault(false)
    private fun copyAsset(app:Context,path:String,target:File) {
        val children=app.assets.list(path).orEmpty()
        if(children.isNotEmpty()) {
            require(target.mkdir())
            for(child in children)copyAsset(app,path+"/"+child,File(target,child))
        } else app.assets.open(path).use{input->target.outputStream().use{out->input.copyTo(out)}}
    }
    private fun prepare(app:Context,workspace:File,id:OfflineModuleId,strictOffline:Boolean) {
        if(strictOffline) {
            copyAsset(app,"device-build",File(workspace,"runtime"))
            return
        }
        val runtime=File(workspace,"runtime").apply{check(mkdir())}
        val assets=mutableListOf("r88-project-matrix.sh","prepare-offline-pack.sh","build-node.sh","build-windows-native.sh","build-expo.sh","module-download-telemetry.sh","rust-android.py")
        if(id==OfflineModuleId.PYTHON_ANDROID)assets.add("python-template")
        if(id==OfflineModuleId.EXPO_REACT_NATIVE)assets.addAll(listOf("r88-expo-package.json","r88-expo-package-lock.json","r91-expo-cache.cjs","r199-expo-tools.sh","r199-expo-build-tools.init.gradle"))
        if(id==OfflineModuleId.RUST_ANDROID_NDK)assets.addAll(listOf("rust-android-target-v1.json","install-rust-module.py"))
        for(asset in assets)copyAsset(app,"device-build/"+asset,File(runtime,asset))
    }
    // The only input is output from the fixed app-authored fixtures, not user projects.
    // Preserve the final failing tool lines; bound size and strip terminal controls.
    internal fun diagnosticTail(output:String):List<String> =
        output.lineSequence().filter{it.isNotBlank()}.toList().takeLast(24).map{line->
            line.filter{it >= ' ' && it != '\u007f'}.take(500)
                .replace(Regex("(?i)(https?://)[^/\\s@]+@"),"$1[redacted]@")
                .replace(Regex("(?i)(token|password|authorization|_authToken)([=:]\\s*)[^\\s]+"),"$1$2[redacted]")
        }
    // Preserve actual Gradle failure sections even when a long stack trace follows.
    internal fun diagnosticFailure(output:String):List<String> {
        val lines=output.lineSequence().toList()
        val chosen=linkedSetOf<Int>()
        for((i,line) in lines.withIndex()) {
            if(line.contains("What went wrong",true)||line.contains("Where:",true)||
                line.contains("Caused by:",true)||line.contains("Could not resolve",true)||
                line.contains("Could not find",true)||line.contains("No cached version",true)||
                line.contains("R109_GRADLE_FAILURE")||line.contains("FAILURE:")||
                line.contains("failed with an exception",true)) {
                for(n in (i-1).coerceAtLeast(0)..(i+5).coerceAtMost(lines.lastIndex))chosen.add(n)
            }
        }
        val selected=chosen.sorted().filter{lines[it].isNotBlank()}.take(96).map{lines[it]}
        return selected.map{line->diagnosticTail(line).singleOrNull().orEmpty()}.filter{it.isNotEmpty()}
    }
    private fun reason(output:String):String {
        val stage=output.lineSequence().lastOrNull{it.matches(Regex("R88_STAGE=[A-Z0-9_]+"))}?.substringAfter('=')?:"LAUNCH"
        val lower=output.lowercase(java.util.Locale.ROOT)
        val kind=when {
            "eai_again" in lower || "enotfound" in lower || "r159_dns:" in lower->"DNS_FAILURE"
            "failed to find build tools revision" in lower->"BUILD_TOOLS_MISSING"
            "daemon startup failed" in lower && "aapt2" in lower->"AAPT2_DAEMON"
            "cxx1429" in lower || "cmake error" in lower->"NATIVE_CMAKE"
            "not available for offline mode" in lower || "no cached version" in lower || "enotcached" in lower || "offline cache" in lower->"OFFLINE_CACHE"
            "no space left" in lower->"NO_SPACE"
            "permission denied" in lower->"PERMISSION"
            "no such file" in lower || "not found" in lower->"NOT_FOUND"
            else->"TOOL_FAILURE"
        }
        return stage+"_"+kind
    }
    suspend fun run(app:Context,canceled:()->Unit={},selected:Set<OfflineModuleId> = R76AptStorageReview.owners.toSet(),nativeOnly:Boolean=false,strictOffline:Boolean=false,migrationStage:R540MigrationStage?=null,onStage:(OfflineModuleId)->Unit={},onResult:(OfflineModuleId,String)->Unit={_,_->},onArtifact:(OfflineModuleId,File,Long,String)->Unit={_,_,_,_->},resume:(OfflineModuleId)->String?={null},normalPythonOnly:Boolean=false,recordCompilerTail:Boolean=true,progress:(Int,Int)->Unit={_,_->}):String {
        require(migrationStage==null || (strictOffline && !nativeOnly))
        val log=StringBuilder("AppForge R88 — offline project matrix\n")
        val before=app.noBackupFilesDir.usableSpace
        var passed=0
        require(selected.isNotEmpty() && R76AptStorageReview.owners.containsAll(selected))
        require(!nativeOnly || selected==setOf(OfflineModuleId.EXPO_REACT_NATIVE))
        require(!normalPythonOnly || (strictOffline && migrationStage!=null && selected==setOf(OfflineModuleId.PYTHON_ANDROID)))
        val trial=kotlinx.coroutines.currentCoroutineContext()[R610Trial]
        // Both arms use the same order. Hand the fresh, fixed Rust fixture
        // directly to the pinned Node guest, never to the Android host.
        val targets=R76AptStorageReview.owners.filter{it in selected}.toMutableList()
        var wasm:ByteArray?=null
        if(trial!=null){
            require(targets.size==7 && strictOffline && migrationStage!=null && !nativeOnly)
            require(targets.remove(OfflineModuleId.RUST))
            targets.add(targets.indexOf(OfflineModuleId.NODE_WEB),OfflineModuleId.RUST)
        }
        for((i,id) in targets.withIndex()) {
            onStage(id)
            canceled()
            log.appendLine("BEGIN="+id.name)
            val started=System.nanoTime()
            // A caller may replay only an already verified full-candidate output.
            // All other matrix modes retain the original build path.
            val reused=if(strictOffline && migrationStage!=null && targets.size==7)resume(id) else null
            if(reused!=null){
                require(reused.startsWith(id.name+" PROJECT=PASS ORIGINAL_SEAL=PASS "))
                log.appendLine("R548_MATRIX_REUSED="+id.name)
                log.appendLine(reused)
                passed++
                log.appendLine("R99_FIXTURE_ELAPSED_MS="+id.name+" "+((System.nanoTime()-started)/1_000_000L))
                onResult(id,reused)
                progress(i+1,targets.size)
                continue
            }
            try {
                val fast=targets.size==1 && id==OfflineModuleId.EXPO_REACT_NATIVE
                val build:suspend (File,File)->String={clone,workspace->
                    log.appendLine("RESTORE="+id.name+" FULL_ORIGINAL_SEAL=PASS")
                    log.appendLine("R159_RESTORE_ELAPSED_MS="+((System.nanoTime()-started)/1_000_000L))
                    val fixtureStart=System.nanoTime()
                    prepare(app,workspace,id,strictOffline)
                    if(migrationStage!=null && id==OfflineModuleId.PYTHON_ANDROID){
                        val pin=preparePythonFixture(clone,File(workspace,"runtime"))
                        log.appendLine("R547_PYTHON_FIXTURE_PIN="+pin)
                    }
                    log.appendLine("R547_FIXTURE_SETUP_MS="+((System.nanoTime()-fixtureStart)/1_000_000L))
                    if(migrationStage!=null && id==OfflineModuleId.EXPO_REACT_NATIVE)
                        R545ExpoCandidateInputs.requireNativeBuild(clone)
                    val repair=id in setOf(OfflineModuleId.EXPO_REACT_NATIVE,OfflineModuleId.RUST_ANDROID_NDK)
                    val online=!strictOffline && !nativeOnly && id==OfflineModuleId.EXPO_REACT_NATIVE && DownloadNetwork.allowed() && runCatching{DownloadNetwork.requireExternalConsent()}.isSuccess
                    if(repair)log.appendLine("R91_REPAIR_NETWORK="+id.name+" "+(if(online)"ALLOWED_BY_POLICY" else "OFFLINE_ONLY"))
                    if(id==OfflineModuleId.RUST_ANDROID_NDK) {
                        if(migrationStage!=null)R545Ndk30Install.requireInstalled(app,clone)
                        val local=if(migrationStage==null) R460RustAndroidTarget.find(app,RecoveryPathAnchor.checkedAndroidPath(clone))
                        else R455LocalArtifact.select(listOf(RecoveryPathAnchor.checkedAndroidPath(File(clone,R460RustAndroidTarget.RELATIVE))),R460RustAndroidTarget.SHA,R460RustAndroidTarget.MAX_BYTES)
                        requireNotNull(local){"R88_RUST_TARGET_MISSING"}
                        val destination=RecoveryPathAnchor.checkedAndroidPath(File(clone,R460RustAndroidTarget.RELATIVE))
                        if(local!=destination) {
                            require(destination.parentFile!!.isDirectory || destination.parentFile!!.mkdirs())
                            local.copyTo(destination,overwrite=true)
                            require(R455LocalArtifact.select(listOf(destination),R460RustAndroidTarget.SHA,
                                R460RustAndroidTarget.MAX_BYTES)!=null){"R88_RUST_TARGET_HASH"}
                        }
                        log.appendLine("R460_RUST_TARGET=LOCAL_SHA256_PASS")
                    }
                    val seed=if(migrationStage==null && id==OfflineModuleId.EXPO_REACT_NATIVE && !nativeOnly)R159NpmSeed.prepare(app,workspace,canceled) else null
                    val gradleSeed=if(migrationStage==null && id==OfflineModuleId.EXPO_REACT_NATIVE && !nativeOnly)R339GradleSeed.prepare(app,workspace,canceled) else false
                    val partialBaseline=if(migrationStage==null && id==OfflineModuleId.EXPO_REACT_NATIVE && !nativeOnly && !gradleSeed) R340PartialGradleSeed.baseline(clone) else emptySet()
                    if(migrationStage==null && id==OfflineModuleId.EXPO_REACT_NATIVE && !nativeOnly && !gradleSeed) log.appendLine(R340PartialGradleSeed.prepare(app,clone,canceled))
                    val timed=trial!=null || (strictOffline && migrationStage!=null &&
                        selected==setOf(OfflineModuleId.EXPO_REACT_NATIVE) &&
                        kotlinx.coroutines.currentCoroutineContext()[R609Build]!=null)
                    if(timed){
                        require(strictOffline && migrationStage!=null && !nativeOnly)
                        R610Guest.prepare(workspace,id,wasm)
                    }
                    val shellStart=System.nanoTime()
                    val compiler=if(recordCompilerTail && strictOffline && migrationStage!=null)R549CrashJournal.compilerTail(app,id) else null
                    val result=try{LinuxShellEngine(app,candidateTermux=migrationStage!=null).execute("r88-"+UUID.randomUUID(),clone,workspace,
                        (if(gradleSeed)"GRADLE_RO_DEP_CACHE=/workspace/r339-gradle-seed " else "")+"APPFORGE_R159_NATIVE_ONLY="+(if(nativeOnly)"1" else "0")+" APPFORGE_R159_SEED_BYTES="+(seed?.initialBytes?:0L)+
                        " APPFORGE_R539_BUNDLE="+(if(strictOffline)"1" else "0")+
                        " APPFORGE_R540_TERMUX_CANDIDATE="+(if(migrationStage!=null)"1" else "0")+
                        " "+(if(migrationStage!=null)R546DeviceResources.prefix(app) else "")+
                        " APPFORGE_R545_EXPO58_MATRIX="+(if(migrationStage!=null && id==OfflineModuleId.EXPO_REACT_NATIVE)"1" else "0")+
                        " APPFORGE_R545_NDK30_CANDIDATE="+(if(migrationStage!=null && id==OfflineModuleId.RUST_ANDROID_NDK)"1" else "0")+
                        " APPFORGE_R541_PYTHON_PROBE="+(if(strictOffline && migrationStage!=null && targets==listOf(OfflineModuleId.PYTHON_ANDROID) && !normalPythonOnly)"1" else "0")+
                         " APPFORGE_R548_PYTHON_NORMAL_PROBE="+(if(strictOffline && migrationStage!=null && id==OfflineModuleId.PYTHON_ANDROID && (targets.size>1 || normalPythonOnly))"1" else "0")+
                        " APPFORGE_R91_NETWORK="+(if(online)"1" else "0")+(if(timed)" /bin/sh /workspace/r610-run.sh " else " /bin/sh /workspace/runtime/r88-project-matrix.sh ")+id.name,
                        confirmed=true,timeoutMs=if(nativeOnly)180_000L else 3_600_000L,
                        onOutput=compiler?.let{sink->{chunk:String->sink.append(chunk)}})
                    }finally{compiler?.flush()}
                    if(timed && id==OfflineModuleId.EXPO_REACT_NATIVE){
                        val rc=result.output.lineSequence().map{it.trim()}.singleOrNull{
                            it.matches(Regex("R613_GRADLE_RETURN=[0-9]{1,3}"))
                        }?.substringAfter('=')?.toIntOrNull()?.takeIf{it in 0..255}
                        log.appendLine("R613_EXPO SHELL_EXIT="+result.exitCode+" TIMEOUT="+result.timedOut+
                            " GRADLE_RETURN="+(rc?.toString()?:"UNKNOWN")+" "+R610Guest.expoDetail(workspace))
                    }
                    if(timed)log.appendLine("R610_GUEST OWNER="+id.name+" "+R610Guest.report(workspace))
                    log.appendLine("R159_SHELL_ELAPSED_MS="+((System.nanoTime()-shellStart)/1_000_000L))
                    if(seed!=null && !strictOffline)log.appendLine(R159NpmSeed.persist(seed,canceled))
                    result.output.lineSequence().filter{it.matches(Regex("R(119|129|139|149|159|179|189|199|539)_[A-Z0-9_]+=[A-Z0-9_]+"))}.distinct().take(30).forEach{log.appendLine(it)}
                    result.output.lineSequence().filter{it.startsWith("R189_BUILD_TOOLS_MODULE=")}.distinct().take(40).forEach{line->diagnosticTail(line).forEach{log.appendLine(it)}}
                    if(result.exitCode!=0 || result.timedOut) {
                        if(id==OfflineModuleId.EXPO_REACT_NATIVE && !nativeOnly) {
                            val lastLog=if(result.output.contains("R179_OFFLINE_RETRY=SKIPPED_ONLINE_FAILURE")) "r129-expo-warmup.log" else "r109-expo-gradle.log"
                            for(name in listOf("r340-first-warmup.log",lastLog)) {
                                val detail=File(workspace,name)
                                RecoveryPathAnchor.check(detail)
                                if(Files.isRegularFile(detail.toPath(),LinkOption.NOFOLLOW_LINKS)) {
                                    log.appendLine("R340_DETAIL_BEGIN=$name")
                                    log.appendLine(R340FailureReport.fromFile(detail))
                                    log.appendLine("R340_DETAIL_END=$name")
                                }
                            }
                            if(!strictOffline && !gradleSeed && !result.timedOut) {
                                try { log.appendLine(R340PartialGradleSeed.persist(app,clone,partialBaseline,canceled)) }
                                catch(e:CancellationException){throw e}
                                catch(e:Exception){log.appendLine("R340_PARTIAL_RETAIN=FAIL TYPE="+e.javaClass.simpleName)}
                            }
                        }
                        // Native errors are emitted separately from Gradle stacktrace selection.
                        result.output.lineSequence().filter{it.startsWith("R139_NATIVE ")}.take(160).forEach{line->
                            diagnosticTail(line).forEach{log.appendLine(it)}
                        }
                        diagnosticFailure(result.output).forEach{log.appendLine("R109_ROOT_CAUSE="+id.name+" "+it)}
                        diagnosticTail(result.output).forEach{log.appendLine("R90_TOOL_DIAG="+id.name+" "+it)}
                    }
                    require(result.exitCode==0 && !result.timedOut){"R88_"+id.name+"_EXIT_"+result.exitCode+"_"+(if(result.timedOut)"TIMEOUT" else reason(result.output))}
                    val sentinel=if(nativeOnly)"R159_NATIVE_PASS:" else "R88_PROJECT_PASS:"
                    if(migrationStage!=null && id==OfflineModuleId.RUST_ANDROID_NDK){
                        require(result.output.lineSequence().count{it=="R545_NDK30_MATRIX_LINKER=PASS"}==1){"R545_NDK30_MATRIX_LINKER_REQUIRED"}
                        log.appendLine("R545_NDK30_MATRIX_LINKER=PASS")
                    }
                    if(migrationStage!=null && id==OfflineModuleId.EXPO_REACT_NATIVE){
                        require(result.output.lineSequence().count{it=="R545_EXPO58_MATRIX_OUTPUTS=PASS"}==1){"R545_EXPO58_MATRIX_OUTPUTS_REQUIRED"}
                        log.appendLine("R545_EXPO58_MATRIX_OUTPUTS=PASS")
                    }
                    require(result.output.lineSequence().count{it==sentinel+id.name}==1){"R88_MISSING_SENTINEL"}
                    val file=File(workspace,if(nativeOnly)"r159-native.so" else outputName(id))
                    if(timed && id==OfflineModuleId.NODE_WEB){
                        require(result.output.lineSequence().any{it.trim()=="R610_WASM_ANSWER=42"}){"R610_WASM_EXECUTION"}
                        log.appendLine("R610_WASM_GUEST=PASS ANSWER=42")
                        wasm=null
                    }
                    val validationStart=System.nanoTime()
                    val modernExpo=migrationStage!=null && id==OfflineModuleId.EXPO_REACT_NATIVE
                    if(!validOutput(file,if(nativeOnly)OfflineModuleId.RUST_ANDROID_NDK else id,modernExpo)){
                        if(id==OfflineModuleId.EXPO_REACT_NATIVE && !nativeOnly){
                            val problems=runCatching{
                                RecoveryPathAnchor.check(file)
                                require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS) && file.length() in 1..(1024L*1024*1024))
                                ZipFile(file).use{missingApkEntries(it,id,modernExpo).joinToString(",")}
                            }.getOrDefault("APK_UNREADABLE")
                            log.appendLine("R547_EXPO_MISSING_ENTRIES="+problems.ifEmpty{"NONE_OTHER_FAILURE"})
                        }
                        log.appendLine("R547_ARTIFACT_VALIDATION_MS="+((System.nanoTime()-validationStart)/1_000_000L))
                        throw IllegalArgumentException("R88_ARTIFACT_INVALID")
                    }
                    if(migrationStage!=null && id==OfflineModuleId.EXPO_REACT_NATIVE){
                        require(com.android.apksig.ApkVerifier.Builder(file).build().verify().isVerified){"R545_EXPO58_MATRIX_APK_SIGNATURE"}
                    }
                    if(!strictOffline && id==OfflineModuleId.EXPO_REACT_NATIVE && !nativeOnly && !gradleSeed) {
                        val published=R339GradleSeed.persist(app,clone,canceled)
                        log.appendLine(published)
                        if(published.startsWith("R339_GRADLE_SEED=PASS")) R340PartialGradleSeed.clear(app)
                    }
                    val bundle = if (strictOffline && file.extension == "apk") {
                        val aab = File(workspace, "r539-output.aab")
                        RecoveryPathAnchor.check(aab)
                        require(Files.isRegularFile(aab.toPath(), LinkOption.NOFOLLOW_LINKS) &&
                            aab.length() in 1..(1024L * 1024 * 1024)) { "R88_BUNDLE_INVALID" }
                        ZipFile(aab).use { zip ->
                            require(listOf("BundleConfig.pb", "base/manifest/AndroidManifest.xml", "base/dex/classes.dex")
                                .all { zip.getEntry(it)?.size?.let { size -> size > 0 } == true }) { "R88_BUNDLE_INVALID" }
                        }
                        if(migrationStage!=null)R548ArtifactAudit.inspect(aab,canceled).forEach{log.appendLine(it)}
                        val size=aab.length()
                        val sha=VerifiedModuleDownload.sha(aab)
                        onArtifact(id,aab,size,sha)
                        " AAB_BYTES=$size AAB_SHA256=$sha"
                    } else ""
                    if(migrationStage!=null)R548ArtifactAudit.inspect(file,canceled).forEach{log.appendLine(it)}
                    val size=file.length()
                    val sha=VerifiedModuleDownload.sha(file)
                    if(timed && id==OfflineModuleId.RUST){
                        require(size in 1L..65536L)
                        val data=file.readBytes()
                        val captured=java.security.MessageDigest.getInstance("SHA-256").digest(data)
                            .joinToString(""){"%02x".format(it.toInt() and 255)}
                        require(captured==sha){"R610_WASM_CHANGED"}
                        wasm=data
                    }
                    onArtifact(id,file,size,sha)
                    log.appendLine("R547_ARTIFACT_VALIDATION_MS="+((System.nanoTime()-validationStart)/1_000_000L))
                    "ARTIFACT="+file.name+" BYTES="+size+" SHA256="+sha + bundle
                }
                val row=if(strictOffline) {
                    R87PersistentContent.projectEvidenceCopy(app,id,canceled,timing={log.appendLine(it)},migrationStage=migrationStage,action=build)
                } else {
                    log.appendLine("R169_COPY_MODE="+(if(fast)"DISPOSABLE_BATCH" else "DURABLE_RESTORE"))
                    R87PersistentContent.acceptanceCopy(app,id,canceled,fast=fast,timing={log.appendLine(it)},action=build)
                }
                passed++
                log.appendLine(id.name+(if(nativeOnly)" NATIVE=PASS" else " PROJECT=PASS")+(if(strictOffline)" ORIGINAL_SEAL=PASS " else " PACKED_ORIGINAL=PASS ")+row)
            } catch(e:CancellationException){throw e}
              catch(e:Exception){
                val safe=e.message?.substringBefore(": ")?.takeIf{it.matches(Regex("R610_[A-Z0-9_-]+|R88_[A-Z0-9_-]+|R87_[A-Z0-9_]+(?::[.a-z0-9-]+)?|R539_[A-Z0-9_]+|R540_[A-Z0-9_]+|R78B_[A-Z0-9_]+|R78D_PENDING|R74_PENDING|PENDING_GENERATION"))}?:"UNSPECIFIED"
                log.appendLine(id.name+(if(nativeOnly)" NATIVE=FAIL" else " PROJECT=FAIL")+" TYPE="+e.javaClass.simpleName+" REASON="+safe)
            }
            log.appendLine("R99_FIXTURE_ELAPSED_MS="+id.name+" "+((System.nanoTime()-started)/1_000_000L))
            log.lineSequence().lastOrNull{it.startsWith(id.name+" PROJECT=")}?.let{onResult(id,it)}
            progress(i+1,targets.size)
        }
        val packed=if(migrationStage==null)R76AptStorageReview.owners.count{R87PersistentContent.packedAvailable(app,it)} else 0
        if(migrationStage!=null)log.appendLine("R540_ACTIVE_PACKED_CATALOG_USED=NO")
        if(nativeOnly)log.appendLine("R159_NATIVE="+(if(passed==1 && packed==7)"PASS" else "FAIL")+" PACKED_AVAILABLE="+packed+"/7 FULL_MATRIX=NOT_RUN NPM=NOT_RUN GRADLE=NOT_RUN")
        else if(targets.size==7)log.appendLine("R88="+(if(passed==7 && (strictOffline || packed==7))"PASS" else "FAIL")+" PROJECTS="+passed+"/7 PACKED_AVAILABLE="+packed+"/7")
        else log.appendLine("R129_TARGETED="+(if(passed==targets.size && (strictOffline || packed==7))"PASS" else "FAIL")+" PROJECTS="+passed+"/"+targets.size+" PACKED_AVAILABLE="+packed+"/7 FULL_MATRIX=NOT_RUN")
        log.appendLine("FREE_BEFORE="+before+" FREE_AFTER="+app.noBackupFilesDir.usableSpace)
        log.appendLine("USER_PROJECTS=UNTOUCHED; AUTO_BUILD_DISPATCH=NOT_TESTED; TARGET_DEVICE_EXECUTION=NOT_TESTED; MAIN_PROMOTION=NO")
        return log.toString()
    }
}
