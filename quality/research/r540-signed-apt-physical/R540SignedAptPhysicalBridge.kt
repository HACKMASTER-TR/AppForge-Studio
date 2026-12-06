package com.appforge.studio.build

import android.content.Context
import android.content.pm.PackageManager
import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.R540TermuxLaunchContract
import java.io.File
import java.nio.file.Files
import java.util.UUID

/** Only the isolated physical fixture can instantiate this bridge. */
class R540SignedAptPhysicalBridge private constructor(private val family:File,private val stage:File,
    val root:File,private val temp:File,private val native:R540TermuxLaunchContract.VerifiedNative):AutoCloseable{
    private val owner=OfflineModuleId.ANDROID_CORE
    private val arch=LinuxArchitecture.ARM64
    private var session:R540PathStableInstallSession?=null
    data class Result(val rc:Int,val output:String)
    fun begin(log:StringBuilder){
        check(session==null)
        val before=RuntimeGenerationStore(root).acceptanceInventory()
        val digest=RuntimeGenerationStore(root).treeDigest(before)
        // Activity already authenticated the packaged fixture and all 48 archives.
        // This is a research baseline, not the vendor/R2 distribution receipt.
        require(File(root,"var/lib/dpkg/status").isFile && File(root,"usr/bin/apt-get").canExecute())
        session=R540PathStableInstallSession.begin(stage,owner,arch,native,temp,true,
            baselineVerified={candidate->candidate==root &&
                RuntimeGenerationStore(candidate).treeDigest(RuntimeGenerationStore(candidate).acceptanceInventory())==digest})
        require(R540SelectionStore(family).read().current==null)
        log.append("R540_STABLE_PREPARING=PASS\n")
    }
    fun execute(command:List<String>,seconds:Long,workspace:File?):Result{
        val result=requireNotNull(session).execute(command,seconds,workspace)
        return Result(result.exitCode,result.output)
    }
    fun finish(log:StringBuilder){
        val install=requireNotNull(session)
        val verified=install.finish(verify={candidate->
            require(candidate==root)
            val lock=AptModuleLocks.inspectTermuxCandidate(candidate,owner)
            log.append("R540_APT_INSTALLED_PATH_REVIEW=").append(lock.detail).append('\n')
            require(lock.transactions==1 && lock.packages==48 && lock.archiveBytes==25022644L){"R540_SIGNED_APT_LOCK_COUNTS:"+lock}
            log.append("R540_ANDROID_APT_LOCK=PASS\nR540_SIGNED_APT_PACKAGES=48/48\n")
            val result=install.execute(listOf("/bin/sh","-c",
                "test -z \"$(dpkg --audit)\" && /usr/bin/perl -MFcntl -MPOSIX -MIO::File -MDebconf::Template -MDebconf::Db -e 'print qq(R540_STABLE_FRESH_PERL=PASS\\n)'"),60)
            require(result.exitCode==0 && result.output.lineSequence().any{it=="R540_STABLE_FRESH_PERL=PASS"})
            require(File(candidate,"tmp/r540-relocate/a").readText()=="original")
            log.append("R540_STABLE_FRESH_PERL=PASS\n")
        })
        close()
        val generation=R540PathStableGeneration.open(stage,owner,arch)
        require(generation.verifiedDigest()==verified)
        val before=RuntimeGenerationStore(root).acceptanceInventory()
        val identity=root.canonicalPath
        val selection=R540SelectionStore(family)
        val ref=R540SelectionStore.Ref(stage.name,verified)
        val verify:(R540SelectionStore.Ref)->Unit={r->
            require(r==ref && generation.verifiedDigest()==r.proofSha256)
        }
        require(selection.select(ref,0,true,verify).current==ref)
        log.append("R540_STABLE_RESEARCH_SELECT=PASS\n")
        // The selection is solely within this disposable research family.
        val old=selection.rollback(1,true,verify={require(it==null)})
        require(old.current==null && old.previous==ref)
        require(root.canonicalPath==identity && generation.verifiedDigest()==verified)
        require(RuntimeGenerationStore(root).acceptanceInventory()==before)
        require(!File(root.parentFile,".v3-active-generation.json").exists())
        log.append("R540_STABLE_RESEARCH_ROLLBACK=PASS\n")
        log.append("R540_STABLE_ROOT_UNCHANGED=PASS\n")
        log.append("R540_STABLE_RECEIPT_SHA256=").append(verified).append('\n')
        log.append("R540_PATH_STABLE_PHYSICAL=PASS\n")
    }
    override fun close(){session?.close();session=null}

    companion object{
        @JvmStatic fun create(context:Context,runHome:File,temp:File,
            native:R540TermuxLaunchContract.VerifiedNative):R540SignedAptPhysicalBridge{
            require(context.packageName=="com.appforge.research.r540.signedaptphysical2")
            require(context.checkSelfPermission(android.Manifest.permission.INTERNET)!=PackageManager.PERMISSION_GRANTED)
            val home=context.noBackupFilesDir.canonicalFile
            RecoveryPathAnchor.check(runHome)
            require(runHome.parentFile==home && runHome.name.startsWith("r540-stable-run-") &&
                runHome.listFiles()?.isEmpty()==true)
            val family=File(runHome,"r540-migration-v1").apply{check(mkdir())}
            val stage=File(family,"stage-"+UUID.randomUUID()).apply{check(mkdir())}
            val root=R540PathStableGeneration.open(stage,OfflineModuleId.ANDROID_CORE,LinuxArchitecture.ARM64).root
            require(root.mkdirs())
            return R540SignedAptPhysicalBridge(family,stage,root,temp,native)
        }
    }
}
