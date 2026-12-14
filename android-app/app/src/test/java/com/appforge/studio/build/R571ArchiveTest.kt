package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R571ArchiveTest {
    @Test fun strictFourArtifactManifest(){
        val rows=setOf("R569-Web.apk","R569-Web.exe","index.html","answer.wasm").associateWith{R571WebArchive.Row(42,"a".repeat(64))}
        val text=R571WebArchive.encode(rows)
        assertEquals(rows,R571WebArchive.decode(text))
        assertThrows(IllegalArgumentException::class.java){R571WebArchive.decode(text.replace("answer.wasm","../answer.wasm"))}
        assertThrows(IllegalArgumentException::class.java){R571WebArchive.encode(rows-"answer.wasm")}
    }
    @Test fun webZipNeverEntersLegacyApkExtraction(){
        val name="R571-web-00000000-0000-0000-0000-000000000001.zip"
        assertTrue(R568ArtifactHistory.isWeb(name))
        assertEquals(name,R568ArtifactHistory.displayName(name))
        assertTrue(R568ArtifactHistory.apkPaths(name).isEmpty())
    }
}
