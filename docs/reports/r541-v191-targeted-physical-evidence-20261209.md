# R541 v191 targeted physical evidence — 2026-12-09 (TR)
 
Operator reports and screenshots; not a production admission credential. Source of actual APK: `e7de58f39e224db72f4f6ec0da9e0a0c4181bdd3`, version v191 / 717, package com.appforge.studio. CI runs 48173965536 and 48173965656 PASS per operator signing report. Original signature PASS. Studio APK SHA256 a293a41651dae9b1ce2f6939a3d63786125ef359a218c3577bd88f7beb7ca9c6, 62022847 bytes. Device SM-S928B, Android SDK 37.

## Targeted offline build
Stage stage-d651951d-3fbb-4c2b-9905-9391b5792f75. Operator report R541_INTEGRATION_BUILD=PASS, R129_TARGETED=PASS PROJECTS=2/2, R541_TARGET_ROOTS_UNCHANGED=PASS, USER_PROJECTS=UNTOUCHED, 1171289 ms. Three input roots verified before/after. Full matrix NOT_RUN for v191. Prior v188/v189 results remain separate.

| Artifact | SHA256 |
| --- | --- |
| NODE_WEB/r88-output.html | e97e5afc2763856d5b9bbe99d4384816f7c3636275a07240e1f9da9d62a31499 |
| NODE_WEB/r541-node-android.apk | 0662ad2f61cd8684d788fe68f0f3d7b4a03f4e4901263d2bf49d8ded3abf431d |
| RUST_ANDROID_NDK/r88-output.so | 23f77920127a06a7de9cd067a684efb62e504922e6ecf1fd6ab934fc6a0ba375 |
| RUST_ANDROID_NDK/r541-rust-jni.apk | c79686c40a752e280630498de00f2dca95c177c717fa1851f3d831208236b217 |

Operator independent Termux verification: all four artifact digests, checksum manifest, build evidence, Studio binding, exact embedded HTML/SO PASS. Native stored ZIP offset 835584, remainder modulo 16384 zero. Report's external filename reused older attempt name despite matching new content; use verified content hashes, not filename as identity. No raw ZIP independently accessed by repository maintainers.

## Execution
- Node wrapper: operator screenshots show marker APPFORGE_R88_NODE_42, readable text and input, footer clear of gesture bar when keyboard closed, footer above keyboard when open. Landscape PASS operator-reported. Visible status-bar/camera cutout and network state not independently observed in screenshots.
- Rust fixed JNI APK: operator report DEVICE=SM-S928B SDK=37, DIAGNOSTIC_STARTED_MS=1796771040631, WORKER_ACTIVITY=PASS, SYSTEM_LOAD_LIBRARY=PASS, JNI_CALL=BEGIN, NATIVE_RESULT=42, JNI_APP_INTEGRATION=PASS, WORKER_EXIT=NO_MATCHING_RECORD, ORIGINAL_STUDIO_ACTIVATION=NO. Successful isolated worker fixture does not prove arbitrary Rust project dispatch or original v190 crash cause.
- v191 Fast HTML and Python physical safe-area witnesses pending. Prior basic execution results must not be treated as v191 full-matrix proof.

## Remaining release blockers
Full current-APK bound matrix, normal dispatch against approved candidate (not merely auto-detection or fixed probes), exact installed stable-only dependency and license/source inventory (including inherited Expo gensync and Windows postject prereleases), signed complete installer closure, versioned R2 generation and byte readback, clean installation / in-place upgrade / rollback acceptance. Production activation NOT_AUTHORIZED. No root mutation, R2 publication, main promotion, or APK rebuild performed in this evidence-only update.
