# R74 v591 — journaled archive compaction
R73 physical report: all 28 paths match pinned central bytes, five READY and five SEAL PASS, 4.62 GB. R74 explicit UI confirmation, per-root exclusive lease, full before digest, exact pinned entries and expected after digest, durable journal, independently verified central bytes and fsync before each guest archive removal, final full tree verification and READY witnesses before seal replacement. Interruption resumes only when exact reconstructed prior and target digests match; unrelated generation recovery and normal READY are blocked while journal exists. Existing rollback snapshots untouched. No automatic install-time pruning yet; user may repeat optimization after future installs. Local build and physical archive compaction PASS; cloud CI and post-compaction real project builds pending. Standard READY witnesses are not full project build tests.

## Physical acceptance — 2026-11-28
- Candidate source: `089af967b670b4b2c4a528de01aa8f16d23f2d87`; local 801 tests, zero failures/errors/skipped; build 6m42s, original signer verified.
- Device report: removed 28 archives, logical 4.62 GB, free-space delta 4.63 GB; five READY; SEALS_VERIFIED=YES; ROLLBACK_COPIES_UNCHANGED=YES.
- ANDROID_CORE 6 / 779247219 B; EXPO_REACT_NATIVE 7 / 1443223994 B; PYTHON_ANDROID 6 / 779247219 B; RUST_ANDROID_NDK 8 / 1531297022 B; RUST 1 / 88073028 B.
- Estimated current logical storage 24.55 GB, not a fresh total scan. Request fresh R69/R71 inventory before selecting next compaction targets. No claim of post-compaction functional builds or main promotion.
