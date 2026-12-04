# R503 v659 — JSI path anchor candidate

Base R502 v658 9286d7db827a0be4135c6245929f3ed37e746813.
Operator local build 986/986 PASS, original signature retained. AF-0000001031 failed after 10m45s. Screenshot: Expo prebuild PASS, manual bundle and CXX staging PASS, then "Recovery yolu symlink içeremez", R169 cleanup and original postcheck timing. APK not published. Exact offending path not shown.
Source trace: next operation is stageReactNativeJsi, which used raw workspace path in strict RecoveryPathAnchor.check, unlike stageAndroidJni. Android platform alias is a strong hypothesis, not established physical evidence.
R503 applies existing narrow system alias normalization to JSI staging and standalone RN entry, retains strict checks on project and every destination ancestor and leaf, adds stage start/pass diagnostics. No changes to Rust toolchain, receipts, network policy, modules or cleanup. Three additional regression tests; expected 989. Local build and physical test pending. MAIN_PROMOTION=NO.
