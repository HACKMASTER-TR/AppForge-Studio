# R564 unified migration and orchestration foundation

Device baseline, operator reports 2026-12-14: R563 commit 19d64fae4adcfc02162e554b96a28613bd5c2975; R559 10/10 matrix, 15/15 archive; eight runtime checks reported PASS by operator (not machine-attested). Current app 57,924,676,096 bytes; normal 33 GB is operator estimate, not measured baseline. Three stages; 20,651,026,403 logical quarantine bytes; 16,187,497,757 theoretical raw reduction, allowlist ceiling 6,299,065,664. These estimates overlap and are not physical savings.

R564 adds an exact historical read-only audit for the accepted stage. Old APK evidence is never current APK acceptance. It checks unchanged signed inputs, observed plan, original signer, local root seals and shared object integrity, exact old report and archive hashes, 15 outputs and reference ledger. Existing strict acceptance and activation paths remain unchanged. The combined census runs sequentially under existing per-operation leases, not a deletion transaction.

The deterministic task admission core checks DAG, resource conflicts, declared RAM and scratch budgets, profile and thermal status. It is not wired into real project dispatch; unknown telemetry admits no new tasks. Existing build leases and serial acceptance remain intact.

Not implemented: quarantine deletion, donor consolidation, raw-to-CAS migration, new integration fixtures, project auto-detection, real scheduler/telemetry dispatch, restart journal or production activation. These need separately verified ownership and crash-safe migration plus physical acceptance. No 6 GB claim. Do not install this candidate simply to repeat the old matrix: the current APK identity is intentionally different. Retain R563 and its archive until an explicit validated migration path exists.
