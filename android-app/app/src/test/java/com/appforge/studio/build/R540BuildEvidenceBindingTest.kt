package com.appforge.studio.build

import org.junit.Assert.assertTrue
import org.junit.Test

class R540BuildEvidenceBindingTest {
    private val stage="stage-00000000-0000-0000-0000-000000000001"
    private val inputs=R540BuildEvidenceBinding.keys.associateWith{"a".repeat(64)}
    private val projects=listOf("FAST_HTML","LINUX_RUNTIME","ANDROID_CORE","NODE_WEB","PYTHON_ANDROID",
        "EXPO_REACT_NATIVE","RUST","RUST_ANDROID_NDK","WINDOWS_PORTABLE","WINDOWS_NATIVE")
    private fun report():String=(listOf("APPFORGE_R540_CANDIDATE_EVIDENCE_V1","R540_STAGE="+stage)+
        projects.map{it+" PROJECT=PASS ARTIFACT=test BYTES=1 SHA256="+"b".repeat(64)}+
        listOf("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN","R540_BUILD_MATRIX=PASS")+
        R540BuildEvidenceBinding.lines(inputs)+listOf("R540_STABLE_CLOSURE=NOT_VERIFIED",
            "R540_ACTIVATION=NOT_AUTHORIZED","APPFORGE_R540_CANDIDATE_EVIDENCE_END")).joinToString("\n",postfix="\n")
    private fun rejects(value:String,expected:Map<String,String> = inputs) {
        assertTrue(runCatching{R540BuildEvidenceBinding.requireMatchingDiagnostic(value,stage,expected)}.isFailure)
    }
    @Test fun exactDiagnosticAccepted() {
        R540BuildEvidenceBinding.requireMatchingDiagnostic(report(),stage,inputs)
    }
    @Test fun engineContentIdentityIndependentOfStudioButNotEngineBytes(){
        val old=R553EngineContentIdentity.identities(inputs)
        val next=R553EngineContentIdentity.identities(inputs+("STUDIO_APK" to "c".repeat(64)))
        org.junit.Assert.assertEquals(10,old.size)
        org.junit.Assert.assertEquals(old,next)
        val changed=R553EngineContentIdentity.identities(inputs+("ROOT_RUST" to "d".repeat(64)))
        org.junit.Assert.assertEquals(setOf(OfflineModuleId.RUST),old.keys.filter{old[it]!=changed[it]}.toSet())
        val html=R553EngineContentIdentity.identities(inputs+("HTML_AAB" to "e".repeat(64)))
        org.junit.Assert.assertEquals(setOf(OfflineModuleId.FAST_HTML),old.keys.filter{old[it]!=html[it]}.toSet())
        val rows=R553EngineContentIdentity.lines(inputs).joinToString("\n",postfix="\n")
        val recorded=report().replace("R540_STABLE_CLOSURE=NOT_VERIFIED",rows+"R540_STABLE_CLOSURE=NOT_VERIFIED")
        R540BuildEvidenceBinding.requireMatchingDiagnostic(recorded,stage,inputs)
        rejects(recorded.replace("R553_ENGINE_CONTENT_RUST=","R553_ENGINE_CONTENT_UNKNOWN="))
        rejects(recorded.replace(rows,rows+rows))
    }
    @Test fun changedInputsRejected() {
        rejects(report(),inputs+("STUDIO_APK" to "c".repeat(64)))
        rejects(report(),inputs+("ROOT_RUST" to "c".repeat(64)))
        rejects(report(),inputs- "HTML_APK")
    }
    @Test fun duplicateOrMissingRowsRejected() {
        rejects(report().replace("R540_STAGE="+stage,"R540_STAGE="+stage+"\nR540_STAGE="+stage))
        rejects(report().replace("NODE_WEB PROJECT=PASS","NODE_WEB PROJECT=FAIL"))
        rejects(report().replace("NODE_WEB PROJECT=PASS","RUST PROJECT=PASS"))
        rejects(report().replace("R540_BUILD_MATRIX=PASS","R540_BUILD_MATRIX=PASS\nR540_BUILD_MATRIX=FAIL"))
        rejects(report().replace("R540_INPUT_STUDIO_APK=","UNKNOWN_INPUT="))
    }
    @Test fun noActivationClaimAccepted() {
        rejects(report().replace("R540_ACTIVATION=NOT_AUTHORIZED","R540_ACTIVATION=AUTHORIZED"))
        rejects(report().replace("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN","PHYSICAL_ARTIFACT_EXECUTION=PASS"))
        rejects(report().replace("R540_STABLE_CLOSURE=NOT_VERIFIED","R540_STABLE_CLOSURE=PASS"))
    }
}
