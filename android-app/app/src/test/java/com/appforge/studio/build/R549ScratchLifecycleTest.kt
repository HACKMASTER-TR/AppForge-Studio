package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R549ScratchLifecycleTest{
    @Test fun oldBootOnlyAndUnknownPreserved(){
        val cache=Files.createTempDirectory("r549-scratch").toFile()
        try{
            val owned=Files.createTempDirectory(cache.toPath(),"r78b-native-").toFile()
            R549ScratchLifecycle.register(cache,owned,10)
            File(owned,"payload").writeText("large")
            val unknown=Files.createTempDirectory(cache.toPath(),"r539-project-").toFile()
            val user=File(cache,"project").apply{writeText("preserve")}
            val link=File(owned,"link")
            Files.createSymbolicLink(link.toPath(),user.toPath())
            assertEquals(R549ScratchLifecycle.Report(0,1,1),R549ScratchLifecycle.recover(cache,10))
            assertEquals(R549ScratchLifecycle.Report(0,1,1),R549ScratchLifecycle.recover(cache,-1))
            assertEquals(R549ScratchLifecycle.Report(1,0,1),R549ScratchLifecycle.recover(cache,11))
            assertFalse(owned.exists());assertTrue(unknown.isDirectory)
            assertEquals("preserve",user.readText())
        }finally{cache.deleteRecursively()}
    }
    @Test fun unknownBootNeverAuthorizesRecoveryButOwnerCanClean(){
        val cache=Files.createTempDirectory("r549-scratch-unknown").toFile()
        try{
            val owned=Files.createTempDirectory(cache.toPath(),"r539-project-").toFile()
            R549ScratchLifecycle.register(cache,owned,-1)
            assertEquals(1,R549ScratchLifecycle.recover(cache,100).pending)
            R549ScratchLifecycle.removeOwned(cache,owned)
            assertFalse(owned.exists())
        }finally{cache.deleteRecursively()}
    }
}
