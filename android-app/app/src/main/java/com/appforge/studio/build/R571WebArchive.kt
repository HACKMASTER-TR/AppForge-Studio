package com.appforge.studio.build

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Independent fixed integration archive. No current-matrix or activation
 * authority. Publish only after the original-root postcheck succeeds. */
internal object R571WebArchive {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val names=setOf("R569-Web.apk","R569-Web.exe","index.html","answer.wasm")
    private val nativeNames=setOf("R580-answer.obj","R580-Rust-Windows.exe")
    private val pythonNames=setOf("R583-appforge-native.so","R583-PyO3.apk")
    private val expoNames=setOf("R586-Rust.so","R586-Expo.apk","R586-Expo.aab")
    private val allowedGroups=listOf(nativeNames,pythonNames,expoNames)
    private fun validNames(keys:Set<String>):Boolean{
        if(!keys.containsAll(names) || !keys.all{it in names+nativeNames+pythonNames+expoNames})return false
        return allowedGroups.all{group->keys.intersect(group).let{it.isEmpty() || it==group}}
    }
    private val sha=Regex("[a-f0-9]{64}")
    private const val MAX=768L*1024*1024
    internal val pattern=Regex("R571-web-[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}[.]zip")
    internal data class Row(val size:Long,val sha256:String)
    internal fun encode(rows:Map<String,Row>):String{
        require(validNames(rows.keys) && rows.values.all{it.size in 1..MAX && sha.matches(it.sha256)} &&
            rows.values.sumOf{it.size}<=MAX)
        return rows.entries.sortedBy{it.key}.joinToString("\n",postfix="\n"){it.value.sha256+" "+it.value.size+" "+it.key}
    }
    internal fun decode(raw:String):Map<String,Row>{
        val lines=raw.split('\n')
        require(lines.size in 5..12 && lines.last().isEmpty())
        val rows=linkedMapOf<String,Row>()
        for(line in lines.dropLast(1)){
            val p=line.split(' ');require(p.size==3 && p[2] in (names+nativeNames+pythonNames+expoNames) && p[2] !in rows)
            rows[p[2]]=Row(p[1].toLong(),p[0])
        }
        require(encode(rows)==raw)
        return rows
    }
    private fun dir(noBackup:File,create:Boolean):File?{
        val parent=RecoveryPathAnchor.checkedAndroidPath(noBackup)
        val d=File(parent,"r571-web-archives")
        RecoveryPathAnchor.check(d)
        if(!Files.exists(d.toPath(),nf)){
            if(!create)return null
            require(d.mkdir())
            RuntimeFileClone.sync(parent,true)
        }
        require(Files.isDirectory(d.toPath(),nf))
        return d
    }
    private fun verify(file:File,check:()->Unit,expected:Map<String,Row>?=null,expectedReport:String?=null){
        RecoveryPathAnchor.check(file)
        require(Files.isRegularFile(file.toPath(),nf) && file.length() in 1..MAX+1024*1024)
        ZipFile(file).use{zip->
            require(zip.size() in 6..13)
            val entries=zip.entries().toList()
            val dataNames=entries.map{it.name}.toSet()-setOf("SHA256SUMS","build-evidence.txt")
            require(validNames(dataNames) && entries.size==dataNames.size+2 &&
                entries.map{it.name}.toSet()==dataNames+setOf("SHA256SUMS","build-evidence.txt") && entries.none{it.isDirectory})
            fun text(name:String):String{
                val e=requireNotNull(zip.getEntry(name));require(e.size in 1..65536)
                val crc=CRC32()
                val raw=zip.getInputStream(e).use{input->
                    val stream=CheckedInputStream(input,crc)
                    stream.readNBytes(e.size.toInt()).also{require(it.size.toLong()==e.size && stream.read()==-1)}
                }
                require(crc.value==e.crc)
                return raw.toString(Charsets.UTF_8).also{require(raw.contentEquals(it.toByteArray(Charsets.UTF_8)))}
            }
            val rows=decode(text("SHA256SUMS"))
            require(rows.keys==dataNames)
            val report=text("build-evidence.txt")
            if(expected!=null)require(rows==expected)
            if(expectedReport!=null)require(report==expectedReport)
            require(report.lineSequence().count{it=="R571_HISTORICAL_POSTCHECK=PASS"}==1 &&
                report.lineSequence().count{it=="R569_NODE_RUST_WASM_EXECUTION=PASS VALUE=42"}==1 &&
                report.lineSequence().count{it=="R569_ANDROID_WINDOWS_RUNTIME=NOT_RUN"}==1 &&
                report.lineSequence().count{it=="PRODUCTION_ACTIVATION=NO"}==1)
            for((name,row) in rows){
                check()
                val e=requireNotNull(zip.getEntry(name));require(e.size==row.size)
                val crc=CRC32()
                require(zip.getInputStream(e).use{R541ArtifactExport.digest(CheckedInputStream(it,crc),row.size,check)}==row.sha256 &&
                    crc.value==e.crc)
            }
            if(rows.keys.containsAll(expoNames)){
                val so=rows.getValue("R586-Rust.so");val apk=rows.getValue("R586-Expo.apk");val aab=rows.getValue("R586-Expo.aab")
                for(line in R586ExpoBridge.rows(so.sha256,so.size,apk.sha256,apk.size,aab.sha256,aab.size))
                    require(report.lineSequence().count{it==line}==1)
            }else require(report.lineSequence().none{it=="R586_EXPO_RUST_PYTHON=BUILD_PAYLOAD_PASS"})
            if(rows.keys.containsAll(pythonNames)){
                val module=rows.getValue("R583-appforge-native.so");val apk=rows.getValue("R583-PyO3.apk")
                for(line in R583Pyo3Integration.resultRows(module.sha256,module.size,apk.sha256,apk.size))
                    require(report.lineSequence().count{it==line}==1)
            }else require(report.lineSequence().none{it=="R583_PYO3_ANDROID=BUILD_PAYLOAD_PASS"})
            if(rows.keys.containsAll(nativeNames)){
                require(report.lineSequence().count{it=="R580_RUST_WINDOWS_NATIVE=BUILD_LINK_PASS"}==1 &&
                    report.lineSequence().count{it=="R580_WINDOWS_RUNTIME=NOT_RUN"}==1)
                for((name,prefix) in listOf("R580-answer.obj" to "R580_COFF_SHA256=","R580-Rust-Windows.exe" to "R580_WINDOWS_EXE_SHA256=")){
                    val r=rows.getValue(name)
                    require(report.lineSequence().count{it==prefix+r.sha256+" BYTES="+r.size}==1)
                }
            }else require(report.lineSequence().none{it=="R580_RUST_WINDOWS_NATIVE=BUILD_LINK_PASS"})
            if(report.lineSequence().any{it.startsWith("R579_")}){
                require(report.lineSequence().count{it=="R579_PYTHON_NODE_RUST_HANDOFF=PASS VALUE=42"}==1 &&
                    report.lineSequence().count{it=="R579_EMBEDDED_ANDROID_PYTHON_RUNTIME=NOT_RUN"}==1)
                val hash=report.lineSequence().single{it.startsWith("R579_PYTHON_DATA_SHA256=")}.substringAfter('=')
                require(sha.matches(hash))
                val entry=requireNotNull(zip.getEntry("index.html"))
                require(entry.size in 1..1024L*1024)
                val html=zip.getInputStream(entry).use{input->
                    val raw=input.readNBytes(entry.size.toInt())
                    require(raw.size.toLong()==entry.size && input.read()==-1)
                    raw.toString(Charsets.UTF_8)
                }
                val data=Regex("""<script id="r579-python-data" type="application/json">([^<]+)</script>""").findAll(html).single().groupValues[1]
                require(R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256").digest(data.toByteArray(Charsets.UTF_8)))==hash)
            }
            require(report.lineSequence().count{it=="R569_FAST_HTML_RUST_APK=BUILD_PAYLOAD_PASS SHA256="+rows.getValue("R569-Web.apk").sha256+" BYTES="+rows.getValue("R569-Web.apk").size}==1)
            require(report.lineSequence().count{it=="R569_NODE_RUST_WINDOWS_PORTABLE=BUILD_PAYLOAD_PASS SHA256="+rows.getValue("R569-Web.exe").sha256+" BYTES="+rows.getValue("R569-Web.exe").size}==1)
        }
    }
    internal fun publish(noBackup:File,root:File,report:String,check:()->Unit):File{
        val files=linkedMapOf("R569-Web.apk" to File(root,"android/html-output.apk"),"R569-Web.exe" to File(root,"r569-web.exe"),
            "index.html" to File(root,"site/index.html"),"answer.wasm" to File(root,"site/answer.wasm"))
        if(report.lineSequence().any{it=="R580_RUST_WINDOWS_NATIVE=BUILD_LINK_PASS"}){
            files["R580-answer.obj"]=File(root,"r580-answer.obj")
            files["R580-Rust-Windows.exe"]=File(root,"r580-rust-windows.exe")
        }
        if(report.lineSequence().any{it=="R583_PYO3_ANDROID=BUILD_PAYLOAD_PASS"}){
            files["R583-appforge-native.so"]=File(root,"r583-appforge-native.so")
            files["R583-PyO3.apk"]=File(root,"r583-pyo3.apk")
        }
        if(report.lineSequence().any{it=="R586_EXPO_RUST_PYTHON=BUILD_PAYLOAD_PASS"}){
            files["R586-Rust.so"]=File(root,"r586-rust.so")
            files["R586-Expo.apk"]=File(root,"r586-expo.apk")
            files["R586-Expo.aab"]=File(root,"r586-expo.aab")
        }
        val rows=files.mapValues{(_,file)->
            check();RecoveryPathAnchor.check(file)
            require(Files.isRegularFile(file.toPath(),nf) && file.length() in 1..MAX)
            Row(file.length(),R525Digest.FileHasher().sha(file,check))
        }
        val manifest=encode(rows)
        require(report.toByteArray(Charsets.UTF_8).size in 1..65536)
        val d=requireNotNull(dir(noBackup,true))
        require(d.usableSpace>rows.values.sumOf{it.size}+64L*1024*1024)
        val target=File(d,"R571-web-"+UUID.randomUUID()+".zip")
        val temp=Files.createTempFile(d.toPath(),".r571-", ".part").toFile()
        try{
            FileOutputStream(temp).use{raw->
                ZipOutputStream(raw).use{zip->
                    zip.setLevel(0)
                    for((name,file) in files){
                        check();zip.putNextEntry(ZipEntry(name))
                        require(R541ArtifactExport.copy(file,zip,check)==rows.getValue(name).sha256)
                        zip.closeEntry()
                    }
                    for((name,value) in mapOf("SHA256SUMS" to manifest,"build-evidence.txt" to report)){
                        zip.putNextEntry(ZipEntry(name));zip.write(value.toByteArray(Charsets.UTF_8));zip.closeEntry()
                    }
                    zip.finish();zip.flush();raw.fd.sync()
                }
            }
            verify(temp,check,rows,report)
            check()
            require(!Files.exists(target.toPath(),nf))
            Files.move(temp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(d,true)
            return target
        }finally{Files.deleteIfExists(temp.toPath())}
    }
    internal fun history(noBackup:File):List<File> =
        dir(noBackup,false)?.listFiles().orEmpty().filter{pattern.matches(it.name) &&
            Files.isRegularFile(it.toPath(),nf)}
    internal fun resolve(noBackup:File,name:String,check:()->Unit={}):File{
        require(pattern.matches(name))
        val f=File(requireNotNull(dir(noBackup,false)),name)
        verify(f,check)
        return f
    }
}
