package com.appforge.studio.build

/** Classify trusted, already parsed project metadata. File presence alone
 * cannot authorize execution, dependency installation or target selection. */
internal object R565ProjectClassification {
    data class Signals(val html:Boolean=false,val nodeManifest:Boolean=false,val expoDependency:Boolean=false,
        val androidPlugin:Boolean=false,val pythonMetadata:Boolean=false,val pythonAndroidTarget:Boolean=false,
        val cargoManifest:Boolean=false,val rustAndroidTarget:Boolean=false,val cmakeProject:Boolean=false,
        val windowsTarget:Boolean=false,val portableManifest:Boolean=false)
    internal fun candidates(s:Signals):Set<OfflineModuleId>{
        val result=linkedSetOf<OfflineModuleId>()
        if(s.html)result.add(OfflineModuleId.FAST_HTML)
        if(s.nodeManifest)result.add(OfflineModuleId.NODE_WEB)
        if(s.androidPlugin)result.add(OfflineModuleId.ANDROID_CORE)
        if(s.pythonMetadata && s.pythonAndroidTarget)result.add(OfflineModuleId.PYTHON_ANDROID)
        if(s.nodeManifest && s.expoDependency)result.add(OfflineModuleId.EXPO_REACT_NATIVE)
        if(s.cargoManifest)result.add(OfflineModuleId.RUST)
        if(s.cargoManifest && s.rustAndroidTarget)result.add(OfflineModuleId.RUST_ANDROID_NDK)
        if(s.cmakeProject && s.windowsTarget)result.add(OfflineModuleId.WINDOWS_NATIVE)
        if(s.portableManifest && s.windowsTarget)result.add(OfflineModuleId.WINDOWS_PORTABLE)
        return result
    }
}
