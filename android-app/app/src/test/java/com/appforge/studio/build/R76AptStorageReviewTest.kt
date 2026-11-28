package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R76AptStorageReviewTest {
    @Test fun onlyKnownRegularHashNamedPackagesCount() {
        val dir=Files.createTempDirectory("r76-debs").toFile()
        try {
            val raw=File(dir,"fixture").apply{writeText("package")}
            val sha=VerifiedModuleDownload.sha(raw)
            val file=File(dir,sha+".deb");assertTrue(raw.renameTo(file))
            File(dir,"a".repeat(64)+".deb").writeText("bad")
            File(dir,sha+".deb.part").writeText("partial")
            val link=File(dir,"b".repeat(64)+".deb")
            Files.createSymbolicLink(link.toPath(),file.toPath())
            val (copies,rejected)=R76AptStorageReview.inspectDirectory(dir,"DEB")
            assertEquals(1,copies.size);assertEquals(2,rejected);assertEquals(sha,copies.single().sha)
            assertTrue(file.isFile && Files.isSymbolicLink(link.toPath()))
        } finally {dir.deleteRecursively()}
    }
    @Test fun distinctInodesAndCategoriesAreRequiredForExcess() {
        fun copy(kind:String,inode:String?)=R76AptStorageReview.ObjectCopy(kind,"a".repeat(64),10,inode)
        val r=R76AptStorageReview.summarize(listOf(copy("DEB","1"),copy("DEB","1"),copy("DEB","2"),copy("DEB",null),copy("INDEX","3")))
        assertEquals(3,r.files);assertEquals(30L,r.bytes);assertEquals(20L,r.uniqueBytes);assertEquals(10L,r.excess);assertEquals(1,r.unknown)
    }
    @Test fun indexInventoryDoesNotCountArbitraryOrLockFiles() {
        val dir=Files.createTempDirectory("r76-index").toFile()
        try {
            val prefix="snapshot.ubuntu.com_ubuntu_"+AptModuleLocks.SNAPSHOT+"_dists_noble_"
            File(dir,prefix+"InRelease").writeText("fixture")
            File(dir,prefix+"main_binary-arm64_Packages").writeText("fixture")
            File(dir,"lock").writeText("fixture")
            File(dir,prefix+"main_binary-arm64_Packages.part").writeText("fixture")
            val (copies,rejected)=R76AptStorageReview.inspectDirectory(dir,"INDEX")
            assertEquals(2,copies.size);assertEquals(0,rejected)
            assertEquals(7,R76AptStorageReview.owners.size)
        } finally {dir.deleteRecursively()}
    }
    @Test fun emptySignedPackageIndexIsCountedButEmptyDebIsRejected() {
        val dir=Files.createTempDirectory("r76b-empty").toFile()
        try {
            val prefix="snapshot.ubuntu.com_ubuntu_"+AptModuleLocks.SNAPSHOT+"_dists_noble_"
            File(dir,prefix+"restricted_binary-arm64_Packages").writeBytes(byteArrayOf())
            val emptySha=VerifiedModuleDownload.sha(File(dir,prefix+"restricted_binary-arm64_Packages"))
            File(dir,emptySha+".deb").writeBytes(byteArrayOf())
            val (indices,ir)=R76AptStorageReview.inspectDirectory(dir,"INDEX")
            val (debs,dr)=R76AptStorageReview.inspectDirectory(dir,"DEB")
            assertEquals(1,indices.size);assertEquals(0L,indices.single().bytes)
            assertEquals(0,ir);assertTrue(debs.isEmpty());assertEquals(1,dr)
        } finally {dir.deleteRecursively()}
    }
    @Test fun incompleteRootsDoNotContributeToTotals() {
        val c=R76AptStorageReview.ObjectCopy("INDEX","a".repeat(64),10,"1")
        val root=R76AptStorageReview.Root(OfflineModuleId.ANDROID_CORE,true,true,true,listOf(c),1,"INCOMPLETE_INDEX_19_REJECTED_1")
        assertEquals(0L,R76AptStorageReview.Report(listOf(root)).totals("INDEX").bytes)
        assertEquals(10L,R76AptStorageReview.Report(listOf(root.copy(status="COMPLETE",rejected=0))).totals("INDEX").bytes)
    }
}
