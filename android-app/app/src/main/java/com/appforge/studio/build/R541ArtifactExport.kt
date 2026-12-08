package com.appforge.studio.build

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Private, explicit diagnostic archive. Only fixed fixture outputs, no rootfs or user projects. */
internal class R541ArtifactExport(private val root:File,private val stage:String,private val checkpoint:()->Unit={},private val targeted:Boolean=false,private val pythonOnly:Boolean=false):AutoCloseable {
    private data class Row(val bytes:Long,val sha:String)
    private val rows=linkedMapOf<String,Row>()
    private val attempt=UUID.randomUUID().toString()
    private val target=File(root,(if(pythonOnly)"R541-python-" else if(targeted)"R541-target-" else "R541-")+stage+"-"+attempt+".zip")
    private val allowed=if(pythonOnly)expected.filterKeys{it.startsWith("PYTHON_ANDROID/")} else if(targeted)expected.filterKeys{it.startsWith("NODE_WEB/") || it.startsWith("RUST_ANDROID_NDK/")} else expected
    private val temp:File
    private val raw:FileOutputStream
    private val zip:ZipOutputStream
    private var closed=false
    private var published=false
    private var total=0L
    init {
        require(!(targeted && pythonOnly))
        require(stage.matches(stagePattern))
        RecoveryPathAnchor.check(root)
        require(root.isDirectory)
        require(root.usableSpace>=1024L*1024*1024){"R541_EXPORT_SPACE"}
        temp=Files.createTempFile(root.toPath(),".r541-",".part").toFile()
        try {
            raw=FileOutputStream(temp)
            zip=ZipOutputStream(raw).apply{setLevel(0)}
        }catch(e:Exception){Files.deleteIfExists(temp.toPath());throw e}
    }
    fun add(id:OfflineModuleId,source:File,size:Long,sha:String){
        check(!closed && !published)
        checkpoint()
        val file=RecoveryPathAnchor.checkedAndroidPath(source)
        val path=id.name+"/"+file.name
        require(path in allowed && path !in rows){"R541_EXPORT_ARTIFACT_NOT_ALLOWED"}
        require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS) && size in 1..MAX_FILE && file.length()==size && sha.matches(hashPattern)){"R541_EXPORT_ARTIFACT_INVALID"}
        require(Math.addExact(total,size)<=MAX_TOTAL && root.usableSpace>size+64L*1024*1024){"R541_EXPORT_SPACE"}
        zip.putNextEntry(ZipEntry(path))
        val actual=file.inputStream().use{transfer(it,zip,size,checkpoint)}
        zip.closeEntry()
        require(actual==sha){"R541_EXPORT_ARTIFACT_HASH"}
        rows[path]=Row(size,sha);total+=size
    }
    private fun addText(name:String,value:String){
        val bytes=value.toByteArray(Charsets.UTF_8)
        require(bytes.size in 1..2*1024*1024)
        zip.putNextEntry(ZipEntry(name));zip.write(bytes);zip.closeEntry()
    }
    fun publish(report:String):File {
        check(!closed && !published)
        checkpoint()
        require(rows.keys==allowed.keys){"R541_EXPORT_INCOMPLETE"}
        require(report.lineSequence().firstOrNull()==if(pythonOnly)"APPFORGE_R541_TARGETED_PYTHON_V1" else if(targeted)"APPFORGE_R541_TARGETED_INTEGRATION_V1" else "APPFORGE_R540_CANDIDATE_EVIDENCE_V1")
        require(report.lineSequence().count{it=="R540_STAGE="+stage}==1)
        require(report.lineSequence().count{it=="R540_BUILD_MATRIX="+(if(targeted || pythonOnly)"NOT_RUN" else "PASS")}==1)
        if(targeted || pythonOnly)require(report.lineSequence().count{it=="R541_TARGET_ROOTS_UNCHANGED=PASS"}==1)
        if(pythonOnly)require(report.lineSequence().count{it=="R541_PYTHON_BUILD=PASS"}==1 && report.lineSequence().none{it.startsWith("R541_INTEGRATION_BUILD=")})
        else require(report.lineSequence().count{it=="R541_INTEGRATION_BUILD=PASS"}==1)
        require(report.lineSequence().count{it=="R540_ACTIVATION=NOT_AUTHORIZED"}==1)
        require(report.lineSequence().count{it=="PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN"}==1)
        for((path,row) in rows){
            val owner=path.substringBefore('/')
            val file=path.substringAfter('/')
            if(file in setOf("r541-node-android.apk","r541-rust-jni.apk")){
                require(report.lineSequence().count{it=="R541_INTEGRATION_ARTIFACT="+path+" BYTES="+row.bytes+" SHA256="+row.sha}==1){"R541_EXPORT_REPORT_MISMATCH"}
                continue
            }
            val line=report.lineSequence().single{it.startsWith(owner+" PROJECT=PASS ")}
            val proof=if(file=="r539-output.aab")"AAB_BYTES="+row.bytes+" AAB_SHA256="+row.sha
                      else "ARTIFACT="+file+" BYTES="+row.bytes+" SHA256="+row.sha
            require(line.contains(proof) && (line.endsWith(proof) || line.contains(proof+" "))){"R541_EXPORT_REPORT_MISMATCH"}
        }
        addText("build-evidence.txt",report)
        addText("SHA256SUMS",rows.entries.sortedBy{it.key}.joinToString("\n",postfix="\n"){it.value.sha+"  "+it.key})
        zip.finish();zip.flush();raw.fd.sync();zip.close();closed=true
        checkpoint()
        RecoveryPathAnchor.check(target)
        require(!target.exists())
        Files.move(temp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
        published=true
        return target
    }
    override fun close(){
        try{if(!closed){closed=true;zip.close()}}finally{if(!published)Files.deleteIfExists(temp.toPath())}
    }
    companion object {
        private const val MAX_FILE=1024L*1024*1024
        private const val MAX_TOTAL=4L*1024*1024*1024
        private val stagePattern=Regex("stage-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private val namePattern=Regex("R541-(?:target-|python-)?stage-[0-9a-f-]{36}-[0-9a-f-]{36}\\.zip")
        private val hashPattern=Regex("[0-9a-f]{64}")
        private val expected=mapOf(
            "FAST_HTML/html-output.apk" to 1,"LINUX_RUNTIME/linux-runtime.txt" to 1,
            "WINDOWS_PORTABLE/windows-portable.exe" to 1,
            "ANDROID_CORE/r88-output.apk" to 1,"ANDROID_CORE/r539-output.aab" to 1,
            "EXPO_REACT_NATIVE/r88-output.apk" to 1,"EXPO_REACT_NATIVE/r539-output.aab" to 1,
            "NODE_WEB/r88-output.html" to 1,"NODE_WEB/r541-node-android.apk" to 1,
            "PYTHON_ANDROID/r88-output.apk" to 1,"PYTHON_ANDROID/r539-output.aab" to 1,
            "RUST/r88-output.wasm" to 1,"RUST_ANDROID_NDK/r88-output.so" to 1,"RUST_ANDROID_NDK/r541-rust-jni.apk" to 1,
            "WINDOWS_NATIVE/r88-output.exe" to 1)
        fun directory(noBackup:File):File {
            val parent=RecoveryPathAnchor.checkedAndroidPath(noBackup)
            val dir=File(parent,"r541-artifact-exports")
            RecoveryPathAnchor.check(dir)
            require(dir.isDirectory || dir.mkdir())
            return dir
        }
        fun resolve(noBackup:File,name:String):File {
            require(name.matches(namePattern))
            val file=File(directory(noBackup),name)
            RecoveryPathAnchor.check(file)
            require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS) && file.length() in 1..MAX_TOTAL+8L*1024*1024)
            return file
        }
        fun latest(noBackup:File):File?=directory(noBackup).listFiles().orEmpty()
            .filter{it.name.matches(namePattern)}
            .mapNotNull{runCatching{resolve(noBackup,it.name)}.getOrNull()}
            .maxWithOrNull(compareBy<File>{it.lastModified()}.thenBy{it.name})
        private fun transfer(input:InputStream,out:OutputStream?,size:Long,checkpoint:()->Unit):String {
            val digest=MessageDigest.getInstance("SHA-256")
            val buffer=ByteArray(65536)
            var total=0L
            while(true){
                checkpoint()
                val n=input.read(buffer)
                if(n<0)break
                total=Math.addExact(total,n.toLong())
                require(total<=size){"R541_EXPORT_SIZE_CHANGED"}
                digest.update(buffer,0,n);out?.write(buffer,0,n)
            }
            require(total==size){"R541_EXPORT_SIZE_CHANGED"}
            return digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
        }
        fun copy(file:File,output:OutputStream,checkpoint:()->Unit):String {
            RecoveryPathAnchor.check(file)
            require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS))
            return file.inputStream().use{transfer(it,output,file.length(),checkpoint)}
        }
        fun digest(input:InputStream,size:Long,checkpoint:()->Unit):String=transfer(input,null,size,checkpoint)
    }
}
