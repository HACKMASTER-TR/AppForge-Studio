# R511 v667 — Rust failure diagnostics candidate

Parent R510 v666 df1bc071848c22e38b9bae1bee8aabd6ac2b9228.
AF-0000001042 screenshot: blocked after 04:30 at RUST_OFFLINE_BUILD, displayed truncated PATH fragment, not an actionable linker diagnostic. No v666 full unit-test log supplied. Host linker/proc-macro probe success is not established.
R511 retains R510 compiler/linker settings unchanged; captures actual error lines before tail truncation, strips environment dumps, labels failing host probe stage, collects available host std/link probe witnesses, and prioritizes structured diagnostic in build entry display. Existing owner-only clipboard control remains unchanged. Three Android and three Python regression tests added, expected 1013 Android tests conditional on preceding 1010. Not executed here. No module acquisition, no installed data changes, no MAIN promotion. The underlying physical linker failure is unresolved; next run should produce actionable evidence.
