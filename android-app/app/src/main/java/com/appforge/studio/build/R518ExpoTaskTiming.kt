package com.appforge.studio.build

/** Keep a bounded timing tail separate from general compiler output. */
internal object R518ExpoTaskTiming {
    private val markers = listOf("R518_TIMING_READY", "R518_TASK_START=", "R518_TASK_END=", "R518_HEARTBEAT ")
    fun recent(lines: List<String>): List<String> =
        lines.asSequence().map { it.trim() }
            .filter { line -> markers.any { line.startsWith(it) } }
            .map { R340FailureReport.sanitize(it).take(700) }
            .toList().takeLast(30)
}
