# R598 shared storage selection

R597 regression and unsigned APK gates passed. Reuse the existing content-addressed archive and candidate tool stores; prefer whole repeated digest groups when a new object needs manifest slots, and fail closed on inconsistent digest sizes. Report unique logical object bytes separately per store and repeated reference bytes without claiming physical savings. Existing alias, pin, seal, selection, and reconstruction gates remain unchanged. No shared writable guest, activation, cleanup or physical acceptance. R599/R600 remain pending device evidence.
