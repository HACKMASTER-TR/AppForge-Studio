package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.LinuxDistribution
import com.appforge.studio.terminal.LinuxRuntimeLayout
import com.appforge.studio.terminal.LinuxShellEngine
import java.io.File
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermission
import java.util.UUID
import kotlinx.coroutines.CancellationException

/** Combined candidate: prove a common content representation and complete
 * independently reconstructed roots before considering any permanent migration.
 * Only disposable scratch is written. Never redirect a live tool path. */
internal object R79R86Integrated {
    data class Candidate(val owner:OfflineModuleId,val relative:String,val sha:String,val bytes:Long,val inode:String,val category:String)
    data class Group(val sha:String,val bytes:Long,val copies:List<Candidate>) {
        val excess:Long get()=Math.multiplyExact(bytes,(copies.map{it.inode}.distinct().size-1).toLong())
    }
    internal fun category(path:String):String? {
        if(path.isEmpty() || path.split('/').any{!it.matches(Regex("[A-Za-z0-9_.+@=-]{1,180}")) || it in setOf(".","..")})return null
        val base="opt/appforge-device/"
        return when {
            path.matches(Regex(base+"apt-snapshot-v1/arm64-"+AptModuleLocks.SNAPSHOT+"/(lists/snapshot[.]ubuntu[.]com_ubuntu_[A-Za-z0-9_.-]+|archives/[a-f0-9]{64}[.]deb)"))->"APT"
            path.startsWith("root/.gradle-appforge/caches/modules-2/files-2.1/") || path.startsWith(base+"gradle-") ||
                path.matches(Regex("root/[.]gradle-appforge/caches/([0-9]+[.][0-9]+([.][0-9]+)?/(transforms|generated-gradle-jars)|transforms-[0-9]+|jars-[0-9]+)/.+"))->"GRADLE_MAVEN"
            path.startsWith(base+"expo-sdk-36/")->"ANDROID_SDK"
            path.matches(Regex(base+"npm-cache-expo54-v1/_cacache/content-v2/sha512/[0-9a-f]{2}/[0-9a-f]{2}/[0-9a-f]{124}"))->"NPM_CONTENT"
            path.matches(Regex(base+"cache/linux-glibc-arm64-[0-9.]+-aapt2"))->"TOOL_ARCHIVE"
            path.matches(Regex(base+"cache/[A-Za-z0-9_.+-]+([.]zip|[.]tar[.]xz|[.]tar[.]gz|[.]tgz|[.]deb)"))->"TOOL_ARCHIVE"
            path.matches(Regex("var/cache/apt/archives/[A-Za-z0-9_.+@=-]+[.]deb"))->"APT"
            path.startsWith(base+"jdk-17/")->"JDK"
            path.startsWith(base+"android-sdk/ndk/") || path.startsWith(base+"android-sdk/cmake/") ||
                path.startsWith(base+"ndk-host-v7/") || path.startsWith("usr/lib/llvm-") ||
                path.startsWith("usr/lib/aarch64-linux-gnu/libLLVM") || path.startsWith("usr/lib/aarch64-linux-gnu/libclang")->"NDK_LLVM_CMAKE"
            path.startsWith(base+"android-sdk/")->"ANDROID_SDK"
            path.startsWith(base+"rust-")->"RUST"
            path.startsWith(base+"node-")->"NODE"
            path.startsWith("usr/lib/") || path.startsWith("usr/bin/")->"UBUNTU"
            else->null
        }
    }
    internal fun groups(candidates:List<Candidate>):List<Group> {
        require(candidates.size<=40000 && candidates.all{it.sha.matches(Regex("[a-f0-9]{64}")) && it.bytes>=0 && it.inode.isNotBlank() && category(it.relative)==it.category})
        require(candidates.map{it.owner to it.relative}.distinct().size==candidates.size)
        return candidates.groupBy{it.sha to it.bytes}.values
            .filter{items->items.map{it.inode}.distinct().size>1}
            .map{Group(it.first().sha,it.first().bytes,it.sortedWith(compareBy({it.owner.name},{it.relative})))}
            .sortedBy{it.sha}.also{require(it.size<=8192)}
    }
    private fun verifyObject(file:File,g:Group) {
        RecoveryPathAnchor.check(file)
        require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS) &&
            file.length()==g.bytes && VerifiedModuleDownload.sha(file)==g.sha){"R79_OBJECT_MISMATCH"}
    }
    private fun cleanup(outer:File) {
        Files.walkFileTree(outer.toPath(),object:SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult {
                val mode=Files.getPosixFilePermissions(dir).toMutableSet()
                mode.add(PosixFilePermission.OWNER_WRITE);mode.add(PosixFilePermission.OWNER_EXECUTE)
                Files.setPosixFilePermissions(dir,mode)
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult {Files.delete(file);return FileVisitResult.CONTINUE}
            override fun postVisitDirectory(dir:Path,error:java.io.IOException?):FileVisitResult {if(error!=null)throw error;Files.delete(dir);return FileVisitResult.CONTINUE}
        })
    }
    private fun copyProbes(app:Context,workspace:File) {
        val dir=File(workspace,"runtime").apply{check(mkdir())}
        for(name in listOf("module-functional-test.sh","isolated-physical-acceptance.sh","expo-functional-test-r64.sh","rust-android.py")) {
            app.assets.open("device-build/"+name).use{input->File(dir,name).outputStream().use{out->input.copyTo(out)}}
        }
    }
    private suspend fun functional(app:Context,id:OfflineModuleId,clone:File,workspace:File) {
        val first=if(id==OfflineModuleId.EXPO_REACT_NATIVE)"/bin/sh /workspace/runtime/expo-functional-test-r64.sh"
            else "/bin/sh /workspace/runtime/module-functional-test.sh "+id.name
        val cmd=first+" && /bin/sh /workspace/runtime/isolated-physical-acceptance.sh "+id.name
        val r=LinuxShellEngine(app).execute("r79-r86-"+UUID.randomUUID(),clone,workspace,cmd,confirmed=true,timeoutMs=900_000)
        require(r.exitCode==0 && !r.timedOut){"R85_"+id.name+"_EXIT_"+r.exitCode}
        require(r.output.lineSequence().count{it=="APPFORGE_FUNCTIONAL_PASS:"+id.name}==1 &&
            r.output.lineSequence().count{it=="APPFORGE_ISOLATED_FUNCTIONAL_PASS:"+id.name}==1){"R85_"+id.name+"_MISSING_PROOF"}
    }
    suspend fun run(app:Context,canceled:()->Unit={},progress:(Int,Int)->Unit={_,_->}):String {
        val log=StringBuilder("AppForge R79-R86 — integrated storage candidate\n")
        val native=R78ECombinedAcceptance.run(app,canceled){a,_->progress(a,43)}
        log.append(native)
        if(native.lineSequence().count{it=="COMBINED=PASS"}!=1) {
            log.appendLine("INTEGRATED=BLOCKED_NATIVE; PERMANENT_MIGRATION=NO; MAIN_PROMOTION=NO")
            return log.toString()
        }
        val home=RecoveryPathAnchor.androidPlatformPath(app.noBackupFilesDir)
        val cache=RecoveryPathAnchor.androidPlatformPath(app.cacheDir)
        RecoveryPathAnchor.check(home);RecoveryPathAnchor.check(cache)
        fun root(id:OfflineModuleId)=LinuxRuntimeLayout(File(home,"isolated-modules-v1/"+id.name.lowercase(java.util.Locale.ROOT)+"/rootfs"),
            LinuxDistribution.UBUNTU,LinuxArchitecture.ARM64).rootfsDirectory
        var stage="INVENTORY"
        var completed=0
        val beforeFree=home.usableSpace
        var success=false
        try {
            val candidates=mutableListOf<Candidate>()
            var unknown=0
            var largestRoot=0L
            for((n,id) in R76AptStorageReview.owners.withIndex()) {
                canceled()
                val dir=root(id)
                require(IsolatedModuleInstallerV3.ready(app,id))
                val entries=RuntimeGenerationStore(dir).diagnosticInventory(canceled)
                largestRoot=maxOf(largestRoot,entries.values.sumOf{it.size})
                for((relative,e) in entries) {
                    canceled()
                    val cat=category(relative)?:continue
                    if(e.kind!="file" || (cat!="APT" && e.size<1024L*1024))continue
                    val f=File(dir,relative);RecoveryPathAnchor.check(f)
                    val a=Files.readAttributes(f.toPath(),BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
                    require(a.isRegularFile && a.size()==e.size)
                    val key=a.fileKey()?.toString()
                    if(key==null){unknown++;continue}
                    candidates.add(Candidate(id,relative,e.digest,e.size,key,cat))
                    require(candidates.size<=40000)
                }
                progress(22+n,43)
            }
            require(unknown==0){"R79_UNKNOWN_INODE"}
            val groups=groups(candidates)
            require(groups.isNotEmpty()){"R79_NO_DUPLICATES"}
            val unique=groups.sumOf{it.bytes}
            val excess=groups.sumOf{it.excess}
            require(unique<=16L*1024*1024*1024 && cache.usableSpace>unique+largestRoot+512L*1024*1024){"R79_SCRATCH_SPACE"}
            log.appendLine("GROUPS="+groups.size+" UNIQUE_BYTES="+unique+" INDEPENDENT_COPY_EXCESS="+excess)
            val categories=candidates.map{it.category}.distinct().sorted()
            for(cat in categories) {
                val selected=groups.flatMap{it.copies}.filter{it.category==cat}
                log.appendLine("CATEGORY="+cat+" CANDIDATE_FILES="+selected.size+" LOGICAL_BYTES="+selected.sumOf{it.bytes})
            }
            stage="CAS_STAGE"
            val outer=Files.createTempDirectory(cache.toPath(),"r79-r86-integrated-").toFile()
            try {
                val cas=File(outer,"objects").apply{check(mkdir())}
                for(g in groups) {
                    canceled()
                    val c=g.copies.first()
                    val source=File(root(c.owner),c.relative)
                    verifyObject(source,g)
                    val dest=File(cas,g.sha)
                    RuntimeFileClone.copy(source.toPath(),dest.toPath(),false)
                    verifyObject(dest,g)
                    require(!Files.isSameFile(source.toPath(),dest.toPath())){"R79_SHARED_INODE"}
                }
                progress(29,43)
                val paths=groups.flatMap{g->g.copies.map{c->(c.owner to c.relative) to g.sha}}.toMap()
                stage="RECONSTRUCT_AND_FUNCTIONAL"
                for((n,id) in R76AptStorageReview.owners.withIndex()) {
                    canceled()
                    log.appendLine("REBUILD_BEGIN="+id.name)
                    val workspace=File(outer,"workspace-"+id.name).apply{check(mkdir())}
                    copyProbes(app,workspace)
                    RuntimeGenerationStore(root(id)).withDiagnosticClone(cache,canceled,
                        sourceFor={relative->paths[id to relative]?.let{File(cas,it)}}) { clone->
                        functional(app,id,clone,workspace)
                    }
                    cleanup(workspace)
                    require(IsolatedModuleInstallerV3.ready(app,id))
                    completed++
                    log.appendLine("REBUILT="+id.name+" FULL_INVENTORY=PASS FUNCTIONAL_PROBE=PASS ORIGINAL_SEAL=PASS CAS_PATHS="+paths.keys.count{it.first==id})
                    progress(30+n,43)
                }
                for(g in groups){canceled();verifyObject(File(cas,g.sha),g)}
                success=completed==7
            } finally {cleanup(outer)}
            log.appendLine("CAS_CLEANUP=PASS; CAS_OBJECT_INTEGRITY=PASS")
        } catch(e:CancellationException){throw e}
          catch(e:Exception){
            val safe=e.message?.takeIf{it.matches(Regex("R[0-9]+_[A-Z0-9_]+"))}?:"UNSPECIFIED"
            log.appendLine("FAILED_STAGE="+stage+" TYPE="+e.javaClass.simpleName+" REASON="+safe)
            success=false
        }
        val post=R78BSealReview.report(app,canceled){a,_->progress(36+a,43)}
        log.append(post)
        val intact=R78ECombinedAcceptance.sealReportPass(post)
        log.appendLine("FUNCTIONAL_ROOTS="+completed+"/7")
        log.appendLine("CANDIDATE="+(if(success&&intact)"PASS" else "FAIL"))
        log.appendLine("FREE_BEFORE="+beforeFree+" FREE_AFTER="+home.usableSpace)
        log.appendLine("PERMANENT_MIGRATION=NO; ACTUAL_COMPACTION=NO; FULL_PROJECT_MATRIX=NOT_TESTED; MAIN_PROMOTION=NO")
        return log.toString()
    }
}
