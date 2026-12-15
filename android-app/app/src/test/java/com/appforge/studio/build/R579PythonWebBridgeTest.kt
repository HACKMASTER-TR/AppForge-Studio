package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R579PythonWebBridgeTest {
    @Test fun strictDeterministicManifestAndHtmlEmbedding(){
        val m=R579PythonWebBridge.manifest("a".repeat(64),"b".repeat(64))
        val html=R579PythonWebBridge.embed(R569WebIntegration.page("<body>APPFORGE_R88_NODE_42</body>"),m)
        assertTrue(html.contains(m))
        assertTrue(html.contains("PYTHON_DATA_RESULT_42"))
        assertTrue(html.contains("p.value!==answer"))
        assertThrows(IllegalArgumentException::class.java){R579PythonWebBridge.manifest("bad","b".repeat(64))}
        assertThrows(IllegalArgumentException::class.java){R579PythonWebBridge.embed("<body></body>","<script>bad</script>")}
    }
}
