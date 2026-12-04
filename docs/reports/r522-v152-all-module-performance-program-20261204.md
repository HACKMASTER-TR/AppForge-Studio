# R522 v152 — all ten offline module performance program
Date: 2026-12-04. Base: R521 v151. No performance PASS claimed. R522 adds end-to-end monotonic job timing to the common DeviceBuildEngine worker and a catalog-complete acceptance plan. Timing starts before preflight and ends after terminal state/cleanup/lease release; preflight errors that never create a job are not covered. Existing R521 Expo deadline, source/signing/network contracts, module versions, release gates and caches unchanged. New Node contract checks coverage, order and telemetry placement; Android test count remains expected 1040, not run for R522 here.
 
## Research basis
- Android build speed: https://developer.android.com/build/optimize-your-build
- Gradle task cache: https://docs.gradle.org/current/userguide/gradle_optimizations.html
- Configuration cache constraints: https://docs.gradle.org/current/userguide/configuration_cache_requirements.html
- Expo prebuilt modules: https://docs.expo.dev/guides/prebuilt-expo-modules/
- Expo SDK58 Android Core precompile: https://expo.dev/changelog/sdk-58-beta
- Expo compiler cache: https://expo.dev/changelog/compiler-cache-for-builds
- Vite profiling: https://vite.dev/guide/performance.html
- Chaquopy wheels: https://chaquo.com/chaquopy/doc/current/android.html
- Chaquopy 17.1 configuration cache support (current pack is 17.0): https://chaquo.com/chaquopy/chaquopy-version-17-1-0/
- pip offline: https://pip.pypa.io/en/stable/user_guide/
- Cargo cache: https://doc.rust-lang.org/cargo/reference/build-cache.html
- CMake compiler launchers: https://cmake.org/cmake/help/latest/prop_tgt/LANG_COMPILER_LAUNCHER.html
- ccache: https://ccache.dev/manual/latest.html
- sccache: https://github.com/mozilla/sccache
- Android NDK host downloads: https://developer.android.com/ndk/downloads
- Android imported native libraries: https://developer.android.com/studio/projects/configure-cmake
- MinGW cross compile: https://www.mingw-w64.org/build-systems/cmake/

## Implementation sequence
1. R522 measurement and acceptance contract. Baseline historical physical matrix is not a cold-offline claim. New physical metrics pending.
2. Expo Core prebuilt feasibility: build exact pinned Expo SDK54/RN0.81.5 dependency closure in trusted environment; check ELF/ABI/API/STL/Hermes/Fabric, exact headers and native symbols, Gradle variant and packaging; no SDK58 binaries substituted. Preserve user custom native code. Reproduce and bound Clang frontend subprocess failures. Offline module installation only for required new binaries.
3. Shared runtime and Gradle stable project-private paths, verified immutable toolchain, bounded writable caches, atomic success-only publication, invalidate on source/dependencies/flags/toolchain/target/ABI. Existing typed transfer observation uses --no-configuration-cache deliberately; do not enable until compatible. No untrusted cross-project outputs or signing keys in shared cache. Preserve module seal.
4. Node, Python, Rust and Rust Android NDK targeted reuse. Evaluate actual host-compatible ccache/sccache before bundling. Cargo incremental and sccache may compete; compare.
5. Fast HTML preserve existing ~1s APK path; verify AAB and features; Linux runtime overhead tracked separately.
6. Windows Portable and Windows Native last. Real Windows execution required; no promotion from experimental/planned status by timing alone.

## Acceptance
See quality/acceptance/r522-all-module-performance-plan.json. Targets are proposals for representative fixtures, not measured results or arbitrary-project guarantees. No new downloads outside offline module manager; unknown dependencies fail clearly. No skipping compile/link/signing/integrity/required output verification. Test cold offline, warm, changed source, changed inputs, corruption, failed build cleanup, process termination, upgrade data preservation, and real artifact launch. Cache quota determined after baseline; no uncontrolled growth. No R2 or main modification.
