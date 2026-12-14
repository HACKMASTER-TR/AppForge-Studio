package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Test

class R541ArtifactExportTest {
    private val stage="stage-00000000-0000-0000-0000-000000000001"
    private val names=linkedMapOf(
        OfflineModuleId.FAST_HTML to listOf("html-output.apk"),
        OfflineModuleId.LINUX_RUNTIME to listOf("linux-runtime.txt"),
        OfflineModuleId.WINDOWS_PORTABLE to listOf("windows-portable.exe"),
        OfflineModuleId.ANDROID_CORE to listOf("r88-output.apk","r539-output.aab"),
        OfflineModuleId.EXPO_REACT_NATIVE to listOf("r88-output.apk","r539-output.aab"),
        OfflineModuleId.NODE_WEB to listOf("r88-output.html","r541-node-android.apk"),
        OfflineModuleId.PYTHON_ANDROID to listOf("r88-output.apk","r539-output.aab"),
        OfflineModuleId.RUST to listOf("r88-output.wasm"),
        OfflineModuleId.RUST_ANDROID_NDK to listOf("r88-output.so","r541-rust-jni.apk"),
        OfflineModuleId.WINDOWS_NATIVE to listOf("r88-output.exe"))
    private fun sha(file:File)=MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString(""){"%02x".format(it.toInt() and 255)}
    private fun fixture(action:(File,File)->Unit){
        val root=Files.createTempDirectory("r541-test-").toFile().canonicalFile
        try{action(root,R541ArtifactExport.directory(root))}finally{root.deleteRecursively()}
    }
    private fun fill(root:File,export:R541ArtifactExport):String=buildString{
        appendLine("APPFORGE_R540_CANDIDATE_EVIDENCE_V1")
        appendLine("R540_STAGE="+stage)
        for((id,files) in names){
            val dir=File(root,id.name).apply{mkdirs()}
            val integration=mutableListOf<String>()
            val proofs=files.mapNotNull{name->
                val file=File(dir,name).apply{writeText(id.name+"/"+name)}
                val digest=sha(file)
                export.add(id,file,file.length(),digest)
                if(name.startsWith("r541-")){
                    integration.add("R541_INTEGRATION_ARTIFACT="+id.name+"/"+name+" BYTES="+file.length()+" SHA256="+digest)
                    null
                } else if(name.endsWith(".aab"))"AAB_BYTES="+file.length()+" AAB_SHA256="+digest
                else "ARTIFACT="+name+" BYTES="+file.length()+" SHA256="+digest
            }
            appendLine(id.name+" PROJECT=PASS "+proofs.joinToString(" "))
            integration.forEach{appendLine(it)}
        }
        appendLine("R540_BUILD_MATRIX=PASS")
        appendLine("R541_INTEGRATION_BUILD=PASS")
        appendLine("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN")
        appendLine("R540_ACTIVATION=NOT_AUTHORIZED")
        appendLine("APPFORGE_R540_CANDIDATE_EVIDENCE_END")
    }
    @Test fun completeArchiveSurvivesCloseAndContainsExactAllowlist()=fixture{root,dir->
        val archive=R541ArtifactExport(dir,stage).use{it.publish(fill(root,it))}
        assertEquals(archive,R541ArtifactExport.latest(root))
        ZipFile(archive).use{zip->
            assertEquals(17,zip.size())
            for((id,files) in names)for(name in files){
                val entry=zip.getEntry(id.name+"/"+name)
                assertEquals(id.name+"/"+name,zip.getInputStream(entry).bufferedReader().use{it.readText()})
            }
            assertTrue(zip.getInputStream(zip.getEntry("build-evidence.txt")).bufferedReader().use{it.readText()}.contains("R540_BUILD_MATRIX=PASS"))
        }
        val output=java.io.ByteArrayOutputStream()
        val hash=R541ArtifactExport.copy(archive,output){}
        assertEquals(hash,R541ArtifactExport.digest(output.toByteArray().inputStream(),archive.length()){})
    }
    @Test fun finishedArchiveReadbackRejectsChangedBytesMissingEntriesAndReport()=fixture{root,dir->
        val file=File(root,"verify.zip")
        val name="FAST_HTML/html-output.apk"
        val bytes="original".toByteArray()
        val source=File(root,"source").apply{writeBytes(bytes)}
        val hash=sha(source)
        val proof=mapOf(name to (bytes.size.toLong() to hash))
        val report="fixed diagnostic"
        fun writeZip(payload:ByteArray=bytes,text:String=report,extra:Boolean=false,missing:Boolean=false){
            java.util.zip.ZipOutputStream(file.outputStream()).use{zip->
                val entries=linkedMapOf(name to payload,"build-evidence.txt" to text.toByteArray(),
                    "SHA256SUMS" to (hash+"  "+name+"\n").toByteArray())
                if(extra)entries["unexpected"]=byteArrayOf(1)
                if(missing)entries.remove(name)
                for((path,value) in entries){
                    zip.putNextEntry(java.util.zip.ZipEntry(path));zip.write(value);zip.closeEntry()
                }
            }
        }
        writeZip()
        R541ArtifactExport.verifyPrepared(file,proof,report)
        writeZip(payload="tampered".toByteArray())
        assertThrows(IllegalArgumentException::class.java){R541ArtifactExport.verifyPrepared(file,proof,report)}
        writeZip(text="other diagnostic")
        assertThrows(IllegalArgumentException::class.java){R541ArtifactExport.verifyPrepared(file,proof,report)}
        writeZip(extra=true)
        assertThrows(IllegalArgumentException::class.java){R541ArtifactExport.verifyPrepared(file,proof,report)}
        writeZip(missing=true)
        assertThrows(IllegalArgumentException::class.java){R541ArtifactExport.verifyPrepared(file,proof,report)}
    }
    @Test fun incompleteArchiveIsNeverPublished()=fixture{root,dir->
        R541ArtifactExport(dir,stage).use{export->
            assertThrows(IllegalArgumentException::class.java){export.publish("incomplete")}
        }
        assertNull(R541ArtifactExport.latest(root))
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }
    @Test fun targetedArchiveCannotClaimFullMatrix()=fixture{root,dir->
        val owners=setOf(OfflineModuleId.NODE_WEB,OfflineModuleId.RUST_ANDROID_NDK)
        R541ArtifactExport(dir,stage,targeted=true).use{export->
            val report=buildString{
                appendLine("APPFORGE_R541_TARGETED_INTEGRATION_V1")
                appendLine("R540_STAGE="+stage)
                for(id in owners){
                    val folder=File(root,id.name).apply{mkdirs()}
                    for(name in names.getValue(id)){
                        val file=File(folder,name).apply{writeText(name)}
                        val digest=sha(file)
                        export.add(id,file,file.length(),digest)
                        if(name.startsWith("r541-"))appendLine("R541_INTEGRATION_ARTIFACT="+id.name+"/"+name+" BYTES="+file.length()+" SHA256="+digest)
                        else appendLine(id.name+" PROJECT=PASS ARTIFACT="+name+" BYTES="+file.length()+" SHA256="+digest)
                    }
                }
                appendLine("R541_TARGET_ROOTS_UNCHANGED=PASS")
                appendLine("R541_INTEGRATION_BUILD=PASS")
                appendLine("R540_BUILD_MATRIX=NOT_RUN")
                appendLine("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN")
                appendLine("R540_ACTIVATION=NOT_AUTHORIZED")
            }
            assertThrows(IllegalArgumentException::class.java){export.publish(report.replace("R540_BUILD_MATRIX=NOT_RUN","R540_BUILD_MATRIX=PASS"))}
            val zip=export.publish(report)
            assertTrue(zip.name.startsWith("R541-target-"))
            ZipFile(zip).use{assertEquals(6,it.size())}
        }
    }
    @Test fun pythonArchiveIsSeparateAndCannotAuthorizeFullMatrix()=fixture{root,dir->
        val id=OfflineModuleId.PYTHON_ANDROID
        R541ArtifactExport(dir,stage,pythonOnly=true).use{export->
            val apk=File(root,"r88-output.apk").apply{writeText("apk")}
            val aab=File(root,"r539-output.aab").apply{writeText("aab")}
            export.add(id,apk,apk.length(),sha(apk))
            export.add(id,aab,aab.length(),sha(aab))
            assertThrows(IllegalArgumentException::class.java){export.add(OfflineModuleId.ANDROID_CORE,apk,apk.length(),sha(apk))}
            val report=buildString{
                appendLine("APPFORGE_R541_TARGETED_PYTHON_V1")
                appendLine("R540_STAGE="+stage)
                appendLine("PYTHON_ANDROID PROJECT=PASS ARTIFACT="+apk.name+" BYTES="+apk.length()+" SHA256="+sha(apk)+" AAB_BYTES="+aab.length()+" AAB_SHA256="+sha(aab))
                appendLine("R541_TARGET_ROOTS_UNCHANGED=PASS")
                appendLine("R541_PYTHON_BUILD=PASS")
                appendLine("R540_BUILD_MATRIX=NOT_RUN")
                appendLine("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN")
                appendLine("R540_ACTIVATION=NOT_AUTHORIZED")
            }
            assertThrows(IllegalArgumentException::class.java){export.publish(report.replace("R540_BUILD_MATRIX=NOT_RUN","R540_BUILD_MATRIX=PASS"))}
            assertThrows(IllegalArgumentException::class.java){export.publish(report.replace("R541_PYTHON_BUILD=PASS","R541_INTEGRATION_BUILD=PASS"))}
            val zip=export.publish(report)
            assertTrue(zip.name.startsWith("R541-python-"))
            assertEquals(zip,R541ArtifactExport.latest(root))
            ZipFile(zip).use{assertEquals(4,it.size())}
        }
    }
    @Test fun expoArchiveIsSeparateAndCannotAuthorizeFullMatrix()=fixture{root,dir->
        val id=OfflineModuleId.EXPO_REACT_NATIVE
        R541ArtifactExport(dir,stage,expoOnly=true).use{export->
            val apk=File(root,"r88-output.apk").apply{writeText("apk")}
            val aab=File(root,"r539-output.aab").apply{writeText("aab")}
            export.add(id,apk,apk.length(),sha(apk))
            export.add(id,aab,aab.length(),sha(aab))
            assertThrows(IllegalArgumentException::class.java){export.add(OfflineModuleId.ANDROID_CORE,apk,apk.length(),sha(apk))}
            val report=buildString{
                appendLine("APPFORGE_R547_TARGETED_EXPO_V1")
                appendLine("R540_STAGE="+stage)
                appendLine("EXPO_REACT_NATIVE PROJECT=PASS ARTIFACT="+apk.name+" BYTES="+apk.length()+" SHA256="+sha(apk)+" AAB_BYTES="+aab.length()+" AAB_SHA256="+sha(aab))
                appendLine("R541_TARGET_ROOTS_UNCHANGED=PASS")
                appendLine("R547_EXPO_BUILD=PASS")
                appendLine("R540_BUILD_MATRIX=NOT_RUN")
                appendLine("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN")
                appendLine("R540_ACTIVATION=NOT_AUTHORIZED")
            }
            assertThrows(IllegalArgumentException::class.java){export.publish(report.replace("R540_BUILD_MATRIX=NOT_RUN","R540_BUILD_MATRIX=PASS"))}
            assertThrows(IllegalArgumentException::class.java){export.publish(report.replace("R547_EXPO_BUILD=PASS","R541_INTEGRATION_BUILD=PASS"))}
            assertThrows(IllegalArgumentException::class.java){export.publish(report.replace(sha(apk),"0".repeat(64)))}
            assertThrows(IllegalArgumentException::class.java){export.publish(report.replace("R540_ACTIVATION=NOT_AUTHORIZED","R540_ACTIVATION=AUTHORIZED"))}
            val zip=export.publish(report)
            assertTrue(zip.name.startsWith("R541-expo-"))
            assertEquals(zip,R541ArtifactExport.latest(root))
            ZipFile(zip).use{assertEquals(4,it.size())}
        }
    }
    @Test fun diagnosticExtractionRejectsForeignPathAndVerifiesExactBytes()=fixture{root,dir->
        val archive=R541ArtifactExport(dir,stage).use{it.publish(fill(root,it))}
        val path="EXPO_REACT_NATIVE/r88-output.apk"
        val target=File(root,"extracted.apk")
        assertTrue(path in R541ArtifactExport.apkPaths(archive.name))
        assertThrows(IllegalArgumentException::class.java){
            R541ArtifactExport.extractApk(root,archive.name,"../r88-output.apk",target)
        }
        assertFalse(target.exists())
        assertEquals(sha(File(root,path)),R541ArtifactExport.extractApk(root,archive.name,path,target))
        assertEquals(path,target.readText())
        assertThrows(IllegalArgumentException::class.java){R541ArtifactExport.extractApk(root,archive.name,path,target)}
    }
    @Test fun allDiagnosticApksHaveDistinctStableDisplayNames(){
        val paths=R548EngineSpec.exportPaths.filter{it.endsWith(".apk")}
        val names=paths.map{R541ArtifactExport.apkDisplayName(it)}
        assertEquals(6,names.size)
        assertEquals(names.size,names.toSet().size)
        assertEquals("Expo-React-Native.apk",R541ArtifactExport.apkDisplayName("EXPO_REACT_NATIVE/r88-output.apk"))
        assertEquals("Python-Android.apk",R541ArtifactExport.apkDisplayName("PYTHON_ANDROID/r88-output.apk"))
        assertThrows(IllegalArgumentException::class.java){R541ArtifactExport.apkDisplayName("../r88-output.apk")}
    }
    @Test fun historyKeepsBothArchivesAndIgnoresUnrecognizedFiles()=fixture{root,dir->
        val first=R541ArtifactExport(dir,stage).use{it.publish(fill(root,it))}
        val second=R541ArtifactExport(dir,stage).use{it.publish(fill(root,it))}
        File(dir,"unrecognized.zip").writeText("not an export")
        assertEquals(setOf(first,second),R541ArtifactExport.history(root).toSet())
        assertEquals(R541ArtifactExport.history(root).first(),R541ArtifactExport.latest(root))
    }
    @Test fun integrationProofRequired()=fixture{root,dir->
        R541ArtifactExport(dir,stage).use{export->
            val report=fill(root,export).replace("R541_INTEGRATION_BUILD=PASS","R541_INTEGRATION_BUILD=FAIL")
            assertThrows(IllegalArgumentException::class.java){export.publish(report)}
        }
        assertNull(R541ArtifactExport.latest(root))
    }
    @Test fun integrationArtifactHashMustMatchReport()=fixture{root,dir->
        R541ArtifactExport(dir,stage).use{export->
            val report=fill(root,export).lineSequence().joinToString("\n"){
                if(it.startsWith("R541_INTEGRATION_ARTIFACT=NODE_WEB/"))it.substringBefore("SHA256=")+"SHA256="+"0".repeat(64) else it
            }
            assertThrows(IllegalArgumentException::class.java){export.publish(report)}
        }
        assertNull(R541ArtifactExport.latest(root))
    }
    @Test fun wrongHashAndUnexpectedFileFailClosed()=fixture{root,dir->
        val file=File(root,"html-output.apk").apply{writeText("fixed")}
        R541ArtifactExport(dir,stage).use{export->
            assertThrows(IllegalArgumentException::class.java){export.add(OfflineModuleId.RUST,file,file.length(),sha(file))}
            assertThrows(IllegalArgumentException::class.java){export.add(OfflineModuleId.FAST_HTML,file,file.length(),"0".repeat(64))}
        }
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }
    @Test fun reportMismatchNeverReplacesPreviousExport()=fixture{root,dir->
        val prior=R541ArtifactExport(dir,stage).use{it.publish(fill(root,it))}
        R541ArtifactExport(dir,stage).use{export->
            val report=fill(root,export).replace("R540_BUILD_MATRIX=PASS","R540_BUILD_MATRIX=FAIL")
            assertThrows(IllegalArgumentException::class.java){export.publish(report)}
        }
        assertEquals(prior,R541ArtifactExport.latest(root))
        assertEquals(1,dir.listFiles().orEmpty().size)
    }
}
