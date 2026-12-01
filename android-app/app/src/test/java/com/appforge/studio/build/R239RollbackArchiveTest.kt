package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R239RollbackArchiveTest {
    private fun fixture(parent:File):Pair<File,Map<String,RuntimeGenerationStore.Entry>> {
        val root=File(parent,".v3-previous-12345678-1234-1234-1234-123456789abc").apply{mkdir()}
        val dir=File(root,"usr").apply{mkdir()}
        File(dir,"tool").writeBytes(ByteArray(512*1024){(it%23).toByte()})
        File(dir,"tool").setExecutable(true)
        File(dir,"small").writeText("metadata")
        Files.createSymbolicLink(File(dir,"link").toPath(),java.nio.file.Paths.get("tool"))
        return root to RuntimeGenerationStore(root).acceptanceInventory()
    }
    @Test fun independentArchiveRoundTrip(){
        val parent=Files.createTempDirectory("r239").toFile()
        try{
            val(root,before)=fixture(parent);val store=RuntimeGenerationStore(root);val seal=store.treeDigest(before)
            assertTrue(R239RollbackArchive.pack(root,seal).saved>0)
            assertFalse(File(root,"usr/tool").exists());assertTrue(R239RollbackArchive.packed(root))
            assertEquals(before,R239RollbackArchive.verifiedInventory(root,seal))
            assertEquals(512L*1024,R239RollbackArchive.hydrate(root,seal))
            assertEquals(before,store.acceptanceInventory());assertFalse(R239RollbackArchive.packed(root))
        }finally{parent.deleteRecursively()}
    }
    @Test fun interruptedPackAndHydrationResume(){
        val parent=Files.createTempDirectory("r239-resume").toFile()
        try{
            val(root,before)=fixture(parent);val store=RuntimeGenerationStore(root);val seal=store.treeDigest(before)
            assertThrows(IllegalStateException::class.java){R239RollbackArchive.pack(root,seal,fault={if(it=="published")error("stop")})}
            assertEquals(before,store.acceptanceInventory())
            assertTrue(R239RollbackArchive.pack(root,seal).removed>0)
            assertThrows(IllegalStateException::class.java){R239RollbackArchive.hydrate(root,seal,fault={error("stop")})}
            assertTrue(R239RollbackArchive.packed(root))
            R239RollbackArchive.hydrate(root,seal)
            assertEquals(before,store.acceptanceInventory())
        }finally{parent.deleteRecursively()}
    }
    @Test fun foreignFileBlocksRestore(){
        val parent=Files.createTempDirectory("r239-drift").toFile()
        try{
            val(root,before)=fixture(parent);val seal=RuntimeGenerationStore(root).treeDigest(before)
            R239RollbackArchive.pack(root,seal)
            File(root,"foreign").writeText("preserve")
            assertThrows(IllegalArgumentException::class.java){R239RollbackArchive.hydrate(root,seal)}
            assertEquals("preserve",File(root,"foreign").readText());assertTrue(R239RollbackArchive.packed(root))
        }finally{parent.deleteRecursively()}
    }
}
