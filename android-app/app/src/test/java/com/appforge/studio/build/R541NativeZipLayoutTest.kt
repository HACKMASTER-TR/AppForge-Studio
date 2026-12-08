package com.appforge.studio.build

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.zip.CRC32
import org.junit.Assert.*
import org.junit.Test

class R541NativeZipLayoutTest {
    private val path="lib/arm64-v8a/libr88.so"
    private fun fixture(aligned:Boolean,stored:Boolean,action:(File)->Unit){
        val file=File.createTempFile("r541-zip-",".apk")
        try {
            val data=byteArrayOf(1,2,3)
            ZipOutputStream(file.outputStream()).use{z->
                val e=ZipEntry(path)
                if(stored){
                    e.method=ZipEntry.STORED;e.size=data.size.toLong();e.compressedSize=e.size
                    e.crc=CRC32().apply{update(data)}.value
                    if(aligned){
                        val padding=16384-30-path.length-6
                        val extra=ByteArray(padding+6)
                        extra[0]=0x35;extra[1]=0xd9.toByte()
                        val len=padding+2
                        extra[2]=len.toByte();extra[3]=(len shr 8).toByte()
                        extra[4]=0;extra[5]=64
                        e.extra=extra
                    }
                }
                z.putNextEntry(e);z.write(data);z.closeEntry()
            }
            action(file)
        }finally{file.delete()}
    }
    @Test fun alignedStoredPasses()=fixture(true,true){R541NativeZipLayout.requireAlignedStored(it,path)}
    @Test fun misalignedStoredFails()=fixture(false,true){assertThrows(IllegalArgumentException::class.java){R541NativeZipLayout.verifyIfStored(it,path)}}
    @Test fun compressedExtractionIsNotDirectMap()=fixture(false,false){R541NativeZipLayout.verifyIfStored(it,path)}
}
