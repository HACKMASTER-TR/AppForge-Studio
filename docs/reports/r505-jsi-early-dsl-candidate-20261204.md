# R505 v661 — early AGP DSL candidate

Base R504 v660 df0e0fc7c235aeaa03d96b52a562e34c0042028e.
Operator build: 992/992 unit tests PASS, original signer, local APK PASS. AF-0000001034: R504_EXPO_NATIVE_APP=true, R503_JSI_STAGE=PASS, offline npm and prebuild PASS. AGP 8.11.0 failed during root build.gradle evaluation at line 68: AgpDslLockedException, It is too late to set buildStagingDirectory. Prefab was not reached. R504 relocation not physically accepted.
R505 restores :app exclusion in both late root callbacks; for explicit Expo Rust builds only, installs an init script before project evaluation, sets app layout buildDirectory early and registers AGP androidComponents.finalizeDsl for CMake staging. Scope is exact :app and project root. Existing R504 output export, private Prefab shim, JSI validation, signatures, packed module seals and offline admission remain. No download or module reinstall. Reference: https://developer.android.com/reference/tools/gradle-api/8.11/com/android/build/api/variant/DslLifecycle
Three added source-contract tests (expected 995), not a substitute for real AGP execution or device acceptance. Candidate build pending. MAIN_PROMOTION=NO.
