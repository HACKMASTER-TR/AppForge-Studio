# R541 runtime acceptance and stable closure plan

2026-12-08. Baseline: [v180 operator evidence](r541-v180-physical-build-evidence-20261208.md). Candidate roots must remain immutable and unselected. No ADB, uninstall, data deletion, force reseal or direct activation. Windows execution last. Retain original package/signature. All ten engines remain one unified candidate.

## Confirmed blocker

R539DeviceEvidence.kt deletes each temporary fixture workspace in finally. R88ProjectMatrix.kt hashes files inside the build callback and returns a row; R87PersistentContent.projectEvidenceCopy deletes the workspace in finally. Therefore the v180 report is retained but the 13 generated binary/text files are not retained by this code path. No attempt to recover deleted files or read private app storage from Termux. Existing FileProvider exposes only cache/apk-installer; do not broaden to all app files. The old physical acceptance shell tool requires ADB and does not meet current operator requirements.

## Gate 1: fixed artifact handoff (implementation pending)

Add explicit opt-in candidate-only output export with fresh attempt ID, per-engine allowlisted filenames and bounds, streaming hash/size check, copy before workspace cleanup, atomic publication of complete output manifest, and explicit Android Storage Access Framework export. Never archive toolchain roots, user projects, credentials or logs outside the fixed allowlist. Remove incomplete owned temporary exports, preserve earlier completed exports. Bind each exported artifact to exact candidate ID, installed Studio APK digest and input hash set. Reverify before and after testing; no activation authority. Changing the APK invalidates old full-matrix acceptance for the new APK; do not silently combine old and new reports. Support an explicitly labeled diagnostic targeted run if needed, without marking it a full matrix. No routine module reinstallation. Keep the R540 no-manual-stop policy and system cancellation protections.

## Gate 2: real target execution

| Engine | Output | Required witness |
|---|---|---|
| FAST_HTML | APK | Android installer and displayed APPFORGE_R539_HTML_42 |
| LINUX_RUNTIME | TXT | Fixed shell already executed in v180; rebind output hash and exact APPFORGE_R539_LINUX_42; interactive dispatch separate |
| NODE_WEB | HTML | Open exported page offline and verify expected fixture DOM |
| ANDROID_CORE | APK + AAB | Review fixture launcher/expected behavior; if not launchable add a fixed launchable fixture; install APK without ADB; AAB structure/derived APK execution separately |
| PYTHON_ANDROID | APK + AAB | Launch fixed Android fixture and prove actual Python invocation; packaging alone not enough |
| EXPO_REACT_NATIVE | APK + AAB | Offline Android launch, visible R88 42; Hermes and native runtime witnesses separately |
| RUST | WASM | Instantiate exact exported WASM in offline runtime and assert answer() == 42 |
| RUST_ANDROID_NDK | SO | Android JNI harness on ARM64/API>=26 invokes exact hashed SO and asserts answer 42; no direct SO launch |
| WINDOWS_PORTABLE | EXE | Windows host offline launch of fixed HTML marker, close and relaunch |
| WINDOWS_NATIVE | EXE | Windows x64 offline launch and actual exit code 0 |

Use explicit operator action for Android installs and Windows launches. APKs must be verified and signed as needed; distinct fixture package IDs or documented collision-safe handling, never uninstall the Studio app. AAB is not directly executable. Record actual artifact digest, target model/OS/ABI, expected/actual result and PASS/FAIL/NOT_RUN for each engine. Do not infer execution from ZIP or ELF inspection. No execution claimed yet.

## Gate 3: stable dependencies and licensing

The R539 audit explicitly distinguishes current pins from newer upstream observations. Its source lists Android NDK r27b, Gradle 9.3.1, Expo 54 / RN 0.81.5, inherited gensync beta and other unresolved compatibility dependencies. These are historical source observations, not a fresh upstream audit. Obtain exact installed and resolved inventories, verify upstream stable releases and compatible versions, reject beta/RC/nightly per operator rule, record source/license closure for each redistributed component. No blanket latest-stable assertion from a 10/10 build report. Any dependency changes require new sealed candidate and full acceptance.

## Gate 4: production dispatch and activation

R540MigrationStage.reviewBuildEvidence verifies a matching diagnostic but explicitly is not an activation credential. R540SelectionStore implements guarded pointer select/rollback, not sufficient authorization or proof of normal build routing. Implement and test production dispatch against the exact approved candidate, atomic activation and rollback, preservation of user data and previous engines, failure recovery. No production activation until all gates pass.

## Gate 5: performance

Separate clone/restore, pre/post input hash, shell, packaging and end-to-end timing. Baseline total 4238495 ms; input verification 501774 + 481477 ms; Expo shell 361630 ms vs fixture 1865308 ms. Optimize only verified unchanged inputs; never skip seal checks. Measure cold/repeated runs and actual storage, not free-space delta as installation size.

Current state: baseline evidence recorded; artifact handoff design documented; implementation and physical execution NOT_RUN; stable/license closure NOT_VERIFIED; activation NOT_AUTHORIZED.

## v181 implementation

Opt-in checkbox retains exact fixed artifacts before disposable workspace cleanup. Candidate-only private ZIP, per-engine allowlist, byte limits, SHA-256 matching report, complete 13 entries plus evidence and checksum list, final input revalidation, atomic publication, previous exports preserved. Android CreateDocument explicit export, destination readback SHA-256 check; failed external partial output is not accepted and private verified archive stays intact. No rootfs, project sources, credentials or activation. CI and device verification pending. Android/Windows execution harnesses are separate later gates.

## v181 physical export acceptance

See [operator evidence](r541-v181-physical-export-evidence-20261208.md). 10/10 build and operator-reported destination ZIP readback PASS; independent ZIP verification and target execution pending. Android Core fixture has no launcher and requires separate runtime fixture. No new APK or motor changes.

## v182 targeted Fast HTML runtime diagnosis

Operator Termux: 13/13 SHA PASS, Linux fixed shell output matches, WASM execution returned 42. Fast HTML launched to blank dark screen; duration not established. Extracted APK config and HTML exact: LOCAL/index.html, localHttpsAssets=false, backgroundColor #07101F, splash=true, LAN false, JS true, offline cache true, expected marker present, digest matches. Source legacy Uri.Builder omits authority; canonical file:///android_asset/ is documented Android asset path; physical causality not proven. Change only legacy file URI construction to explicit empty authority (no security relaxation, no global HTTPS origin switch). Preserve fixture HTML/default settings; add focused debug-only SAF APK export with distinct package, exact hash/readback, offline checks, cleanup. No full matrix rerun for this targeted probe, no production authorization; eventual new APK/template input binding requires full revalidation. No other motor or root changes. CI and physical confirmation pending.

### v182 CI harness correction

Run 48045018877 job 147403843340 stopped in HTML bridge routing regression (javac, AppForgeLocalAssets.java:20). Existing Android Uri.Builder test double lacked authority(String); no APK compilation yet. Correct mock to preserve nullable authority and encode path, add assertions for actual HTTPS entry builder and no-authority file URI. Keep runtime patch and v182/708 unchanged; no test disabled. Replacement CI pending.

## v183 diagnostic-only paired routes

User v182 signed APK report 98515b82083be22cd12941e30e847f6d603bc3e52cfd9b44247c31c8781f2d82, original signature PASS; subsequent blank test screenshot (2026-12-08 14:12 local). Canonical file URL hypothesis did not resolve observed rendering; exact installed fixture hash and duration not supplied. v183 builds two fixed isolated packages, same HTML and defaults, file vs existing HTTPS asset routing (minimal valid empty WASM module only selects existing route). Native diagnostic dialog after 8 seconds with JS callback timeout, configuration, asset open, requested URL, main frame start/finish/error/commit events, DOM marker and computed style/viewport. No blanket route migration, no permission relaxation, no motor reinstall or activation. Native report does not establish visual PASS. No changes to nine other engines; existing v181 exported archive retained. CI and physical tests pending.

## v184 native-first diagnostic gate

Operator v183 reported two zero-byte SAF placeholder files; distinct (1) files verified valid with exact template DEX and diagnostic marker, FILE SHA256 ae9afd6d70de845d9f5db5d881849fa1381b9c5d3daf21583ede7ea0ecb2293c, HTTPS SHA256 58851b40da1ed74955b883bceb34fc4c5744c6cfb757ba21e79536ed54211c95. Both still blank after correcting names. Termux pm path returned no output (package visibility not proven), am start emitted starting intent only; operator reported blank. Actual installed DEX not independently verified. v184 uses fresh isolated packages and native TextView + explicit native dialog BEFORE constructing WebView; diagnostic timers anchored to native decor, initialization exceptions reported. Source contract and mock native-start regression added. Diagnostic-only probes no longer enforce airplane mode, are explicitly NOT_RUN for offline acceptance, suggested filenames include UUID suffix to avoid stale empty placeholders. Formal R540 offline matrix unchanged. No root or other engine change; no activation. CI and physical verification pending.

## v185 durable WebView probe trace

Operator supplied v184 screenshots show native startup dialog on both exact package IDs htmlprobe184file and htmlprobe184https; after WebView start dark blank screen remains. Native Activity/UI proven; exact WebView stage and renderer/DOM not yet proven. v185 keeps production behavior unchanged; fixed new packages offer minimal WebView loadDataWithBaseURL with no AppForge bridge or asset routing, or full prior path. Bounded private cache trace records checkpoints with synchronous writes; previous attempt displayed before new WebView construction, permitting recovery after force-stop of test fixture only (no data clearing). No network restriction for diagnostic; no formal offline acceptance or activation. No other engine changes. CI and physical verification pending.

## v186 common safe-area policy (operator requested all engines)

Operator v185 reported marker collides with notification panel. Screenshots white blank; marker observation operator-reported, not independently visible. Candidate defect in TinyHtmlActivity: no inset viewport sizing in normal mode, unlike existing legacy wrapper/Python partial handling. v186 fits WebView inside FrameLayout using system bars, cutout and IME on API30+, preserves explicit fullscreen (cutout/IME only); older platform default decor. Legacy HTML/URL/Node/PDF wrapper gets cutout+IME coverage and avoids pre30 double padding; Python template explicitly owns modern insets. Fixed Android Core fixture now launchable and executes existing KotlinProbe with 42; fixed Expo fixture patches only its known generated MainActivity after prebuild, no new package deps; Rust JNI example screens get same insets. Headless Linux, standalone Node HTML, WASM/SO and Windows outputs have no Android Activity; no Android padding applied there. Imported native/RN project UI remains user-owned and is NOT automatically rewritten; global policy coverage for user-generated RN/native project scaffolds requires separate review. No rootfs edits or engine reinstalls, previous archives unchanged. New fixtures require new build/physical evidence; focused HTML first, no full matrix until targeted check. Source/mock CI pending, physical acceptance pending. Not a confirmed fix for missing diagnostic dialog or full screen rendering.

### v186 CI harness correction

APK run 48060527662, job 147457109078, failed at HTML bridge routing regression (javac: TinyHtmlActivity.java:258, missing FLAG_FULLSCREEN in shared mock WindowManager.LayoutParams). Independent regression run 48060527580 succeeded. Add the real Android flag value 1024 to the shared test double; assert normal system-bar visibility and fullscreen cutout/IME mask on modern APIs and no manual padding listener on older APIs. Production code unchanged, version remains v186/712, no tests disabled. Replacement APK CI and physical acceptance pending.

## v187 contrast and stable inset witnesses

Operator v186 signed APK report original signature PASS; screenshots show centered readable APPFORGE_R539_HTML_42 in minimal WebView and nearly black text near the upper-left on dark full WebView. Both supplied screenshot sets look alike; exact route not independently established. Content rendering demonstrated; physical safe-area and full acceptance remain unproven. Fixed fixture previously had no CSS foreground/background or viewport declaration; explicit dark/white contrast, viewport, top/bottom witnesses and optional keyboard input now identical in targeted and full matrix fixture. No CSS changes to user HTML or imported projects. Owned Android surfaces use getInsetsIgnoringVisibility for bars/cutout and visible getInsets for IME with per-edge max, fullscreen still excludes bars in TinyHtmlActivity; prior v186 scope limits unchanged. Mock tests exercise keyboard open/close and stable system bars. Do not infer success from screenshots without top/bottom and real physical checks. No engine reinstall, no activation; CI pending.

## v188 consolidated runtime fixture correction

Operator evidence from the old R541 export: Linux text marker and Rust WASM 42 passed; Node HTML rendered in browser; Python Android showed its runtime-ready label; Rust Android NDK ARM64 hash, native load and answer 42 passed via ctypes (JNI app integration NOT_RUN); Windows Native hash and exit 0 passed; Windows Portable hash and native launch passed, dark-on-dark HTML marker barely readable; old Android Core APK had no launcher; Expo Activity resumed and Hermes native load passed but visual marker not established. v187 targeted FILE and HTTPS both displayed the explicit marker and keyboard-adjusted footer, normal status-bar visible geometry not conclusively tested. These observations apply to their respective actual artifacts and are not a new candidate-wide acceptance. v188 changes fixed Expo App.js to explicit high-contrast flex layout, keyboard input and top/bottom witnesses, plus its fixed Activity inset logging and resize mode. Windows Portable fixed page gets equivalent visible content; Android Core existing launcher/Kotlin marker gets explicit contrast. No user HTML/CSS or imported source rewriting, no changes to sealed motor roots. Node Android wrapper, JNI app integration, physical status-bar/cutout/rotation tests and new v188 full evidence remain open; source/CI not equivalent to physical execution. Keep all activation gates closed; regenerate the bound matrix/export using the existing prepared stage, not a fresh download. The v187 targeted HTML diagnostic identities are retained because their code is unchanged.

## v188 physical baseline and v189 integration implementation

Operator v188 signed APK SHA256 765184fe38ee6737ca5b1f0ea30e20b844b3e82dcbad1d3ac4e257a2ed14d638, original signature PASS. Same stage d651951d-3fbb-4c2b-9905-9391b5792f75; 10/10 fixed offline matrix PASS in 4223098ms; all eight roots unchanged; export 579929954 bytes, 13/13 independently verified with Studio binding. Operator screenshots Android Kotlin 42, Expo R88 42 plus keyboard/visible footer, Python runtime-ready result, Fast HTML marker plus keyboard/visible footer, Node bare HTML in two viewers. Windows Portable and Native PASS operator-reported; exact new screenshot/exit transcript not supplied. Rust WASM and NDK ctypes each 42, Linux text matches, JNI integration NOT_RUN. Basic output acceptance only; visible status-bar/cutout/rotation and independent offline target execution not complete. Node CSS absent in fixed fixture, not a motor crash. v189 fixed Node fixture adds explicit contrast and top/bottom/keyboard witnesses. Share actual normal wrapper project generator, not substitute Fast HTML. Two additional fixed APKs produced in a fresh verified Android Core candidate clone after base matrix success: Node wrapper with exact built HTML and local HTTPS config, Rust JNI harness with exact ARM64 SO bytes and actual Java Native.answer symbol. APK signatures and embedded bytes checked; archive now requires 15 output entries plus two metadata files and explicit integration build proof. No source change to user projects, no stage reseal, no motor download, no activation. Full CI, physical execution, normal dispatch, stable dependency/license closure, signed R2 publication and fresh installation/rollback remain open. Existing archives retained; v188 prior evidence not silently upgraded to v189.

## v189 physical result / v190 focused retry

Operator v189 signed SHA256 9f9578d582aab8d9b0fa8e96826a08e12648fdc3f6d43ad7fe3cd6fa358f8309, full matrix 10/10 PASS in 3890130ms, integration rejected within 6ms at R541_INTEGRATION_INPUT before clone/build. All eight root digests equal v188. Node HTML sha e97e5afc2763856d5b9bbe99d4384816f7c3636275a07240e1f9da9d62a31499 and Rust SO sha 23f77920127a06a7de9cd067a684efb62e504922e6ecf1fd6ab934fc6a0ba375 validated in original matrix; archive was not published. Likely strict path guard on Android's legacy app-data alias: use only checkedAndroidPath (never generic canonicalization), distinguish Node/Rust input failures. Separate focused offline operation builds two inputs and two APKs, revalidates only three involved roots and Studio hash; distinct four-artifact ZIP, no full-matrix claim and no overwrite of full evidence. v190 full matrix is not inferred from v189. No activation, no R2 publication.
