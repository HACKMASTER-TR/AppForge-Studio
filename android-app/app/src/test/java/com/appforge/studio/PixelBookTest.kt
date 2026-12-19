package com.appforge.studio

import org.junit.Test
import org.junit.Assert.*
import java.nio.file.Files
import java.io.File

class PixelBookTest {
    private val red=0xffff0000.toInt()
    @Test fun fillWithWallDoesNotWrap(){
        for(n in listOf(16,32,64,128,256)){
            val b=PixelBook(n)
            b.paint(0,(0 until n).map{it*n+1},red)
            b.paint(0,listOf(0),-1,true)
            assertEquals(n,b.flat().count{it == -1})
            assertEquals(n,b.flat().count{it==red})
            b.undo()
            assertEquals(0,b.flat()[0])
            b.redo()
            assertEquals(-1,b.flat()[0])
        }
    }
    @Test fun independentLayersAndFrames(){
        val b=PixelBook(16)
        b.paint(0,listOf(0),red)
        b.paint(1,listOf(0),-1)
        b.duplicate()
        b.paint(1,listOf(0),0)
        assertEquals(red,b.flat()[0])
        assertEquals(-1,b.sheet()[0])
        assertEquals(red,b.sheet()[16])
        b.transform(0,true)
        assertEquals(red,b.flat()[15])
        b.transform(0,false)
        assertEquals(red,b.flat()[0])
        b.deleteFrame()
        assertEquals(1,b.count)
        b.undo()
        assertEquals(2,b.count)
        b.paint(0,listOf(2),red)
        assertFalse(b.canRedo)
    }
    @Test fun limitsAndUndo(){
        val b=PixelBook(256)
        repeat(11){b.duplicate()}
        assertThrows(IllegalArgumentException::class.java){b.duplicate()}
        assertThrows(IllegalArgumentException::class.java){b.paint(0,listOf(-1),-1)}
        assertThrows(IllegalArgumentException::class.java){PixelBook(1024)}
        repeat(50){b.paint(0,listOf(it),-1)}
        repeat(16){b.undo()}
        assertFalse(b.canUndo)
    }
    @Test fun referenceAudit(){
        val base=Files.createTempDirectory("media").toFile()
        try {
            val dir=File(base,"projects/a").apply{mkdirs()}
            File(dir,"css").mkdir()
            File(dir,"css/site.css").writeText("body{background:url(../used.png?v=1)}")
            File(dir,"index.html").writeText("""<img src="missing.webp"><img src="https://cdn.test/x.jpg">""")
            File(dir,"used.png").writeText("a")
            File(dir,"free.wav").writeText("b")
            val report=ProjectMedia.inspect(base,dir.path){}
            assertTrue(report.contains("missing.webp")&&report.contains("free.wav"))
            assertFalse(report.contains("used.png")||report.contains("cdn.test"))
            assertThrows(IllegalArgumentException::class.java){ProjectMedia.inspect(base,base.path){}}
            val link=File(dir,"bad").toPath()
            Files.createSymbolicLink(link,base.toPath())
            try{assertThrows(IllegalArgumentException::class.java){ProjectMedia.inspect(base,dir.path){}}}
            finally{Files.delete(link)}
        }finally{base.deleteRecursively()}
    }
    @Test fun sampling(){
        assertEquals(250.0,com.appforge.studio.build.cpuPercent(100,250)!!,0.0)
        assertNull(com.appforge.studio.build.cpuPercent(0,0))
        assertNull(com.appforge.studio.build.usedBytes(10,12))
        assertNull(com.appforge.studio.build.usedBytes(null,0))
        assertEquals(4L,com.appforge.studio.build.usedBytes(10,6))
    }
}
