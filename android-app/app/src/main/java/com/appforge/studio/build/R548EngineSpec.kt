package com.appforge.studio.build

/**
 * Fixed R540 candidate contract. Legacy project selection remains owned by
 * OfflineModules. Dependencies are logical prerequisites, NOT permission to
 * share writable roots or an installed toolchain.
 */
internal object R548EngineSpec {
    enum class Boundary { BUNDLED, SEALED_GUEST, VERIFIED_WINDOWS_HOST }
    data class Spec(val id:OfflineModuleId,val boundary:Boundary,
        val matrixShell:Boolean,val matrixOutputs:List<String>,
        val integrationOutputs:List<String> = emptyList()){
        val dependencies:Set<OfflineModuleId> get()=OfflineModules.spec(id).dependencies
    }
    private val apk=listOf("r88-output.apk","r539-output.aab")
    val all=listOf(
        Spec(OfflineModuleId.FAST_HTML,Boundary.BUNDLED,false,listOf("html-output.apk")),
        Spec(OfflineModuleId.LINUX_RUNTIME,Boundary.SEALED_GUEST,false,listOf("linux-runtime.txt")),
        Spec(OfflineModuleId.NODE_WEB,Boundary.SEALED_GUEST,true,listOf("r88-output.html"),listOf("r541-node-android.apk")),
        Spec(OfflineModuleId.ANDROID_CORE,Boundary.SEALED_GUEST,true,apk),
        Spec(OfflineModuleId.PYTHON_ANDROID,Boundary.SEALED_GUEST,true,apk),
        Spec(OfflineModuleId.EXPO_REACT_NATIVE,Boundary.SEALED_GUEST,true,apk),
        Spec(OfflineModuleId.RUST,Boundary.SEALED_GUEST,true,listOf("r88-output.wasm")),
        Spec(OfflineModuleId.RUST_ANDROID_NDK,Boundary.SEALED_GUEST,true,listOf("r88-output.so"),listOf("r541-rust-jni.apk")),
        Spec(OfflineModuleId.WINDOWS_PORTABLE,Boundary.VERIFIED_WINDOWS_HOST,false,listOf("windows-portable.exe")),
        Spec(OfflineModuleId.WINDOWS_NATIVE,Boundary.SEALED_GUEST,true,listOf("r88-output.exe"))
    )
    private val byId=all.associateBy{it.id}
    val installOrder:List<OfflineModuleId> = all.map{it.id}.also{order->
        require(order.size==OfflineModuleId.entries.size && order.toSet()==OfflineModuleId.entries.toSet())
        val visited=linkedSetOf<OfflineModuleId>()
        for(id in order){
            require(visited.containsAll(get(id).dependencies)){"R548_ENGINE_ORDER:"+id.name}
            visited.add(id)
        }
    }
    val exportPaths:Set<String> = all.flatMap{spec->
        (spec.matrixOutputs+spec.integrationOutputs).map{spec.id.name+"/"+it}
    }.also{require(it.size==15 && it.distinct().size==it.size)}.toSet()
    fun get(id:OfflineModuleId):Spec=requireNotNull(byId[id])
}
