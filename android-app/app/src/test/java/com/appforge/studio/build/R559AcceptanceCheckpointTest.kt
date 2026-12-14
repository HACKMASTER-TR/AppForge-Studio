package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R559AcceptanceCheckpointTest {
    private fun report():String=buildString{
        val hash="a".repeat(64)
        for(spec in R548EngineSpec.all){
            append(spec.id.name+" PROJECT=PASS ARTIFACT="+spec.matrixOutputs.first()+" BYTES=1 SHA256="+hash)
            if("r539-output.aab" in spec.matrixOutputs)append(" AAB_BYTES=2 AAB_SHA256="+hash)
            appendLine()
            for(name in spec.integrationOutputs)appendLine("R541_INTEGRATION_ARTIFACT="+spec.id.name+"/"+name+" BYTES=3 SHA256="+hash)
        }
    }
    @Test fun exactArtifactSetAndDuplicateRejection(){
        val text=report()
        val proof=R559AcceptanceCheckpoint.artifactProof(text)
        assertEquals(R548EngineSpec.exportPaths,proof.keys)
        assertEquals(15,proof.size)
        assertEquals(2L,proof.getValue("PYTHON_ANDROID/r539-output.aab").first)
        assertTrue(runCatching{R559AcceptanceCheckpoint.artifactProof(text+text.lineSequence().first()+"\n")}.isFailure)
        assertTrue(runCatching{R559AcceptanceCheckpoint.artifactProof(text.replace("AAB_BYTES=2","AAB_BYTES=0"))}.isFailure)
    }
    @Test fun targetIsMeasuredNotEstimated(){
        assertEquals("MET",R559AcceptanceCheckpoint.targetStatus(6_000_000_000L,5_999_999_999L))
        assertEquals("NOT_MET",R559AcceptanceCheckpoint.targetStatus(30_000_000_000L,7_000_000_000L))
        assertEquals("INCONSISTENT_REMEASURE",R559AcceptanceCheckpoint.targetStatus(6_000_000_001L,6_000_000_000L))
        assertEquals("UNKNOWN",R559AcceptanceCheckpoint.targetStatus(null,5L))
    }
}
