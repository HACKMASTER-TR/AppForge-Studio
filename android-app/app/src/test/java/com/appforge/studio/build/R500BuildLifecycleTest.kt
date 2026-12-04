package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R500BuildLifecycleTest {
    @Test fun everyMotorKeepsFinalizationActiveUntilWorkerLeaves() {
        for(engine in listOf("android","node","python","expo","rust","rust-ndk","windows","html")) {
            for(result in listOf("success","failed","cancelled")) {
                assertEquals(engine,"Derleme sonlandırılıyor",R500BuildLifecycle.publicStatus(result,false))
                assertEquals(engine,result,R500BuildLifecycle.publicStatus(result,true))
            }
        }
    }
    @Test fun terminalResultCannotBeMaskedByReentry() {
        for(result in listOf("success","failed","cancelled")) {
            assertFalse(R500BuildLifecycle.allowReentry("same",result,false,"same"))
            assertEquals(result,R500BuildLifecycle.presentationStatus(result,true))
        }
        assertEquals("running",R500BuildLifecycle.presentationStatus("Hazırlanıyor",true))
    }
    @Test fun oldReferenceCannotReplaceNewActiveBuild() {
        assertFalse(R500BuildLifecycle.allowReentry("new","running",true,"old"))
        assertFalse(R500BuildLifecycle.allowReentry(null,"Hazırlanıyor",true,"old"))
        assertTrue(R500BuildLifecycle.allowReentry(null,"Hazır",false,"active"))
    }
    @Test fun workerThatReturnsWithoutCanonicalResultFails() {
        val state=DeviceBuildTerminalState()
        state.advance(99,"Son doğrulama")
        state.finishWorker(null)
        assertEquals("failed",state.status)
        assertFalse(state.artifactsVisible())
    }
    @Test fun cleanupFailureRevokesUnpublishedSuccess() {
        val state=DeviceBuildTerminalState()
        state.complete("APK hazır")
        state.finishWorker("Temizlik başarısız")
        assertEquals("failed",state.status)
        assertFalse(state.artifactsVisible())
    }
    @Test fun workerSuccessAndCancellationRemainTerminal() {
        val ok=DeviceBuildTerminalState()
        ok.complete("done");ok.finishWorker(null)
        assertEquals("success",ok.status)
        val cancelled=DeviceBuildTerminalState()
        cancelled.cancelBuild();cancelled.finishWorker("cleanup")
        assertEquals("cancelled",cancelled.status)
    }
}
