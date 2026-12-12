package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R549DonorProbeReceiptTest{
    private val stage="stage-00000000-0000-0000-0000-000000000001"
    private val identity=R549UpdateTransaction.Identity("a".repeat(64),"b".repeat(64),"c".repeat(64),1,
        listOf(R70SharedArchives.Pin("test.zip","d".repeat(64),100L)))
    private val old=R549UpdateTransaction.Record(stage,identity,R548EngineSpec.installOrder)
    private val plan=R549EngineInputPlan.Plan(identity.apk,identity.manifest,identity.signature,identity.sequence,
        R548EngineSpec.installOrder.map{R549EngineInputPlan.Row(it,R549EngineInputPlan.fingerprint(listOf(it.name)))})
    private val inputs=R540BuildEvidenceBinding.keys.associateWith{if(it=="STUDIO_APK")identity.apk else "e".repeat(64)}
    private val ledger=R549GenerationReferences.expected(old,plan,inputs)
    private val next=plan.copy(apk="f".repeat(64),sequence=2)
    private val resolved=R548EngineSpec.installOrder.map{
        R549ReferenceResolver.Row(it,if(it==OfflineModuleId.NODE_WEB)
            R549ReferenceResolver.Status.REFERENCE_MATCH_NEEDS_CURRENT_ACCEPTANCE else R549ReferenceResolver.Status.INSTALL_REQUIRED)
    }
    private val binding=R549DonorProbeReceipt.binding(old,ledger,"prior matrix",next,resolved)
    private val report=(binding.header+listOf("NODE_WEB PROJECT=PASS ORIGINAL_SEAL=PASS ARTIFACT=x",
        "R549_DONOR_PROBE=PASS","R549_DONOR_ORIGINALS_UNCHANGED=PASS","R540_BUILD_MATRIX=NOT_RUN",
        "PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN","R540_ACTIVATION=NOT_AUTHORIZED","ROOT_REUSE=NOT_AUTHORIZED","")).joinToString("\n")
    @Test fun exactReceiptIsDurableAndNeverTransfersToDifferentApk(){
        val outer=Files.createTempDirectory("r549-probe-receipt").toFile()
        try{
            val home=File(outer,"r540-migration-v1/"+stage).apply{mkdirs()}
            assertTrue(R549DonorProbeReceipt.review(home,binding).isEmpty())
            R549DonorProbeReceipt.record(home,binding,report)
            assertEquals(setOf(OfflineModuleId.NODE_WEB),R549DonorProbeReceipt.review(home,binding))
            val changed=R549DonorProbeReceipt.binding(old,ledger,"prior matrix",next.copy(apk="9".repeat(64)),resolved)
            assertTrue(R549DonorProbeReceipt.review(home,changed).isEmpty())
            assertTrue(R549DonorProbeReceipt.review(home,R549DonorProbeReceipt.binding(old,ledger,"changed report",next,resolved)).isEmpty())
            val file=home.listFiles()!!.single()
            file.writeText(report.replace("ROOT_REUSE=NOT_AUTHORIZED","ROOT_REUSE=AUTHORIZED"))
            assertTrue(runCatching{R549DonorProbeReceipt.review(home,binding)}.isFailure)
        }finally{outer.deleteRecursively()}
    }
    @Test fun strictHeaderAndOutcomeRejectTampering(){
        R549DonorProbeReceipt.validate(binding,report)
        for(bad in listOf(report.replace("CURRENT_SEQUENCE=2","CURRENT_SEQUENCE=3"),
            report.replace("PROJECT=PASS","PROJECT=FAIL"),
            report.replace("R549_DONOR_PROBE=PASS","CURRENT_SEQUENCE=2\nR549_DONOR_PROBE=PASS"),
            report.replace("R540_ACTIVATION=NOT_AUTHORIZED","R540_ACTIVATION=AUTHORIZED"))){
            assertTrue(runCatching{R549DonorProbeReceipt.validate(binding,bad)}.isFailure)
        }
    }
}
