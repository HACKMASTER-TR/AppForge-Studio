package com.appforge.studio.build

/** Attempt IDs are not successful build counts. One persistent reservation
 * follows the wizard into the local worker; legacy internal workers allocate once. */
internal object R501BuildIdentity {
    fun engineNumber(reserved: Long?, allocate: () -> Long): Long =
        (reserved ?: allocate()).also { require(it > 0L) }

    fun showNumber(number: Long?, workerId: String?): Boolean =
        (number != null && number > 0L) || workerId != null

    fun stableNumber(current: Long?, observed: Long?): Long? = current ?: observed
}
