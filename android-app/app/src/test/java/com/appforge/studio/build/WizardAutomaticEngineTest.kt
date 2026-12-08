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
    @Test fun detectedNonHtmlEnginesRemainUnchanged(){
        for(engine in listOf("node-web","android-gradle","android-ndk","python-android","expo","react-native","windows-native","universal-cross-platform")){
            val draft=ProjectDraft(sourceBuildEngine=engine,sourceTechnology=engine,normalHtmlEngine=true)
            val resolved=WizardAutomaticEngine.resolve(draft)
            assertEquals(engine,resolved.sourceBuildEngine)
            assertFalse(resolved.normalHtmlEngine)
            assertEquals(draft.copy(normalHtmlEngine=false),resolved)
        }
    }
    @Test fun detectedExpoIsNeverOverridden(){
        val draft=ProjectDraft(sourceBuildEngine="expo",sourceTechnology="expo",normalHtmlEngine=true)
        val result=WizardAutomaticEngine.resolve(draft)
        assertEquals("expo",result.sourceBuildEngine)
        assertFalse(result.normalHtmlEngine)
    }
}
