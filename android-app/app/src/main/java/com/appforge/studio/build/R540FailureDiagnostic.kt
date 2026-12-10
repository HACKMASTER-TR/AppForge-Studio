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
    internal class CommandFailure(val exitCode:Int,val commandLabel:String,val aptPhase:String?,output:String):
        IllegalStateException("Guest command failed: "+commandLabel+" exit="+exitCode) {
        val diagnosticLines=selectLines(output)
    }

    internal fun commandLabel(command:String):String {
        val scripts=listOf("install-toolchain.sh","prepare-offline-pack.sh","install-node-module.sh",
            "install-rust-prerequisites.sh","install-rust-module.py","install-windows-native-toolchain.sh",
            "r545-expo-candidate-smoke.sh","r545-expo-native-candidate.sh","r88-project-matrix.sh","module-functional-test.sh","expo-functional-test-r64.sh","isolated-physical-acceptance.sh")
        return scripts.filter{command.contains("/workspace/runtime/"+it)}.joinToString("+").ifBlank{"OTHER"}
    }

    internal fun selectLines(output:String):List<String> {
        val rows=output.lineSequence().filter{it.isNotBlank()}.toList()
        val matches=rows.filter{line->
            val lower=line.lowercase(java.util.Locale.ROOT)
            !lower.startsWith("update-alternatives: warning:") &&
            (line.startsWith("APPFORGE_") || lower.contains("error") || lower.contains("failed") ||
                lower.contains("failure") || lower.contains("not found") || lower.contains("permission denied") ||
                lower.startsWith("e:") || lower.startsWith("dpkg:"))
        }
        val tail=rows.takeLast(20)
        return (matches.take(10)+matches.takeLast(20)+tail).distinct().map{safe(it)}
    }

    internal fun report(stage:String,module:String?,phase:String?,error:Throwable):String=buildString {
        appendLine("APPFORGE_R540_FAILURE_V1")
        appendLine("STAGE="+safe(stage))
        appendLine("MODULE="+safe(module))
        appendLine("PHASE="+safe(phase))
        generateSequence(error){it.cause}.take(4).forEachIndexed{index,cause->
            appendLine("CAUSE_$index="+cause.javaClass.simpleName+": "+safe(cause.message))
            if(cause is CommandFailure) {
                appendLine("EXIT_CODE="+cause.exitCode)
                appendLine("COMMAND="+safe(cause.commandLabel))
                appendLine("APT_PHASE="+safe(cause.aptPhase))
                cause.diagnosticLines.forEach{appendLine("GUEST="+it)}
            }
            cause.stackTrace.filter{it.className.startsWith("com.appforge.studio.")}.take(6).forEach{
                appendLine("AT="+it.className+"."+it.methodName+":"+it.lineNumber)
            }
        }
        appendLine("ACTIVATION=NO")
    }
}
