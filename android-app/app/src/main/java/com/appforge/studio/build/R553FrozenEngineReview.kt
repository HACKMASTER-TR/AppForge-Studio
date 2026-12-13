package com.appforge.studio.build

import android.content.Context

/** Read-only planning boundary between the Studio release and observed
 * engine inputs. A matching fingerprint does not prove runtime closure,
 * root immutability, physical acceptance or current APK compatibility. */
internal object R553FrozenEngineReview {
    internal enum class Decision { RETAIN_CANDIDATE, REVIEW_CHANGED_INPUT, NO_BASELINE, INCOMPLETE_OWNER }
    internal data class Row(val owner:OfflineModuleId,val decision:Decision)
    internal fun compare(record:R549UpdateTransaction.Record?,old:R549EngineInputPlan.Plan?,
        current:R549EngineInputPlan.Plan):List<Row>{
        if(old!=null){
            val i=requireNotNull(record).identity
            require(old.apk==i.apk && old.release==i.manifest && old.signature==i.signature && old.sequence==i.sequence)
        }
        val differences=R549EngineInputPlan.compare(old,current)
        return R548EngineSpec.installOrder.map{owner->
            Row(owner,when(differences.getValue(owner)){
                R549EngineInputPlan.Difference.NO_BASELINE->Decision.NO_BASELINE
                R549EngineInputPlan.Difference.OBSERVED_INPUT_CHANGED->Decision.REVIEW_CHANGED_INPUT
                R549EngineInputPlan.Difference.OBSERVED_INPUT_MATCH_REVALIDATE->
                    if(record!=null && owner in record.completed)Decision.RETAIN_CANDIDATE else Decision.INCOMPLETE_OWNER
            })
        }
    }
    internal fun run(context:Context,stageId:String,check:()->Unit={}):String{
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            val home=R540MigrationStage.reopen(app,stageId).checkedHome(app)
            val family=requireNotNull(home.parentFile)
            RuntimeMutationLock.acquire(family).use{
                check()
                val journal=R549UpdateTransaction.read(home)
                val old=journal?.let{R549EngineInputPlan.read(home,it.identity)}
                val identity=R549UpdateTransaction.identity(app,check)
                val current=R549EngineInputPlan.capture(app,identity,check)
                val rows=compare(journal,old,current)
                val originalReport=R549ReferenceResolver.readReport(home)
                // Partial historical evidence cannot yield a full engine set.
                val historical=if(journal!=null && originalReport!=null)
                    runCatching{R553EngineContentIdentity.historical(originalReport,journal)}.getOrNull()
                    else null
                check()
                require(R549ReferenceResolver.readReport(home)==originalReport)
                require(R549UpdateTransaction.read(home)==journal)
                if(journal!=null)require(R549EngineInputPlan.read(home,journal.identity)==old)
                buildString{
                    appendLine("R553_FROZEN_ENGINE_REVIEW=COMPLETE")
                    appendLine("R553_STAGE="+stageId)
                    appendLine("R553_STUDIO_APK_CHANGED="+(old?.let{if(it.apk==current.apk)"NO" else "YES"}?:"UNKNOWN"))
                    for(row in rows)appendLine("R553_ENGINE_"+row.owner.name+"="+row.decision.name)
                    appendLine("R553_RETAIN_CANDIDATES="+rows.count{it.decision==Decision.RETAIN_CANDIDATE})
                    appendLine("R553_REVIEW_CHANGED_INPUTS="+rows.count{it.decision==Decision.REVIEW_CHANGED_INPUT})
                    appendLine("R553_HISTORICAL_CONTENT_IDENTITY="+(if(historical==null)"NOT_ESTABLISHED" else "DIAGNOSTIC_REPORT_ONLY"))
                    if(historical!=null)R553EngineContentIdentity.lines(historical).forEach{appendLine(it)}
                    appendLine("R553_SCOPE=OBSERVED_INSTALLER_INPUTS_ONLY")
                    appendLine("R553_ROOT_HASH_SCAN=NOT_RUN")
                    appendLine("R553_PHYSICAL_ACCEPTANCE=NOT_ESTABLISHED")
                    appendLine("R553_RUNTIME_REUSE_AUTHORIZATION=NO")
                    appendLine("R553_REINSTALL=NOT_RUN")
                    appendLine("PRODUCTION_ACTIVATION=NO")
                }
            }
        }
    }
}
