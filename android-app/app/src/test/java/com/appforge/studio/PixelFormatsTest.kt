package com.appforge.studio

import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Test

class PixelFormatsTest {
    @Test fun completeDocumentAndDamagedInputs() {
        val b=PixelBook(32)
        b.paint(0,listOf(0),-1)
        b.paint(1,listOf(0),-65536)
        b.duplicate()
        b.swapLayers()
        val data=ByteArrayOutputStream().also{b.write(it,180)}.toByteArray()
        val (copy,delay)=PixelBook.read(data.inputStream())
        assertEquals(180,delay)
        assertEquals(1,copy.position)
        assertArrayEquals(b.sheet(),copy.sheet())
        assertEquals(-1,copy.flat()[0])
        copy.swapLayers()
        assertEquals(-65536,copy.flat()[0])
        copy.undo()
        assertEquals(-1,copy.flat()[0])
        val bad=listOf(data.copyOf(10), data+byteArrayOf(1),data.copyOf().apply{this[6]=127},
            data.copyOf().apply{this[0]=0},data.copyOf().apply{this[lastIndex]=0;this[lastIndex-1]=1})
        for(bytes in bad)assertTrue(runCatching{PixelBook.read(bytes.inputStream())}.isFailure)
    }
    @Test fun gifIndependentDecoder(){
        for(size in PixelBook.sizes){
            val b=PixelBook(size)
            b.paint(0,listOf(0),-65536,true)
            b.duplicate()
            b.paint(0,listOf(0),0,true)
            b.paint(1,listOf(size*size-1),-1)
            val bytes=ByteArrayOutputStream().also{PixelFormats.gif(it,b,160)}.toByteArray()
            val reader=ImageIO.getImageReadersByFormatName("gif").next()
            try{
                ImageIO.createImageInputStream(bytes.inputStream()).use{input->
                    reader.input=input
                    assertEquals(2,reader.getNumImages(true))
                    repeat(2){index->
                        val decoded=reader.read(index)
                        assertArrayEquals(b.flat(index),decoded.getRGB(0,0,size,size,null,0,size))
                    }
                }
            }finally{reader.dispose()}
        }
    }
    @Test fun atlasOffsetsAndEntries(){
        val data=ByteArrayOutputStream().also{PixelFormats.atlas(it,16,3,120){out->out.write(123)}}
        ZipInputStream(data.toByteArray().inputStream()).use{zip->
            assertEquals("sprite.png",zip.nextEntry.name)
            assertEquals(123,zip.read())
            assertEquals("sprite.json",zip.nextEntry.name)
            val json=String(zip.readBytes(),Charsets.UTF_8)
            assertTrue(json.contains(""""x":32,"y":0,"w":16"""))
            assertTrue(json.contains(""""duration":120"""))
            assertTrue(json.contains(""""w":48,"h":16"""))
            assertNull(zip.nextEntry)
        }
    }
    @Test fun invalidDurationsAndDimensions(){
        assertThrows(IllegalArgumentException::class.java){PixelFormats.gif(ByteArrayOutputStream(),PixelBook(16),0)}
        assertThrows(IllegalArgumentException::class.java){PixelFormats.atlas(ByteArrayOutputStream(),16,13,100){}}
    }
}
