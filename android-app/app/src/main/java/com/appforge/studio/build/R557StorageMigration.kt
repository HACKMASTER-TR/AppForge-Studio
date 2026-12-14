package com.appforge.studio.build

import android.content.Context

/** A single explicitly authorized preservation slot for a new storage-policy
 * candidate. Does not authorize removal, activation or old-root reuse. */
internal object R557StorageMigration {
    const val POLICY="R556_SHARED_PAYLOAD_V1"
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
    internal fun requireExtraSlot(app:Context,stages:List<String>){
        require(R540MigrationStage.existingStageIds(app)==stages)
        val homes=stages.map{R540MigrationStage.reopen(app,it).checkedHome(app)}
        val family=requireNotNull(homes.firstOrNull()?.parentFile)
        val completed=homes.map{R549UpdateTransaction.read(it)?.completed==R548EngineSpec.installOrder}
        val size=requireNotNull(R553StorageOptimization.appSize(app)){"R557_STORAGE_STATS_UNAVAILABLE"}
        requireExtraSlot(stages,completed,R540SelectionStore(family).read(),
            R540SelectionStore(family,rehearsal=true).read(),size.total,
            app.noBackupFilesDir.usableSpace)
    }
}
