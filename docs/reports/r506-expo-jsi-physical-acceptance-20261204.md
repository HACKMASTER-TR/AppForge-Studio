# R506 v662 — physical Expo Rust JSI acceptance

Base engine: 9d26180564e983a9176265615fda0af7e91e0739 (v662).
Operator local build: 997/997 unit tests PASS; original signer SHA-256 f04693e62080489f41554ff357bab0789bf87b864aa8c5a9927279667de9d91b; APK hash 8b0bc763a0c69d9e8d55cf25f2a4daf9d317f917645f5cd08cf60193dddf86c0; APP_DATA_CHANGED=NO. Second Brain snapshot: 1182 evidence files, 60 wiki pages, 315 quality contracts, 5 migrations.
AF-0000001036: operator screenshot 100% success, 8m19s, APK ready; initial app content obscured by status bar per operator. No runtime pass assigned to that build.
AF-0000001037: operator screenshots received 2026-12-04 04:40 UTC: build 100% success, 13m16s, APK ready; launched app shows RUST EXPO JSI TEST, React Native: PASS, Native library: PASS, JSI bridge: PASS, Result: 42, SUCCESS. These are screenshot observations, not an independently captured device trace.
Test source: the V2 App.js supplied to the operator is retained in this commit; native Rust/C++/Java and dependencies unchanged from base. Success requires actual module.install() and global.appforgeRustAnswer() === 42. No engine source changes or APK version bump in this evidence commit.
PHYSICAL_EXPO_LEGACY_RUST_JSI=PASS (operator evidence).
Airplane-mode verification, APK hash of the generated test app, raw successful build log, repeat launch, AAB and TurboModule acceptance are not supplied. Earlier v661 log reported nonfatal objcopy warnings and duplicate libjsi.so; this one successful runtime test does not establish general resolution of those warnings.
MAIN_PROMOTION=NO. No claim of complete ten-engine acceptance.
