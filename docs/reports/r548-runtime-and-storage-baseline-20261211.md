# R548 runtime and storage baseline — 2026-12-11

## Bound baseline: R547 v202
Source cd0b07df3475eacad48617034924bf2830625297, Samsung SM-S928B SDK37, stage-5ae3b8b5-2687-4a77-87ec-21f0cb808c5e. CI runs 48830140808 and 48830140733 PASS. Operator report: full offline build matrix 10/10 PASS; both Android integration builds PASS; 15 outputs ready, ZIP 487131807 bytes; Studio APK SHA256 and all-root equivalence to v201 are not independently verified from the available operator evidence; no exact digest claim is made here. Matrix elapsed 4612057 ms. This is build evidence, not activation authority.

Physical execution: Fast HTML and Android Kotlin visible outputs PASS, Python normal APK reported crash (root cause not isolated), Expo calculation and text entry PASS but top inset overlaps status bar; bottom inset visual concern, Node Android APK PASS (separate Android viewer lower inset concern; viewer ownership not established), Rust JNI load and result 42 PASS (no exit record), Windows Portable visible output PASS, Windows Native reported close/crash (old fixture only returned 0 immediately; exit status not captured, not proven crash). No production activation.

## First R548 implementation (v203/729)
- Fixed Windows native fixture uses visible Win32 MessageBox with result 42, static compiler runtime link flags, and explicit exit code. User CMake projects unchanged. Physical test still required.
- Fixed Expo SDK58 matrix generated Activity applies platform status/navigation/cutout/mandatory gesture and IME insets; no unpinned dependency or imported project modification. Generated activity anchor must match exactly once. Physical UI verification required.
- Fixed Python matrix uses normal in-process automatic startup plus durable stage markers and prior exit reason. Separate prior Python worker probe preserved. User Python template unchanged. This is diagnostic instrumentation, not a confirmed crash fix.
- Reuse the full freshly verified source inventory within the locked diagnostic clone operation, avoid an extra source hash traversal; independent clone inventory, projected Termux seal, before-action and after-cleanup revalidation remain. New lock, copy, inventory, rebase and cleanup timing fields. No persistent hash cache or weak mtime trust.
- Added source contracts and candidate inventory regression. CI/physical re-test pending.

## Remaining work
P0: collect actual Python crash evidence and Windows exit status if failure persists; verify viewer owner before patch; worker lifecycle/exit semantics; full APK/AAB configuration, signature and ELF dependency proof. P1: checkpoint with exact input/output bindings and atomic resume, EngineSpec/common dependency graph, signed immutable shared toolchains, CAS leases and garbage collection, resumable transfers, atomic activation/rollback. P2: measured copy/verification acceleration, cache and storage reduction (12 GB is a target, not achieved), guest CPU/I/O/thermal probe where supported. P3: alternative runtime and Windows native support after verified tests. No claim that all Meta audit items or the full R548 plan are completed.
