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
}
