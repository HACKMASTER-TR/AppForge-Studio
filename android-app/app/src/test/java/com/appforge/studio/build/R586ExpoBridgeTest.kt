package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R586ExpoBridgeTest {
    @Test fun exactScratchAnchorAndArtifactGroup(){
        assertEquals("axc",R586ExpoBridge.replaceOnce("abc","b","x"))
        assertThrows(IllegalArgumentException::class.java){R586ExpoBridge.replaceOnce("abb","b","x")}
        val base=setOf("R569-Web.apk","R569-Web.exe","index.html","answer.wasm")
        val group=setOf("R586-Rust.so","R586-Expo.apk","R586-Expo.aab")
        val rows=(base+group).associateWith{R571WebArchive.Row(42,"a".repeat(64))}
        assertEquals(rows,R571WebArchive.decode(R571WebArchive.encode(rows)))
        assertThrows(IllegalArgumentException::class.java){R571WebArchive.encode(rows-"R586-Expo.aab")}
    }
}
