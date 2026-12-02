package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class R410RustPathTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun knownSystemAliasResolvesToStrictSourcePath() {
        val base = temp.newFolder().canonicalFile
        val real = File(base,"real").apply { mkdir() }
        val alias = File(base,"alias")
        Files.createSymbolicLink(alias.toPath(),real.toPath())
        val project = File(real,"project").apply { mkdir() }
        val normalized = RecoveryPathAnchor.knownPlatformAlias(File(alias,"project"),alias,real)
        assertEquals(project,normalized)
        RecoveryPathAnchor.check(normalized)
    }

    @Test fun arbitraryNestedLinkRemainsRejected() {
        val base = temp.newFolder().canonicalFile
        val real = File(base,"real").apply { mkdir() }
        val alias = File(base,"alias")
        Files.createSymbolicLink(alias.toPath(),real.toPath())
        val outside = File(base,"outside").apply { mkdir() }
        Files.createSymbolicLink(File(real,"project").toPath(),outside.toPath())
        assertThrows(IllegalArgumentException::class.java) {
            RecoveryPathAnchor.knownPlatformAlias(File(alias,"project"),alias,real)
        }
    }
}
