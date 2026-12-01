package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class R159NpmSeedTest {
    @Test fun pinnedBytesOnly() {
        val dir=Files.createTempDirectory("r159-seed").toFile()
        try {
            val data="exact fixture tarball bytes".toByteArray()
            val pin="sha512-"+Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-512").digest(data))
            val name=R159NpmSeed.key(pin)
            val file=File(dir,name).apply{writeBytes(data)}
            assertTrue(R159NpmSeed.valid(file,name))
            file.appendText("changed")
            assertFalse(R159NpmSeed.valid(file,name))
        }finally{dir.deleteRecursively()}
    }
    @Test fun knownPlatformAliasAcceptedForSeedWorkspace() {
        val dir=Files.createTempDirectory("r279-seed-alias").toFile().canonicalFile
        try {
            val real=File(dir,"user-zero").apply{check(mkdir())}
            val alias=File(dir,"legacy")
            Files.createSymbolicLink(alias.toPath(),real.toPath())
            val workspace=File(real,"cache/build").apply{check(mkdirs())}
            val seed=R159NpmSeed.seedDirectory(File(alias,"cache/build")) {
                RecoveryPathAnchor.knownPlatformAlias(it,alias,real)
            }
            assertEquals(File(workspace,"r159-npm-seed"),seed)
            assertTrue(seed.isDirectory)
        }finally{dir.deleteRecursively()}
    }
    @Test fun arbitrarySymlinkWorkspaceStillRejected() {
        val dir=Files.createTempDirectory("r279-seed-reject").toFile().canonicalFile
        try {
            val real=File(dir,"real").apply{check(mkdir())}
            val link=File(dir,"unexpected")
            Files.createSymbolicLink(link.toPath(),real.toPath())
            try {
                R159NpmSeed.seedDirectory(link)
                fail("Arbitrary symlink must remain rejected")
            } catch(expected:IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().contains("symlink"))
            }
            assertFalse(File(real,"r159-npm-seed").exists())
        }finally{dir.deleteRecursively()}
    }
    @Test fun unpinnedNameRejected() {
        val dir=Files.createTempDirectory("r159-invalid").toFile()
        try {
            val file=File(dir,"untrusted.tgz").apply{writeText("payload")}
            assertFalse(R159NpmSeed.valid(file,file.name))
        }finally{dir.deleteRecursively()}
    }
}
