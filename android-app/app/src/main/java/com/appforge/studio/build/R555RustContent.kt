package com.appforge.studio.build

/** Reversible storage of exact Rust sysroot library bytes. Compiler witnesses,
 * Cargo registry state and project outputs stay private. Existing pinned
 * rust-crates-v1 storage is independent; do not duplicate it. */
internal object R555RustContent {
    private val sysroot=Regex("opt/appforge-device/rust-[0-9]+[.][0-9]+[.][0-9]+/lib/rustlib/[A-Za-z0-9_-]{1,96}/lib/lib[A-Za-z0-9_-]{1,180}[.](rlib|rmeta|a)")
    internal fun eligible(relative:String,e:RuntimeGenerationStore.Entry):Boolean=
        e.kind=="file" && !e.executable && e.size in 4096L..2L*1024*1024*1024 &&
            e.digest.matches(Regex("[a-f0-9]{64}")) && sysroot.matches(relative)
}
