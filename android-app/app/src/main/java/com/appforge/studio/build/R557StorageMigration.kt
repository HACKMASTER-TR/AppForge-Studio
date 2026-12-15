package com.appforge.studio.build

import android.content.Context

/** A single explicitly authorized preservation slot for a new storage-policy
 * candidate. Does not authorize removal, activation or old-root reuse. */
internal object R557StorageMigration {
    const val POLICY=R593StorageReceipt.POLICY
    private const val RESERVE=8L*1024*1024*1024
    internal fun requiredFreeBytes(appBytes:Long):Long{
        require(appBytes>0)
        return Math.addExact(Math.multiplyExact(appBytes,2L),RESERVE)
    }
    internal fun requireExtraSlot(stages:List<String>,completed:List<Boolean>,
        production:R540SelectionStore.State,rehearsal:R540SelectionStore.State,
        appBytes:Long,freeBytes:Long){
        require(stages.size==2 && stages.distinct().size==2 &&
            completed==listOf(true,true)){"R557_TWO_COMPLETE_STAGES_REQUIRED"}
        require(production.current==null && production.previous==null){"R557_PRODUCTION_SELECTION_PROTECTED"}
        require(listOfNotNull(rehearsal.current?.stage,rehearsal.previous?.stage).all{it in stages})
        require(freeBytes>=requiredFreeBytes(appBytes)){"R557_MIGRATION_SPACE"}
    }
    /** The normal second slot can also be explicitly used for a clean
     * storage-policy rebuild, after the exact historical donor pair is gone.
     * No mixed routing or new deletion/activation permission. */
    internal fun requireRetiredPairSlot(stages:List<String>,completed:List<Boolean>,
        production:R540SelectionStore.State,rehearsal:R540SelectionStore.State,
        retired:R576FinalRetirement.Progress,appBytes:Long,freeBytes:Long){
        require(stages==listOf(R564StorageAudit.STAGE) && completed==listOf(true)){"R578_RETAINED_BASELINE_REQUIRED"}
        require(retired.complete && retired.removed==2){"R578_RETIREMENT_NOT_COMPLETE"}
        require(production.current==null && production.previous==null &&
            rehearsal.current==null && rehearsal.previous==null){"R578_SELECTION_PROTECTED"}
        require(freeBytes>=requiredFreeBytes(appBytes)){"R557_MIGRATION_SPACE"}
    }
    internal fun requireExtraSlot(app:Context,stages:List<String>){
        require(R540MigrationStage.existingStageIds(app)==stages)
        val homes=stages.map{R540MigrationStage.reopen(app,it).checkedHome(app)}
        val family=requireNotNull(homes.firstOrNull()?.parentFile)
        val completed=homes.map{R549UpdateTransaction.read(it)?.completed==R548EngineSpec.installOrder}
        val size=requireNotNull(R553StorageOptimization.appSize(app)){"R557_STORAGE_STATS_UNAVAILABLE"}
        val production=R540SelectionStore(family).read()
        val rehearsal=R540SelectionStore(family,rehearsal=true).read()
        R574RetirementHolding.requireNoHold(family)
        if(stages==listOf(R564StorageAudit.STAGE)){
            val journal=java.io.File(family,R576FinalRetirement.PROGRESS)
            RecoveryPathAnchor.check(journal)
            require(java.nio.file.Files.isRegularFile(journal.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS) &&
                journal.length() in 1..2048){"R578_COMPLETED_RETIREMENT_REQUIRED"}
            val retired=R576FinalRetirement.journalDecode(journal.readText(Charsets.UTF_8))
            require(R576FinalRetirement.read(java.io.File(family,R576FinalRetirement.INTENT))==retired.intent){"R592_RETIREMENT_INTENT_MISMATCH"}
            requireRetiredPairSlot(stages,completed,production,rehearsal,retired,size.total,app.noBackupFilesDir.usableSpace)
        }else requireExtraSlot(stages,completed,production,rehearsal,size.total,app.noBackupFilesDir.usableSpace)
    }
}
