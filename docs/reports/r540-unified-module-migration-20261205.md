# R540 unified module migration — staging foundation

Baseline: 93a2a6799dd10616446a78095ca608c4eca4af57, installed v160/686.

## Physical inputs (user reported 2026-12-05)
- Strict v160 evidence: 2/10 build artifacts; old Node output did not prove new Node. Target execution not run.
- R78B: Android Core, Python Android and Rust Android NDK generation digest mismatch. The packed four returned errors from a direct-tree diagnostic; no corruption inference. Timestamp hints: 2,518 + 2,553 + 4,086 = 9,157; not a list of changed bytes.
- Cloudflare staging lookup: the 25 manifest object keys were not listed in the staging bucket. This does not prove absent at every other key. The existing 25-object manifest is reference-only, not an installer manifest.

## Implemented, not activated
- Explicit debug-only R540 staging capability creates a fresh private candidate namespace. The existing installer accepts the capability for layout, receipt checks and baseline creation; legacy calls retain their defaults. Candidate receipt verification cannot borrow active R87 packed evidence.
- Unified staging order includes all ten IDs; Windows is last. Eight Linux-root owners use new independent roots; Fast HTML and Windows Portable only verify existing versions. Candidate root generation seal is checked. Original roots, CAS and snapshots are not moved or resealed. Failed candidates are retained.
- No module-center UI invocation, no publish pointer, no promotion, no APK version manifest change. This is intentionally not a ready-to-install migration. Existing signed APT release is still the input, and latest-compatible full toolchain closure remains open.

## Gates still required
1. Immutable staged archive acquisition, hashes, complete signed installer manifest and dependency closure. Verify exact host ABI, stable versions and licenses; reference-only artifacts cannot authorize installations.
2. Physical candidate staging and complete real offline matrix inside candidate roots; standalone Linux dispatch and portable host version must be validated. Target platform execution; measured disk use; keep original roots and CAS intact.
3. One user-approved module-center operation and journaled atomic selection of a complete verified generation. Recovery/rollback across process death, no partial activation, no normal-build network or tool installation. Only then one APK candidate version update.
4. Build/regression and Second Brain checks. No main or production R2 change.

## ARM64 staging delta

The ten active changed ARM64 archive pins total 447753102 bytes. Reference-only JDK27, Gradle9.9.3, SDK37.2, LLVM source and x86_64-hosted NDK r30 are not part of this upload. The candidate-only job rehashes each existing remote object or downloads and verifies exact pinned upstream bytes before upload and GET readback. No release manifest, signing authority, Worker route, production bucket or active module pointer is modified. A successful job establishes byte availability only, not installer admission or a complete dependency closure. A failed job stops; prior verified objects remain reusable.

## Verified R2 delta and candidate acceptance isolation

GitHub Actions run 47563541666, job 145810054455, source a119f6a03b03a9157bc3b2ddf76af33f0f224a80, completed successfully. Ten ARM64 archives (447,753,102 bytes) were individually read back and SHA-256 verified; R540_REMOTE_VERIFIED=10/10. No installer manifest was published. The existing signed APT manifest remains the previous fixed release.

Candidate evidence now accepts an explicit stage capability, checks candidate receipts and full generation seals, and runs the existing strict artifact matrix on disposable candidate clones. Candidate Expo does not use legacy shared npm/Gradle seeds or partial Gradle hydration. Rust Android requires its pinned target in the candidate clone. The report is persisted atomically within the candidate namespace and explicitly denies activation. Fast HTML/Portable still use the existing host/template. No full physical runtime execution, complete stable closure, active-selection pointer or module-center UI is implemented by this commit.

## Atomic selection metadata foundation

R540SelectionStore persists a single canonical revisioned selection with current and previous generation references, using a filesystem lock, expected-revision compare-and-swap, fsync and same-directory atomic rename. Explicit consent and a caller-provided gate verifier are mandatory. Legacy is represented as null; a malformed pointer is refused, not interpreted as legacy. Rollback switches selection metadata only, never removes or reseals roots. No runtime dispatch or module-center action calls this class yet. The verifier callback does not itself prove installer manifest closure or physical execution; these gates must be implemented at the orchestration layer before any real activation. A failure after rename requires re-reading persisted state; physical power-loss behavior is not established by the host test.

Local isolated Kotlin/JVM smoke: 12/12 passed against the new class with filesystem stand-ins for the existing Android-facing helpers (consent and gate refusal, stale revisions, failure before rename, reopen, rollback, untouched root sentinels, malformed and symlink pointer). Full Gradle, actual helper integration and device tests remain pending.

## Module-center archive prefetch integration (source candidate)

A debug-only ARM64 module-center action can prefetch the exact ten archive pins from the verified staging content-address endpoint, after explicit mobile-data consent. The APK-embedded delta is cross-checked against active installer pins. The existing signed APT release policy and normal build flow are unchanged. No READY event, stage activation or root mutation is emitted. Existing verified CAS archives are reused in place, corrupt existing objects are preserved, and partial R2 transfers remain resumable. The R2 range transport retains its default 128 MiB bound; R540 explicitly permits up to 256 MiB for the pinned JDK. The full signed installer manifest, candidate preparation UI and routing/rollback integration remain gated. A compile-only candidate workflow runs source contracts and JVM regression without signing, APK assembly, deployment or production promotion. Results pending.

## Compile gate correction

Actions run 47565263943 (job 145815464405) passed the source contracts and pinned SDK setup but failed :app:compileDebugKotlin on two default progress lambdas: R540ArchivePrefetch.fetch (Long, Long) and R540MigrationStage.verifyOffline (Int, Int). Both now accept the required two arguments explicitly; no test was disabled. Full revalidation is pending. Existing v160 build manifest remains unchanged.

## R540 candidate admission and explicit resume

Before creating or resuming a candidate, require the existing signed APT release and rehash all ten APK-pinned ARM64 delta archives in local CAS. During candidate installation, those ten pins must resolve to verified local bytes; do not silently fetch them again from upstream. Other legacy pinned dependencies still use existing installer policy; this is not a complete offline dependency closure. A preserved candidate stage requires explicit ID selection; automatic creation of a second stage is refused. A current/previous selected generation is protected against reinstallation. Existing per-module candidate receipt and generation verification remains mandatory; interrupted untrusted roots are preserved, not forcibly repaired. No UI activation, release manifest, APK version change or main/production write is added.

## Static archive preflight and selection identity hardening

The unified preparation path now verifies/resolves all reviewed R68 Android and per-engine tool archive pins before creating a new candidate root. Missing non-delta pins can be acquired only in the explicit preparation operation; existing invalid objects are refused without replacement, and the ten R2 delta pins remain local-only. Both staged installer archive loops refuse network fallback for any static pin. This is not complete signed APT/rootfs/Maven/npm/PyO3/SDK closure. The selection store refuses selecting either current or previous stage identity with a different proof hash and refuses persisted duplicate generation IDs. Rollback remains the explicit path. No active dispatch, physical acceptance, APK version change, signing or promotion is authorized. Source and JVM CI pending for this change.

## Signed APT preflight and CI observation

Run 47568635066 attempt 1 passed source contracts, SDK setup and Second Brain snapshot generation/check (1254 evidence files, 60 wiki pages, 323 quality contracts, 5 D1 migrations), but Gradle stopped during plugin resolution for unchanged Kotlin Compose 2.4.10, before Kotlin source compilation. Prior run 47567073512 passed using the same pin. Failed job rerun requested; no downgrade or test bypass.

The R540 preparation now preflights the five signed APT catalogue families together before creating candidate roots. The ARM64 pinned catalogue contains 139 unique deb objects totaling 244097786 bytes, excluding the four signed InRelease records. The existing signature, sequence floor and object verification policy remain mandatory. Existing corrupt bytes are refused during initial inspection. Staged installations only verify local signed APT selection; they no longer call the network prefetch branch. This does not prove rootfs, dynamic Maven/npm/SDK, or PyO3 closure. No activation or APK version change. New CI and physical device acceptance remain required.

## Unified immutable rootfs and frozen PyO3 preflight

Prior run 47568635066 retry passed unchanged Kotlin Compose resolution, Kotlin/JVM regressions and wiki checks. R540 now acquires and verifies the pinned Ubuntu rootfs canonical archive and 20 frozen PyO3 crate inputs before any new candidate root. Candidate rootfs installation uses a verified local archive only, without legacy cache compaction or network fallback. Candidate Rust Android installation requires its verified local PyO3 cache; damaged existing crate inputs are refused instead of overwritten. Legacy installer defaults remain unchanged. This does not establish the complete dynamic Maven/npm/SDK closure or upgraded bundled Fast HTML/Windows host. No active selection, signed release publication or APK version change is authorized. CI and physical verification pending.

## Diagnostic module-center preparation and offline evidence

Run 47568926036 passed the full compile/JVM/source/Second Brain/wiki gates for signed APT preflight. The debug ARM64 module-center R540 entry now offers explicit fresh/resume stage selection, SDK/network consent, delta acquisition followed by unified candidate preparation, and a separate network-off acceptance action on the explicitly selected stage. Candidate progress never enters the active module journal, and candidate READY is presented only as verification. The offline report is copyable from the debug diagnostic entry. This is intentionally a physical evidence collection path, not a production migration: dynamic fixed-project cache warmup remains inside the authorized preparation operation; Fast HTML and Windows Portable still exercise existing bundled/host versions; artifact execution and full version closure are not proven. No active selector, rollback routing, release manifest or APK version change is authorized. CI and physical device results remain pending.

## Candidate installer runtime boundary and evidence protection

Runs 47569672903 and 47570167037 passed all source, Kotlin/JVM, Second Brain and wiki gates. Source inspection revealed a physical blocker not covered by those gates: the acceptance executor previously permitted only the legacy isolated-modules namespace. R540 now passes its explicit stage capability and installation owner through all five installer execution paths, and admits only the canonical direct working clone whose private generation journal matches schema, COPYING state, active name, clone name and exact isolated owner. Dependency steps must belong to the owner's declared closure. Existing legacy entry behavior is retained. Offline diagnostics and evidence replacement refuse current/previous selected stage IDs under the mutation lease. No live project dispatch or activation is enabled: physical 10/10 acceptance, target execution, stable complete version closure and host/template updates remain mandatory. New CI pending.

## Exact generation-bound build evidence

The fixed offline build matrix now captures the verified full inventory digest for each of eight isolated roots, the verified bundled HTML APK/AAB pins, the verified Windows portable host digest, and the installed monolithic Studio APK SHA-256, before and after the matrix under the mutation lease. Changed inputs abort report publication. The diagnostic parser refuses missing, duplicated or mismatched inputs, stages and successful project rows. A read-only report review rechecks current bytes and returns the report digest, not an activation credential. Reports explicitly retain PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN, R540_STABLE_CLOSURE=NOT_VERIFIED and R540_ACTIVATION=NOT_AUTHORIZED. Added JVM regression cases cover valid, changed, duplicate, partial and non-diagnostic reports. Production routing remains unchanged; no new APK or signed distribution is authorized. Full inventory passes add device runtime cost; physical acceptance remains required.

## Original-identity physical acceptance APK preparation

Run 47572057459 passed the source, SDK, Kotlin/JVM, Second Brain and wiki checks on a63dfa04d261f9a6f89456e2555ecef6caf9b3d6. The existing original-identity unified candidate profile is advanced from v160/686 to v161/687 for a diagnostic APK only. The normal/release variants and signing logic are unchanged. The compile-only workflow now triggers on app Gradle changes and records exact XML test totals, rejecting missing, failed, errored or skipped results. The permanent build manager manifest intentionally still points to the previously reviewed v160 source until v161 CI and exact test totals are verified. No APK assembled or signed here; the device's original PKCS12 stays local. No activation, new signed R2 distribution or current stable closure claim. Physical 10/10 build and target execution remain unproven.

## v161 physical diagnostic candidate admission

Run 47574117827 job 145843438252 on 7a3264b25ea1cc08e53f1daeef090d17d84d0d32 completed successfully: app 1068 tests and HTML template 6 tests, zero failures, errors or skips. Second Brain snapshot check passed (1256 evidence files, 60 wiki pages). The permanent build-manager manifest now selects that exact reviewed source, original-identity profile v161/687 and the observed test counts. The required DEX class identifies the R540 generation-bound evidence feature. This authorizes local build/signature verification only; no APK installation, physical matrix, stable closure or activation is claimed. No main/production change.

## Physical v161 preparation failure and diagnostic visibility

User-built v161/687 APK SHA-256 12f1dd257d24b5d2b41ae9f4acc436d63d26142aa7886f1059d28b91df6aca50. Module-center screen confirms the new R540 entry and a preparation failure reported only as IllegalStateException. The previous UI filtered non-code messages, so the physical root cause is not established. v162/688 adds bounded stage, module/phase, cause and app stack-frame diagnostics with local copy on failure, without disabling integrity checks, deleting existing roots or altering active readiness. Exact physical error remains pending. The build manager remains pinned to the verified v161 source until new CI is complete.

## v162 diagnostic candidate admission

Run 47576489290 job 145850858899 on 1f3ed22c58db591016df4fc9bb5f14caf3105a76 passed all CI gates: app 1068 tests and HTML template 6 tests, no failures/errors/skips. The permanent build-manager manifest now selects this exact source and original-identity v162/688 diagnostic profile. Required DEX identifies R540FailureDiagnostic. The v161 physical preparation error remains unresolved pending the new stage-specific local diagnostic; no module activation, physical acceptance or production change is authorized.

## v162 physical Android Core failure

User report APPFORGE_R540_FAILURE_V1: INSTALL_ANDROID_CORE, INSTALLING, IllegalStateException at OfflineBuildPackManager.execute line 1067. Visible output is only a clipped series of update-alternatives missing manpage warnings. This confirms guest command nonzero exit but not which command, exit status, package or final gate. v163/689 adds typed guest failure with exit code, fixed script labels, observed APT phase, bounded selected error lines and tail, and explicit APT install/audit/package-state/transaction-verification errors. No warning or nonzero exit is converted into PASS; no package pins or security gates relaxed. Exact physical root cause remains unconfirmed. Existing candidate and legacy roots retained; manager remains pinned to v162 until CI verification.

## v163 exact guest failure diagnostic admission

Run 47580802750 job 145864559371 on 49eee8ecba8840a7544ca88671406d2a1bf2e76f passed all CI gates: app 1070 tests and HTML template 6 tests, no failures/errors/skips. The permanent build-manager manifest selects this exact reviewed source and original-identity v163/689 diagnostic profile. Physical Android Core installation remains failed pending the exact guest exit and APT diagnostic; no activation, physical acceptance, or production change is authorized.

## v163 physical failure and v164 targeted repair

Physical report: Android Core install-toolchain.sh, APT INSTALLING, exit 100; Perl IO/Seekable, IO/File, FileHandle, POSIX and Debconf imports failed during the transaction, causing ca-certificates postinst exit 255. Remaining Perl and Git configuration appeared later; underlying Perl loader fault is not fully identified. v164/690 admits a single bounded in-transaction recovery only on R540 candidate ARM64 Android Core after APT exit 100, signed release and exactly one half-configured ca-certificates. It verifies the four exact reviewed Perl archive identities, hashes, installed states/files, known dangling hardlink repair and actual Perl/Debconf imports, and verifies the certificate package pin before configuring that package only. Empty dpkg audit and post-config Perl probe are mandatory, then the original full signed lock verification remains mandatory. No configure-all, arbitrary package retry, force, TLS relaxation, existing root changes or activation. First and last diagnostic error lines retained. CI adds a shell mock exercise and syntax check; physical repair still pending.

## v164 CI harness correction

Run 47583839939 job 145874178413 passed 17/17 source contracts and POSIX syntax checking of the production APT script, but the mock harness failed under dash: `dpkg-query()` is not a portable POSIX function name. The test harness explicitly uses Bash; the actual guest script remains checked with `sh -n`. No production repair logic or acceptance criteria changed. Full CI and physical acceptance remain pending.

## v164 targeted certificate recovery admission

Run 47583942632 job 145874505919 on f34d7c5d5134d30594bcc80b0a534fc62bd5f5f5 passed all CI gates, including 17 source contracts and R540_CA_RECOVERY_MOCK=PASS: app 1070 tests and HTML template 6 tests, no failures/errors/skips. The permanent build-manager manifest selects this exact source and original-identity v164/690 candidate profile. Real ARM64 Perl/Debconf and ca-certificates recovery is not yet physically proven; the mock test does not establish physical acceptance. No activation or production promotion authorized.

## v164 physical Fcntl failure and v165 one-shot fresh PRoot

Physical v164 log: both signed Perl executable hardlink repairs passed and the package-state gate admitted the recovery, but direct Perl failed to load /usr/lib/aarch64-linux-gnu/perl-base/auto/Fcntl/Fcntl.so (XSLoader line 94). Certificate retry correctly denied. Earlier Windows physical evidence (commit 20ae08a19bd910ffe137b5a0db5e41af115a6f33) demonstrated stale same-session PRoot mappings after authenticated dpkg rename; this is a hypothesis for Perl, not established. v165/691 requests exactly one fresh PRoot process only after the verified recovery reaches the failing Perl probe. Android binds the fresh invocation to the same clone, workspace and original guest-emitted SHA-256 of a fixed transaction manifest. Reentry verifies signed indices, exact request and package archive identities, installed states/files, and re-executes the direct Perl probe before configuring ca-certificates. Explicit glibc loader probe on second failure is diagnostic only. Full original final APT lock verification remains mandatory; no activation, arbitrary .part recovery or TLS relaxation. No production change. Physical outcome pending.

## v165 fresh PRoot candidate admission

Run 47610324364 job 145958268218 on aa8f3b7ef0648bfbfb12765dfeafd0995dfe8b1e passed all CI gates, including source contracts and R540_CA_RECOVERY_MOCK=PASS: app 1070 tests and HTML template 6 tests, zero failures/errors/skips. The permanent build-manager manifest selects this exact source and original-identity v165/691 profile. The real ARM64 Fcntl/Perl fresh-session recovery and complete Android Core installation remain physically unverified. No activation or production promotion authorized.

## v165 physical failure and v166 alternate exec route

Physical v165 evidence: authenticated reentry succeeded, unzip hardlink repaired, but fresh-session direct Fcntl.so load and explicit glibc loader probe failed. The explicit loader reported Fcntl.pm not found despite its listed INC directory. This disproves the simple same-session-only hypothesis. Repository pins Proroot v1.2.8; upstream release listing still labels it Latest, and upstream README documents --no-static-loader, while source is not public and modified binary redistribution is prohibited (https://github.com/coderredlab/proroot, https://github.com/coderredlab/proroot/releases). v166/692 tries that documented alternative only in the existing one-shot digest-authenticated Android Core recovery, without changing native binaries or ordinary module routes. It uses LC_ALL=C, bounded fixed-path file digests if Perl fails, and requires a fresh ordinary-route direct Fcntl/POSIX/Debconf probe even after successful alternate installation. This is a compatibility experiment, not a proven repair. No downgrade, forced configure, TLS relaxation or promotion. If both routes fail, a separately verified runtime alternative is required rather than repeating the same retry.

## v166 alternate loader candidate admission

Run 47613917307 job 145969597684 on c34c68ff7bb4a3dc15133b100e3c0ecae1088542 passed all CI gates, including source contracts and R540_CA_RECOVERY_MOCK=PASS: app 1070 tests and HTML template 6 tests, zero failures/errors/skips. The permanent build-manager manifest selects this exact source and original-identity v166/692 candidate profile. The actual ARM64 alternate loader operation, mandatory normal-route Perl probe, certificate recovery and Android Core installation remain physically unverified. No activation or production promotion authorized.

## v166 physical failure — runtime research gate

Physical v166/692 failed even after authenticated fresh-session and alternate-loader request. Perl executable (3942240 bytes, SHA256 32b632e848ac6d106042c9628ea5ba3c558791e8bbad3c0b89bd5483e9abcb77), Fcntl.pm (2100 bytes), Fcntl.so (67736 bytes, SHA256 f5a3eccb80264bb18c3a9bc739d32eb64af7e059707aaf1a78c9353fde6174ca) and POSIX.so (134768 bytes) were readable. Direct Fcntl dlopen and explicit loader both failed; CA configure correctly blocked; ACTIVATION=NO. Exact underlying runtime fault still unproven. No v167 APK or new runtime installed. Research-only native ARM64 CI workflow pins Crest-Chroot Apache-2.0 at 1ccad611c9c5156e3cdefcb3e2a569a01672fe47 and Burrow GPL-3.0 at b7bb802799883e26a5486443c16fe1ef33d88e10, builds and inspects ELF, then compares direct Fcntl/POSIX/IO/Debconf imports with a digest-recorded disposable Ubuntu Noble image and native chroot control. These development commits are not verified stable releases and cannot enter a production APK. Linux ARM64 CI is not Android 17 physical acceptance, and the control root is not the exact device snapshot. Reference Android ptrace engine oonid/pr at 4ee28730225dddce0d942f84fbc2ad9431a68241 remains review-only. License/source redistribution and Android 17 compatibility require independent approval before integration. Existing build manifest stays v166; no main/production changes, no user data mutation.

## Runtime research CI runner setup correction

Run 47616387661 job 145977362584 failed before either alternative was built: Ubuntu ARM64 runner's installed containerd.io conflicts with the newly requested docker.io/containerd package. APT update and native architecture check succeeded. Reuse the runner-provided Docker CLI/daemon, verify its availability, install only compiler/build dependencies. No runtime result was obtained and no APK or production manifest was changed.

## Native ARM64 research fixture correction

Run 47616551374 job 145977883603 passed hosted ARM64 setup and both exact source builds. ELF AArch64 verified; Crest binary SHA-256 c06a8b08fbdac0bee0d90efbe00b14eac4946da3a0d122b28da3aa6698fe58f7; Burrow SHA-256 a15e084ca423c0e4a21549326c65b4b3c9f069c2d82557852e5cf278ad1cf0b2. Ubuntu control failed before either candidate ran: docker export omitted /dev/null. Pin the observed Ubuntu image digest, create only null/zero character devices in the temporary runner fixture, verify native control, bind only those devices for each candidate. Fail CI if neither actual Perl probe passes; a successful comparison does not certify Android 17 or production. No APK or existing module changes.

## Initial runtime comparison PASS; exact device binary gate added

Run 47616960663 job 145979182217 completed successfully on 32db448b959f87b6427c2b86220cd957033ba8d4. Native Linux ARM64 kernel 7.0.0-1020-azure, 4096-byte pages, UID 1001; Crest probe seccomp RET_ERRNO and executable memory passed. Native chroot control, Crest and Burrow all emitted actual Perl Fcntl/POSIX/IO/FileHandle/Debconf PASS. However the pinned Ubuntu image used perl-base 5.38.2-3.2ubuntu0.7 (Debconf 1.5.86ubuntu1), not the failing device 0.6. Crest is the preferred research candidate on packaging and license grounds, not a performance ranking. Neither development revision has verified stable release status. Next research gate downloads the exact existing reviewed 0.6 archive with strict catalog SHA-256/size/identity, extracts it into a disposable clone of the CI control root, matches all four file lengths and SHA-256 values against v166 physical report, and tests native/Crest/Burrow again. This is binary compatibility only, not a package manager or Android acceptance test; no production downgrade, APK or activation. Current v166 manifest unchanged.

## Exact device Perl fixture PASS and full transaction research

Run 47617237641 job 145980053056 passed the exact pinned 0.6 Perl archive and all four physical SHA-256/size comparisons. Native control, Crest and Burrow all passed real Fcntl/POSIX/IO/Debconf imports using those exact files. Both candidate upstream GitHub release collections were empty; no stable release admission. The Android Core catalog has exactly 48 unique ARM64/all package rows totaling 25,022,644 bytes, matching the physical v164 plan. The next isolated Linux ARM64 CI gate uses the repository-pinned Ubuntu Base 24.04.4 ARM64 root archive (04207713ece899c3740823d33690441ad3a7f0ded1101aca744e2b0f37ac7ff2), all 48 exact catalog archives with SHA/size/package identity verification, and three independent root copies for native/Crest/Burrow. Local APT archives only, no download/removal, exact dpkg installed state, empty audit, direct Perl/Debconf and CA bundle/Git/Curl checks. This is a research reproduction of the package transaction, not full Android-specific signed lock/rootfs extractor acceptance. CI requires at least one alternative to pass. Stable release and Android 17 in-app physical checks still pending; v166 unchanged.

## Exact transaction CI fixture correction

Run 47617531339 job 145980969113 passed both runtime builds, initial and exact Perl probes, the exact Ubuntu Base root SHA-256 and all 48 archive identity/hash/size checks. Native APT resolved 8 upgrades and 40 new packages, zero removals; it failed before dpkg installation with `Internal Error, Pathname to install is not absolute 'perl-base_5.38.2-3.2ubuntu0.6_arm64.deb'` and a missing PTY warning. This is a research harness local-file/--no-download issue, not a measured candidate runtime failure. Use separate empty Linux network namespaces for all three transactions (verify different namespace and no routes), disable external APT sources and PTY, retain no-remove and exact local archive checks. Local file acquisition is allowed but no external downloads can occur; candidate runtime processes drop to runner UID/GID and no-new-privs. No change to the real AppForge signed APT lock or APK. Native and both alternate transaction outcomes remain unverified.
