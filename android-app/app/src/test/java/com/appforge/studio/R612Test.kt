package com.appforge.studio
import org.junit.Assert.*
import org.junit.Test
import java.net.URLDecoder

class R612Test {
    @Test fun roles() {
        assertFalse(studioProAccess(false, false))
        assertTrue(studioProAccess(false, true))
        assertTrue(studioProAccess(true, false))
        assertTrue(studioProAccess(true, true))
    }
    @Test fun mail() {
        for (kind in FeedbackKind.entries) {
            val draft = FeedbackDraft(kind, "a+b &bcc=x#%\nİş")
            val uri = draft.mailto()
            assertTrue(uri.startsWith("mailto:appforgecloud@gmail.com?subject="))
            assertEquals(1, uri.count { it == '&' })
            assertEquals(draft.subject, URLDecoder.decode(uri.substringAfter("subject=").substringBefore("&"), "UTF-8"))
            assertEquals(draft.message, URLDecoder.decode(uri.substringAfter("&body="), "UTF-8"))
            assertTrue(draft.subject.contains(kind.label))
            assertTrue(draft.copy(diagnostics="model").body.endsWith("\n\nmodel"))
            assertFalse(draft.copy(message="  ").valid)
            assertTrue(draft.copy(message="x".repeat(2000)).valid)
            assertFalse(draft.copy(message="x".repeat(2001)).valid)
        }
    }
}
