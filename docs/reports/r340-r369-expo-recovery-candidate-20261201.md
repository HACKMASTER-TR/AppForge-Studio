# R340–R369 v633 — Expo recovery candidate

Physical v632 evidence: Google Maven timeout, then Expo included-build IllegalStateException. Root cause of the latter is not established. Retain a separate partial fixture-only artifact cache, retry once with a fresh project cache for the observed failure, use consistent Gradle flags and bounded full-stacktrace diagnostics. Owner gate remains. SHA-1 cache layout checks are not provenance. Publication still requires validated offline APK. No R2 or main changes. Device acceptance, speed, storage overhead and unit tests pending.
