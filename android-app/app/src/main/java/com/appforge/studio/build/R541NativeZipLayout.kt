package com.appforge.studio.build

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile
import java.util.zip.ZipEntry

/** Check the actual local payload offset of directly mapped Rust JNI in a final
 * signed APK. Compressed entries may use normal extraction; AAB is not an APK.
 * No repacking or mutation of an imported project or its signed output. */
internal object R541NativeZipLayout {
    private fun RandomAccessFile.u16():Int=readUnsignedByte() or (readUnsignedByte() shl 8)
    private fun RandomAccessFile.u32():Long=u16().toLong() or (u16().toLong() shl 16)
    fun verifyIfStored(file:File,path:String) {
        val stored=ZipFile(file).use{z->requireNotNull(z.getEntry(path)).method==ZipEntry.STORED}
        if(stored)requireAlignedStored(file,path)
    }
    fun requireAlignedStored(file:File,path:String) {
        RandomAccessFile(file,"r").use{r->
            require(r.length() in 22..0xfffffffeL){"R541_ZIP_SIZE"}
            val min=(r.length()-65557).coerceAtLeast(0)
            var end=r.length()-22
            var found=false
            while(end>=min){
                r.seek(end)
                if(r.u32()==0x06054b50L){
                    r.seek(end+20)
                    if(end+22+r.u16()==r.length()){found=true;break}
                }
                end--
            }
            require(found){"R541_ZIP_EOCD"}
            r.seek(end+4)
            require(r.u16()==0 && r.u16()==0){"R541_ZIP_MULTIDISK"}
            val diskCount=r.u16();val count=r.u16()
            require(diskCount==count && count in 1..65534){"R541_ZIP_COUNT"}
            val size=r.u32();val central=r.u32()
            require(central+size==end && central>=0){"R541_ZIP_CENTRAL"}
            var pos=central
            var matches=0
            repeat(count){
                require(pos+46<=end)
                r.seek(pos)
                require(r.u32()==0x02014b50L)
                r.seek(pos+10);val method=r.u16()
                r.seek(pos+28);val n=r.u16();val x=r.u16();val c=r.u16()
                require(pos+46+n+x+c<=end)
                r.seek(pos+42);val local=r.u32()
                val name=ByteArray(n);r.readFully(name)
                if(name.contentEquals(path.toByteArray(Charsets.UTF_8))){
                    require(++matches==1 && method==0 && local+30<=central){"R541_JNI_ZIP_ENTRY"}
                    r.seek(local);require(r.u32()==0x04034b50L)
                    r.seek(local+8);require(r.u16()==0)
                    r.seek(local+26);val ln=r.u16();val lx=r.u16()
                    require(local+30+ln+lx<=central)
                    val localName=ByteArray(ln);r.readFully(localName)
                    require(localName.contentEquals(name))
                    require((local+30+ln+lx)%16384L==0L){"R541_JNI_ZIP_ALIGNMENT"}
                }
                pos+=46+n+x+c
            }
            require(pos==end && matches==1){"R541_JNI_ZIP_ENTRY"}
        }
    }
}
