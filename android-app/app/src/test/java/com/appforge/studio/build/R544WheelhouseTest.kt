package com.appforge.studio.build
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
class R544WheelhouseTest {
    @Test fun exactHashOnly(){
        val root=Files.createTempDirectory("r544-wheel").toFile().canonicalFile
        try{
            val src=File(root,"src").apply{mkdir()}
            val wheel=File(src,"appforge-wheelhouse").apply{mkdir()}.let{File(it,"demo-1.0-py3-none-any.whl").apply{writeText("test bytes")}}
            val req=File(root,"requirements.txt").apply{writeText("demo==1.0 --hash=sha256:"+VerifiedModuleDownload.sha(wheel))}
            assertTrue(R544Wheelhouse.stage(src,req,File(root,"wheelhouse")))
            req.writeText("demo>=1.0")
            assertThrows(IllegalArgumentException::class.java){R544Wheelhouse.stage(src,req,File(root,"bad"))}
            req.writeText("demo==1.0 --hash=sha256:"+"a".repeat(64))
            assertThrows(IllegalArgumentException::class.java){R544Wheelhouse.stage(src,req,File(root,"bad"))}
            assertFalse(File(root,"bad").exists())
        }finally{root.deleteRecursively()}
    }
}
