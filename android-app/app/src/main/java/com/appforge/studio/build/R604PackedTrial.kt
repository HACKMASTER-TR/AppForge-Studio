package com.appforge.studio.build

import android.content.Context
import java.io.File
import java.nio.file.Files
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Explicit, single-attempt offline proof; never an implicit production route. */
internal class R604PackedTrial:AbstractCoroutineContextElement(Key),AutoCloseable {
    companion object Key:CoroutineContext.Key<R604PackedTrial>
    private val owners=R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}.map{it.id}
    private var cache:File?=null
    private var outer:File?=null
    private var archive:File?=null
    private var casRoot:File?=null
    private var stageName:String?=null
    private var cas=emptyMap<String,Long>()
    private val restored=linkedMapOf<OfflineModuleId,Int>()

    internal fun prepare(app:Context,stage:R540MigrationStage,inputs:Map<String,String>,
        check:()->Unit,onStage:(String)->Unit,log:(String)->Unit){
        require(outer==null && archive==null && stageName==null)
        val home=stage.checkedHome(app)
        require(home.name==R603StorageRetirement.KEEP && R549MixedGeneration.read(home)==null)
        require(R540MigrationStage.existingStageIds(app)==listOf(home.name))
        stageName=home.name
        val c=RecoveryPathAnchor.checkedAndroidPath(app.cacheDir)
        cache=c
        // The existing scratch ownership and reboot recovery protocol applies.
        // Never leave an untracked durable payload behind after a trial.
        val work=Files.createTempDirectory(c.toPath(),"r539-project-").toFile()
        R549ScratchLifecycle.register(app,work);outer=work
        val packed=File(work,"r604-payload.zip")
        val toolCas=R549ToolProjection.directory(app)
        RecoveryPathAnchor.check(toolCas)
        casRoot=toolCas
        val referenced=linkedMapOf<String,Long>()
        for(id in owners){
            check()
            val source=stage.rootForEvidence(app,id)
            // All referenced objects were content-verified by completedInputs;
            // each reused object is also decoded and hashed at packing and use.
            R549ToolProjection.read(source)?.entries?.values?.forEach{e->
                val prior=referenced.put(e.digest,e.size)
                require(prior==null || prior==e.size){"R604_CAS_SIZE_CONFLICT"}
            }
        }
        cas=referenced.toMap()
        // Reserve conservatively: raw roots + largest disposable clone.
        require(c.usableSpace>24_000_000_000L){"R604_TRIAL_SPACE"}
        onStage("R604_PACK_CREATE")
        val stats=R604PackedPayload.create(packed,owners.map{it.name},{name->
            val id=OfflineModuleId.valueOf(name)
            val inventory=stage.stableInventory(app,id,check)
            require(inventory.digest==inputs.getValue("ROOT_"+name)){"R604_SOURCE_SEAL_CHANGED"}
            R604PackedPayload.Root(name,stage.rootForEvidence(app,id),inventory.digest,inventory.entries)
        },toolCas,cas,check){name->onStage("R604_PACK_"+name)}
        archive=packed
        log("R603_COMPLETION_RECORD=PASS")
        log("R604_PACK_READBACK=PASS")
        log("R604_RAW_LOGICAL_BYTES="+stats.rawBytes)
        log("R604_UNIQUE_PACK_LOGICAL_BYTES="+stats.uniqueBytes)
        log("R604_PACK_ZIP_BYTES="+stats.zipBytes)
        log("R604_PACK_OBJECTS="+stats.objectCount)
        log("R604_REUSED_CAS_OBJECTS="+stats.casCount+" LOGICAL_BYTES="+stats.casBytes)
        val history=R568ArtifactHistory.history(app.noBackupFilesDir).filterNot{R568ArtifactHistory.isWeb(it)}
        val historyBytes=history.sumOf{check();R568ArtifactHistory.resolve(app.noBackupFilesDir,it,check).length()}
        log("R604_TEST_EXPORT_HISTORY="+history.size+" FILE_BYTES="+historyBytes)
        log("R604_HISTORICAL_EXPORTS=PROTECTED")
        log("R604_STORAGE_SCOPE=PACKED_RAW_ROOTS_ONLY_PLUS_EXISTING_CAS_REFERENCES")
        log("R604_PERSISTENT_SAVINGS=NOT_MEASURED")
        log("R604_STORAGE_TARGET=NOT_VERIFIED")
    }
    internal fun materialize(stage:String,id:OfflineModuleId,dest:File,
        entries:Map<String,RuntimeGenerationStore.Entry>,seal:String,check:()->Unit){
        require(stage==stageName && id in owners)
        R604PackedPayload.restore(requireNotNull(archive),id.name,seal,entries,dest,requireNotNull(casRoot),cas,check)
        restored[id]=(restored[id]?:0)+1
    }
    internal fun finish(success:Boolean,log:(String)->Unit){
        if(success)require(restored.keys==owners.toSet() && (restored[OfflineModuleId.ANDROID_CORE]?:0)>=2){"R604_PACK_ROUTE_INCOMPLETE"}
        log("R604_PACKED_OWNER_ROUTES="+restored.size+"/"+owners.size)
        log("R604_PACKED_RESTORE_COUNT="+restored.values.sum())
        log("R604_PACKED_MATRIX="+(if(success)"PASS" else "FAIL"))
        close()
        log("R604_TRIAL_SCRATCH_REMOVED=YES")
        log("R604_RAW_ROOT_RETIREMENT=NOT_AUTHORIZED")
        log("R604_PRODUCTION_ACTIVATION=NO")
    }
    override fun close(){
        val work=outer?:return
        R549ScratchLifecycle.removeOwned(requireNotNull(cache),work)
        outer=null;archive=null
    }
}
