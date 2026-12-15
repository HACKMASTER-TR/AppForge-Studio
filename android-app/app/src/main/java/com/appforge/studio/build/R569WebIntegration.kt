package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.model.ProjectDraft
import com.appforge.studio.terminal.LinuxShellEngine
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID
import java.util.zip.ZipFile
import org.json.JSONObject

/** Fixed real compiler outputs are handed between four engines. No user
 * source, arbitrary command, project dispatch or new activation authority. */
internal object R569WebIntegration {
    internal fun capture(root:File,owner:OfflineModuleId,file:File,size:Long,sha:String,check:()->Unit){
        require(owner in setOf(OfflineModuleId.NODE_WEB,OfflineModuleId.RUST))
        require(file.name==R88ProjectMatrix.outputName(owner) && size in 1..16L*1024*1024)
        require(R88ProjectMatrix.validOutput(file,owner) && file.length()==size)
        val dest=File(root,file.name)
        RecoveryPathAnchor.check(dest)
        require(!Files.exists(dest.toPath(),LinkOption.NOFOLLOW_LINKS))
        file.copyTo(dest)
        require(dest.length()==size && R525Digest.FileHasher().sha(dest,check)==sha)
    }
    internal fun page(node:String):String{
        require(node.contains("APPFORGE_R88_NODE_42") && node.count{it=='\u0000'}==0)
        val end="</body>"
        require(node.indexOf(end)>=0 && node.indexOf(end)==node.lastIndexOf(end))
        val script="""<p id="wasm-result">WASM_PENDING</p><script>
          (async()=>{const target=document.getElementById('wasm-result');
          try{const response=await fetch('answer.wasm');if(!response.ok)throw Error('HTTP');
          const bytes=await response.arrayBuffer();const module=await WebAssembly.instantiate(bytes,{});
          const answer=module.instance.exports.answer();if(answer!==42)throw Error('ANSWER');
          const data=document.getElementById('r579-python-data');
          if(data){const p=JSON.parse(data.textContent);if(p.value!==answer)throw Error('PYTHON_VALUE');
          document.getElementById('r579-python-result').textContent='PYTHON_DATA_RESULT_42';}
          target.textContent='WASM_RESULT_42';}catch(e){target.textContent='WASM_FAIL';}})();
          </script>""".trimIndent()
        return node.replace(end,script+end)
    }
    internal suspend fun build(app:Context,stage:R540MigrationStage,root:File,check:()->Unit,
        progress:(String)->Unit):List<String>{
        val node=File(root,"r88-output.html")
        val wasm=File(root,"r88-output.wasm")
        require(R88ProjectMatrix.validOutput(node,OfflineModuleId.NODE_WEB) &&
            R88ProjectMatrix.validOutput(wasm,OfflineModuleId.RUST))
        val nodeHash=R525Digest.FileHasher().sha(node,check)
        val wasmHash=R525Digest.FileHasher().sha(wasm,check)
        progress("R579_PYTHON_GENERATES_WEB_DATA")
        val pythonData=R579PythonWebBridge.generate(app,stage,node,wasm,nodeHash,wasmHash,check)
        progress("NODE_EXECUTES_RUST_WASM")
        R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.NODE_WEB,check,migrationStage=stage){clone,workspace->
            val local=File(workspace,"answer.wasm")
            wasm.copyTo(local)
            require(R525Digest.FileHasher().sha(local,check)==wasmHash)
            node.copyTo(File(workspace,"producer.html"))
            File(workspace,"manifest.json").writeText(pythonData,Charsets.UTF_8)
            val command="""/opt/appforge-device/node-26.14.0/bin/node -e 'const fs=require("fs"),crypto=require("crypto");const h=p=>crypto.createHash("sha256").update(fs.readFileSync(p)).digest("hex");const d=JSON.parse(fs.readFileSync("/workspace/manifest.json","utf8"));if(d.node_sha256!==h("/workspace/producer.html")||d.wasm_sha256!==h("/workspace/answer.wasm"))process.exit(43);const m=new WebAssembly.Module(fs.readFileSync("/workspace/answer.wasm"));const a=new WebAssembly.Instance(m,{}).exports.answer();if(a!==42||a!==d.value)process.exit(42);console.log("R569_WASM_RESULT_42");console.log("R579_PYTHON_NODE_RUST_HANDOFF_PASS")'"""
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r569-"+UUID.randomUUID(),clone,workspace,command,confirmed=true,timeoutMs=60_000)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="R569_WASM_RESULT_42"} &&
                result.output.lineSequence().any{it.trim()=="R579_PYTHON_NODE_RUST_HANDOFF_PASS"}){"R569_NODE_WASM_RUNTIME"}
        }
        check()
        val site=File(root,"site").apply{require(mkdir())}
        val combined=R579PythonWebBridge.embed(page(node.readText()),pythonData)
        File(site,"index.html").writeText(combined,Charsets.UTF_8)
        wasm.copyTo(File(site,"answer.wasm"))
        val proof=R542WebHandoff.inventory(site,check)
        require(proof.files.getValue("answer.wasm").sha256==wasmHash)
        val pyo3Rows=R583Pyo3Integration.run(app,stage,root,check,progress)
        val expoRows=R586ExpoBridge.run(app,stage,root,pythonData,check,progress)
        progress("R580_RUST_WINDOWS_COFF")
        val windowsObject=R580RustWindowsBridge.produce(app,stage,root,check)
        progress("FAST_HTML_WASM_APK")
        val draft=ProjectDraft(appName="R569 Node Rust Web",packageName="com.appforge.r569.wasm",
            importedFolder=site.path,startPage=File(site,"index.html").path,
            splashEnabled=false,fileUpload=false,downloads=false,javascriptBridge=false,
            shareBridge=false,clipboardBridge=false,vibrationBridge=false,networkState=false)
        val apk=FastHtmlApkPackager.build(app,draft,File(root,"android"))
        R542WebHandoff.verifyArchive(apk,"assets/site/",proof,check)
        ZipFile(apk).use{z->
            val config=requireNotNull(z.getEntry("assets/appforge-html-config.json"))
            require(config.size in 1..65536)
            require(JSONObject(z.getInputStream(config).bufferedReader().use{it.readText()}).getBoolean("localHttpsAssets"))
        }
        R548ArtifactAudit.inspect(apk,check)
        val apkSha=R525Digest.FileHasher().sha(apk,check)
        // Windows last; both platforms package exactly the same site.
        progress("WINDOWS_PORTABLE_WASM")
        val exe=File(root,"r569-web.exe")
        WindowsPortableExePackager.packageLocalSite(app,WindowsPortablePackageSpec(
            appName="R569 Node Rust Web",appId="com.appforge.r569.wasm",
            versionName="1.0.0",versionCode=1,siteRoot=site,startPage="index.html"),exe)
        WindowsPortableExePackager.verifyWebPayload(exe,proof,check)
        val exeSha=R525Digest.FileHasher().sha(exe,check)
        // Native Windows linking is the last compiler step.
        val nativeRows=if(windowsObject==null)listOf("R580_RUST_WINDOWS_NATIVE=BLOCKED_LOCAL_TARGET_MISSING")
            else {
                progress("R580_WINDOWS_NATIVE_LINK")
                R580RustWindowsBridge.link(app,stage,root,windowsObject,check)
            }
        R542WebHandoff.verify(site,proof,check)
        require(R525Digest.FileHasher().sha(node,check)==nodeHash && R525Digest.FileHasher().sha(wasm,check)==wasmHash)
        return listOf("R569_NODE_RUST_WASM_EXECUTION=PASS VALUE=42",
            "R579_PYTHON_NODE_RUST_HANDOFF=PASS VALUE=42",
            "R579_PYTHON_DATA_SHA256="+R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256").digest(pythonData.toByteArray(Charsets.UTF_8))),
            "R579_EMBEDDED_ANDROID_PYTHON_RUNTIME=NOT_RUN",
            "R569_FAST_HTML_RUST_APK=BUILD_PAYLOAD_PASS SHA256="+apkSha+" BYTES="+apk.length(),
            "R569_NODE_RUST_WINDOWS_PORTABLE=BUILD_PAYLOAD_PASS SHA256="+exeSha+" BYTES="+exe.length(),
            "R569_WEB_HANDOFF_SHA256="+proof.digest(),"R569_ANDROID_WINDOWS_RUNTIME=NOT_RUN")+pyo3Rows+expoRows+nativeRows
    }
}
