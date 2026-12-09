# R542 normal dispatch — first routing gate (2026-12-09)

Baseline: 1584aaa09a2c988de22836d8d92f794076f15ed5. Prior fixed diagnostic physical results are not a normal project acceptance. Python's normal template is still not proven equivalent to its isolated v193 diagnostic.

## Source findings
- DeviceBuildEngine.start checks existing OfflineBuildPackManager readiness, then uses legacy/debug packed paths or preparation override. runBuild resolves normal root independently and constructs default LinuxShellEngine; neither consumes R540SelectionStore.
- R540MigrationStage.rootForEvidence validates candidate receipts. R540SelectionStore persists selection metadata but is not an approval policy. Do not use offline-build-evidence.txt as activation authority.
- OfflineModules.forProject and WizardAutomaticEngine already define capability and output-aware planning. Node+Android needs both NODE_WEB and ANDROID_CORE, whose independent closures do not cover each other; the EXPO_REACT_NATIVE owner has both dependencies but is not a requested owner. Do not borrow it implicitly. Windows Portable is a distinct verified host; universal projects need per-target routing. Python+Rust may need separate prepared artifacts, not a mixed root.
- Rust and Linux standalone operations need their own real dispatch acceptance; normal APK path is not evidence for them.

## Implemented
Pure shadow planner checks the exact existing module plan against a requested owner's own dependency closure and distinguishes bundled-only, single-owner and blocked. Debug normal build log provides a non-authoritative witness before existing actual dispatch. No readiness expansion, selection, candidate root execution, package changes, installs, or production R2 writes. Tests cover all ten module IDs and mixed/error plans. CI pending; physical acceptance not run.

## Next implementation gates
1. Explicit per-target Node/Android handoff and universal orchestration, with immutable payload/verified roots and no cross-root tool borrowing.
2. Approved-generation admission proof, signed complete closure, actual runtime route and candidate shell/clone lifetime, output held until original postcheck and cleanup; no silent fallback on failure.
3. Normal import/build/execution tests with automatic routing for each supported source/output. Python normal template regression. No all-ten-current-APK acceptance inferred.
4. Stable dependency/license inventory, measured clone optimization without dropping verification, single versioned R2 generation, final acceptance, explicit activation and rollback.

## Second increment: bytes-only Node handoff

Explicit NODE_WEB + ANDROID_CORE demand is now SPLIT_REQUIRED, not an implicit Expo owner. Added R542WebHandoff with bounded full directory inventory, streaming file copy and SHA-256, original and destination recheck, fresh atomic destination, symlink/path/extra/missing rejection, and exact APK/AAB web asset verification. The existing fixed R541 Node Android fixture uses the new transfer and verifies its APK site. Current fixed fixture contains only index.html; multi-file and AAB verification covered by new host tests, not device evidence. Normal Node execution, separate candidate root orchestration for arbitrary imports, and approved selection remain unwired. No release or APK version increment. CI pending.

## Third increment: explicit normal build execution

Candidate-only opt-in arguments on DeviceBuildEngine.start, never used by ordinary callers, preserve existing capability validation while opening sealed candidate clones. Frozen source copy and original postcheck, physical network guard, no fallback, sequential Node producer and Android consumer via normal buildNodeWeb / wrapper / Gradle path, APK and AAB web proof, original clone postchecks, workspace cleanup before completion. New execution planner supports existing single-owner routes and the existing Universal Android native + static Windows Portable combination; explicit Universal path validation on frozen source. First scope debug/local/non-Rust, locked Node sources, no Windows publisher signing. This is not production selection, user-facing candidate control, or physical evidence. Bundled-only, Rust standalone, Rust mixed, Windows-only Universal and unsupported routes are not admitted. Ordinary Fast HTML and legacy callers unchanged. CI pending. No activation or R2 changes.

## Selection concurrency

Explicit candidate normal builds now hold the migration-family process lock (same lock used by R540SelectionStore) over the complete build, with exact pointer state/revision read before and after. Regression extends actual immutable generation tests with concurrent selection/rollback rejection, stale revision and missing approval rejection, injected failure before selection and rollback rename, and preservation of both roots. Selection and rollback remain metadata primitives; production admission is not yet wired or authorized. No active pointer write from the candidate executor.
