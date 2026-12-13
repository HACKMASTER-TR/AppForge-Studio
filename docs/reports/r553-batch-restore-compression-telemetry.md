# R553 batch — restore I/O, high-ratio CAS and measurement

This batch changes only existing diagnostic/candidate paths (and read-only accounting). Scratch restore validates the candidate raw/gzip namespace, then decodes and hashes while writing the private copy. The original full pre-admission verification and independent restored inventory remain; malformed/tampered input fails and the partial output is removed. No mutable shared bind or hard link is introduced.

Explicit candidate CAS optimization extends to existing projected objects >=128 KiB and uses gzip BEST_COMPRESSION, retaining >=4096 logical bytes saved; legacy callers retain previous policy. Atomic replacement and original/decoded SHA validation remain. Higher compression can cost extra CPU, actual disk savings and elapsed time require measurement.

Storage inventory labels protected Expo quarantine separately; no cleanup authorization. Storage operation reports phase elapsed and app-process CPU/awake time; not guest CPU, system I/O wait or thermal telemetry. Existing stages, archives and quarantine remain protected. This batch does not implement broad new projection admission, archive retirement, GC of quarantine, persistent Merkle proof, parallel mutation, or atomic selection acceleration. Those require separate evidence and review. No production activation. CI and physical acceptance pending.
