package com.appforge.studio.build

import java.nio.file.Files
import org.junit.Test
import org.junit.Assert.*

class R69StorageInventoryTest {
    @Test fun countsRealContentAndNeverFollowsLinks() {
        val root=Files.createTempDirectory("r69-scan").toFile()
        try {
            val node=root.resolve("no_backup/isolated-modules-v1/node_web/downloads").apply{mkdirs()}
            val rust=root.resolve("no_backup/isolated-modules-v1/rust/rootfs").apply{mkdirs()}
            val project=root.resolve("files/project").apply{mkdirs()}
            node.resolve("a").writeBytes(byteArrayOf(1,2,3))
            rust.resolve("b").writeBytes(byteArrayOf(1,2,3))
            rust.resolve("c").writeBytes(byteArrayOf(3,2,1))
            project.resolve("user").writeBytes(byteArrayOf(1,2,3))
            Files.createSymbolicLink(rust.resolve("link").toPath(),project.toPath())
            Files.createLink(rust.resolve("hardlink").toPath(),rust.resolve("b").toPath())
            val r=R69StorageInventory.scan(root,allocated={-1},minDuplicateBytes=1)
            assertEquals(15L,r.logicalBytes)
            assertEquals(5L,r.files)
            assertEquals(1L,r.links)
            assertEquals(1,r.duplicateGroups)
            assertEquals(3L,r.logicalExtraBytes)
            assertEquals(2,r.duplicates.single().copies)
            assertEquals(9L,r.hashedBytes)
            assertFalse(r.incomplete)
            assertNull(r.allocatedBlockSum)
            assertEquals(3L,r.byOwner.single{it.name=="NODE_WEB"}.bytes)
            assertEquals(9L,r.byOwner.single{it.name=="RUST"}.bytes)
            assertTrue(project.resolve("user").isFile)
        } finally {root.deleteRecursively()}
    }
    @Test fun r71EvidenceOnlyDisclosesReviewedToolPaths() {
        val root=Files.createTempDirectory("r71-scan").toFile()
        try {
            val a=root.resolve("no_backup/isolated-modules-v1/android_core/rootfs/opt/appforge-device/cache/gradle-9.3.1-bin.zip")
            val b=root.resolve("no_backup/isolated-modules-v1/expo_react_native/rootfs/opt/appforge-device/cache/gradle-9.3.1-bin.zip")
            val c=root.resolve("no_backup/isolated-modules-v1/rust/rootfs/workspace/private-project/secret.txt")
            for(f in listOf(a,b,c)){f.parentFile.mkdirs();f.writeText("same")}
            val r=R69StorageInventory.scan(root,allocated={0},minDuplicateBytes=1)
            val d=r.duplicates.single()
            assertEquals(3,d.copies)
            assertEquals(64,d.sha256.length)
            assertEquals(2,d.evidence.count{it.relativePath.endsWith("gradle-9.3.1-bin.zip")})
            assertEquals(1,d.evidence.count{it.relativePath=="[korumali yol]"})
            assertTrue(d.evidence.none{it.relativePath.contains("private-project")})
            assertTrue(d.evidence.none{it.relativePath.startsWith("/")})
            assertTrue(a.isFile && b.isFile && c.isFile)
        } finally {root.deleteRecursively()}
    }
    @Test fun candidateStagesAreCountedSeparatelyWithoutLegacyCleanupEvidence(){
        val root=Files.createTempDirectory("r549-inventory").toFile()
        try{
            val s1="stage-00000000-0000-0000-0000-000000000001"
            val s2="stage-00000000-0000-0000-0000-000000000002"
            fun file(stage:String)=root.resolve("no_backup/r540-migration-v1/$stage/isolated-modules-v1/android_core/rootfs/opt/appforge-device/cache/test.zip")
            for(f in listOf(file(s1),file(s2))){f.parentFile.mkdirs();f.writeText("same")}
            val report=R69StorageInventory.scan(root,allocated={0},minDuplicateBytes=1)
            assertEquals(8L,report.logicalBytes)
            assertEquals(2,report.byOwner.size)
            assertEquals(4L,report.byOwner.single{it.name.contains(s1)}.bytes)
            assertEquals(4L,report.byOwner.single{it.name.contains(s2)}.bytes)
            assertEquals(8L,report.byCategory.single().bytes)
            assertEquals(0,report.duplicateGroups)
            val parts=file(s1).relativeTo(root).invariantSeparatorsPath.split("/")
            assertEquals("[korumali yol]",R69StorageInventory.evidencePath(parts))
            assertEquals("CANDIDATE_PROTECTED",R69StorageInventory.evidenceNamespace(parts))
        }finally{root.deleteRecursively()}
    }
    @Test fun metadataOnlyScanCountsProtectedAndLegacyWithoutHashing(){
        val root=Files.createTempDirectory("r553-footprint").toFile()
        try{
            val stage="stage-00000000-0000-0000-0000-000000000001"
            val a=root.resolve("no_backup/module-downloads/a")
            val b=root.resolve("no_backup/module-downloads/b")
            val quarantine=root.resolve("no_backup/r540-migration-v1/$stage/r545-expo-quarantine-00000000-0000-0000-0000-000000000002/data")
            for(f in listOf(a,b,quarantine)){f.parentFile.mkdirs();f.writeText("same")}
            val r=R69StorageInventory.scan(root,allocated={0},minDuplicateBytes=1,maxHashBytes=0,
                maxCandidates=1,hashDuplicates=false)
            assertEquals(12L,r.logicalBytes)
            assertEquals(0L,r.hashedBytes)
            assertEquals(0,r.duplicateGroups)
            assertFalse(r.incomplete)
            assertEquals(4L,r.byOwner.single{it.name=="Aday Expo karantinası (korumalı)"}.bytes)
            assertTrue(listOf(a,b,quarantine).all{it.readText()=="same"})
        }finally{root.deleteRecursively()}
    }
    @Test fun boundedHashBudgetIsExplicitlyPartial() {
        val root=Files.createTempDirectory("r69-budget").toFile()
        try {
            val dir=root.resolve("no_backup/module-downloads").apply{mkdirs()}
            dir.resolve("a").writeText("same")
            dir.resolve("b").writeText("same")
            val r=R69StorageInventory.scan(root,allocated={0},minDuplicateBytes=1,maxHashBytes=4)
            assertTrue(r.incomplete)
            assertEquals(0,r.duplicateGroups)
            assertEquals(4L,r.hashedBytes)
            assertEquals(8L,r.logicalBytes)
        } finally {root.deleteRecursively()}
    }
}
