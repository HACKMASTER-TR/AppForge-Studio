# R501 v657 — early build attempt identity candidate

Base: R500 v656 (09d3e4c4102bcfba8653ce0776c886ac398665e4).

User-reported physical evidence, 2026-12-04:
- v656 local build: 979/979 unit tests, signature v2 verified, build PASS.
- AF-0000001027: 26 seconds, terminal 100%, APK opened; original Rust JNI example displayed blank content.
- AF-0000001028: build number first visible at 80%; terminal success in 6m53s.
- Modified example on device displayed Native library PASS, JNI call PASS, Result 42, SUCCESS. Screenshots supplied in conversation; original blank screen cause not isolated.
- Network-off condition and additional successful-count failure/cancel device tests not independently confirmed.

R501 reserves an attempt number before Rust preparation, passes the same number to the local engine, and displays it without a worker ID. Numbers are attempt identities; blocked/cancelled/failed attempts may consume a number, not successful artifact count. Existing success-only history predicate remains unchanged. Example Activity matches the physically successful diagnostic layout. No changes to native compiler/module management or download approvals.

Candidate tests: 979 baseline + 4 R501 tests = expected 983. Local compile and physical acceptance pending. No MAIN promotion.
