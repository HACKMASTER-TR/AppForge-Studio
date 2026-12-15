package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R590NodeResumeTest {
    private val id="local-"+"a".repeat(20)
    @Test fun scopeChangesWithEitherOwnerOrSource(){
        val stage="stage-12345678-1234-1234-1234-123456789abc"
        val a="a".repeat(64);val b="b".repeat(64)
        val scope=R590NodeResume.scope(stage,a,a,a,a,a)
        assertNotEquals(scope,R590NodeResume.scope(stage,a,b,a,a,a))
        assertNotEquals(scope,R590NodeResume.scope(stage,a,a,a,b,a))
        assertNotEquals(scope,R590NodeResume.scope(stage,a,a,a,a,b))
        assertNotEquals(R590NodeResume.slot(scope,id),R590NodeResume.slot(scope,"local-"+"b".repeat(20)))
    }
    @Test fun exactHandoffCanBeRestoredAndWrongScopeMisses(){
        val outer=Files.createTempDirectory("r590").toFile().canonicalFile
        try{
            val home=File(outer,"home").apply{mkdir()}
            val scratch=File(outer,"scratch").apply{mkdir()}
            val site=File(outer,"site").apply{mkdir()}
            File(site,"index.html").writeText("<html>42</html>")
            val proof=R542WebHandoff.inventory(site)
            val scope="a".repeat(64)
            assertTrue(R590NodeResume.publish(home,scratch,site,proof,scope,id) {})
            assertNull(R590NodeResume.restore(home,"b".repeat(64),id,proof.digest(),File(outer,"miss")) {})
            assertEquals(proof,R590NodeResume.restore(home,scope,id,proof.digest(),File(outer,"restored")) {})
            assertThrows(IllegalArgumentException::class.java){
                R590NodeResume.restore(home,scope,id,"c".repeat(64),File(outer,"bad")) {}
            }
        }finally{outer.deleteRecursively()}
    }
}
