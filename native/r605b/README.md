# R605B — read-only research candidate

This is an opt-in diagnostic, not a replacement for RuntimeGenerationStore or a production activation credential.

* Eight verified local guest roots; no donor routing or packed roots. The existing Kotlin path, stable seal, link topology and projected-object checks remain authoritative.
* Three alternating paired JVM (1 worker) and Rust (4 workers) raw inventory scans, plus one exploratory Rust 1/8-worker scan on Expo. All must exactly match the existing SHA-256, entry count and logical file bytes. Independent verification before and after each root.
* The Rust scanner uses pinned RustCrypto SHA-256 with CPU-feature detection, FD-anchored traversal, no symlink following, bounded file counts, 64 KiB streaming, and cancellation. JNI is debug-only in the candidate CI.
* Warm filesystem caches; no cache dropping. End-to-end per-scan wall and process CPU, sampled shared-process PSS and thermal snapshots. This does not measure complete build times, dependency resolution, sustained thermal state, disk savings, or isolated peak RSS.
* Android parent process retains the mutation lease and family lock. No motor or user data is altered. No physical activation. Existing report clipboard and foreground service are reused.
* CI verifies a Linux independent manifest oracle, negative file/link cases, exact ELF 16 KiB PT_LOAD/RELRO, pinned crate checksums and packaged bytes. The device run is independently required before drawing performance conclusions.
