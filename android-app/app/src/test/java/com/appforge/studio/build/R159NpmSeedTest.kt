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
    @Test fun unpinnedNameRejected() {
        val dir=Files.createTempDirectory("r159-invalid").toFile()
        try {
            val file=File(dir,"untrusted.tgz").apply{writeText("payload")}
            assertFalse(R159NpmSeed.valid(file,file.name))
        }finally{dir.deleteRecursively()}
    }
}
