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

    @Test fun relocationProofOnlyNormalizesRootMtime(){
        val parent=Files.createTempDirectory("r602-relocation").toFile().canonicalFile
        try{
            val root=File(parent,"original").apply{mkdir()}
            val child=File(root,"nested").apply{mkdir()}
            val payload=File(child,"payload").apply{writeText("abc")}
            val legacy=R575TreeProof.scan(root)
            val stable=R575TreeProof.scanRelocatable(root)
            val hold=File(parent,"hold").apply{mkdir()}
            val moved=File(hold,"original")
            Files.move(root.toPath(),moved.toPath())
            Files.setLastModifiedTime(moved.toPath(),FileTime.fromMillis(123456000L))
            assertNotEquals(legacy,R575TreeProof.scan(moved))
            assertEquals(stable,R575TreeProof.scanRelocatable(moved))
            val nested=File(moved,child.name)
            val time=Files.getLastModifiedTime(nested.toPath())
            Files.setLastModifiedTime(nested.toPath(),FileTime.fromMillis(123456000L))
            assertNotEquals(stable,R575TreeProof.scanRelocatable(moved))
            Files.setLastModifiedTime(nested.toPath(),time)
            val file=File(nested,payload.name)
            val fileTime=Files.getLastModifiedTime(file.toPath())
            file.writeText("xyz");Files.setLastModifiedTime(file.toPath(),fileTime)
            assertNotEquals(stable,R575TreeProof.scanRelocatable(moved))
        }finally{parent.deleteRecursively()}
    }
    @Test fun legacyReceiptKeepsOriginalPlanAndDoesNotConvertItsSeal(){
        val ids=listOf(R573RetirementPlan.LEAF,R573RetirementPlan.DONOR)
        val p=R574RetirementHolding.Plan("a".repeat(64),"b".repeat(64),3,
            ids.associateWith{"c".repeat(64)},ids.associateWith{"d".repeat(64)})
        assertEquals(p,R574RetirementHolding.decode(R574RetirementHolding.encode(p)))
        val v3=p.copy(relocatable=true)
        assertEquals(v3,R574RetirementHolding.decode(R574RetirementHolding.encode(v3)))
        assertNotEquals(R574RetirementHolding.planHash(p),R574RetirementHolding.planHash(v3))
        val receipt=R574RetirementHolding.LegacyReceipt(p,
            p.treeSeals+(ids.first() to "e".repeat(64)),ids.associateWith{"f".repeat(64)})
        assertEquals(receipt,R574RetirementHolding.decodeLegacy(R574RetirementHolding.encodeLegacy(receipt)))
        assertThrows(IllegalArgumentException::class.java){
            R574RetirementHolding.encodeLegacy(receipt.copy(observed=p.treeSeals))
        }
    }
}
