package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import com.appforge.studio.terminal.LinuxArchitecture
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import org.json.JSONObject

/** Identify relocated path-stable receipts without executing or trusting
 * quarantined bytes. A receipt is historical metadata, not retirement consent. */
internal object R565QuarantineReview {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val name=Regex("r545-expo-quarantine-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val sha=Regex("[a-f0-9]{64}")
    internal fun validState(state:String,digest:String):Boolean=
        (state=="PREPARING" && digest.isEmpty()) || (state=="VERIFIED" && sha.matches(digest))
    internal fun run(context:Context,check:()->Unit={}):String{
        require(BuildConfig.DEBUG)
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            R549ScratchLifecycle.requireNoDiagnosticScratch(app)
            val ids=R540MigrationStage.existingStageIds(app)
            require(ids.isNotEmpty())
            val homes=ids.associateWith{R540MigrationStage.reopen(app,it).checkedHome(app)}
            val family=requireNotNull(homes.values.first().parentFile)
            RuntimeMutationLock.acquire(family).use{
                val production=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                val rows=mutableListOf<String>()
                for((id,home) in homes){
                    val dirs=Files.newDirectoryStream(home.toPath()).use{stream->
                        stream.filter{it.fileName.toString().startsWith("r545-expo-quarantine-")}.sortedBy{it.fileName.toString()}
                    }
                    for(dir in dirs){
                        check()
                        val matches=mutableListOf<Pair<OfflineModuleId,String>>()
                        if(name.matches(dir.fileName.toString()) && Files.isDirectory(dir,nf)){
                            val q=dir.toFile()
                            RecoveryPathAnchor.check(q)
                            for(spec in R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}){
                                val owner=spec.id
                                val oldBase=File(home,"isolated-modules-v1/"+owner.name.lowercase(java.util.Locale.ROOT))
                                val oldRoot=R540PathStableGeneration.open(home,owner,LinuxArchitecture.ARM64).root
                                val oldRecord=File(oldRoot.parentFile,".r540-path-stable-v1.json")
                                val relative=oldBase.toPath().relativize(oldRecord.toPath())
                                require(!relative.startsWith(".."))
                                val marker=q.toPath().resolve(relative).toFile()
                                val candidate=runCatching{
                                    RecoveryPathAnchor.check(marker)
                                    if(!Files.isRegularFile(marker.toPath(),nf) || marker.length() !in 1..8192)return@runCatching null
                                    val raw=marker.readBytes()
                                    val obj=JSONObject(raw.toString(Charsets.UTF_8))
                                    val state=obj.getString("state")
                                    require(obj.keys().asSequence().toSet()==setOf("schema","stage","owner","architecture","root","state","digest"))
                                    require(obj.getInt("schema")==1 && obj.getString("stage")==id &&
                                        obj.getString("owner")==owner.name && obj.getString("architecture")==LinuxArchitecture.ARM64.id &&
                                        obj.getString("root")==oldRoot.absolutePath && validState(state,obj.getString("digest")))
                                    require(marker.readBytes().contentEquals(raw))
                                    owner to state
                                }.getOrNull()
                                if(candidate!=null)matches.add(candidate)
                            }
                        }
                        val match=matches.singleOrNull()
                        rows.add("R565_QUARANTINE_STAGE="+id+" NAME="+
                            (dir.fileName.toString().takeIf{name.matches(it)}?:"UNKNOWN")+
                            " OWNER="+(match?.first?.name?:"UNKNOWN")+" RECEIPT="+(match?.second?:"UNKNOWN")+
                            " RETIREMENT=PROTECTED")
                    }
                }
                check()
                require(R540MigrationStage.existingStageIds(app)==ids && R540SelectionStore(family).read()==production &&
                    R540SelectionStore(family,rehearsal=true).read()==rehearsal)
                R549ScratchLifecycle.requireNoDiagnosticScratch(app)
                buildString{
                    appendLine("R565_QUARANTINE_REVIEW=COMPLETE")
                    appendLine("R565_QUARANTINE_COUNT="+rows.size)
                    rows.forEach{appendLine(it)}
                    appendLine("R565_QUARANTINE_CONTENT_VERIFICATION=NOT_RUN")
                    appendLine("R565_QUARANTINE_RETIREMENT_AUTHORIZED=NO")
                    appendLine("DELETE=NO")
                }
            }
        }
    }
}
