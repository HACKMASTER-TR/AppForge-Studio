package com.appforge.studio

import java.net.URLEncoder

internal fun studioProAccess(paidOrGranted: Boolean, verifiedAdmin: Boolean) =
    paidOrGranted || verifiedAdmin

internal enum class FeedbackKind(val label: String) {
    BUG("Hata"), IDEA("Öneri"), COMPLAINT("Şikâyet")
}

internal data class FeedbackDraft(val kind: FeedbackKind, val message: String, val diagnostics: String? = null) {
    val subject get() = "AppForge Studio Geri Bildirim - ${kind.label}"
    val body get() = buildString {
        append(message.trim())
        if (!diagnostics.isNullOrBlank()) append("\n\n").append(diagnostics)
    }
    val valid get() = message.isNotBlank() && message.length <= 2000
    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    fun mailto(): String {
        require(valid)
        return "mailto:$APPFORGE_FEEDBACK_EMAIL?subject=${encode(subject)}&body=${encode(body)}"
    }
}
