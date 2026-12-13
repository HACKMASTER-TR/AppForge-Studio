package com.appforge.studio.build

/** Fixed diagnostic evidence grammar. This deliberately cannot authorize activation. */
internal object R540BuildEvidenceBinding {
    private val owners=listOf("LINUX_RUNTIME","ANDROID_CORE","NODE_WEB","PYTHON_ANDROID",
        "EXPO_REACT_NATIVE","RUST","RUST_ANDROID_NDK","WINDOWS_NATIVE")
    private val projects=(owners+listOf("FAST_HTML","WINDOWS_PORTABLE")).toSet()
    internal val keys=(owners.map{"ROOT_"+it}+listOf("HTML_APK","HTML_AAB","WINDOWS_HOST","STUDIO_APK")).toSet()
    private val sha=Regex("[a-f0-9]{64}")
    private val stage=Regex("stage-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private const val PREFIX="R540_INPUT_"

    internal fun lines(inputs:Map<String,String>):List<String> {
        require(inputs.keys==keys && inputs.values.all{sha.matches(it)}){"R540_EVIDENCE_INPUT_INVALID"}
        return inputs.toSortedMap().map{(key,value)->PREFIX+key+"="+value}
    }

    internal fun requireMatchingDiagnostic(report:String,stageId:String,inputs:Map<String,String>) {
        require(stage.matches(stageId) && report.length in 1..(2*1024*1024))
        val rows=report.lineSequence().toList()
        require(rows.firstOrNull()=="APPFORGE_R540_CANDIDATE_EVIDENCE_V1" &&
            rows.lastOrNull()=="" && rows.getOrNull(rows.size-2)=="APPFORGE_R540_CANDIDATE_EVIDENCE_END")
        fun exact(prefix:String,value:String) {
            require(rows.filter{it.startsWith(prefix)}==listOf(prefix+value)){"R540_EVIDENCE_FIELD_INVALID"}
        }
        exact("R540_STAGE=",stageId)
        exact("R540_BUILD_MATRIX=","PASS")
        exact("PHYSICAL_ARTIFACT_EXECUTION=","NOT_RUN")
        exact("R540_STABLE_CLOSURE=","NOT_VERIFIED")
        exact("R540_ACTIVATION=","NOT_AUTHORIZED")
        val actual=rows.filter{it.startsWith(PREFIX)}
        require(actual==lines(inputs)){"R540_EVIDENCE_INPUTS_CHANGED"}
        R553EngineContentIdentity.requireIfPresent(report,inputs)
        val outcomes=rows.filter{it.matches(Regex("[A-Z_]+ PROJECT=(PASS|FAIL)( .*)?"))}
        val passed=outcomes.filter{it.matches(Regex("[A-Z_]+ PROJECT=PASS .+"))}
            .map{it.substringBefore(' ')}
        require(outcomes.size==10 && passed.size==10 && passed.toSet()==projects){"R540_EVIDENCE_MATRIX_INVALID"}
    }
}
