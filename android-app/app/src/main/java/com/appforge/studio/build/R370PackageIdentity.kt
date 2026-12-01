package com.appforge.studio.build

/** Diagnostic only: never substitutes for the platform APK package identity check. */
internal object R370PackageIdentity {
    fun failure(expected: String, actual: String?): String =
        "APK package identity mismatch. EXPECTED=$expected ACTUAL=${actual ?: "<unreadable>"}"
}
