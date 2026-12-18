# R605B — read-only research candidate

This is an opt-in diagnostic, not a replacement for RuntimeGenerationStore or a production activation credential.

* Eight verified local guest roots; no donor routing or packed roots. The existing Kotlin path, stable seal, link topology and projected-object checks remain authoritative.
* Three alternating paired JVM (1 worker) and Rust (4 workers) raw inventory scans, plus one exploratory Rust 1/8-worker scan on Expo. All must exactly match the existing SHA-256, entry count and logical file bytes. Independent verification before and after each root.
* The Rust scanner uses pinned RustCrypto SHA-256 with CPU-feature detection, FD-anchored traversal, no symlink following, bounded file counts, 64 KiB streaming, and cancellation. JNI is debug-only in the candidate CI.
* Warm filesystem caches; no cache dropping. End-to-end per-scan wall and process CPU, sampled shared-process PSS and thermal snapshots. This does not measure complete build times, dependency resolution, sustained thermal state, disk savings, or isolated peak RSS.
* Android parent process retains the mutation lease and family lock. No motor or user data is altered. No physical activation. Existing report clipboard and foreground service are reused.
* CI verifies a Linux independent manifest oracle, negative file/link cases, exact ELF 16 KiB PT_LOAD/RELRO, pinned crate checksums and packaged bytes. The device run is independently required before drawing performance conclusions.

## R605C — existing candidate verification pipeline trial

The existing test button now invokes an explicit read-only paired trial, not automatic promotion. The native provider emits a versioned, length-framed AFI1 inventory (64 MiB transport and 250,000-entry limits, UTF-16 path ordering, strict UTF-8); Kotlin reconstructs every Entry and validates path, parent, size, kind, permissions, digest, and trailing bytes. The original stored seal, link topology, tool and archive projection checks still run. One paired full verification per owner alternates order; exact full maps must match, then the JVM reads the original tree again. This is a smoke/performance measurement, not a multi-round statistical claim. The normal JVM backend remains unchanged. No production, selection, install, project, CAS or deletion changes. Native failure or mismatch rejects the trial.

Development references discovered during review (not bundled dependencies): Build Your Own X and Awesome. Consult applicable licenses and benchmark any future implementation; never infer performance from stars.
