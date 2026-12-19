package com.appforge.studio

import java.io.*
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Offline exporters. No file names or code are accepted from the project. */
internal object PixelFormats {
    fun atlas(out:OutputStream,n:Int,count:Int,delayMs:Int,writeImage:(OutputStream)->Unit) {
        require(n in PixelBook.sizes && count in 1..12 && delayMs in 20..2000)
        val entries=(0 until count).joinToString(","){i->
            """{"filename":"frame_$i","frame":{"x":${i*n},"y":0,"w":$n,"h":$n},"rotated":false,"trimmed":false,"spriteSourceSize":{"x":0,"y":0,"w":$n,"h":$n},"sourceSize":{"w":$n,"h":$n},"duration":$delayMs}"""
        }
        val json="""{"frames":[$entries],"meta":{"image":"sprite.png","format":"RGBA8888","size":{"w":${n*count},"h":$n},"scale":"1"}}"""
        ZipOutputStream(out).use { zip->
            zip.putNextEntry(ZipEntry("sprite.png"))
            writeImage(zip)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("sprite.json"))
            zip.write(json.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    fun gif(output:OutputStream,book:PixelBook,delayMs:Int) {
        require(delayMs in 20..2000 && delayMs%10==0)
        val colors=linkedMapOf(0 to 0)
        for(i in 0 until book.count) for(c in book.flat(i)){
            if(c !in colors){
                require(colors.size<256) { "GIF palette limit" }
                colors[c]=colors.size
            }
        }
        val out=output.buffered()
        fun bytes(vararg values:Int){for(value in values)out.write(value)}
        fun word(value:Int)=bytes(value,value ushr 8)
        val n=book.size
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        word(n);word(n)
        bytes(0xf7,0,0)
        colors.keys.forEach{bytes(it ushr 16,it ushr 8,it)}
        repeat(256-colors.size){bytes(0,0,0)}
        bytes(0x21,0xff,11)
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        bytes(3,1,0,0,0)
        for(i in 0 until book.count){
            bytes(0x21,0xf9,4,9)
            word(delayMs/10)
            bytes(0,0,0x2c)
            word(0);word(0);word(n);word(n)
            bytes(0,8)
            // Clear before dictionary growth changes the GIF code width.
            val block=ByteArray(255)
            var length=0
            var bits=0
            var pending=0
            fun flushBlock(){
                if(length>0){out.write(length);out.write(block,0,length);length=0}
            }
            fun emit(c:Int){
                pending=pending or (c shl bits)
                bits+=9
                while(bits>=8){
                    block[length++]=pending.toByte()
                    if(length==block.size)flushBlock()
                    bits-=8
                    pending=pending ushr 8
                }
            }
            book.flat(i).forEachIndexed {j,c->
                if(j%250==0)emit(256)
                emit(colors.getValue(c))
            }
            emit(257)
            if(bits!=0)block[length++]=pending.toByte()
            flushBlock()
            out.write(0)
        }
        out.write(0x3b)
        out.flush()
    }
}
