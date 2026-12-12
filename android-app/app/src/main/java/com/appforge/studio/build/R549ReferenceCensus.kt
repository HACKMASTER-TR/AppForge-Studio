package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxArchitecture
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * Read-only reference census, NOT a reachability proof. Includes all enumerated
 * stages and known Expo quarantines. Old journals may interpret old pins, not
 * grant admission. Unobserved and unknown objects are protected, always.
 * Caller holds app mutation and stage family leases.
 */
internal object R549ReferenceCensus {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val hash=Regex("[0-9a-f]{64}")
    private val quarantine=Regex("r545-expo-quarantine-[0-9a-f-]{36}")
    internal data class Ref(val sha:String,val logical:Long)
    internal data class Census(val referenced:Int,val referencePaths:Int,val missing:Int,
        val referencedStored:Long,val unobserved:Int,val unobservedStored:Long,val unknown:Int)
    internal fun inspect(dir:File,refs:List<Ref>,suffix:String,canceled:()->Unit={}):Census{
        require(suffix=="" || suffix==".archive")
        RecoveryPathAnchor.check(dir)
        require(refs.size<=1000000 && refs.all{hash.matches(it.sha) && it.logical in 1..(2L*1024*1024*1024)})
        val grouped=refs.groupBy{it.sha}
        require(grouped.values.all{rows->rows.all{it.logical==rows.first().logical}})
        val seen=hashSetOf<String>()
        var stored=0L;var extra=0;var extraBytes=0L;var unknown=0;var count=0
        if(Files.exists(dir.toPath(),nf)){
            require(Files.isDirectory(dir.toPath(),nf))
            Files.newDirectoryStream(dir.toPath()).use{items->
                for(item in items){
                    canceled();require(++count<=100000)
                    val name=item.fileName.toString()
                    val sha=name.removeSuffix(suffix)
                    if(!hash.matches(sha) || name!=sha+suffix || !Files.isRegularFile(item,nf)){
                        unknown++;continue
                    }
                    val bytes=Files.size(item)
                    if(sha in grouped){seen.add(sha);stored=Math.addExact(stored,bytes)}
                    else{extra++;extraBytes=Math.addExact(extraBytes,bytes)}
                }
            }
        }
        return Census(seen.size,refs.size,grouped.size-seen.size,stored,extra,extraBytes,unknown)
    }
    private fun row(label:String,c:Census)="R549_REFERENCE_"+label+
        " PRESENT_REFERENCED="+c.referenced+" REFERENCE_PATHS="+c.referencePaths+
        " MISSING="+c.missing+" REFERENCED_STORED_BYTES="+c.referencedStored+
        " UNOBSERVED_PROTECTED="+c.unobserved+" UNOBSERVED_STORED_BYTES="+c.unobservedStored+
        " UNKNOWN_PROTECTED="+c.unknown
    fun report(app:Context,stages:List<String>,selection:R540SelectionStore.State,canceled:()->Unit={}):List<String>{
        require(stages.size<=10000 && stages.distinct().size==stages.size)
        require(listOfNotNull(selection.current?.stage,selection.previous?.stage).all{it in stages})
        val home=RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir)
        val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(android.os.Build.SUPPORTED_ABIS.toList()))
        val toolRefs=ArrayList<Ref>();val archiveRefs=ArrayList<Ref>()
        var roots=0;var absent=0;var unreadable=0;var quarantines=0;var unknownStageEntries=0
        val currentPins=R70SharedArchives.pins(app)
        for(id in stages){
            canceled()
            val stage=R540MigrationStage.reopen(app,id).checkedHome(app)
            val journal=runCatching{R549UpdateTransaction.read(stage)}
            if(journal.isFailure)unreadable++
            val pins=journal.getOrNull()?.identity?.pins?:currentPins
            fun scan(root:File){
                canceled()
                // A malformed or incomplete root remains protected. Cancellation
                // is outside the catch and is never converted into a PASS.
                if(!Files.exists(root.toPath(),nf)){absent++;return}
                try{
                    RecoveryPathAnchor.check(root);require(Files.isDirectory(root.toPath(),nf))
                    val t=R549ToolProjection.read(root)?.entries?.values.orEmpty().map{Ref(it.digest,it.size)}
                    val a=R549ArchiveProjection.read(root,pins).map{Ref(it.sha,it.bytes)}
                    require(toolRefs.size+t.size<=1000000 && archiveRefs.size+a.size<=1000000)
                    toolRefs.addAll(t);archiveRefs.addAll(a);roots++
                }catch(e:Exception){
                    if(e is java.util.concurrent.CancellationException)throw e
                    unreadable++
                }
            }
            for(owner in R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}){
                scan(R540PathStableGeneration.open(stage,owner.id,arch).root)
            }
            Files.newDirectoryStream(stage.toPath()).use{children->
                for(child in children){
                    canceled()
                    val name=child.fileName.toString()
                    if(quarantine.matches(name)){
                        quarantines++
                        // The quarantine retains a whole owner directory, not
                        // a stage. Derive its root by the same layout contract.
                        val old=R540PathStableGeneration.open(stage,OfflineModuleId.EXPO_REACT_NATIVE,arch).root
                        val base=File(stage,"isolated-modules-v1/expo_react_native")
                        val tail=old.relativeTo(base).path
                        scan(File(child.toFile(),tail))
                    }else if(name.startsWith("r545-expo-quarantine-"))unknownStageEntries++
                }
            }
        }
        val tools=inspect(R549ToolProjection.directory(app),toolRefs,"",canceled)
        val archives=inspect(File(home,R70SharedArchives.DIRECTORY),archiveRefs,".archive",canceled)
        return listOf(
            "R549_REFERENCE_STAGES="+stages.size+" ROOTS_READ="+roots+" ROOTS_ABSENT="+absent+
                " UNREADABLE_PROTECTED="+unreadable+" QUARANTINES="+quarantines+" UNKNOWN_STAGE_ENTRIES="+unknownStageEntries,
            row("TOOLS",tools),row("ARCHIVES",archives),
            "R549_REFERENCE_HASH_VERIFICATION=NOT_RUN SCOPE=OBSERVED_PROJECTION_MANIFESTS",
            "R549_REFERENCE_FULL_REACHABILITY=NOT_PROVEN GC=DISABLED DELETE=NO")
    }
}
