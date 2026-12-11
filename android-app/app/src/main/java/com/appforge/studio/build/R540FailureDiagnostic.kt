package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Bounded local diagnostic. No project content, remote telemetry, or automatic upload. */
internal object R540FailureDiagnostic {
    private fun safe(raw:String?):String {
        if(raw.isNullOrBlank())return "(no message)"
        return raw.take(1024)
            .replace(Regex("(?i)https?://[^\\s]+"),"[URL]")
            .replace(Regex("(?i)(token|password|authorization|secret|api[_-]?key)\\s*[:=]\\s*[^\\s,;]+"),"[REDACTED]")
            .replace(Regex("[\\r\\n\\t]+")," ").take(400)
    }
    internal class CommandFailure(val exitCode:Int,val commandLabel:String,val aptPhase:String?,output:String,primaryEvidence:List<String> = emptyList()):
        IllegalStateException("Guest command failed: "+commandLabel+" exit="+exitCode) {
        val diagnosticLines=if(primaryEvidence.isEmpty())selectLines(output) else
            (primaryEvidence.take(30).map{safe(it)}+selectLines(output).take(20)).distinct()
    }

    internal fun commandLabel(command:String):String {
        val scripts=listOf("install-toolchain.sh","prepare-offline-pack.sh","install-node-module.sh",
            "install-rust-prerequisites.sh","install-rust-module.py","install-windows-native-toolchain.sh",
            "r545-expo-candidate-smoke.sh","r545-expo-native-candidate.sh","r88-project-matrix.sh","module-functional-test.sh","expo-functional-test-r64.sh","isolated-physical-acceptance.sh")
        return scripts.filter{command.contains("/workspace/runtime/"+it)}.joinToString("+").ifBlank{"OTHER"}
    }

    /** Read only the current, disposable fixture log before the installer removes its workspace.
     * Never read user project logs; do not let a diagnostic read failure mask the actual build exit. */
    internal fun expoGradleEvidence(workspace:File,command:String):List<String> {
        if(!command.contains("/workspace/runtime/r545-expo-candidate-smoke.sh") &&
            !command.contains("/workspace/runtime/r545-expo-native-candidate.sh"))return emptyList()
        val mode=when {
            command.trimEnd().endsWith(" warm")->"warm"
            command.trimEnd().endsWith(" offline")->"offline"
            else->return listOf("R547_EXPO_GRADLE_LOG=UNKNOWN_MODE")
        }
        val header="R547_EXPO_GRADLE_MODE="+mode
        return try {
            val log=File(workspace,"r545-expo-native-$mode.log")
            if(!Files.isRegularFile(log.toPath(),LinkOption.NOFOLLOW_LINKS) ||
                log.canonicalFile.parentFile!=workspace.canonicalFile ||
                log.length()>64L*1024*1024) return listOf(header,"R547_EXPO_GRADLE_LOG=UNAVAILABLE")
            val block=mutableListOf<String>()
            val first=mutableListOf<String>()
            val last=ArrayDeque<String>()
            var section=false
            log.bufferedReader().useLines { rows ->
                rows.forEach { raw ->
                    val line=raw.trim()
                    if(line.startsWith("* What went wrong:"))section=true
                    else if(line.startsWith("* Try:") || line.startsWith("* Exception is:") ||
                        line.startsWith("BUILD FAILED"))section=false
                    if(section && line.isNotBlank() && !line.startsWith("at ") && block.size<18)block.add(safe(line))
                    val lower=line.lowercase(java.util.Locale.ROOT)
                    if(line.isNotBlank() && !line.startsWith("at ") && !line.startsWith("... ") &&
                        (line.startsWith("Execution failed for task") || line.startsWith("Caused by:") ||
                        line.startsWith("R189_BUILD_TOOLS_MODULE=") ||
                        (line.startsWith("> Task ") && line.endsWith("FAILED")) ||
                        lower.contains("error:") || lower.startsWith("e: ") ||
                        lower.contains("could not") || lower.contains("failed to") ||
                        lower.contains("no space left") || lower.contains("outofmemory") ||
                        lower.contains("permission denied"))) {
                        val clean=safe(line)
                        if(first.size<8 && clean !in first)first.add(clean)
                        if(clean !in last){if(last.size==8)last.removeFirst();last.addLast(clean)}
                    }
                }
            }
            listOf(header,"R547_EXPO_GRADLE_LOG=READ")+(block+first+last).distinct().take(28)
        } catch(_:Exception) {listOf(header,"R547_EXPO_GRADLE_LOG=READ_FAILED")}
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
