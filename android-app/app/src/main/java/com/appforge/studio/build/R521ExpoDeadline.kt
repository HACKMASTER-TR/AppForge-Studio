package com.appforge.studio.build

/** Monotonic, submission-scoped Expo budget; the clone seal must still be checked. */
internal class R521ExpoDeadline(private val startedNs: Long) {
    fun remainingMs(nowNs: Long, reserveCleanup: Boolean): Long {
        val elapsedMs = ((nowNs - startedNs) / 1_000_000L).coerceAtLeast(0L)
        return ((if (reserveCleanup) 720_000L else 900_000L) - elapsedMs).coerceAtLeast(0L)
    }

    fun requireRemaining(nowNs: Long, reserveCleanup: Boolean) {
        check(remainingMs(nowNs, reserveCleanup) >= 1_000L) {
            "R521_EXPO_DEADLINE: 15 dakikalık derleme bütçesi doldu; güvenli temizlik uygulanır."
        }
    }

    fun shellTimeout(requestedMs: Long, nowNs: Long, reserveCleanup: Boolean): Long {
        requireRemaining(nowNs, reserveCleanup)
        return minOf(requestedMs, remainingMs(nowNs, reserveCleanup))
    }
}
