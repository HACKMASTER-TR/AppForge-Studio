package com.appforge.studio.build

/**
 * Read-only cross-release donor census. Guest roots are path-bound and never
 * copied, moved, relinked, executed or authorized by this inspection. A
 * current-policy READY check is necessary but not a cross-APK proof.
 * Bundled HTML and the independently pinned Windows host are shared inputs,
 * not donor guest roots. Caller holds the global mutation lease.
 */
internal object R549DonorAudit {
    enum class Status {
        SHARED_INPUT_VERIFIED, SHARED_INPUT_NOT_READY,
        NO_BASELINE, INPUT_CHANGED, DONOR_OWNER_INCOMPLETE,
        DONOR_NOT_READY, DONOR_READY_PATH_BOUND
    }
    data class Row(val owner:OfflineModuleId,val status:Status)
    internal fun inspect(record:R549UpdateTransaction.Record?,baseline:R549EngineInputPlan.Plan?,
        current:R549EngineInputPlan.Plan,check:()->Unit={},
        guestReady:(OfflineModuleId)->Boolean,sharedReady:(OfflineModuleId)->Boolean):List<Row>{
        if(baseline!=null){
            val identity=requireNotNull(record).identity
            require(baseline.apk==identity.apk && baseline.release==identity.manifest &&
                baseline.signature==identity.signature && baseline.sequence==identity.sequence){"R549_DONOR_PLAN_IDENTITY"}
        }
        val differences=R549EngineInputPlan.compare(baseline,current)
        return R548EngineSpec.all.map{spec->
            check()
            val owner=spec.id
            val status=when{
                spec.boundary!=R548EngineSpec.Boundary.SEALED_GUEST->
                    if(sharedReady(owner))Status.SHARED_INPUT_VERIFIED else Status.SHARED_INPUT_NOT_READY
                differences.getValue(owner)==R549EngineInputPlan.Difference.NO_BASELINE->Status.NO_BASELINE
                differences.getValue(owner)==R549EngineInputPlan.Difference.OBSERVED_INPUT_CHANGED->Status.INPUT_CHANGED
                record==null || owner !in record.completed->Status.DONOR_OWNER_INCOMPLETE
                guestReady(owner)->Status.DONOR_READY_PATH_BOUND
                else->Status.DONOR_NOT_READY
            }
            check()
            Row(owner,status)
        }
    }
}
