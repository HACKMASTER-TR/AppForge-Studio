package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R549DonorAuditTest{
    private val identity=R549UpdateTransaction.Identity("a".repeat(64),"b".repeat(64),"c".repeat(64),1,
        listOf(R70SharedArchives.Pin("test.zip","d".repeat(64),100L)))
    private val plan=R549EngineInputPlan.Plan(identity.apk,identity.manifest,identity.signature,identity.sequence,
        R548EngineSpec.installOrder.map{R549EngineInputPlan.Row(it,R549EngineInputPlan.fingerprint(listOf(it.name)))})
    private val updated=plan.copy(apk="e".repeat(64),sequence=2)
    private fun record(count:Int)=R549UpdateTransaction.Record("stage-00000000-0000-0000-0000-000000000001",
        identity,R548EngineSpec.installOrder.take(count))
    @Test fun absentDonorChecksOnlyIndependentSharedInputs(){
        val shared=mutableListOf<OfflineModuleId>()
        val result=R549DonorAudit.inspect(null,null,updated,guestReady={error("unexpected guest probe")},
            sharedReady={shared.add(it);true})
        assertEquals(listOf(OfflineModuleId.FAST_HTML,OfflineModuleId.WINDOWS_PORTABLE),shared)
        assertEquals(8,result.count{it.status==R549DonorAudit.Status.NO_BASELINE})
        assertEquals(2,result.count{it.status==R549DonorAudit.Status.SHARED_INPUT_VERIFIED})
    }
    @Test fun onlyCompletedMatchingOwnersAreProbedAndStayPathBound(){
        val changed=updated.copy(rows=updated.rows.map{
            if(it.owner==OfflineModuleId.NODE_WEB)it.copy(digest="f".repeat(64)) else it
        })
        val probes=mutableListOf<OfflineModuleId>()
        val rows=R549DonorAudit.inspect(record(4),plan,changed,
            guestReady={probes.add(it);it==OfflineModuleId.LINUX_RUNTIME},sharedReady={false}).associate{it.owner to it.status}
        assertEquals(listOf(OfflineModuleId.LINUX_RUNTIME,OfflineModuleId.ANDROID_CORE),probes)
        assertEquals(R549DonorAudit.Status.DONOR_READY_PATH_BOUND,rows[OfflineModuleId.LINUX_RUNTIME])
        assertEquals(R549DonorAudit.Status.DONOR_NOT_READY,rows[OfflineModuleId.ANDROID_CORE])
        assertEquals(R549DonorAudit.Status.INPUT_CHANGED,rows[OfflineModuleId.NODE_WEB])
        assertEquals(R549DonorAudit.Status.DONOR_OWNER_INCOMPLETE,rows[OfflineModuleId.PYTHON_ANDROID])
        assertEquals(R549DonorAudit.Status.SHARED_INPUT_NOT_READY,rows[OfflineModuleId.FAST_HTML])
    }
    @Test fun identityMismatchAndCancellationDoNotProbeGuests(){
        assertTrue(runCatching{R549DonorAudit.inspect(record(10),plan.copy(apk="f".repeat(64)),updated,
            guestReady={error("unexpected")},sharedReady={error("unexpected")})}.exceptionOrNull()?.message=="R549_DONOR_PLAN_IDENTITY")
        val failure=runCatching{R549DonorAudit.inspect(record(10),plan,updated,check={error("STOP")},
            guestReady={error("unexpected")},sharedReady={error("unexpected")})}.exceptionOrNull()
        assertEquals("STOP",failure?.message)
    }
}
