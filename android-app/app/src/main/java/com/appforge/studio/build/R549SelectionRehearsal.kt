package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** A real fsynced pointer switch and rollback, in a diagnostic namespace.
 * One continuous family lease protects the initial full proof, trial switch
 * and rollback. Only diagnostic pointer metadata is written; no guest runs.
 * Subsequent checks bind the report and journal, not a second root scan.
 * No persistent proof cache or production use.  */
internal object R549SelectionRehearsal {
    internal fun run(context:Context,stageId:String,userApproved:Boolean,
        check:()->Unit={},onStep:(String)->Unit={}):String{
        kotlin.check(BuildConfig.DEBUG && userApproved)
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            R549ScratchLifecycle.requireNoDiagnosticScratch(app)
            val stage=R540MigrationStage.reopen(app,stageId)
            val home=stage.checkedHome(app)
            val family=requireNotNull(home.parentFile)
            RuntimeMutationLock.acquire(family).use familyLease@{lease->
                check()
                stage.requireUnselected(app)
                val production=R540SelectionStore(family)
                val original=production.read()
                val trial=R540SelectionStore(family,rehearsal=true)
                onStep("VERIFY_FULL_DIAGNOSTIC")
                val journal=requireNotNull(R549UpdateTransaction.read(home)){"R549_SELECTION_JOURNAL_REQUIRED"}
                val route=R549MixedGeneration.read(home)
                val proof=stage.reviewBuildEvidence(app,check)
                val candidate=R540SelectionStore.Ref(stageId,proof)
                fun verifyLocked(ref:R540SelectionStore.Ref){
                    require(ref==candidate)
                    val report=File(home,"offline-build-evidence.txt")
                    RecoveryPathAnchor.check(report)
                    require(Files.isRegularFile(report.toPath(),LinkOption.NOFOLLOW_LINKS) &&
                        report.length() in 1..(2L*1024*1024))
                    require(R525Digest.FileHasher().sha(report,check)==proof){"R549_SELECTION_REPORT_CHANGED"}
                    require(R549UpdateTransaction.read(home)==journal &&
                        R549MixedGeneration.read(home)==route){"R549_SELECTION_PROOF_CHANGED"}
                    require(production.read()==original){"R549_PRODUCTION_SELECTION_CHANGED"}
                }
                verifyLocked(candidate)
                var state=trial.read()
                if(state.current!=null){
                    require(state.current==candidate && state.previous==null){"R549_REHEARSAL_RECOVERY_REQUIRED"}
                    onStep("RECOVER_TRIAL")
                    state=trial.rollbackRehearsal(state.revision,true,lease,{require(it==null);verifyLocked(candidate)})
                }
                require(state.current==null)
                if(state.previous==candidate){
                    verifyLocked(candidate)
                    return@familyLease "R549_SELECTION_REHEARSAL=PASS\nR549_REHEARSAL_REVIEW=EXISTING\nR549_STAGE="+stageId+
                        "\nR549_PROOF_SHA256="+proof+"\nR549_REHEARSAL_REVISION="+state.revision+
                        "\nR553_FULL_PROOF_SCANS=1\nR553_FAMILY_LEASE_CONTINUOUS=YES\nPRODUCTION_ACTIVATION=NO\n"
                }
                check()
                onStep("ATOMIC_TRIAL_SELECT")
                val selected=trial.selectRehearsal(candidate,state.revision,true,lease,::verifyLocked)
                require(selected.current==candidate && selected.previous==null)
                // No execution, restoration or root mutation occurs between
                // these pointer operations. Recheck only the bounded report,
                // route, journal and production pointer under the same lease.
                // This is not a second full root-integrity measurement.
                onStep("VERIFY_TRIAL_METADATA")
                check()
                verifyLocked(candidate)
                R549ScratchLifecycle.requireNoDiagnosticScratch(app)
                onStep("ATOMIC_TRIAL_ROLLBACK")
                val rolled=trial.rollbackRehearsal(selected.revision,true,lease,{require(it==null);verifyLocked(candidate)})
                require(rolled.current==null && rolled.previous==candidate && trial.read()==rolled)
                require(production.read()==original){"R549_PRODUCTION_SELECTION_CHANGED"}
                "R549_SELECTION_REHEARSAL=PASS\nR549_STAGE="+stageId+"\nR549_PROOF_SHA256="+proof+
                    "\nR549_TRIAL_SELECT=PASS\nR549_TRIAL_ROLLBACK=PASS\nR549_REHEARSAL_REVISION="+rolled.revision+
                    "\nR553_FULL_PROOF_SCANS=1\nR553_POST_SWITCH_CHECK=METADATA_ONLY\nR553_ROOT_RESCAN=NOT_RUN\nR553_FAMILY_LEASE_CONTINUOUS=YES\nPRODUCTION_ACTIVATION=NO\n"
            }
        }
    }
}
