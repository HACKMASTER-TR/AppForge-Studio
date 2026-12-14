package com.appforge.studio.build

import com.appforge.studio.io.ProjectTechnologyDetector
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R570AdmissionTest {
    private val budget=R564Orchestration.Budget(8192,8192,0)
    @Test fun sharedMutableRootIsExclusiveAndFastCanUseOtherLane(){
        val gate=R570BuildAdmission.Gate()
        val heavy=requireNotNull(gate.tryAcquire(R570BuildAdmission.Request("a",false),budget))
        try{
            assertNull(gate.tryAcquire(R570BuildAdmission.Request("b",false),budget))
            requireNotNull(gate.tryAcquire(R570BuildAdmission.Request("c",true),budget)).use{
                assertNull(gate.tryAcquire(R570BuildAdmission.Request("d",true),budget))
            }
        }finally{heavy.close()}
        requireNotNull(gate.tryAcquire(R570BuildAdmission.Request("b",false),budget)).close()
    }
    @Test fun criticalAndUnknownTelemetryAndExclusiveWorkFailClosed(){
        val gate=R570BuildAdmission.Gate()
        val req=R570BuildAdmission.Request("a",false)
        assertNull(gate.tryAcquire(req,budget.copy(thermal=4)))
        assertNull(gate.tryAcquire(req,budget.copy(ramMiB=null)))
        requireNotNull(gate.tryAcquire(req.copy(exclusive=true),budget)).use{
            assertNull(gate.tryAcquire(R570BuildAdmission.Request("b",true),budget))
        }
    }
    @Test fun scannerSkipsDependencyTreesAndSymbolicLinks(){
        val root=Files.createTempDirectory("r570-detect").toFile().canonicalFile
        try{
            java.io.File(root,"index.html").writeText("<html/>")
            val deps=java.io.File(root,"node_modules").apply{mkdir()}
            java.io.File(deps,"package.json").writeText("{}")
            val target=java.io.File(root,"outside.py").apply{writeText("ignored by link")}
            Files.createSymbolicLink(java.io.File(root,"alias.py").toPath(),target.toPath())
            assertEquals(setOf("index.html","outside.py"),ProjectTechnologyDetector.scan(root).map{it.name}.toSet())
        }finally{root.deleteRecursively()}
    }
}
