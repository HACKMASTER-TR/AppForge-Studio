package com.appforge.studio.build

/** Strict performance-only evidence. Never copy arbitrary build output or commands. */
internal object R535PerformanceReport {
    private val patterns=listOf(
        Regex("R339_STAGE_MS=[A-Za-z0-9_-]{1,80} [0-9]{1,12}"),
        Regex("R339_SOURCE_RECORDS_MS=[0-9]{1,12}"),
        Regex("R169_(DISPOSABLE_COPY|CLONE_SEAL|CLEANUP)_MS=[0-9]{1,12}"),
        Regex("R169_MATERIALIZE_MS=[0-9]{1,12} FILES=[0-9]{1,9} ZIP_OPENS=[0-9]{1,9}"),
        Regex("R169_ORIGINAL_POSTCHECK_MS=[0-9]{1,12} ZIP_OPENS=[0-9]{1,9}"),
        Regex("R530_SOURCE_COPY_MS=[0-9]{1,12} SEALED=(true|false)"),
        Regex("R525_PYTHON_SOURCE_STAGE_MS=[0-9]{1,12}"),
        Regex("R525_NODE_(NPM|BUILD)_WALL_SEC=[0-9]{1,12}"),
        Regex("R52[78]_(TASK|NATIVE)_CACHE_(RESTORE|PUBLISH)=(MISS|SCOPE_MISS|INVALID|UNAVAILABLE|PRESERVED|EMPTY|HIT|STORED)( FILES=[0-9]{1,9} BYTES=[0-9]{1,12})?"),
        Regex("R528_NATIVE_CACHE_OBSERVED HIT=[0-9]{1,9} MISS=[0-9]{1,9} STORED=[0-9]{1,9}"),
        Regex("R544_CANDIDATE(_NATIVE)?_CACHE_(RESTORE|PUBLISH)=(MISS|SCOPE_MISS|INVALID|UNAVAILABLE|PRESERVED|EMPTY|HIT|STORED)( FILES=[0-9]{1,9} BYTES=[0-9]{1,12})?"),
        Regex("R535_CACHE_PUBLISH_MS (R527_TASK_CACHE|R528_NATIVE_CACHE|R544_CANDIDATE|R544_CANDIDATE_NATIVE)=[0-9]{1,12}"),
        Regex("R531_CARGO_TASKS FRESH=[0-9]{1,9} COMPILED=[0-9]{1,9}"),
        Regex("R544_DIRECTORY_CACHE_(RESTORE|CAPTURE|PUBLISH) (node|node-tree|python-wheel|cargo)=(MISS|HIT|SCOPE_MISS|INVALID|UNAVAILABLE|STORED|PRESERVED)"),
        Regex("R544_WINDOWS_(CONFIGURE|BUILD)_SEC=[0-9]{1,12}"),
        Regex("R545_NODE_TREE_RESTORE=(HIT|MISS)"),
        Regex("R535_GRADLE_TASKS TOTAL=[0-9]{1,9} EXECUTED=[0-9]{1,9} FROM_CACHE=[0-9]{1,9} UP_TO_DATE=[0-9]{1,9}"),
        Regex("R535_CORE_CMAKE_MS=[0-9]{1,12} RESULT=(DONE|FAILED|SKIPPED)"),
        Regex("R516_WORKSPACE_CLEANUP=(PASS|PRESERVED) MS=[0-9]{1,12}"),
        Regex("R522_JOB_TOTAL_MS=[0-9]{1,12} STATUS=(success|failed|cancelled) OFFLINE=(true|false) PREPARATION=(true|false)"),
        Regex("R534B_NATIVE_HELPER=(NO_INTERPRETER|NO_SCRIPT|DISABLED|INVOKED)"),
        Regex("R534B_COMPILER_STACK_KIB=([0-9]{1,12}|unlimited)"),
        Regex("R528_NATIVE_OBJECT=(HIT|MISS|STORED|PRESERVED|BYPASS|BYPASS_PREPROCESS|BYPASS_EXTERNAL_INPUT|BYPASS_CHANGED_INPUT)"),
        Regex("R523_CXX_(BEGIN|END|TIMEOUT) FILE=[A-Za-z0-9_.-]{1,128} MODE=(NORMAL|IDENTICAL|SEPARATE_CC1|STACK|STACK_NODEBUG) PID=[0-9]{1,12}( EXIT=[0-9]{1,3}| LIMIT_SEC=90)?"),
        Regex("R520_CLANG_RETRY_(START|PASS|FAILED) FILE=[A-Za-z0-9_.-]{1,128}( (MODE=(IDENTICAL|SEPARATE_CC1|STACK|STACK_NODEBUG)|REASON=139|EXIT=[0-9]{1,3})){1,3}"),
        Regex("R537_CACHE_IO=(RESTORE|LOCK|PUBLISH):(EACCES|EPERM|EXDEV|ENOSYS|EOPNOTSUPP|ENOTSUP|EINVAL|ENOENT|EEXIST|ENOSPC|EROFS|EIO|EMFILE|ENFILE|EBUSY|OTHER)"),
        Regex("R535_NATIVE_EVENTS=(PRESENT|MISSING)")
    )
    fun evidence(logs:List<String>):List<String> {
        val tail=ArrayDeque<String>(512)
        for(line in logs){
            if(line.length>300 || patterns.none{it.matches(line)})continue
            if(tail.size==512)tail.removeFirst()
            tail.addLast(line)
        }
        return tail.toList()
    }

    private val gradle=Regex("""([0-9]{1,9}) actionable tasks: (.+)""")
    private val part=Regex("""([0-9]{1,9}) (executed|from cache|up-to-date)""")
    private val core=Regex("""R518_TASK_END=.{1,160}:expo-modules-core:buildCMakeDebug\[arm64-v8a\] MS=([0-9]{1,12}) RESULT=(DONE|FAILED|SKIPPED)""")
    fun gradleEvidence(lines:List<String>):List<String> = buildList {
        lines.asSequence().map{it.trim()}.mapNotNull{core.matchEntire(it)}.lastOrNull()?.let {
            add("R535_CORE_CMAKE_MS="+it.groupValues[1]+" RESULT="+it.groupValues[2])
        }
        val m=lines.asSequence().map{it.trim()}.mapNotNull{gradle.matchEntire(it)}.lastOrNull()
        if(m!=null) {
            val fields=m.groupValues[2].split(", ").map{part.matchEntire(it)}
            if(fields.all{it!=null}) {
                val counts=fields.filterNotNull().associate{it.groupValues[2] to it.groupValues[1].toLong()}
                val total=m.groupValues[1].toLong()
                if(counts.size==fields.size && counts.values.sum()==total) {
                    add("R535_GRADLE_TASKS TOTAL="+total+" EXECUTED="+(counts["executed"]?:0)+" FROM_CACHE="+(counts["from cache"]?:0)+" UP_TO_DATE="+(counts["up-to-date"]?:0))
                }
            }
        }
    }

    fun payload(buildNo:Long,logs:List<String>):String = buildString {
        appendLine("=== APPFORGE PERFORMANCE REPORT ===")
        appendLine("BUILD_NO="+buildNo)
        val safe=evidence(logs)
        if(safe.isEmpty())appendLine("R535_EVIDENCE=UNAVAILABLE")
        else safe.forEach{appendLine(it)}
    }
}
