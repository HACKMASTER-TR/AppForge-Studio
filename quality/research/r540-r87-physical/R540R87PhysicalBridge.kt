package com.appforge.studio.build

import android.content.Context
import android.content.pm.PackageManager
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/**
 * Compiled into the temporary isolated research APK only, never into normal
 * Studio source sets. The initial seal belongs exclusively to a newly
 * installed disposable fixture; it is not a repair or production reseal.
 */
object R540R87PhysicalBridge {
    fun interface Guest {
        @Throws(Exception::class)
        fun check(root:File,step:String,expected:String)
    }

    @JvmStatic fun exercise(context:Context,root:File,scratch:File,guest:Guest,log:StringBuilder) {
        require(context.packageName=="com.appforge.research.r540.r87physical3")
        require(context.checkSelfPermission(android.Manifest.permission.INTERNET)!=PackageManager.PERMISSION_GRANTED)
        val appHome=context.noBackupFilesDir.canonicalFile
        val parent=requireNotNull(root.parentFile)
        RecoveryPathAnchor.check(root)
        require(root.name=="rootfs" && parent.name.startsWith("r540-r87-run-") &&
            parent.parentFile==appHome && parent.listFiles()?.toList()==listOf(root))
        require(Files.isDirectory(root.toPath(),LinkOption.NOFOLLOW_LINKS))
        // Authenticate the fixture's observed full tree, without touching
        // any existing AppForge generation, catalog, or user data.
        val store=RuntimeGenerationStore(root)
        val full=store.acceptanceInventory()
        val digest=store.treeDigest(full)
        val sealFile=File(parent,".v3-active-generation.json")
        val sealPart=File(parent,".research-seal.part")
        val raw=JSONObject().put("schema",1).put("active",root.name)
            .put("digest",digest).toString().toByteArray(Charsets.UTF_8)
        require(sealPart.createNewFile())
        FileOutputStream(sealPart).use{it.write(raw);it.fd.sync()}
        Files.move(sealPart.toPath(),sealFile.toPath(),StandardCopyOption.ATOMIC_MOVE)
        RuntimeFileClone.sync(parent,true)
        store.reviewArchiveSeal()
        log.append("R87_NEW_FIXTURE_SEAL=PASS\n")
        // Exercise the real R87 materializers on one genuine fixture archive.
        // This direct internal test plan does not assert production catalog eligibility.
        val relative="tmp/r540-debs/52ff69555911c8ef4350a80b12bbdc823b6c096cb15eb39c540cd84e6c726cc0.deb"
        val entry=full.getValue(relative)
        require(entry.kind=="file" && entry.digest=="52ff69555911c8ef4350a80b12bbdc823b6c096cb15eb39c540cd84e6c726cc0")
        val cas=File(parent,"cas").apply{check(mkdir())}
        val objects=File(cas,"objects").apply{check(mkdir())}
        val obj=File(objects,entry.digest)
        RuntimeFileClone.copy(File(root,relative).toPath(),obj.toPath(),false)
        val plan=R87PersistentContent.Plan(digest,mapOf(relative to entry))
        // The real R87 rejects destinations under the source root's parent.
        // Use a separate private temporary tree, owned by the Activity.
        RecoveryPathAnchor.check(scratch)
        val scratchParent=requireNotNull(scratch.parentFile)
        require(scratch.name=="r87-scratch" && scratchParent.parentFile==appHome &&
            scratchParent.name.startsWith("r540-temp-")){"R87_RESEARCH_SCRATCH_OWNER"}
        require(!scratch.toPath().startsWith(parent.toPath()) &&
            !parent.toPath().startsWith(scratch.toPath())){"R87_RESEARCH_SCRATCH_OVERLAP"}
        require(scratch.mkdir()){"R87_RESEARCH_SCRATCH_CREATE"}
        log.append("R87_SCRATCH_DISJOINT=PASS\n")
        log.append("R87_SCRATCH_USABLE_BYTES=").append(scratch.usableSpace).append('\n')
        log.append("R87_FIXTURE_PACK_BYTES=").append(entry.size).append('\n')
        log.append("R87_REFLINK_SUPPORTED=").append(RuntimeFileClone.supported(scratch)).append('\n')
        require(R87PersistentContent.packRoot(root,cas,plan)==entry.size)
        require(R87PersistentContent.hasMarker(root) && !File(root,relative).exists())
        val packed=store.acceptanceInventory()
        val markerFile=File(parent,".r87-content-state.json")
        val marker=markerFile.readBytes()
        log.append("R87_PACK=PASS\n")
        runBlocking {
            for(fast in listOf(false,true)){
                val name=if(fast)"FAST" else "DURABLE"
                log.append("R87_").append(name).append("_START\n")
                val start=System.nanoTime()
                R540TermuxCopySeal.withVerifiedCopy(root,cas,plan,scratch,fast){clone,_,proof->
                    log.append("R87_").append(name).append("_VERIFIED_CALLBACK=PASS\n")
                    require(proof.sourceSeal==digest && proof.rebased>0 && proof.projectedDigest!=digest){"R87_RESEARCH_PROOF_INVALID"}
                    require(File(clone,relative).isFile){"R87_RESEARCH_ARCHIVE_MISSING"}
                    require(RuntimeGenerationStore(clone).treeDigest(RuntimeGenerationStore(clone).acceptanceInventory())==proof.projectedDigest)
                    require(sealFile.readBytes().contentEquals(raw))
                    log.append("R87_").append(name).append("_GUEST_VERIFY_START\n")
                    guest.check(clone,"verify","original")
                    guest.check(clone,"mutate","")
                    guest.check(clone,"verify","changed")
                    // The only mutated guest group is the research seed; read
                    // its original bytes without executing the packed root.
                    require(File(root,"tmp/r540-relocate/a").readText()=="original"){"R87_RESEARCH_SOURCE_MUTATED"}
                    log.append("R87_").append(name).append("_REBASED=").append(proof.rebased).append('\n')
                }
                require(store.acceptanceInventory()==packed)
                require(sealFile.readBytes().contentEquals(raw)&&markerFile.readBytes().contentEquals(marker))
                require(scratch.listFiles()?.isEmpty()==true)
                log.append("R87_").append(name).append("_COPY=PASS\n")
                log.append("R87_").append(name).append("_MS=").append((System.nanoTime()-start)/1_000_000L).append('\n')
            }
        }
        log.append("R87_RESTORE_START\n")
        require(R87PersistentContent.restoreRoot(root,cas,plan)==entry.size){"R87_RESEARCH_RESTORE_COUNT"}
        require(!R87PersistentContent.hasMarker(root) && store.acceptanceInventory()==full)
        store.reviewArchiveSeal()
        guest.check(root,"verify","original")
        require(store.acceptanceInventory()==full && sealFile.readBytes().contentEquals(raw))
        log.append("R87_RESTORE=PASS\nR87_SOURCE_UNCHANGED=PASS\nR540_TERMUX_R87_PHYSICAL=PASS\n")
    }
}
