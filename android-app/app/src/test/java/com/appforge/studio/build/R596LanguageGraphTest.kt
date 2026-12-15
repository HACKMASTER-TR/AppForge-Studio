package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R596LanguageGraphTest {
    private val apk=setOf(DeviceArtifactKind.APK)
    @Test fun rustWasmPrecedesNodeAndAndroidAndWindowsIsLast(){
        val stages=R596LanguageGraph.topology("node-web",apk+DeviceArtifactKind.WINDOWS_EXE,false,
            setOf(R596LanguageGraph.Bridge.WASM))
        assertEquals(listOf("rust-wasm","node-web","android-package","windows-portable"),stages.map{it.id})
        assertEquals(setOf("rust-wasm"),stages[1].after)
        assertEquals(setOf("node-web"),stages[2].after)
        assertTrue("android-package" in stages.last().after)
    }
    @Test fun pyo3JniJsiAreDistinctConsumers(){
        for((route,bridge,owner) in listOf(
            Triple("python-android",R596LanguageGraph.Bridge.PYO3,OfflineModuleId.PYTHON_ANDROID),
            Triple("android-gradle",R596LanguageGraph.Bridge.JNI,OfflineModuleId.ANDROID_CORE),
            Triple("expo",R596LanguageGraph.Bridge.JSI,OfflineModuleId.EXPO_REACT_NATIVE))){
            val stages=R596LanguageGraph.topology(route,apk,false,setOf(bridge))
            assertEquals(OfflineModuleId.RUST_ANDROID_NDK,stages.first().owner)
            assertEquals(owner,stages.last().owner)
            assertEquals(setOf(stages.first().id),stages.last().after)
        }
    }
    @Test fun unsupportedBridgeNeverSilentlyFallsBack(){
        assertThrows(IllegalArgumentException::class.java){
            R596LanguageGraph.topology("python-android",apk,false,setOf(R596LanguageGraph.Bridge.JSI))
        }
        assertThrows(IllegalArgumentException::class.java){
            R596LanguageGraph.topology("webview-static",apk,true,setOf(R596LanguageGraph.Bridge.WASM))
        }
    }
}
