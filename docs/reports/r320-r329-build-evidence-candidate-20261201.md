# R320–R329 v631: diagnostic and preparation candidate

Field evidence: v630 AF-0000001002 failed at 65%, total 4:10, Gradle 40s. PREFAB_COMMAND=NOT_FOUND is a post-failure diagnostic, not established root cause. R269 fixture warmup is not evidence of a permanently seeded arbitrary-project Gradle cache.

Changes: event-based completed preparation milestones; materialization item counts; bounded statfs batching in disposable copies only, preserving independent clone, full pre/post seals and ENOSPC fail-closed cleanup; plain Gradle output; causal evidence extraction before wrapper errors; offline-cache diagnosis; minimal WebView card consistency. No change to signing, network policy, packed original bytes, main or R2.

Pending: device build and physical acceptance, actual failing project's Gradle cause, measured speedup, safe reusable prepared environment design, notification and count verification. No claim of success or reduced runtime before measurement. Expected unit tests: 916 (913 previous + 3).
