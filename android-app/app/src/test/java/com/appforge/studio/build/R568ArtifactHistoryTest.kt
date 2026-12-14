package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R568ArtifactHistoryTest {
    private val name="R541-stage-00000000-0000-0000-0000-000000000001-00000000-0000-0000-0000-000000000002.zip"
    @Test fun separateIdentitySameCanonicalArtifactPaths(){
        assertFalse(R568ArtifactHistory.isNew(name))
        assertTrue(R568ArtifactHistory.isNew("R567:"+name))
        assertEquals(name,R568ArtifactHistory.displayName("R567:"+name))
        assertEquals(R568ArtifactHistory.apkPaths(name),R568ArtifactHistory.apkPaths("R567:"+name))
    }
    @Test fun rejectsPathTraversalAndWrongNamespace(){
        for(key in listOf("../"+name,"R567:../"+name,"OTHER:"+name,"R567:R541-python-"+name.removePrefix("R541-"))){
            assertThrows(IllegalArgumentException::class.java){R568ArtifactHistory.displayName(key)}
        }
    }
}
