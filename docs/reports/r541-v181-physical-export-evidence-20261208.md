# R541 v181 physical export evidence — 2026-12-08

Operator supplied report and screenshot at 13:46 Europe/Istanbul. App-reported fixed build matrix 10/10 PASS, R88 7/7 PASS, elapsed 3942904 ms (01:05:42). All eight root hashes and three non-APK inputs match v180. CI 48029358297 / 48029358412 success; source cbf4f2581901a8a89f3176d48e200d140190aa98. No device execution or activation claimed.

- Stage: stage-d651951d-3fbb-4c2b-9905-9391b5792f75
- Studio APK input: 6c7e023824e49f62ead90a16da28fe780ebde9d56e31af7091648eeda19b475b
- Export: R541-stage-d651951d-3fbb-4c2b-9905-9391b5792f75-2d4c7f50-c904-4f3a-a52f-854fab1426ab.zip
- Bytes: 579919277
- Screenshot shows successful destination readback verification, SHA256 7879cc7d0a7c25d8eb0b9ea4a824d542996473f4ad12cb92541b0e26f78aa941. Actual ZIP not supplied to reviewer; independent local archive verification pending.
- 13 outputs recorded: four APK, three AAB, two EXE, one each TXT, HTML, WASM, SO.
- FAST_HTML 586ms, LINUX_RUNTIME 8387ms, WINDOWS_PORTABLE 5183ms, ANDROID_CORE 327808ms, EXPO_REACT_NATIVE 1608815ms, NODE_WEB 43077ms, PYTHON_ANDROID 315764ms, RUST 44812ms, RUST_ANDROID_NDK 645167ms, WINDOWS_NATIVE 67511ms.
- Total wall clock 295591ms shorter than v180, observational only. Input verification 451635 + 424110ms; final archive publication 17ms excludes streaming performed during builds.
- Source inspection: Android Core warmup manifest has no launcher activity. KotlinProbe.verify exists but is not executed by exported APK; separate launchable fixture required. Python template MainActivity invokes Chaquopy appforge_entry.run and displays result; Expo fixture displays R88 42; Fast HTML marker APPFORGE_R539_HTML_42. Rust WASM answer() == 42; JNI library needs exact package/class harness. Windows last.
- UI screenshot shows blocked installation for several legacy module rows. Candidate build success is not production dispatch/activation proof; do not force activation or reset roots.
- PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN; R540_STABLE_CLOSURE=NOT_VERIFIED; R540_ACTIVATION=NOT_AUTHORIZED.

## Independent on-device archive verification

Operator screenshot 2026-12-08 13:50 Europe/Istanbul shows Termux R541_ZIP_SHA256=PASS, all 13 allowlisted artifact SHA256 checks PASS, R541_ARTIFACTS=13/13, R541_EXTRACTION=PASS. The supplied verifier also checked exact archive size/hash, fixed entry set, report input APK digest, and no activation authorization. The actual archive bytes were not uploaded to reviewer. This is operator-reported independent local verification of exported bytes, not target execution. Preserve v181 and extracted outputs. Next: offline Android installer and visible fixed marker for Fast HTML, Linux output witness, WASM invocation where locally available; no ADB, engine reinstall or activation. Android Core lacks launcher; JNI needs separate harness. Windows execution last.
