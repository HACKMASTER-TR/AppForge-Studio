package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R583Pyo3IntegrationTest {
    @Test fun pairedArtifactsRequireBothAndPreserveOlderArchives(){
        val base=setOf("R569-Web.apk","R569-Web.exe","index.html","answer.wasm")
        val pair=setOf("R583-appforge-native.so","R583-PyO3.apk")
        val rows=(base+pair).associateWith{R571WebArchive.Row(42,"a".repeat(64))}
        assertEquals(rows,R571WebArchive.decode(R571WebArchive.encode(rows)))
        assertThrows(IllegalArgumentException::class.java){R571WebArchive.encode(rows-"R583-PyO3.apk")}
        assertEquals(4,R583Pyo3Integration.resultRows("a".repeat(64),42,"b".repeat(64),43).size)
        assertThrows(IllegalArgumentException::class.java){R583Pyo3Integration.resultRows("bad",42,"b".repeat(64),43)}
    }
}
