package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Retirement review, never a deletion credential. Preserve all selected,
 * rehearsal, donor, incomplete and unknown roots. A stored build report
 * explicitly does not prove physical acceptance. Quarantine metadata is
 * measured without following links or opening content. */
internal object R558RetirementReview {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val quarantine=Regex("r545-expo-quarantine-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    internal fun protectedReasons(stages:List<String>,keep:String,
        completed:Map<String,Boolean>,donors:Map<String,String>,
        selection:R540SelectionStore.State,rehearsal:R540SelectionStore.State):Map<String,Set<String>>{
        require(stages.distinct().size==stages.size && keep in stages &&
            completed.keys==stages.toSet() && donors.keys.all{it in stages})
        require(donors.all{(child,donor)->donor in stages && child!=donor && donor !in donors})
        val rows=stages.associateWith{linkedSetOf<String>()}
        rows.getValue(keep).add("REQUESTED_KEEP")
        for(ref in listOfNotNull(selection.current,selection.previous)){
            require(ref.stage in stages);rows.getValue(ref.stage).add("PRODUCTION_OR_ROLLBACK")
        }
        for(ref in listOfNotNull(rehearsal.current,rehearsal.previous)){
            require(ref.stage in stages);rows.getValue(ref.stage).add("REHEARSAL_OR_ROLLBACK")
        }
        for((_,donor) in donors)rows.getValue(donor).add("REFERENCED_DONOR")
        for((id,complete) in completed)if(!complete)rows.getValue(id).add("INCOMPLETE_OR_UNJOURNALED")
        return rows
    }
    private fun measure(root:File,check:()->Unit):R69StorageInventory.Report{
        RecoveryPathAnchor.check(root)
        require(Files.isDirectory(root.toPath(),nf))
        return R69StorageInventory.scan(root,canceled=check,hashDuplicates=false).also{
            require(it.hashedBytes==0L && it.duplicates.isEmpty())
        }
    }
    private fun quarantines(home:File):List<File>{
        RecoveryPathAnchor.check(home)
        return Files.newDirectoryStream(home.toPath()).use{stream->
            stream.filter{it.fileName.toString().startsWith("r545-expo-quarantine-")}.map{
                require(quarantine.matches(it.fileName.toString()) && Files.isDirectory(it,nf)){"R558_UNKNOWN_QUARANTINE"}
                it.toFile()
            }.sortedBy{it.name}
        }
    }
    internal fun run(context:Context,keep:String,check:()->Unit={},progress:(String)->Unit={}):String{
        require(BuildConfig.DEBUG)
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            R549ScratchLifecycle.requireNoDiagnosticScratch(app)
            val stages=R540MigrationStage.existingStageIds(app)
            require(keep in stages)
            val homes=stages.associateWith{R540MigrationStage.reopen(app,it).checkedHome(app)}
            val family=requireNotNull(homes.getValue(keep).parentFile)
            RuntimeMutationLock.acquire(family).use{
                val active=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                val journals=homes.mapValues{R549UpdateTransaction.read(it.value)}
                val routes=homes.mapValues{R549MixedGeneration.read(it.value)}
                for((id,route) in routes)if(route!=null){
                    val journal=requireNotNull(journals.getValue(id))
                    require(route.apk==journal.identity.apk && route.release==journal.identity.manifest &&
                        route.signature==journal.identity.signature && route.sequence==journal.identity.sequence)
                }
                val reasons=protectedReasons(stages,keep,
                    journals.mapValues{it.value?.completed==R548EngineSpec.installOrder},
                    routes.mapNotNull{(id,r)->r?.let{id to it.donor}}.toMap(),active,rehearsal)
                val quarantinePaths=homes.mapValues{quarantines(it.value)}
                val reports=linkedMapOf<String,R69StorageInventory.Report>()
                val quarantineReports=linkedMapOf<String,List<R69StorageInventory.Report>>()
                for((id,home) in homes){
                    check();progress(id)
                    reports[id]=measure(home,check)
                    quarantineReports[id]=quarantinePaths.getValue(id).map{measure(it,check)}
                }
                check()
                require(R540MigrationStage.existingStageIds(app)==stages &&
                    R540SelectionStore(family).read()==active && R540SelectionStore(family,rehearsal=true).read()==rehearsal)
                require(homes.all{(id,home)->R549UpdateTransaction.read(home)==journals[id] &&
                    R549MixedGeneration.read(home)==routes[id] && quarantines(home)==quarantinePaths[id]})
                R549ScratchLifecycle.requireNoDiagnosticScratch(app)
                val keepJournal=journals.getValue(keep)
                val reportPresent=R549ReferenceResolver.readReport(homes.getValue(keep))!=null
                val total=R553StorageOptimization.appSize(app)
                var reviewBytes=0L
                var quarantineBytes=0L
                val incomplete=reports.values.any{it.incomplete} || quarantineReports.values.flatten().any{it.incomplete}
                buildString{
                    appendLine("R558_RETIREMENT_REVIEW="+if(incomplete)"PARTIAL" else "COMPLETE")
                    appendLine("R558_KEEP_STAGE="+keep)
                    appendLine("R558_KEEP_JOURNAL_COMPLETE="+(keepJournal?.completed==R548EngineSpec.installOrder))
                    appendLine("R558_KEEP_STORED_BUILD_REPORT_PRESENT="+reportPresent)
                    appendLine("R558_KEEP_BUILD_PROOF=NOT_REVALIDATED")
                    appendLine("R558_PHYSICAL_ACCEPTANCE=NOT_VERIFIED")
                    for(id in stages){
                        val r=reports.getValue(id)
                        val q=quarantineReports.getValue(id)
                        val qb=q.sumOf{it.logicalBytes}
                        quarantineBytes=Math.addExact(quarantineBytes,qb)
                        val why=reasons.getValue(id)
                        if(why.isEmpty() && !r.incomplete)reviewBytes=Math.addExact(reviewBytes,r.logicalBytes)
                        appendLine("R558_STAGE="+id+" LOGICAL_BYTES="+r.logicalBytes+
                            " QUARANTINE_SUBSET_BYTES="+qb+" QUARANTINE_COUNT="+q.size+
                            " ALLOCATED_BLOCK_SUM="+(r.allocatedBlockSum?:-1L)+
                            " MEASUREMENT="+(if(r.incomplete)"PARTIAL" else "COMPLETE")+
                            " STATUS="+(if(why.isEmpty())"REVIEW_ONLY" else why.sorted().joinToString(",")))
                    }
                    appendLine("R558_REVIEW_ONLY_LOGICAL_BYTES="+reviewBytes)
                    appendLine("R558_QUARANTINE_LOGICAL_BYTES_SUBSET="+quarantineBytes)
                    appendLine("R558_ALLOCATED_SCOPE=MAY_OVERLAP_HARDLINKS_REFLINKS")
                    appendLine("R558_SHARED_ARCHIVES_AND_CAS=PROTECTED")
                    appendLine("R558_PHYSICAL_SAVINGS=NOT_MEASURED")
                    appendLine("R558_APP_TOTAL_BYTES="+(total?.total?:"UNKNOWN"))
                    appendLine("R558_TARGET_BYTES="+R553StorageOptimization.TARGET)
                    appendLine("R558_RETIREMENT_AUTHORIZED=NO")
                    appendLine("R558_GC_QUARANTINE_GATE=UNCHANGED")
                    appendLine("DELETE=NO")
                    appendLine("PRODUCTION_ACTIVATION=NO")
                }
            }
        }
    }
}
