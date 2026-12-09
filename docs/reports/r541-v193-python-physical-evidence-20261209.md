# R541 Python Android targeted physical evidence — 2026-12-09 (TR)

Operator reports, not a production admission credential. Stage `stage-d651951d-3fbb-4c2b-9905-9391b5792f75`. Sealed Python root digest `ebdeb83eaca1faec8a914e6b503627e839fa505fbd14d24a4ea8bb1560c1cad7` unchanged.

## v192 regression
APK/AAB fixed Python build PASS, 571128 ms; Studio digest 636761110a9d80214a23451b7f68a49a1307d4b24b705d6b86482b2bcc42c705. Generated APK digest b7310b6c7b0cbb752015464dc9154d63fc2b798f15c7fb727d87d5a3642ee2c3. Operator screenshot showed Android application crash dialog. Root cause NOT_ISOLATED. No claim that the Python engine itself failed.

## v193 / 719
Source bbd5b42db63ba9f87d50cf71c271a1b69297d38d; operator signing report CI 48230128993 PASS, regression 48230128949 PASS, original signature PASS. Studio SHA256 0511e10972d83c71e7e94cd5d6e25689aca8d90c1b14c15aaed4465ee559b36a, 62035512 bytes.
Targeted offline report: PROJECTS=1/1, R541_PYTHON_BUILD=PASS, R541_TARGET_ROOTS_UNCHANGED=PASS, USER_PROJECTS=UNTOUCHED, 350158 ms. Full matrix NOT_RUN. APK 36970420 bytes, SHA256 139d3a334f84008621b771818994d02a1f731518a3fba3d1fe3644ee146bcd38. AAB 18297959 bytes, SHA256 91a5e4a231454d133c02a067d2f3d97482bb5eb80f04f45f05022a6bbd5bdd98. Export R541-python-stage-d651951d-3fbb-4c2b-9905-9391b5792f75-20f32f15-ad6f-444d-92f5-3a891a542c8d.zip, 55278804 bytes. Separate Termux verification transcript not supplied; do not claim independent digest or installation binding verification.

Operator runtime report:
```
=== R541 PYTHON DIAGNOSTIC ===
DEVICE=SM-S928B
SDK=37
DIAGNOSTIC_STARTED_MS=1796793959096
WORKER_ACTIVITY=BEGIN
WORKER_ACTIVITY=PASS
PYTHON_CLASS=BEGIN
PYTHON_CLASS=PASS
PYTHON_START=BEGIN
PYTHON_START=PASS
PYTHON_MODULE=BEGIN
PYTHON_MODULE=PASS
PYTHON_CALL=BEGIN
PYTHON_RESULT=APPFORGE_R541_PYTHON_42
PYTHON_APP_INTEGRATION=PASS
WORKER_EXIT=NO_MATCHING_RECORD
ORIGINAL_STUDIO_ACTIVATION=NO
```
Operator explicitly reports keyboard, portrait/landscape and safe area PASS. No measured inset geometry or screenshot provided. Fixed diagnostic has separate launcher and worker process; normal Python template restored to v191 behavior, not proven equivalent. v192 crash cause remains unknown. v191 Fast HTML FILE and HTTPS PASS also operator-reported; individual APK digests and exact geometry not supplied.

## Remaining release gates
Historical 10/10 basic results across versions do not establish a complete current-APK acceptance. Normal project dispatch against approved candidate, stable-only resolved dependency and source/license closure, signed immutable R2 manifest and byte readback, clean install/in-place upgrade/rollback, and final bound unified acceptance remain open. No motor changes or activation in this evidence-only commit.
