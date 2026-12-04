package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R508Pyo3SeedTest {
    @Test fun lockedClosureHasTwentyUniquePins() {
        val pins=R508Pyo3Seed.pins
        assertEquals(20,pins.size)
        assertEquals(20,pins.map{it.sha}.distinct().size)
        assertTrue(pins.all{it.sha.matches(Regex("[a-f0-9]{64}")) &&
            it.url=="https://static.crates.io/crates/${it.name}/${it.name}-${it.version}.crate"})
        assertTrue(pins.any{it.name=="pyo3" && it.version=="0.23.5"})
    }
    @Test fun exactIdentityOnly() {
        val pin=R508Pyo3Seed.pins.first{it.name=="autocfg"}
        assertTrue(R508Pyo3Seed.contains(pin.name,pin.version,pin.sha))
        assertFalse(R508Pyo3Seed.contains(pin.name,"1.0.0",pin.sha))
        assertFalse(R508Pyo3Seed.contains(pin.name,pin.version,"0".repeat(64)))
    }
    @Test fun missingOrCorruptArchiveNeverReady() {
        val dir=Files.createTempDirectory("pyo3-module-seed").toFile().canonicalFile
        try {
            assertEquals(20,R508Pyo3Seed.missing(dir).size)
            File(dir,R508Pyo3Seed.pins.first().filename).writeText("corrupt")
            assertEquals(20,R508Pyo3Seed.missing(dir).size)
        } finally {dir.deleteRecursively()}
    }
}
