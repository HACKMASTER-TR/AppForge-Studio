package com.appforge.studio.build

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class R515ExpoNpmRetryTest {
    private fun asset(name:String):String=listOf("src/main/assets/device-build","app/src/main/assets/device-build","android-app/app/src/main/assets/device-build").map{File(it,name)}.first{it.isFile}.readText()
    @Test fun retryUsesExactDisposableInputAndOfflineOnly() {
        val s=asset("r515-npm-retry.sh")
        assertTrue(s.contains("APPFORGE_DEVICE_OFFLINE"))
        assertTrue(s.contains("TAR_ENTRY_ERROR.*ENOENT"))
        assertTrue(s.contains("retry-source.tar"))
        assertTrue(s.contains("EINTEGRITY|ENOSPC|EACCES|ENOTCACHED"))
    }
    @Test fun repeatedWarningStillFailsClosed() {
        val s=asset("r515-npm-retry.sh")
        assertTrue(s.contains("R515_NPM_RETRY=FAIL"))
        assertTrue(s.contains("R380_NPM_INSTALL=FAIL ARCHIVE_EXTRACTION_WARNING"))
        assertTrue(s.contains("return 48"))
    }
    @Test fun allPriorIntegrityGatesRemainAfterRetry() {
        val s=asset("build-expo.sh")
        assertTrue(s.indexOf("retry-source.tar")<s.indexOf("r515_npm_install"))
        assertTrue(s.indexOf("r515_npm_install")<s.indexOf("verify_expo_export_module"))
        assertTrue(s.contains("R380_NPM_WORKSPACE_EXPORT_MODULE=PASS"))
        assertTrue(s.contains("R380_NPM_INSTALL=PASS"))
    }
}
