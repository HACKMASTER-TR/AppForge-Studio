package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R549DonorProbeTest{
    @Test fun selectsOnlyMatchingShellOwners(){
        val rows=R548EngineSpec.installOrder.map{
            R549ReferenceResolver.Row(it,if(it==OfflineModuleId.NODE_WEB || it==OfflineModuleId.LINUX_RUNTIME)
                R549ReferenceResolver.Status.REFERENCE_MATCH_NEEDS_CURRENT_ACCEPTANCE else R549ReferenceResolver.Status.INSTALL_REQUIRED)
        }
        assertEquals(setOf(OfflineModuleId.NODE_WEB),R549DonorProbe.targets(rows))
        assertTrue(runCatching{R549DonorProbe.targets(rows.reversed())}.isFailure)
    }
    @Test fun rejectsMissingDuplicateFailedOrUnsealedResults(){
        val targets=setOf(OfflineModuleId.NODE_WEB,OfflineModuleId.RUST)
        val a="NODE_WEB PROJECT=PASS ORIGINAL_SEAL=PASS ARTIFACT=x"
        val b="RUST PROJECT=PASS ORIGINAL_SEAL=PASS ARTIFACT=y"
        assertTrue(R549DonorProbe.passed(targets,a+"\n"+b))
        assertFalse(R549DonorProbe.passed(targets,a))
        assertFalse(R549DonorProbe.passed(targets,a+"\n"+b+"\n"+b))
        assertFalse(R549DonorProbe.passed(targets,a+"\nRUST PROJECT=FAIL"))
        assertFalse(R549DonorProbe.passed(targets,a+"\nRUST PROJECT=PASS ARTIFACT=y"))
    }
}
