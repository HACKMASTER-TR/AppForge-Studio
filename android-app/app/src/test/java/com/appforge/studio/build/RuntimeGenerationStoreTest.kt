package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class RuntimeGenerationStoreTest {
    @Test fun candidateVerifiedInventoryReusedWithoutSharingOrSkippingRechecks() = kotlinx.coroutines.runBlocking {
        val base=Files.createTempDirectory("r548-clone-inventory").toFile().canonicalFile
        try{
            val owner=File(base,"owner").apply{mkdir()}
            val active=File(owner,"rootfs").apply{mkdir()}
            // Even an empty Termux central store must exist: the production
            // validator rejects absent stores and foreign backing links.
            val central=File(active,".l2s").apply{check(mkdir())}
            val source=File(active,"source.txt").apply{writeText("original")}
            val scratch=File(base,"scratch").apply{mkdir()}
            val store=RuntimeGenerationStore(active)
            val expected=store.treeDigest(store.acceptanceInventory())
            var scans=0
            val times=mutableListOf<String>()
            val result=store.withDiagnosticClone(scratch,candidateInventory={
                scans++
                val entries=store.acceptanceInventory()
                assertEquals(expected,store.treeDigest(entries))
                R540PathStableGeneration.VerifiedInventory(expected,entries)
            },timing={times.add(it)}){clone->
                val copy=File(clone,"source.txt")
                assertFalse(Files.isSameFile(source.toPath(),copy.toPath()))
                copy.writeText("disposable")
                assertEquals("original",source.readText())
                "done"
            }
            assertEquals("done",result)
            assertEquals(3,scans)
            assertTrue(times.contains("R548_CLONE_SOURCE_INVENTORY_REUSED=YES"))
            assertTrue(times.any{it.startsWith("R548_CLONE_FINAL_SEAL_MS=")})
            assertEquals("original",source.readText())
            // Negative fixture must remain rejected, not bypass validation.
            assertTrue(central.delete())
            val missingStoreDigest=store.treeDigest(store.acceptanceInventory())
            var invoked=false
            val error=runCatching {
                store.withDiagnosticClone(scratch,candidateInventory={
                    val entries=store.acceptanceInventory()
                    assertEquals(missingStoreDigest,store.treeDigest(entries))
                    R540PathStableGeneration.VerifiedInventory(missingStoreDigest,entries)
                }){invoked=true}
            }.exceptionOrNull()
            assertTrue("Expected missing-store IOException, got "+error,error is java.io.IOException)
            assertFalse(invoked)
            assertEquals("original",source.readText())
            assertTrue(scratch.listFiles().orEmpty().isEmpty())
        }finally{base.deleteRecursively()}
    }

    @Test fun stagingDoesNotTouchActiveAndCommitCanRollBackWholeOwnedEnvironment() {
        val base=Files.createTempDirectory("generation").toFile()
        try {
            val active=File(base,"rootfs").apply{mkdir()};File(active,"shared.txt").writeText("old")
            val external=File(base,"project.txt").apply{writeText("user source")}
            val store=RuntimeGenerationStore(active)
            store.prepare(OfflineModuleId.NODE_WEB).use {tx->
                File(tx.root,"shared.txt").writeText("new");File(tx.root,"node.txt").writeText("node")
                assertEquals("old",File(active,"shared.txt").readText())
                tx.commit(verify={assertTrue(File(it,"node.txt").isFile)})
            }
            assertEquals("new",File(active,"shared.txt").readText());assertTrue(store.rollbackAvailable(OfflineModuleId.NODE_WEB))
            store.rollback(OfflineModuleId.NODE_WEB)
            assertEquals("old",File(active,"shared.txt").readText());assertFalse(File(active,"node.txt").exists());assertEquals("user source",external.readText())
        }finally{base.deleteRecursively()}
    }
    @Test fun failuresAtBothRenameBoundariesRestorePriorGeneration() {
        for(point in listOf("before-switch","old-moved","new-moved")) {
            val base=Files.createTempDirectory("generation-fault").toFile()
            try {
                val active=File(base,"rootfs").apply{mkdir()};File(active,"valid").writeText("old")
                val store=RuntimeGenerationStore(active)
                assertThrows(IllegalStateException::class.java){store.prepare(OfflineModuleId.ANDROID_CORE).use{tx->File(tx.root,"valid").writeText("new");tx.commit(verify={},fault={if(it==point)error("injected")})}}
                assertEquals("old",File(active,"valid").readText())
            }finally{base.deleteRecursively()}
        }
    }
    @Test fun cancellationDiskAndSymlinksCannotDamageUserFiles() {
        val base=Files.createTempDirectory("generation-safe").toFile()
        try {
            val active=File(base,"rootfs").apply{mkdir()};File(active,"valid").writeText("old")
            val external=File(base,"private-project").apply{writeText("preserve")}
            Files.createSymbolicLink(File(active,"external-link").toPath(),external.toPath())
            val store=RuntimeGenerationStore(active)
            assertThrows(IllegalArgumentException::class.java){store.prepare(OfflineModuleId.PYTHON_ANDROID,availableBytes={0})}
            assertThrows(java.util.concurrent.CancellationException::class.java){store.prepare(OfflineModuleId.PYTHON_ANDROID,canceled={throw java.util.concurrent.CancellationException()})}
            store.prepare(OfflineModuleId.PYTHON_ANDROID).use{assertTrue(Files.isSymbolicLink(File(it.root,"external-link").toPath()))}
            assertEquals("preserve",external.readText());assertEquals("old",File(active,"valid").readText())
        }finally{base.deleteRecursively()}
    }
    @Test fun tamperedOldSnapshotCannotBecomeActive() {
        val base=Files.createTempDirectory("generation-tamper").toFile()
        try {
            val active=File(base,"rootfs").apply{mkdir()};File(active,"valid").writeText("old");val store=RuntimeGenerationStore(active)
            store.prepare(OfflineModuleId.WINDOWS_NATIVE).use{it.commit(verify={})}
            val old=base.listFiles()!!.single{it.name.startsWith(".v3-previous-")};File(old,"valid").writeText("tampered")
            assertThrows(IllegalArgumentException::class.java){store.rollback(OfflineModuleId.WINDOWS_NATIVE)}
            assertEquals("old",File(active,"valid").readText())
        }finally{base.deleteRecursively()}
    }
    @Test fun rollbackRejectsPermissionTamperingEvenWhenBytesMatch() {
        val base=Files.createTempDirectory("generation-mode").toFile()
        try {
            val active=File(base,"rootfs").apply{mkdir()};File(active,"valid").writeText("old");val store=RuntimeGenerationStore(active)
            store.prepare(OfflineModuleId.ANDROID_CORE).use{it.commit(verify={})}
            val old=base.listFiles()!!.single{it.name.startsWith(".v3-previous-")}
            val target=File(old,"valid").toPath();val mode=Files.getPosixFilePermissions(target).toMutableSet()
            if(!mode.remove(java.nio.file.attribute.PosixFilePermission.GROUP_WRITE))mode.add(java.nio.file.attribute.PosixFilePermission.GROUP_WRITE)
            Files.setPosixFilePermissions(target,mode)
            assertThrows(IllegalArgumentException::class.java){store.rollback(OfflineModuleId.ANDROID_CORE)}
            assertEquals("old",File(active,"valid").readText())
        }finally{base.deleteRecursively()}
    }

    @Test fun generationRecordCannotCreateDirectoriesThroughForeignSymlink() {
        val base=Files.createTempDirectory("generation-foreign").toFile()
        try {
            val active=File(base,"rootfs").apply{mkdir()};val external=File(base,"user-project").apply{mkdir()}
            Files.createSymbolicLink(File(active,"opt").toPath(),external.toPath())
            val store=RuntimeGenerationStore(active)
            assertThrows(IllegalArgumentException::class.java){store.prepare(OfflineModuleId.ANDROID_CORE).use{it.commit(verify={})}}
            assertTrue(external.listFiles()!!.isEmpty());assertTrue(active.isDirectory)
        }finally{base.deleteRecursively()}
    }

}
