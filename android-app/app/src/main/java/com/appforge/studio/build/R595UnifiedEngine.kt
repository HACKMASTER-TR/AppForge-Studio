package com.appforge.studio.build

import com.appforge.studio.model.ProjectDraft
import com.appforge.studio.model.SourceMode
import com.appforge.studio.io.ProjectTechnologyDetector
import java.io.File

/** Single logical control plane over existing verified providers.
 * Detection is read-only and never authorizes toolchain readiness,
 * dependency acquisition, source execution or candidate activation. */
internal object R595UnifiedEngine {
    const val NAME="AppForge Unified Engine"
    internal data class Plan(val route:String,val providers:List<OfflineModuleId>,val outputs:Set<DeviceArtifactKind>,val blocker:String?,
        val graph:R596LanguageGraph.Graph){
        fun reportLines()=listOf("R595_ENGINE=UNIFIED",
            "R595_ROUTE="+route,"R595_REQUIRED_PROVIDERS="+providers.joinToString(","){it.name},
            "R595_OUTPUTS="+outputs.joinToString(","){it.name},
            "R595_PLAN="+if(blocker==null)"RESOLVED" else "BLOCKED",
            "R595_STORAGE_LAYOUT=EXISTING_ISOLATED_ROOTS",
            "R595_READY_AUTHORITY=EXISTING_PREFLIGHT")+graph.lines()
    }
    /** Existing explicit routes and saved project settings are preserved.
     * AUTO is opt-in; unknown detections fail closed, not HTML fallback. */
    internal fun resolveDraft(draft:ProjectDraft):ProjectDraft{
        if(!draft.sourceBuildEngine.trim().equals("auto",ignoreCase=true))return draft
        if(draft.sourceMode==SourceMode.URL)return draft.copy(sourceBuildEngine="webview-static",
            sourceTechnology="web-static",sourceTechnologyLabel="HTML / CSS / JavaScript")
        val root=RecoveryPathAnchor.checkedAndroidPath(File(requireNotNull(draft.importedFolder){"R595_AUTO_SOURCE_REQUIRED"}))
        val detected=ProjectTechnologyDetector.detect(root)
        require(DeviceBuildCapabilities.forEngine(detected.buildEngine)!=null && detected.buildEngine!="unknown"){
            "R595_AUTO_ROUTE_UNSUPPORTED: "+detected.reason
        }
        return draft.copy(sourceBuildEngine=detected.buildEngine,sourceTechnology=detected.id,
            sourceTechnologyLabel=detected.label)
    }
    internal fun plan(draft:ProjectDraft):Plan{
        val resolved=resolveDraft(draft)
        val modules=OfflineModules.forProject(resolved)
        val outputs=runCatching{DeviceBuildCapabilities.requestedOutputs(resolved.buildOutput)}.getOrDefault(emptySet())
        val route=runCatching{effectiveSourceEngine(resolved)}.getOrDefault("unknown")
        // This is a prerequisite plan, not an execution DAG. Keep the
        // existing dependency order and Windows packaging at the end.
        val required=modules.modules.toSet()
        val order=R548EngineSpec.installOrder.filter{it in required}
        require(order.toSet()==required)
        val graph=R596LanguageGraph.inspect(resolved,route,outputs,
            runCatching{FastHtmlApkPolicy.isCandidate(resolved)}.getOrDefault(false))
        return Plan(route,order,outputs,modules.error,graph)
    }

    internal fun effectiveSourceEngine(
        draft: ProjectDraft
    ): String {
        val outputs =
            DeviceBuildCapabilities
                .requestedOutputs(
                    draft.buildOutput
                )

        if (
            DeviceArtifactKind.WINDOWS_NATIVE_EXE in
                outputs
        ) {
            require(
                draft.sourceMode ==
                    SourceMode.LOCAL
            ) {
                "Windows Native EXE yalnız yerel C/C++ kaynak projelerinden üretilebilir."
            }

            val technology =
                draft.sourceTechnology
                    .trim()
                    .lowercase()

            val declaredEngine =
                draft.sourceBuildEngine
                    .trim()
                    .lowercase()

            require(
                technology in
                    setOf(
                        "cpp",
                        "c",
                        "cmake"
                    ) ||
                    declaredEngine in
                        setOf(
                            "android-ndk",
                            "windows-native"
                        )
            ) {
                "Windows Native EXE için C/C++ CMake projesi gerekli."
            }

            return "windows-native"
        }

        return draft
            .sourceBuildEngine
            .trim()
            .lowercase()
            .ifBlank {
                "webview-static"
            }
    }


}
