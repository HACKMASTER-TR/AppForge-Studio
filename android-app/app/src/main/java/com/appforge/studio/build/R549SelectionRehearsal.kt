package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig

/** A real fsynced pointer switch and rollback, in a diagnostic namespace.
 * No production pointer, root, dispatch or APK changes. An interrupted trial
 * can be restored to legacy diagnostic selection on the next explicit run. */
internal object R549SelectionRehearsal {
    internal fun run(context:Context,stageId:String,userApproved:Boolean,onStep:(String)->Unit={}):String{
        check(BuildConfig.DEBUG && userApproved)
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            val stage=R540MigrationStage.reopen(app,stageId)
            val home=stage.checkedHome(app)
            stage.requireUnselected(app)
            val family=requireNotNull(home.parentFile)
            val production=R540SelectionStore(family)
            val original=production.read()
            val trial=R540SelectionStore(family,rehearsal=true)
            onStep("VERIFY_FULL_DIAGNOSTIC")
            // Require the current APK, complete preparation journal, full
            // build matrix, integration result and exact original root seals.
            requireNotNull(R549UpdateTransaction.read(home)){"R549_SELECTION_JOURNAL_REQUIRED"}
            val proof=stage.reviewBuildEvidence(app)
            val candidate=R540SelectionStore.Ref(stageId,proof)
            fun verify(ref:R540SelectionStore.Ref){
                require(ref==candidate)
                require(stage.reviewBuildEvidence(app)==ref.proofSha256){"R549_SELECTION_PROOF_CHANGED"}
                require(production.read()==original){"R549_PRODUCTION_SELECTION_CHANGED"}
            }
            var state=trial.read()
            if(state.current!=null){
                // Never switch another incomplete trial to an unverified root.
                require(state.current==candidate && state.previous==null){"R549_REHEARSAL_RECOVERY_REQUIRED"}
                onStep("RECOVER_TRIAL")
                state=trial.rollback(state.revision,true,{require(it==null)})
            }
            require(state.current==null)
            if(state.previous==candidate){
                // A prior completed rehearsal can be reviewed without making
                // an artificial duplicate selection or replacing the pointer.
                verify(candidate)
                require(production.read()==original)
                return@use "R549_SELECTION_REHEARSAL=PASS\nR549_REHEARSAL_REVIEW=EXISTING\nR549_STAGE="+stageId+
                    "\nR549_PROOF_SHA256="+proof+"\nR549_REHEARSAL_REVISION="+state.revision+
                    "\nPRODUCTION_ACTIVATION=NO\n"
            }
            onStep("ATOMIC_TRIAL_SELECT")
            val selected=trial.select(candidate,state.revision,true,::verify)
            require(selected.current==candidate && selected.previous==null)
            onStep("ATOMIC_TRIAL_ROLLBACK")
            val rolled=trial.rollback(selected.revision,true,{require(it==null);verify(candidate)})
            require(rolled.current==null && rolled.previous==candidate && trial.read()==rolled)
            require(production.read()==original){"R549_PRODUCTION_SELECTION_CHANGED"}
            "R549_SELECTION_REHEARSAL=PASS\nR549_STAGE="+stageId+"\nR549_PROOF_SHA256="+proof+
                "\nR549_TRIAL_SELECT=PASS\nR549_TRIAL_ROLLBACK=PASS\nR549_REHEARSAL_REVISION="+rolled.revision+
                "\nPRODUCTION_ACTIVATION=NO\n"
        }
    }
}
