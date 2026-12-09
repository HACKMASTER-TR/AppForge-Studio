package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class R542WebHandoffTest {
    private fun fixture(action:(File,File)->Unit){
        val root=Files.createTempDirectory("r542-web-test-").toFile().canonicalFile
        try{
            val source=File(root,"source").apply{mkdir()}
            File(source,"index.html").writeText("<html>42</html>")
            File(source,"assets").mkdir()
            File(source,"assets/app.js").writeText("console.log(42)")
            File(source,"assets/empty.css").writeBytes(byteArrayOf())
            action(root,source)
        }finally{root.deleteRecursively()}
    }
    private fun archive(root:File,source:File,prefix:String,extra:Boolean=false,omit:Boolean=false):File {
        val file=File(root,"test.zip")
        ZipOutputStream(file.outputStream()).use{z->
            source.walkTopDown().filter{it.isFile}.forEach{
                if(omit && it.name=="app.js")return@forEach
                z.putNextEntry(ZipEntry(prefix+it.relativeTo(source).invariantSeparatorsPath))
                it.inputStream().use{input->input.copyTo(z)}
                z.closeEntry()
            }
            if(extra){z.putNextEntry(ZipEntry(prefix+"extra.js"));z.write(1);z.closeEntry()}
        }
        return file
    }
    @Test fun completeTreeAndBothAndroidArchiveLayouts()=fixture{root,source->
        val dest=File(root,"handoff")
        val proof=R542WebHandoff.capture(source,dest)
        assertEquals(3,proof.files.size)
        assertEquals(0L,proof.files.getValue("assets/empty.css").bytes)
        assertEquals(64,proof.digest().length)
        R542WebHandoff.verify(dest,proof)
        for(prefix in listOf("assets/site/","base/assets/site/")){
            R542WebHandoff.verifyArchive(archive(root,dest,prefix),prefix,proof)
        }
        assertThrows(IllegalArgumentException::class.java){R542WebHandoff.capture(source,dest)}
        File(dest,"assets/app.js").writeText("changed")
        assertThrows(IllegalArgumentException::class.java){R542WebHandoff.verify(dest,proof)}
    }
    @Test fun missingExtraAndChangedPackagedFilesRefused()=fixture{root,source->
        val proof=R542WebHandoff.inventory(source)
        val prefix="assets/site/"
        assertThrows(IllegalArgumentException::class.java){R542WebHandoff.verifyArchive(archive(root,source,prefix,extra=true),prefix,proof)}
        assertThrows(IllegalArgumentException::class.java){R542WebHandoff.verifyArchive(archive(root,source,prefix,omit=true),prefix,proof)}
        File(source,"assets/app.js").writeText("console.log(43)")
        assertThrows(IllegalArgumentException::class.java){R542WebHandoff.verifyArchive(archive(root,source,prefix),prefix,proof)}
    }
    @Test fun pathEscapeSymlinkAndOverlapRejected()=fixture{root,source->
        for(path in listOf("../source","/tmp","assets/../assets","assets\\bad")){
            assertThrows(IllegalArgumentException::class.java){R542WebHandoff.resolveOutput(source,path)}
        }
        assertThrows(IllegalArgumentException::class.java){R542WebHandoff.capture(source,File(source,"inside"))}
        Files.createSymbolicLink(File(source,"link").toPath(),File(source,"index.html").toPath())
        assertThrows(IllegalArgumentException::class.java){R542WebHandoff.capture(source,File(root,"dest"))}
        assertFalse(File(root,"dest").exists())
    }
    @Test fun cancellationLeavesNoPartialHandoff()=fixture{root,source->
        var checks=0
        assertThrows(IllegalStateException::class.java){
            R542WebHandoff.capture(source,File(root,"dest")){if(++checks>12)error("CANCELED")}
        }
        assertFalse(File(root,"dest").exists())
        assertFalse(root.listFiles().orEmpty().any{it.name.startsWith(".r542-web-")})
    }
}
