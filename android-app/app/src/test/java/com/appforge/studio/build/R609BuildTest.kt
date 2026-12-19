package com.appforge.studio.build

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Paths

class R609BuildTest {
    @Test fun pressureAndFallback(){
        val rust=R606Backend.RUST4
        for(id in listOf(OfflineModuleId.NODE_WEB,OfflineModuleId.WINDOWS_NATIVE))
            assertEquals(R606Backend.JVM1,R609Build.select(id,true,rust))
        val expo=OfflineModuleId.EXPO_REACT_NATIVE
        assertEquals(R606Backend.JVM1,R609Build.select(expo,false,rust))
        assertEquals(R606Backend.RUST1,R609Build.select(expo,true,R606Backend.RUST1))
        assertEquals(rust,R609Build.select(expo,true,rust))
    }

    @Test fun isolatedCloneAndSingleUseHandoff(){
        val temp=Files.createTempDirectory("r609").toRealPath().toFile()
        try{
            val src=temp.resolve("source").apply{mkdir()}
            val dest=temp.resolve("scratch")
            val dir=src.resolve("d").apply{mkdir()}
            repeat(260){dir.resolve("file-$it").writeText("value-$it")}
            Files.createSymbolicLink(src.resolve("link").toPath(),Paths.get("d/file-0"))
            val entries=RuntimeGenerationStore(src).acceptanceInventory()
            runBlocking{R609Copy.materialize(src,dest,entries,{}, {})}
            val scratch=R609Scratch(R606Backend.JVM1)
            assertEquals(entries,scratch.inventory(dest) {})
            scratch.bind(dest,entries)
            assertTrue(runCatching{scratch.take(src)}.isFailure)
            assertEquals(entries,scratch.take(dest))
            assertTrue(runCatching{scratch.take(dest)}.isFailure)
            dest.resolve("d/file-0").writeText("changed")
            assertEquals("value-0",dir.resolve("file-0").readText())
            assertNotEquals(entries,scratch.inventory(dest) {})
        }finally{temp.deleteRecursively()}
    }

    @Test fun traversalAndCancellationStopBeforeCreation(){
        val temp=Files.createTempDirectory("r609-reject").toRealPath().toFile()
        try{
            val src=temp.resolve("source").apply{mkdir()}
            val dest=temp.resolve("scratch")
            val entries=RuntimeGenerationStore(src).acceptanceInventory()
            val malformed=entries+("../outside" to entries.getValue(""))
            assertTrue(runCatching{runBlocking{R609Copy.materialize(src,dest,malformed,{}, {})}}.isFailure)
            assertTrue(runCatching{runBlocking{R609Copy.materialize(src,dest,entries,{error("stop")},{})}}.isFailure)
            assertFalse(dest.exists())
            assertFalse(temp.resolve("outside").exists())
        }finally{temp.deleteRecursively()}
    }
}
