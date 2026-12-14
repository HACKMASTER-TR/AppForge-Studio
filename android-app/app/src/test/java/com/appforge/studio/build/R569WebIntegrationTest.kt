package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R569WebIntegrationTest {
    @Test fun pagePreservesNodeMarkerAndRequiresRealWasmAnswer(){
        val page=R569WebIntegration.page("<html><body>APPFORGE_R88_NODE_42</body></html>")
        assertTrue(page.contains("APPFORGE_R88_NODE_42"))
        assertTrue(page.contains("exports.answer()"))
        assertTrue(page.contains("answer!==42"))
        assertTrue(page.contains("fetch('answer.wasm')"))
        assertTrue(page.indexOf("WASM_PENDING")<page.indexOf("</body>"))
    }
    @Test fun rejectsMalformedOrUnrelatedFixture(){
        assertThrows(IllegalArgumentException::class.java){R569WebIntegration.page("<body>unrelated</body>")}
        assertThrows(IllegalArgumentException::class.java){R569WebIntegration.page("APPFORGE_R88_NODE_42")}
        assertThrows(IllegalArgumentException::class.java){R569WebIntegration.page("APPFORGE_R88_NODE_42</body></body>")}
    }
}
