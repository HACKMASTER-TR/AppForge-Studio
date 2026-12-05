package com.appforge.studio.build

/** Bounded local diagnostic. No project content, remote telemetry, or automatic upload. */
internal object R540FailureDiagnostic {
    private fun safe(raw:String?):String {
        if(raw.isNullOrBlank())return "(no message)"
        return raw.take(1024)
            .replace(Regex("(?i)https?://[^\\s]+"),"[URL]")
            .replace(Regex("(?i)(token|password|authorization|secret|api[_-]?key)\\s*[:=]\\s*[^\\s,;]+"),"[REDACTED]")
            .replace(Regex("[\\r\\n\\t]+")," ").take(400)
    }
    internal fun report(stage:String,module:String?,phase:String?,error:Throwable):String=buildString {
        appendLine("APPFORGE_R540_FAILURE_V1")
        appendLine("STAGE="+safe(stage))
        appendLine("MODULE="+safe(module))
        appendLine("PHASE="+safe(phase))
        generateSequence(error){it.cause}.take(4).forEachIndexed{index,cause->
            appendLine("CAUSE_$index="+cause.javaClass.simpleName+": "+safe(cause.message))
            cause.stackTrace.filter{it.className.startsWith("com.appforge.studio.")}.take(6).forEach{
                appendLine("AT="+it.className+"."+it.methodName+":"+it.lineNumber)
            }
        }
        appendLine("ACTIVATION=NO")
    }
}
