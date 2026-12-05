---
type: status
status: active
project: AppForge Studio
created: 2026-09-15
updated: 2026-12-05
last_verified: 2026-10-03
confidence: high
tags:
  - open-questions
related:
  - "[[Current_Status]]"
  - "[[Windows_Publisher_Authorization]]"
source_files:
  - "docs/reports/r539-unified-stable-engine-audit-20261205.md"
  - "quality/acceptance/r539-staged-objects.json"
  - "android-app/app/src/main/java/com/appforge/studio/build/R539DeviceEvidence.kt"
  - "scripts/termux/r539-evidence.sh"
---

# Open Questions

## Active engineering gates

- User-reported v158/684 R539 offline build evidence reached 3/10. Capture the installed module generations and compare their pinned tool paths and hashes with the candidate module catalog. See the [physical results and remaining blockers](../../reports/r539-unified-stable-engine-audit-20261205.md).
- R539 evidence runs fixed fixtures inside AppForge's debug Storage screen.
  Termux imports the clipboard report and distinguishes reported builds from
  an incomplete run. Android app and Windows EXE execution require separate
  physical evidence. The follow-up routes the Linux shell fixture through a
  verified clone of the standalone Linux module. Device acceptance is pending.


- R539: obtain the raw log for the user-reported R538D compiler/link probe,
  resolve the stable-only Expo dependency graph and run the signed candidate
  on Android ARM64. The [R539 audit](../../reports/r539-unified-stable-engine-audit-20261205.md)
  records R537 source pins, upstream observations and outstanding acceptance.

1. Review production custom-domain enablement for publisher authorization.
2. Wait for Play Production access approval before any Production release.
3. Reconcile the release-integration branch into protected `main` only after
   the remaining release gates are closed.

## Resolved since earlier checkpoints

- D1 migrations 0001 through 0005 are reconciled.
- Google administrator OIDC and D1 allow-list verification are physically
  accepted against staging.
- Server-verified publisher grant issue/consume/replay protection is physically
  accepted.
- Windows Portable persistence/relaunch/relocation/forced-termination recovery
  physical retest is PASS.
- Physical Authenticode cryptographic signing is PASS.
- DigiCert RFC3161 timestamp verification is PASS.
- Debug-only self-signed publisher signature verification is PASS.
- The Portable post-sign Native x86-64 validator regression is patched and
  covered by regression tests.
- Windows Host CI run `37143822118` passed with the Authenticode-aware payload
  reader and exact staging host pin.
- Exact-head Android Debug run `37144740820` passed.
- Physical build `AF-0000001057` rendered its embedded project on Tulpar after
  signing, without the former payload-signature error; launch counter reached
  `2`.
- `REAL_AUTHENTICODE_END_TO_END=PASS`.
- Physical build `AF-0000001058` proved requested signing fails closed when
  the configured certificate/provider material is unavailable; the final EXE
  artifact was deleted.
- Physical build `AF-0000001059` proved an inactive owner session cannot
  execute requested publisher signing; `Owner access denied.` was returned and
  the final EXE artifact was deleted.
- `MISSING_PROVIDER_FAIL_CLOSED=PASS`.
- `NON_ADMIN_SIGNING_NEGATIVE=PASS`.

## Real Windows Authenticode boundary

Authenticode cryptographic execution, embedded signer presence, Code Signing
EKU, DigiCert RFC3161 timestamp, signed-artifact preservation and the embedded
AppForge project runtime are physically proven.

The Certificate-Table-aware Windows Host and Android post-sign validation are
accepted. Physical build `AF-0000001057` loaded the project successfully on
Tulpar with no payload-signature error.

`REAL_AUTHENTICODE_END_TO_END=PASS`.

## Standing boundaries

- Normal project compilation remains device-local.
- Production publisher endpoint remains disabled.
- Play Production remains untouched unless separately authorized.
- `PRODUCTION_READY=NO`.


## Admin AI coding agent acceptance (2026-10-08)

- Physical runtime and exact-SHA Android CI/APK verification remain pending.
- Safe execution of arbitrary project tests/lint/typecheck remains unresolved:
  the existing packaged Linux `/proc` and `/dev` bindings are not an isolation
  boundary for untrusted scripts. Those agent operations currently fail closed.
- Native Windows/publisher-signing agent builds remain blocked; existing Studio
  builds retain their established authorization and artifact flows.
