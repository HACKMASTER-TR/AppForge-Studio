package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxShellEngine
import java.io.File
import java.util.UUID

/** Real offline Python guest computes content identities of both upstream
 * compiler products. Node independently validates the generated manifest and
 * executes WASM. Static packaging is not embedded Android Python execution. */
internal object R579PythonWebBridge {
    private val sha=Regex("[a-f0-9]{64}")
    internal fun manifest(nodeSha:String,wasmSha:String):String{
        require(sha.matches(nodeSha) && sha.matches(wasmSha))
        return """{"node_sha256":"$nodeSha","wasm_sha256":"$wasmSha","value":42}"""
    }
    internal suspend fun generate(app:Context,stage:R540MigrationStage,node:File,wasm:File,
        nodeSha:String,wasmSha:String,check:()->Unit):String{
        val expected=manifest(nodeSha,wasmSha)
        return R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.PYTHON_ANDROID,check,migrationStage=stage){clone,workspace->
            check()
            node.copyTo(File(workspace,"producer.html"))
            wasm.copyTo(File(workspace,"answer.wasm"))
            val script=File(workspace,"r579.py")
            script.writeText("""
                import hashlib, json, pathlib, sys
                assert sys.version_info[:2] == (3, 12)
                p = pathlib.Path('/workspace')
                node = (p / 'producer.html').read_bytes()
                wasm = (p / 'answer.wasm').read_bytes()
                assert b'APPFORGE_R88_NODE_42' in node
                assert wasm[:4] == b'\x00asm'
                value = sum(range(1, 7)) * 2
                assert value == 42
                result = dict(node_sha256=hashlib.sha256(node).hexdigest(),
                              wasm_sha256=hashlib.sha256(wasm).hexdigest(), value=value)
                (p / 'manifest.json').write_text(json.dumps(result, separators=(',', ':')), encoding='utf-8')
                print('R579_PYTHON_WEB_RESULT_42')
            """.trimIndent())
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r579-"+UUID.randomUUID(),clone,workspace,
                "/usr/bin/python3.12 -I -S /workspace/r579.py",confirmed=true,timeoutMs=60_000)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="R579_PYTHON_WEB_RESULT_42"}){"R579_PYTHON_GUEST_FAILED"}
            val generated=File(workspace,"manifest.json")
            RecoveryPathAnchor.check(generated)
            require(java.nio.file.Files.isRegularFile(generated.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS) && generated.length() in 1..512)
            generated.readText(Charsets.UTF_8).also{require(it==expected){"R579_PYTHON_HANDOFF_INVALID"}}
        }
    }
    internal fun embed(page:String,manifest:String):String{
        require(manifest.matches(Regex("""\{"node_sha256":"[a-f0-9]{64}","wasm_sha256":"[a-f0-9]{64}","value":42\}""")))
        require(page.count{it=='\u0000'}==0 && page.indexOf("</body>")>=0 &&
            page.indexOf("</body>")==page.lastIndexOf("</body>"))
        return page.replace("</body>", """<script id="r579-python-data" type="application/json">$manifest</script><p id="r579-python-result">PYTHON_DATA_PENDING</p></body>""")
    }
}
