# R548 — durable R2 transfer checkpoint

Baseline v203 CI (ec6853e90d6286996bf4d33957de98e124e79649): APK and independent regression PASS. Physical v203 not tested; continue without intermediate installation.

The R2 transport previously resumed from the length of an arbitrary .part file. Keep its strict signed size, 8 MiB range limit, exact Content-Range and Content-Length, bounded transient retries, no redirect and final expected SHA-256. Bind a durable prefix record to the content-addressed source URL, signed size and expected SHA-256. Flush bytes before publishing the atomic record; sync the record directory. On restart rehash and trim an uncommitted tail; restart from zero if a legacy/damaged prefix cannot be proven. Use rolling SHA-256 and digest snapshots on supported providers, not a full rehash each chunk. This is prefix integrity, not a source authentication receipt. No ETag-based trust or weakening of final signed object verification. No production activation. New tests exercise interrupted transfer, uncommitted tail, legacy and tampered prefix rejection; CI and physical recovery verification pending.

Remaining: full build-matrix resume, shared immutable toolchains, CAS GC, ELF/AAB verification, native runtime and viewer issues, physical tests.
