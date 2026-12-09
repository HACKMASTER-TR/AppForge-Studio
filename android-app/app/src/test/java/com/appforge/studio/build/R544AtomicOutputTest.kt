package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.io.File

class R544AtomicOutputTest {
    @Test fun failureBeforeMovePreservesOldAndSuccessReplaces(){
        val root=Files.createTempDirectory("r544-output").toFile()
        try{
            val target=File(root,"existing.exe");target.writeText("old")
            val part=R544AtomicOutput.createPart(target);part.writeText("new")
            assertTrue(runCatching{R544AtomicOutput.publish(part,target){error("injected")}}.isFailure)
            assertEquals("old",target.readText());assertEquals("new",part.readText())
            R544AtomicOutput.publish(part,target)
            assertEquals("new",target.readText());assertFalse(part.exists())
        }finally{root.deleteRecursively()}
    }
    @Test fun cancellationAtPublicationBoundaryPreservesExistingExe(){
        val root=Files.createTempDirectory("r544-cancel").toFile()
        try{
            val target=File(root,"existing.exe");target.writeText("existing")
            val part=R544AtomicOutput.createPart(target);part.writeText("candidate")
            val failure=runCatching{
                R544AtomicOutput.publish(part,target){throw java.util.concurrent.CancellationException("cancelled")}
            }.exceptionOrNull()
            assertTrue(failure is java.util.concurrent.CancellationException)
            assertEquals("existing",target.readText())
            assertEquals("candidate",part.readText())
        }finally{root.deleteRecursively()}
    }
    @Test fun concurrentPartsAreIndependent(){
        val root=Files.createTempDirectory("r544-output").toFile()
        try{
            val target=File(root,"same.exe")
            val a=R544AtomicOutput.createPart(target);val b=R544AtomicOutput.createPart(target)
            assertNotEquals(a,b);assertTrue(a.isFile&&b.isFile)
        }finally{root.deleteRecursively()}
    }
}
