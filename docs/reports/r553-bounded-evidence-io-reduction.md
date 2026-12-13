# R553 bounded evidence I/O reduction

Within a single evidenceInputs call, verifyMixed checks current donor content and re-derives the exact route from the old ledger and current probe receipt. The intermediate stableDigest call previously scanned each routed owner again. Now the verified owner set must equal the route set exactly, and its already matched seal is used for the intermediate input row. Local owners still receive their independent full scan. The final verifyMixed call is unchanged and remains a separate full revalidation. No reuse across evidence calls or build phases, no persistent proof cache, no APK or release acceptance bypass.

For scratch restoration, materializeDisposable verifies SHA-256 in the write pass. Per-file post-write path, size, mode and independence checks remain, while the redundant inspectRelative content hash is removed. The final complete scratch inventory still verifies every restored byte independently before the scratch can execute. This does not introduce writable CAS mounts, hardlinks, deletion or production activation. Performance improvements refer to eliminated scans, not measured wall time. CI and physical tests required.

R2 publication and frozen runtime admission remain separate pending work.
