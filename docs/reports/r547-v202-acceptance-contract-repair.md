# R547 v202 candidate acceptance repair

Device evidence (SM-S928B, 2026-12-11): preparation PASS, 10/10 delta objects, offline fixture output matrix 8/10, integration skipped, target execution not run. Prepared stage is retained. No production activation.

- Python: candidate preparation pins Chaquopy 17.2.0; the legacy matrix copied 17.0.0. Resolve the pin from the verified candidate clone and apply it only to the disposable template. Existing roots with no candidate pin retain the baseline.
- Expo: SDK58 native APK/AAB output sentinel passed; the old APK matrix only accepted libhermes.so while the R547 archive gate accepts libhermesvm.so as well. Accept the documented alternate only in the SDK58 candidate matrix, retain all other entries and existing APK signature verification. The exact rejected ZIP entry was not captured on the device; report fixed missing entries on a subsequent failure.
- Focused Expo test: before/after stable input hashes and continuous offline checks; no full matrix claim, artifact archive or promotion. Existing Python-only diagnostic remains available.
- Timing: live stage and elapsed time; fixture setup and output validation wall times; awake elapsed, deep-sleep estimate and Studio process CPU per stage. Process CPU includes Studio threads but excludes guest child CPU. Guest CPU, system idle, disk I/O wait and thermal duration are explicitly not measured; further R548 telemetry must verify availability on-device.
- Existing full input revalidation, 15-output export requirements, package identity and activation gates are unchanged. CI and physical re-test required. A targeted pass never replaces the full matrix or integration/runtime checks.
- Meta independent audit: retain existing controls; use explicit evidence, no fabricated PASS; broader EngineSpec, dependency graph, checkpoint, CAS and storage changes deferred to R548.
