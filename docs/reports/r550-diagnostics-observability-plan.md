# R550 AppForge Diagnostics and Observability Engine — proposed scope

Build on the existing R549 crash journal, R540 failure and timing reports, R546 resource diagnostics, storage inventory, Gradle diagnostics, build and module journals, download telemetry and artifact audit. Unify evidence rather than replacing the working sources.

1. Local event schema, attempt identifiers, bounded persistent event history, severity and module/phase tags, redaction and explicit copy/export.
2. Android application process exit history (API 30+), foreground service lifecycle, application exception metadata; distinguish observed, inferred, unavailable and unmeasured conditions. Native crash and ANR details are limited to Android-provided evidence; do not claim complete system visibility without privileges.
3. Read-only resource and environment health: available memory, process CPU, elapsed/awake time, thermal status, disk logical/available bytes, network capabilities, permissions and architecture. No automatic network traffic in offline acceptance.
4. Connect all existing module installation and build reports: Ubuntu/APT/dpkg, Android SDK/NDK, Gradle/Maven, Python, Node, Expo, Rust and Windows. Capture bounded sanitized error evidence and per-stage outcomes; separate diagnostic fixture success from production readiness.
5. Artifact and update health: signature/hash, candidate references, delta, rollback rehearsal, storage eligibility, project-safe remediation suggestions. Never grant diagnostic code activation or deletion authority.
6. In-app diagnostics center with current status, history, targeted read-only checks, single-tap copy and optional explicit export. No external telemetry by default; no project source, credentials or private raw traces in shareable reports.
7. Fault injection and physical acceptance: process interruption, low storage, offline network, malformed metadata, failed build, service failure, cancellation and false-positive guards. Samsung and Redmi acceptance required.

Status: architecture proposal only; existing R549 crash journal is implemented but initial CI failed in a source-contract assertion because a preflight Exception catch precedes the cancellation catch. The assertion is corrected to locate the terminal catch relative to cancellation; the underlying device crash is not diagnosed.
