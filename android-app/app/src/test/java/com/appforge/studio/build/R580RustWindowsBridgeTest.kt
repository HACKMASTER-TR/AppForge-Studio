package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class R580RustWindowsBridgeTest {
    @Test fun coffRequiresX64MachineAndObjectHeader(){
        val dir=Files.createTempDirectory("r580").toFile().canonicalFile
        try{
            val file=File(dir,"answer.obj")
            val header=ByteArray(60)
            header[0]=0x64;header[1]=0x86.toByte();header[2]=1
            file.writeBytes(header)
            assertTrue(R580RustWindowsBridge.validCoff(file))
            header[1]=0x01;file.writeBytes(header)
            assertFalse(R580RustWindowsBridge.validCoff(file))
        }finally{dir.deleteRecursively()}
    }
    @Test fun nativeArtifactsAreAnAtomicPair(){
        val base=setOf("R569-Web.apk","R569-Web.exe","index.html","answer.wasm")
        val rows=(base+setOf("R580-answer.obj","R580-Rust-Windows.exe")).associateWith{R571WebArchive.Row(42,"a".repeat(64))}
        assertEquals(rows,R571WebArchive.decode(R571WebArchive.encode(rows)))
        assertThrows(IllegalArgumentException::class.java){R571WebArchive.encode(rows-"R580-answer.obj")}
    }
}
