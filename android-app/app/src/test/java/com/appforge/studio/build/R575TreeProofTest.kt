package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.io.File
import java.nio.file.attribute.FileTime

class R575TreeProofTest {
    @Test fun exactBytesAndSymlinksAndRelocation(){
        val parent=Files.createTempDirectory("r575-tree").toFile().canonicalFile
        try{
            val root=File(parent,"original").apply{mkdir()}
            val payload=File(root,"payload").apply{writeText("abc")}
            Files.createSymbolicLink(File(root,"link").toPath(),java.nio.file.Paths.get("/does/not/exist"))
            val before=R575TreeProof.scan(root)
            assertEquals(3,before.entries);assertEquals(3L,before.bytes)
            val relocated=File(parent,"relocated")
            Files.move(root.toPath(),relocated.toPath())
            assertEquals(before,R575TreeProof.scan(relocated))
            val file=File(relocated,payload.name)
            val time=Files.getLastModifiedTime(file.toPath())
            file.writeText("xyz");Files.setLastModifiedTime(file.toPath(),time)
            assertNotEquals(before.sha,R575TreeProof.scan(relocated).sha)
        }finally{parent.deleteRecursively()}
    }
    @Test fun cancellationAndRootSymlinkFailClosed(){
        val parent=Files.createTempDirectory("r575-stop").toFile().canonicalFile
        try{
            val root=File(parent,"root").apply{mkdir()}
            val link=File(parent,"link")
            Files.createSymbolicLink(link.toPath(),root.toPath())
            assertThrows(IllegalArgumentException::class.java){R575TreeProof.scan(link)}
            assertThrows(IllegalStateException::class.java){R575TreeProof.scan(root){error("cancel")}}
        }finally{parent.deleteRecursively()}
    }
}
