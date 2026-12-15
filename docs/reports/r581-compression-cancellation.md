# R581 compression cancellation regression

R578 JVM regression failed only canceledCompressionRetainsRawObject (1 of 1351). R578 had passed the checkpoint into the boolean valid() wrapper, which swallowed a thrown checkpoint exception. The transaction now calls its existing throwing exact decoder directly for original and encoded prepublication verification. Cancellation propagates, raw bytes remain intact, temporary output is cleaned. Add a small-CAS cancellation regression. No device test or storage savings claimed.
