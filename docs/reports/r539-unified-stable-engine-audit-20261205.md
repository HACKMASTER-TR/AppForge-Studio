# R539 unified stable engine audit

## Baseline and evidence

- Source: `origin/candidate/r537-af1061-cache-io` at `ef4ab78550b997d6802e6c4555a6a538a17fc275`. Candidate worktree started clean at this revision.
- R537 host reference: `node --test tests/r537-native-cache-copy.test.cjs` passed 1/1 on x86_64. This exercises the cache copier.
- R537 records AF1061 and an Expo native compiler crash at the AccessibilityAction parse site with Ubuntu Clang 18.1.3. See [R537 report](r537-af1061-compiler-blocker-20261205.md).
- R538D: user-reported physical evidence is LIBUNWIND=PASS, CLANG21_COMPILE=PASS, NDK_LINK=PASS, ELF64 AArch64 DYN, EXIT_CODE=0. This is the scope of the compiler/link probe. Raw logs and full Expo/RN acceptance are pending.
- R539 physical evidence, user-reported from v158/684 built at `751029dbc04c1e121f6b05e94a0cf351cb10d319`: 1,070 JVM tests passed, zero skipped; the unified APK signer and APK Signature Scheme v2 passed.
- The on-device offline build matrix produced and hashed artifacts for FAST_HTML (APK), NODE_WEB (HTML), and WINDOWS_PORTABLE (EXE). This is 3/10 build and artifact checks. Physical artifact execution was not run.
- ANDROID_CORE, PYTHON_ANDROID, and RUST_ANDROID_NDK failed record validation before tool execution. The old R539 path required an R87 packed record; the report did not identify which record was missing or invalid. LINUX_RUNTIME used the ANDROID_CORE clone path and failed before producing an artifact.
- EXPO_REACT_NATIVE passed the Ninja namespace and CMake ABI checks before the Node executable failed to launch. RUST could not launch Cargo for the WASM fixture. WINDOWS_NATIVE lacked the pinned executable CMake/Ninja pair. These observations establish tool availability failures in the tested roots; they do not identify the installed package generations or verify candidate R2 assets.
- The follow-up source routes unpacked, sealed owners through the existing disposable verified clone, uses the Linux module's own root, reports invalid record names and checks pinned Expo Node and Rust host tools explicitly. The device must rerun the matrix before any additional physical PASS can be claimed.

## Dependencies visible in source

| Component | R537 source pins | Upstream release observation on 2026-12-05 |
| --- | --- | --- |
| LLVM, Clang, LLD | Ubuntu ARM64 18.1.3 for Expo | [LLVM 23.1.7](https://github.com/llvm/llvm-project/releases/tag/llvmorg-23.1.7) |
| Android NDK | r27b / 27.1.12297006 | [r30](https://github.com/android/ndk/releases/tag/r30) |
| Android SDK | API 37.0 r02, API 36 r02, Build Tools 36 | [API 37.2 and Build Tools 37.0.0](https://dl.google.com/android/repository/repository2-3.xml). Linux command-line tools 24.0 are listed separately. |
| JDK | Temurin 17.0.20.1+1 | [Temurin 27.0.1.1+4](https://github.com/adoptium/temurin27-binaries/releases/tag/jdk-27.0.1.1%2B4). The shared device Gradle lanes use the new Temurin [17.0.21.1+2](https://github.com/adoptium/temurin17-binaries/releases/tag/jdk-17.0.21.1%2B2) patch to retain major-version compatibility. |
| Gradle | 9.3.1 and 8.14.3 | [9.9.3](https://services.gradle.org/versions/current) |
| AGP | 9.1.1 for the Studio application | [9.5.3](https://dl.google.com/dl/android/maven2/com/android/tools/build/gradle/maven-metadata.xml) |
| Kotlin | Compose plugin 2.4.10 | [2.5.0](https://github.com/JetBrains/kotlin/releases/tag/v2.5.0) |
| Node.js / npm | 22.23.3 and its bundled npm | [Node 26.14.0](https://nodejs.org/dist/index.json) and [npm 12.2.3](https://registry.npmjs.org/npm/latest) are pinned in R539. The module center overlays the verified npm archive inside the staged Node installation. |
| Expo, React and React Native | Expo 54.0.22, React 19.1.0, RN 0.81.5 in the pinned Expo lock | [Expo 58.1.1](https://registry.npmjs.org/expo/latest). Its bundled native modules specify React 19.3.0 and RN 0.88.1. |
| Hermes | Android runtime resolved through the RN Gradle integration | [RN 0.88.1](https://registry.npmjs.org/react-native/0.88.1) pins hermes-compiler 260318099.0.5. Confirm the paired Android runtime artifact and ARM64 execution. |
| Python and Chaquopy | Ubuntu Python 3.12.3, Chaquopy 17.0.0 | [CPython 3.15.2](https://www.python.org/downloads/release/python-3152/). [Chaquopy 17.2.0](https://repo.maven.apache.org/maven2/com/chaquo/python/gradle/maven-metadata.xml) is published. Supported Python versions require separate verification. |
| Rust and Cargo | Rust toolchain 1.85.1 | [Rust 1.100.1](https://static.rust-lang.org/dist/channel-rust-stable.toml) |
| CMake | Google SDK archive 3.22.1 and Ubuntu 3.28.3 | [4.5.1](https://github.com/Kitware/CMake/releases/tag/v4.5.1) |
| Ninja | Ubuntu 1.11.1-2 | [1.13.2](https://github.com/ninja-build/ninja/releases/tag/v1.13.2) |
| MinGW-w64 | Ubuntu 11.0.1-3build1 and GCC 13.2 POSIX | [14.0.0 source release](https://sourceforge.net/projects/mingw-w64/rss?path=/mingw-w64). Still requires a host compiler, binutils and target runtime closure. |

These are release observations. The selected versions need coherent compatibility tests and verified binary archives with SHA-256 pins before any promotion.

Baseline inventory inputs include the 353 rows in `apt-module-packages-v1.tsv`, 735 package entries in `r88-expo-package-lock.json` including the root, the verified toolchain archive catalog, Rust host and target manifests, Gradle build files, Maven cache receipts, fixture lockfiles and the Windows host lockfile. These inputs do not establish the exact contents of installed device modules or of the current R2 generation.

The module center has ten IDs: FAST_HTML, LINUX_RUNTIME, ANDROID_CORE, NODE_WEB, PYTHON_ANDROID, EXPO_REACT_NATIVE, WINDOWS_PORTABLE, WINDOWS_NATIVE, RUST, and RUST_ANDROID_NDK. The real-project matrix must cover each module's consumers, including Android JNI/CMake, Expo Hermes and TurboModule, WASM, and native and portable Windows artifacts.

## Acceptance dependencies

- R2: collect the versioned candidate object manifest and verify hashes, sizes, signed upstream metadata and the package dependency closure. Stage the candidate under immutable keys with the production catalog untouched.
- Verify one module-center update followed by offline cold and repeated builds, with no network attempts or module preparation during builds. Capture storage and duration deltas against R537 on the same device and fixture.
- Compare the original release signing certificate and application ID against the single candidate APK. Verify on-device update and data retention using the system package installer without ADB.

## Candidate implementation and evidence

| Module | Source dependency edges | Candidate state |
| --- | --- | --- |
| FAST_HTML | Embedded verified APK/AAB templates | Existing template path retained. Android build and runtime acceptance pending. |
| LINUX_RUNTIME | Verified Ubuntu rootfs, signed apt indices and package closure, PRoot | Existing runtime retained. ARM64 LLVM 23.1.7 source build recipe added. Host compilation of that recipe is pending. |
| ANDROID_CORE | Linux runtime, Google SDK/NDK archives, JDK, Gradle, AGP and Kotlin Maven graph | API 37.2, Build Tools 37, JDK 27 and Gradle 9.9.3 archives staged as references. Temurin 17.0.21.1 is active in both host archive pins. SDK, AGP and Gradle remain on the R537 compatibility lane. APK/JVM acceptance remains open. |
| NODE_WEB | Linux runtime, Node archive and bundled npm, project lock/cache | Node 26.14.0 and npm 12.2.3 pinned for the module and consumers. The real Node/WASM fixture built on x86_64 with the socket filter. npm 12.2.3 also replayed the Node fixture offline. |
| PYTHON_ANDROID | Android core, Ubuntu Python and pip, Chaquopy plugin and ABI-specific wheels | Active chain is R537. Python/Chaquopy compatibility and wheel closure pending. |
| EXPO_REACT_NATIVE | Android core, Node web, Android NDK, ARM64 compiler/sysroot, Expo/RN/Hermes and Maven/npm locks | Node changed. Expo 58.1.1 lock resolution includes Babel's `gensync 1.0.0-beta.2`; held outside the active installer. Current Expo 54 lock also contains that inherited prerelease. No stable-only acceptance. |
| WINDOWS_PORTABLE | Verified fixed Windows host and web payload | Host reference remains R537. Physical run and relaunch pending. |
| WINDOWS_NATIVE | Linux runtime, MinGW POSIX, GCC/binutils, CMake and Ninja | CMake 4.5.1 and Ninja 1.13.2 added for both Linux host architectures. Signed Ubuntu MinGW POSIX remains in use. The module installer exercises the CMake/Ninja PE fixture before readiness. Physical ARM64 and Windows execution remain pending. |
| RUST | Linux runtime, Rust/Cargo/host std and WASM std, optional pinned crates | Rust 1.100.1 active pin. Verified Linux installer, replay and real Node/WASM fixture exercised on x86_64 with `WASM_ADD=42`. |
| RUST_ANDROID_NDK | Rust, Android core, Android std, isolated compiler and Android sysroot | Rust 1.100.1 target retargeted. x86_64 hosted NDK r30 linked real JNI and C++ exception fixtures as ELF64 AArch64 DYN. JNI export and 16 KiB LOAD alignment verified. Active ARM64 host NDK integration still uses r27b. |

- The local R2 candidate manifest lists 25 unique objects, 2,370,056,052 bytes. Manifest generation verified archive hashes before and after local staging. The output is a reference inventory with promotion disabled. It does not authorize installation or upload. See [object manifest](../../quality/acceptance/r539-staged-objects.json).
- R539 selects original identity via the existing signing profile and opts in to versionCode 684. An explicit local packaging mode emits the candidate unsigned for detached original-key signing. Physical certificate and in-place data retention remain pending.
- The ordinary device build selects offline mode and requires a preinstalled Gradle distribution. Module-center and explicitly consented isolated project preparation retain their download facilities. Offline package-manager work on disposable project sources and some cache restoration still occur, so zero runtime module preparation is unverified.
- Existing R537 copy/cache logic and storage budget policies remain in place. Measured device occupancy, safe cleanup of superseded toolchains, and the 12 GB target remain open.
- The Termux collector takes a directory of approved fixture drivers and exports. A driver at `<MODULE>/run` receives a fresh report directory and records the real artifact and runtime evidence there. Drivers use in-app builds or the existing isolated test flow appropriate to the fixture. A zero exit is marked for review. Missing drivers remain NOT_RUN. Put any raw R538D evidence in `r538d.log`.

## Cloud checks

- Node 26.14.0 focused tests: 70 passed. Full Node regression run: 1,179 passed, 64 failed. R537 comparison: 1,174 passed, 68 failed. The 64 current failures also occur at R537.
- Python regression run: 117 passed. Second Brain snapshot contract: 20 passed. R534A streaming reference passed with umask 022. With Cloud's stricter umask, the reference expects mode 755 but observes 700.
- Android Gradle offline build initially failed on unseeded plugin dependencies. Cloud HTTPS proxy configuration, an official Maven repository route, and a locally assembled SDK let Gradle configure the app. No signed APK was produced.
- The Termux collector can also verify supplied `original.apk` and `r539.apk` with an already installed `apksigner`. It records certificate and file digests for review. On-device update and user data retention require physical validation.
- The official npm registry audit checked 711 distinct package names in the Expo 54, Expo 58 resolution study and Windows Portable lockfiles. 706 latest tags were stable; five were prereleases. Stable fallback versions were found for four of the five and require compatibility validation before lockfile adoption. Windows Portable uses postject 1.0.0-alpha.6, with no stable upstream version recorded.
- CMake 4.5.1 and Ninja 1.13.2 built the app’s native C target from the checked-out source using the x86_64-hosted Android NDK. The result is an ELF64 AArch64 shared object. This verifies the host reference compilation and linker route.

## Device evidence automation

The debug Storage screen runs fixed fixtures inside AppForge after the user starts
the check with Android networks off. It reuses the R88 packed-clone matrix,
adds a Fast HTML APK and verified Windows Portable payload, and runs a Linux shell
fixture in a verified Android Core clone. The Android, Python and Expo fixtures
request APK and AAB and validate both archives. The report records artifact sizes,
digests and elapsed time. Termux imports the clipboard report and never runs
fixture executables or reads AppForge private storage. Clipboard results identify
app-reported builds. Device launch, Windows launch, standalone Linux Runtime,
and all-engine offline acceptance remain open.

Two CommonJS fixture suites are now loaded correctly under the quality suite's
ESM configuration. Their 14 assertions pass. The broader run with the host JDK
had 45 failures, including a snapshot check observed while the source was being
edited. Snapshot verification was rerun after the edits.

## v159 / 685 second physical evidence (user reported, 2026-12-05)

- Build artifact evidence remains 3/10: FAST_HTML, NODE_WEB and WINDOWS_PORTABLE, with all three SHA-256 values matching v158. Target execution remains NOT_RUN. The sum of ten reported per-fixture durations is 657,234 ms (10m 57.234s); not a measured whole-session wall clock. Original user projects were untouched.
- EXPO_REACT_NATIVE, RUST, WINDOWS_NATIVE reconstructed their packed seals but failed on pinned tools; Android Core, Python and Rust NDK failed on the active-clone path with unspecified reasons. Standalone Linux was incorrectly resolved to an isolated namespace instead of the shared runtime.
- Follow-up v160 fixes the shared runtime path, retains the complete seal admission, reports stable seal rejection codes, rejects definitely absent fixed pinned tools before a large clone, and checks pinned Node/npm/Rust versions in strict evidence. No tool acquisition, migration, reseal, production R2 update or runtime acceptance is claimed by this change. An old receipt or package mismatch still requires a separately reviewed staged migration through the module center.

## v160 / 686 third physical evidence (user reported, 2026-12-05)

- Strict pinned-tool evidence: 2/10 artifact builds (FAST_HTML and WINDOWS_PORTABLE, unchanged artifact hashes); 8/10 blocked. NODE_WEB v158/v159 output did not establish the pinned Node version. The v160 fixed-path preflight rejects it before a clone; it does not establish that legacy Node builds ceased working.
- Linux shared root: generation seal missing or invalid. ANDROID_CORE and PYTHON_ANDROID: generation seal mismatch. Expo and Node Web: pinned Node path missing; Rust and Rust Android NDK: pinned rustc path missing; Windows Native: pinned CMake path missing. Presence preflight is not a full inventory of all missing tools.
- Sum of reported fixture durations: 52,434 ms, versus 657,234 ms in v159. This is early rejection, not successful build acceleration. Packed availability 4/7; user projects untouched; target execution NOT_RUN. No main or production R2 promotion.
- Next admission gate: read-only R78B seal diagnosis for active mismatches (timestamp hints only, historical manifest unavailable), installed module-center state, then a verified staged migration plan with preserved old roots and CAS. Do not reseal mismatched roots or wipe modules to obtain PASS. No new APK requested merely for another identical matrix run.
