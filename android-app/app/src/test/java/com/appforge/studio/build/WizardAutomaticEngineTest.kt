package com.appforge.studio.build

import com.appforge.studio.model.ProjectDraft
import com.appforge.studio.model.SigningMode
import com.appforge.studio.model.SourceMode
import org.junit.Assert.*
import org.junit.Test

class WizardAutomaticEngineTest {
    private fun web()=ProjectDraft(sourceMode=SourceMode.URL,webUrl="https://example.com",sourceBuildEngine="webview-static")
    @Test fun simpleWebUsesFastAutomatically(){
        val result=WizardAutomaticEngine.resolve(web().copy(normalHtmlEngine=true))
        assertFalse(result.normalHtmlEngine)
        assertTrue(FastHtmlApkPolicy.isCandidate(result))
    }
    @Test fun customApkSigningSelectsNormal(){
        val draft=web().copy(signingMode=SigningMode.CUSTOM)
        assertTrue(WizardAutomaticEngine.feature(web(),"customSigning").selectable)
        assertTrue(WizardAutomaticEngine.resolve(draft).normalHtmlEngine)
    }
    @Test fun incompatibleBillingIsNotSilentlyRemoved(){
        val draft=web().copy(signingMode=SigningMode.CUSTOM,billingEnabled=true,remoteBridgeAllowed=true)
        val result=WizardAutomaticEngine.resolve(draft)
        assertFalse(result.normalHtmlEngine)
        assertTrue(result.billingEnabled)
        assertTrue(FeatureSupportMatrix.conflicts(result).isNotEmpty())
    }
    @Test fun detectedExpoIsNeverOverridden(){
        val draft=ProjectDraft(sourceBuildEngine="expo",sourceTechnology="expo",normalHtmlEngine=true)
        val result=WizardAutomaticEngine.resolve(draft)
        assertEquals("expo",result.sourceBuildEngine)
        assertFalse(result.normalHtmlEngine)
    }
}
