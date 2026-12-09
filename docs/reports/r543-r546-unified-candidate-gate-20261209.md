# R543–R546 unified candidate gate
No incremental APK installation for the operator. Preserve the existing v193 installation, original signature, user projects, active generations and production R2. Research and CI may produce isolated non-installable artifacts; one combined candidate APK only after all implementation and host gates. Physical acceptance follows on that exact APK, before production activation or R2 promotion.

| Module | Current declared lane | Next candidate gate |
|---|---|---|
| FAST_HTML | Embedded SDK26/37 APK/AAB | Exact final source template, FILE/HTTPS and UI |
| LINUX_RUNTIME | Verified Ubuntu / Termux PRoot | Signed apt/Termux closure and real standalone execution |
| ANDROID_CORE | SDK37.0, BT36, JDK17, Gradle9.3.1/8.14.3 | Coherent newer SDK/JDK/AGP/Gradle/Kotlin compatibility and signed artifacts |
| NODE_WEB | Node26.14.0 npm12.2.3 | Refresh verified stable sources; normal split build |
| PYTHON_ANDROID | Python3.12 Chaquopy17.0.0 | Chaquopy17.2 study, normal Python template, pinned wheels |
| EXPO_REACT_NATIVE | Expo54 RN0.81.5 | Expo58.1.2/RN0.88.2/React/DOM19.3.0 resolved; gensync beta blocker, native/Hermes/TurboModule |
| WINDOWS_PORTABLE | Fixed v1 host | Electron45.6.2 + ASAR4.3.4 + AdmZip0.6.1; 23 stable npm entries, directory-host experiment first, portable launcher and relocation remain blocked |
| WINDOWS_NATIVE | CMake4.5.1 Ninja1.13.2 MinGW POSIX | Signed apt compiler/runtime closure and actual PE execution |
| RUST | 1.100.1 | Current stable publisher verification, WASM and Cargo offline |
| RUST_ANDROID_NDK | NDK27b / CMake3.22.1 | New coherent ARM64 host NDK/LLVM and JNI exception/alignment |

R543 latest lock study 48255603241 completed successfully as research: ASAR candidate lock SHA256 738555a7ec8af163647434dddd5ac99e8a9b4c2056f8703541957da490efed35. Packager/Builder remain blocked by postject. The new Windows CI reuses this exact lock, installs with scripts disabled, uses the official Electron archive with publisher checksum, packs unchanged host JS with ASAR, tests a synthetic payload carrier and two real Windows directory-host launches. This is NOT a portable executable or a signed production release. CI pending.

R544: measure same-device cold/repeat build time, peak temporary storage, persistent actual allocated bytes; retain rollback and unchanged roots. 12 GB is a target, not a deletion quota. R545: exact candidate signature, in-place upgrade, 10/10 matrix, normal-route acceptance and runtime/keyboard/safe-area checks; no requirement to retest unchanged historical evidence before candidate is ready, but exact final generation must pass. R546: verified immutable R2 candidate objects, signed catalog, explicit atomic activation and rollback. No automatic activation. Strict stable-only blockers cannot be waived by CI success.

## ASAR research correction
First Windows run 48256624288 failed at first launch (90s timeout); 23-package npm install, ASAR creation, Electron archive and fixture append completed. Source inspection identifies a concrete fixture defect: the synthetic carrier was 64 zero bytes, but readPayloadMetadata requires leading MZ. Startup errors in existing main.cjs show a modal dialog, consistent with timeout; no runtime trace was captured, so exact observed blocking event is not established. Correct the fixture header, retain real parser validation, add a Node parser preflight, redirect Electron stdout/stderr, and kill only the failed research process tree. No production host source, security settings, pin or APK changes. Rerun required; directory-host acceptance is still open.

## Unsigned portable launcher research
Directory-host CI 48257309580 passed, including parser, both launches, LocalStorage and IndexedDB, cleanup. Added isolated C# framework launcher research: official Electron/ASAR directory archived as ZIP, SHA256 compiled into launcher, bounded ZIP extraction, AppForge v1 project footer and header unchanged, unique extraction directory, runtime start with original portable path and cleanup. CI compiles using Windows framework compiler and tests two launches of the same unsigned EXE in different paths. The new host is NOT production-pinned, and .NET Framework prerequisite, signed PE certificate table handling, icon patching, adversarial extraction, crash recovery, concurrent launches, runtime binary/license closure and actual operator acceptance remain open. No Android packaging or active R2 change. Existing Windows host remains intact.

## Portable research compiler correction
Run 48268769526: directory host checks completed; legacy Framework csc failed with CS1504 for R543Launcher.cs and RuntimePin.cs before a launcher could be built. Both paths were assembled using mixed slash separators. Use literal existing-file native FullName, native absolute output and response paths, and quoted response-file entries; preserve compiler response evidence. Normalize actual and expected portable path comparisons to native absolute paths. No compatibility or security bypass. Portable execution remains unverified until new CI succeeds.

Run 48286251912: compiler path fix passed C# compilation (execution reached base host assignment). PowerShell rejected `$host` because `$Host` is a read-only automatic variable. Rename the local file path variable throughout the study to `$portableBase`. No launcher or production source change. Portable execution still pending.

## Signed portable research
Run 48287194253 passed unsigned single-file EXE, relocation and persistence. Added PE32/PE32+ security directory parser to locate project footer before an EOF certificate table with at most seven zero padding bytes; strict table bounds and certificate-record lengths. The parser does not establish signature trust. CI signs a separate copy with a disposable self-signed code-signing certificate and validates with SignTool /pa and Windows Authenticode status in the isolated runner; removes the exact temporary certificates/private key; then runs the signed copy as a third persistence launch. No production key, timestamp, release artifact or trust claim. Real signing integration, icon compatibility, malformed input and cleanup gates still open. Microsoft PE format reference https://learn.microsoft.com/en-us/windows/win32/debug/pe-format .

Run 48287805800 was cancelled at its 30-minute job limit, after both carrier parser markers and before any signing result. Exact blocked command is unknown (prior version did not log individual certificate stages). Isolate signing in noninteractive Windows PowerShell 5.1 with explicit software RSA provider, stage evidence, 180-second child timeout and process-tree termination; preserve strict SignTool and Authenticode verification, no bypass. A timed-out worker may leave a temporary certificate only in the disposable CI runner; no release key or artifact. This change is diagnostic, not a verified signing fix.
