package com.appforge.studio.build

import com.appforge.studio.io.ProjectTechnologyDetector
import com.appforge.studio.model.ProjectDraft
import com.appforge.studio.model.SourceMode
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Read-only execution topology for existing adapter contracts. A stage
 * indicates a required operation, not a permission to execute its compiler.
 * Actual execution and readiness continue to use existing verified adapters. */
internal object R596LanguageGraph {
    enum class Bridge(val owner:OfflineModuleId,val artifact:String){
        WASM(OfflineModuleId.RUST,"wasm"),
        JNI(OfflineModuleId.RUST_ANDROID_NDK,"android-so"),
        PYO3(OfflineModuleId.RUST_ANDROID_NDK,"python-so"),
        JSI(OfflineModuleId.RUST_ANDROID_NDK,"jsi-so"),
        WINDOWS(OfflineModuleId.RUST,"windows-pe")
    }
    data class Stage(val id:String,val owner:OfflineModuleId,val after:Set<String>,val output:String)
    data class Graph(val languages:List<String>,val stages:List<Stage>,val blockers:List<String>){
        fun lines():List<String> = listOf("R596_LANGUAGES_OBSERVED="+languages.joinToString(","),
            "R596_GRAPH="+(if(blockers.isEmpty())"PLANNED" else "UNRESOLVED"),
            "R596_EXECUTION_AUTHORITY=EXISTING_ADAPTERS",
            "R596_PARALLEL_DISPATCH=NOT_ENABLED")+
            stages.map{"R596_TASK="+it.id+" OWNER="+it.owner.name+" AFTER="+it.after.sorted().joinToString(",")+" OUTPUT="+it.output}+
            blockers.map{"R596_GRAPH_BLOCKER="+it}
    }
    private val extensions=mapOf("html" to "HTML","htm" to "HTML","css" to "CSS",
        "js" to "JavaScript","jsx" to "JavaScript","mjs" to "JavaScript","cjs" to "JavaScript",
        "ts" to "TypeScript","tsx" to "TypeScript","py" to "Python","rs" to "Rust",
        "kt" to "Kotlin","java" to "Java","c" to "C","cpp" to "C++","cc" to "C++","cxx" to "C++")
    private fun binding(engine:String):Bridge?=when(engine){
        "node-web","webview-static"->Bridge.WASM
        "android-gradle","android-ndk"->Bridge.JNI
        "python-android"->Bridge.PYO3
        "expo","react-native"->Bridge.JSI
        "windows-native"->Bridge.WINDOWS
        else->null
    }
    internal fun topology(route:String,outputs:Set<DeviceArtifactKind>,fast:Boolean,bridges:Set<Bridge>):List<Stage>{
        require(outputs.isNotEmpty())
        val android=outputs.any{it==DeviceArtifactKind.APK || it==DeviceArtifactKind.AAB}
        val portable=DeviceArtifactKind.WINDOWS_EXE in outputs
        val native=DeviceArtifactKind.WINDOWS_NATIVE_EXE in outputs
        require(!native || outputs.size==1)
        val stages=mutableListOf<Stage>()
        fun add(id:String,owner:OfflineModuleId,after:Set<String>,output:String){
            require(id !in stages.map{it.id} && after.all{dep->stages.any{it.id==dep}})
            stages.add(Stage(id,owner,after,output))
        }
        fun rust(b:Bridge):Set<String> = if(b in bridges)setOf("rust-"+b.name.lowercase()) else emptySet()
        val allowed=if(route=="universal-cross-platform")setOf(Bridge.JNI,Bridge.WASM)
            else setOfNotNull(binding(route))
        require(allowed.containsAll(bridges)){"R596_BRIDGE_ROUTE_MISMATCH"}
        for(b in bridges.sortedBy{it.name})add("rust-"+b.name.lowercase(),b.owner,emptySet(),b.artifact)
        if(native){
            require(route=="windows-native")
            // Existing Rust Windows adapter produces the PE; do not claim a
            // C++ linker stage for a Rust-only project.
            add("windows-native",OfflineModuleId.WINDOWS_NATIVE,rust(Bridge.WINDOWS),"exe")
        }else if(fast){
            require(route=="webview-static" && android && !portable && bridges.isEmpty())
            add("fast-html",OfflineModuleId.FAST_HTML,emptySet(),"android-package")
        }else{
            val web=if(route=="node-web"){
                add("node-web",OfflineModuleId.NODE_WEB,rust(Bridge.WASM),"web-site")
                setOf("node-web")
            }else if(route=="webview-static")rust(Bridge.WASM) else emptySet()
            if(android){
                val (owner,deps)=when(route){
                    "node-web","webview-static"->OfflineModuleId.ANDROID_CORE to web
                    "android-gradle","android-ndk","universal-cross-platform"->OfflineModuleId.ANDROID_CORE to rust(Bridge.JNI)
                    "python-android"->OfflineModuleId.PYTHON_ANDROID to rust(Bridge.PYO3)
                    "expo","react-native"->OfflineModuleId.EXPO_REACT_NATIVE to rust(Bridge.JSI)
                    else->error("R596_ANDROID_ROUTE_UNSUPPORTED")
                }
                add("android-package",owner,deps,"android-package")
            }
            if(portable){
                require(route in setOf("node-web","webview-static","universal-cross-platform"))
                // Preserve Windows-last execution convention even when
                // Android and Windows outputs have independent inputs.
                val deps=web+rust(Bridge.WASM)+(if(android)setOf("android-package") else emptySet())
                add("windows-portable",OfflineModuleId.WINDOWS_PORTABLE,deps,"exe")
            }
        }
        require(stages.isNotEmpty())
        return stages
    }
    internal fun inspect(draft:ProjectDraft,route:String,outputs:Set<DeviceArtifactKind>,fast:Boolean):Graph{
        val blockers=mutableListOf<String>()
        val langs=sortedSetOf<String>()
        val bridges=linkedSetOf<Bridge>()
        val root=draft.importedFolder?.let(::File)
        if(draft.sourceMode==SourceMode.LOCAL && root!=null){
            try{
                val safe=RecoveryPathAnchor.checkedAndroidPath(root)
                for(file in ProjectTechnologyDetector.scan(safe)){
                    extensions[file.extension.lowercase()]?.let{langs.add(it)}
                }
                val rustProjects=RustProjectPolicy.preparationProjects(draft)
                    .map{it.second}.filter{RustProjectPolicy.sourceRoot(it)!=null}
                for(project in rustProjects){
                    val b=binding(if(route=="universal-cross-platform")project.sourceBuildEngine else route)
                    if(b==null){blockers.add("RUST_BINDING_UNSUPPORTED");continue}
                    bridges.add(b)
                    val marker=when(b){
                        Bridge.WASM->null
                        Bridge.JNI->"appforge-rust-android.json"
                        Bridge.PYO3->"appforge-rust-python.json"
                        Bridge.JSI->"appforge-rust-jsi.json"
                        Bridge.WINDOWS->"appforge-rust-windows.json"
                    }
                    if(marker!=null){
                        val file=File(requireNotNull(project.importedFolder),marker)
                        if(!Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS))
                            blockers.add("RUST_"+b.name+"_BINDING_REQUIRED")
                    }
                }
                if("Rust" in langs && bridges.isEmpty())
                    blockers.add("RUST_SOURCE_WITHOUT_DECLARED_TARGET")
            }catch(e:Exception){
                if(e is java.util.concurrent.CancellationException)throw e
                blockers.add("SOURCE_GRAPH_SCAN_UNAVAILABLE")
            }
        }
        val stages=try{topology(route,outputs,fast,bridges)}catch(e:Exception){
            if(e is java.util.concurrent.CancellationException)throw e
            blockers.add("ROUTE_GRAPH_UNSUPPORTED");emptyList()
        }
        return Graph(langs.toList(),stages,blockers.distinct())
    }
}
