# R536A — temporary public performance diagnostics

User decision 2026-12-05: expose the existing successful local-build performance report to normal users during development and remove the button before final application publication.

- Remove both owner checks only from the R535 performance button. Preserve artifact-publication readiness, local build restriction, existing allowlisted R535PerformanceReport payload, clipboard action, and all other owner checks.
- Production publication acceptance: remove this entire temporary button; verify ordinary and owner screens no longer expose it before promoting production. This is a recorded release requirement, not an automated release gate.
- Intermediate source-only candidate; version unchanged until combined R536 build. No APK, Android tests, device UI acceptance or engine repair claimed. No module or production changes.
