package com.appforge.studio.build

/** Weighted, observed workflow milestones, not elapsed-time estimates.
 * The first 45 points belong to the Rust path; the engine reports the rest.
 * No time-based advancement and no success before the actual terminal result. */
internal object R480BuildProgress {
    const val RUST_HANDOFF=45
    fun rustStage(checkpoint:String):Int=when(checkpoint) {
        "RUST_PREFLIGHT"->1
        "RUST_TARGET_ADMISSION"->3
        "RUST_SOURCE_ANALYSIS"->5
        "RUST_SOURCE_COPY"->8
        "RUST_RUNTIME_RESTORE"->12
        "RUST_RUNTIME_EVIDENCE"->16
        "RUST_RUNTIME_STAGE"->19
        "RUST_BINDING_CHECK"->25
        "RUST_CARGO_PLAN"->27
        "RUST_TARGET_CACHE"->30
        "RUST_VENDOR"->32
        "RUST_COMPILER_PREPARE"->35
        "RUST_OFFLINE_BUILD"->39
        "RUST_RECEIPT_PUBLISH"->43
        else->0
    }
    fun engineProgress(raw:Int,rust:Boolean,success:Boolean):Int {
        if(success)return 100
        val bounded=raw.coerceIn(0,99)
        return if(rust)RUST_HANDOFF+bounded*(100-RUST_HANDOFF)/100 else bounded
    }
}
