package com.appforge.studio.build

import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.zip.CRC32
import java.util.zip.ZipFile
import java.util.zip.ZipEntry

/** Fixed diagnostic artifacts only. Never modifies signed outputs.
 * ELF dependencies not packaged alongside a library are reported, not presumed
 * missing: public Android libraries may be supplied by the target OS. */
internal object R548ArtifactAudit {
    private const val MAX_ARCHIVE=1024L*1024*1024
    private const val MAX_EXPANDED=4L*1024*1024*1024
    private const val MAX_CONFIG=1024*1024
    private val native=Regex("(?:[^/]+/)?lib/(arm64-v8a|x86_64|armeabi-v7a|x86)/([^/]+[.]so)")
    internal data class Elf(val aligned:Boolean,val relro:Boolean,val needed:Set<String>)
    private data class Segment(val type:Long,val offset:Long,val address:Long,val fileSize:Long,val memSize:Long,val align:Long)
    private fun ByteBuffer.u16(p:Int)=getShort(p).toInt() and 65535
    private fun ByteBuffer.u32(p:Int)=getInt(p).toLong() and 0xffffffffL
    private fun little(b:ByteArray)=ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
    private fun bytes(open:()->InputStream,offset:Long,count:Int,size:Long):ByteBuffer{
        require(offset>=0 && count>=0 && offset<=size-count){"R548_ELF_RANGE"}
        return open().use{input->
            input.skipNBytes(offset)
            val b=input.readNBytes(count)
            require(b.size==count){"R548_ELF_TRUNCATED"}
            little(b)
        }
    }
    internal fun elf64(size:Long,machine:Int,open:()->InputStream):Elf{
        require(size in 64..MAX_ARCHIVE){"R548_ELF_SIZE"}
        val h=bytes(open,0,64,size)
        require((0..6).map{h.get(it).toInt() and 255}==listOf(127,69,76,70,2,1,1))
        require(h.u16(16)==3 && h.u16(18)==machine && h.u32(20)==1L){"R548_ELF_MACHINE"}
        val count=h.u16(56)
        require(h.u16(52)==64 && h.u16(54)==56 && count in 1..4095)
        val ph=bytes(open,h.getLong(32),count*56,size)
        val segments=(0 until count).map{i->
            val p=i*56
            Segment(ph.u32(p),ph.getLong(p+8),ph.getLong(p+16),ph.getLong(p+32),ph.getLong(p+40),ph.getLong(p+48))
        }
        val loads=segments.filter{it.type==1L}
        require(loads.isNotEmpty()){"R548_ELF_LOAD_MISSING"}
        for(s in loads){
            require(s.offset>=0 && s.fileSize>=0 && s.memSize>=s.fileSize &&
                s.offset<=size-s.fileSize && s.address>=0 && s.address<=Long.MAX_VALUE-s.memSize){"R548_ELF_LOAD_RANGE"}
        }
        val aligned=loads.all{it.align>=16384 && (it.align and (it.align-1))==0L &&
            it.offset%it.align==it.address%it.align}
        // Presence only: not a proof of effective RELRO page protection.
        val relro=segments.any{it.type==0x6474e552L && it.memSize>0}
        val dynamic=segments.filter{it.type==2L}
        require(dynamic.size<=1){"R548_ELF_DYNAMIC_DUPLICATE"}
        if(dynamic.isEmpty())return Elf(aligned,relro,emptySet())
        val d=dynamic.single()
        require(d.fileSize in 16..(1024L*1024) && d.fileSize%16==0L)
        val table=bytes(open,d.offset,d.fileSize.toInt(),size)
        val needed=mutableListOf<Long>()
        var str:Long?=null
        var len:Long?=null
        var end=false
        while(table.remaining()>=16){
            val tag=table.long;val value=table.long
            if(tag==0L){end=true;break}
            when(tag){
                1L->needed.add(value)
                5L->{require(str==null);str=value}
                10L->{require(len==null);len=value}
            }
        }
        require(end){"R548_ELF_DYNAMIC_UNTERMINATED"}
        if(needed.isEmpty())return Elf(aligned,relro,emptySet())
        val address=requireNotNull(str)
        val length=requireNotNull(len)
        require(length in 1..(4L*1024*1024))
        val mapping=loads.filter{address>=it.address && address-it.address<=it.fileSize-length}
        require(mapping.size==1){"R548_ELF_STRTAB_MAPPING"}
        val load=mapping.single()
        val strings=bytes(open,load.offset+(address-load.address),length.toInt(),size).array()
        val deps=needed.map{index->
            require(index in 0 until length)
            val start=index.toInt()
            var stop=start
            while(stop<strings.size && strings[stop].toInt()!=0 && stop-start<=255)stop++
            require(stop<strings.size && stop>start && stop-start<=255 && strings[stop].toInt()==0)
            String(strings,start,stop-start,Charsets.US_ASCII).also{
                require(it.matches(Regex("[A-Za-z0-9_.+-]{1,255}"))){"R548_ELF_NEEDED_NAME"}
            }
        }.toSet()
        return Elf(aligned,relro,deps)
    }

    // Narrow, bounded protobuf reader for the official BundleConfig path:
    // BundleConfig.optimizations(2).uncompress_native_libraries(2).alignment(2).
    // Unknown fields are skipped; no general bundletool validation is claimed.
    private data class Field(val number:Int,val wire:Int,val value:Long,val data:ByteArray?)
    private fun fields(data:ByteArray):List<Field>{
        require(data.size<=MAX_CONFIG)
        var pos=0
        fun varint():Long{
            var value=0L
            repeat(10){i->
                require(pos<data.size){"R548_BUNDLE_PROTO_TRUNCATED"}
                val x=data[pos++].toInt() and 255
                require(i!=9 || x<=1)
                value=value or ((x and 127).toLong() shl (i*7))
                if(x<128)return value
            }
            error("R548_BUNDLE_PROTO_VARINT")
        }
        fun skip(n:Int){require(n>=0 && n<=data.size-pos);pos+=n}
        val result=mutableListOf<Field>()
        while(pos<data.size){
            require(result.size<8192)
            val key=varint()
            val number=key ushr 3
            require(number in 1..536870911)
            val wire=(key and 7).toInt()
            val field=when(wire){
                0->Field(number.toInt(),wire,varint(),null)
                1->{skip(8);Field(number.toInt(),wire,0,null)}
                2->{
                    val n=varint();require(n in 0..(data.size-pos).toLong())
                    val start=pos;skip(n.toInt())
                    Field(number.toInt(),wire,0,data.copyOfRange(start,pos))
                }
                5->{skip(4);Field(number.toInt(),wire,0,null)}
                else->error("R548_BUNDLE_PROTO_WIRE")
            }
            result.add(field)
        }
        return result
    }
    internal fun bundleAlignment(data:ByteArray):String{
        fun single(items:List<Field>,number:Int,wire:Int):Field?{
            val matching=items.filter{it.number==number}
            require(matching.size<=1 && matching.all{it.wire==wire}){"R548_BUNDLE_PROTO_FIELD"}
            return matching.singleOrNull()
        }
        val opt=single(fields(data),2,2)?.data?:return "UNSPECIFIED"
        val uncompress=single(fields(opt),2,2)?.data?:return "UNSPECIFIED"
        val value=single(fields(uncompress),2,0)?.value?:0
        return when(value){0L->"UNSPECIFIED";1L->"PAGE_ALIGNMENT_4K";2L->"PAGE_ALIGNMENT_16K";3L->"PAGE_ALIGNMENT_64K";else->"UNKNOWN_ENUM"}
    }

    fun inspect(file:File,checkpoint:()->Unit={}):List<String>{
        checkpoint()
        if(file.extension !in setOf("apk","aab","so"))return emptyList()
        RecoveryPathAnchor.check(file)
        require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS) && file.length() in 1..MAX_ARCHIVE)
        if(file.extension=="so"){
            val elf=elf64(file.length(),183){file.inputStream()}
            return listOf("R548_ELF64="+file.name+" ALIGN16K="+elf.aligned+" RELRO_PRESENT="+elf.relro+
                " NEEDED="+elf.needed.sorted().joinToString(","))
        }
        val apk=file.extension=="apk"
        val lines=mutableListOf<String>()
        var expanded=0L
        val libraries=linkedMapOf<String,Elf>()
        val abiNames=mutableMapOf<String,MutableSet<String>>()
        val names=hashSetOf<String>()
        var storedAligned=0
        var storedUnaligned=0
        var skipped32=0
        ZipFile(file).use{zip->
            val entries=zip.entries()
            val buffer=ByteArray(65536)
            while(entries.hasMoreElements()){
                checkpoint()
                val e=entries.nextElement()
                FastHtmlAabVerification.requireSafeName(e.name,e.isDirectory)
                require(names.add(e.name) && names.size<=65534){"R548_ARCHIVE_DUPLICATE"}
                require(e.size in 0..MAX_EXPANDED && e.crc>=0)
                val crc=CRC32()
                var count=0L
                zip.getInputStream(e).use{input->
                    while(true){
                        checkpoint()
                        val n=input.read(buffer)
                        if(n<0)break
                        count=Math.addExact(count,n.toLong());expanded=Math.addExact(expanded,n.toLong())
                        require(count<=e.size && expanded<=MAX_EXPANDED)
                        crc.update(buffer,0,n)
                    }
                }
                require(count==e.size && crc.value==e.crc && (!e.isDirectory || count==0L)){"R548_ARCHIVE_CRC"}
                val match=native.matchEntire(e.name)?:continue
                if(e.isDirectory)continue
                val abi=match.groupValues[1]
                val name=match.groupValues[2]
                abiNames.getOrPut(abi){linkedSetOf()}.add(name)
                if(abi!="arm64-v8a" && abi!="x86_64"){skipped32++;continue}
                libraries[e.name]=elf64(e.size,if(abi=="arm64-v8a")183 else 62){zip.getInputStream(e)}
                if(apk && e.method==ZipEntry.STORED){
                    if(runCatching{R541NativeZipLayout.requireAlignedStored(file,e.name)}.isSuccess)storedAligned++ else storedUnaligned++
                }
            }
            val required=if(apk)listOf("AndroidManifest.xml","classes.dex") else listOf("BundleConfig.pb","base/manifest/AndroidManifest.xml","base/dex/classes.dex")
            require(required.all{zip.getEntry(it)?.size?.let{size->size>0}==true}){"R548_ARCHIVE_REQUIRED"}
            if(!apk){
                val config=zip.getEntry("BundleConfig.pb")
                require(config.size in 1..MAX_CONFIG.toLong())
                val value=zip.getInputStream(config).use{it.readNBytes(config.size.toInt())}
                require(value.size==config.size.toInt())
                lines.add("R548_BUNDLE_CONFIG_ALIGNMENT="+bundleAlignment(value))
                lines.add("R548_AAB_SIGNER_POLICY=NOT_CHECKED BUNDLETOOL_VALIDATE=NOT_RUN")
            }
        }
        if(apk){
            require(com.android.apksig.ApkVerifier.Builder(file).build().verify().isVerified){"R548_APK_SIGNATURE_INVALID"}
            lines.add("R548_APK_SIGNATURE=PASS SIGNER_IDENTITY=NOT_PINNED")
        }
        lines.add("R548_ARCHIVE_CRC=PASS FILE="+file.name+" ENTRIES="+names.size+" EXPANDED="+expanded)
        lines.add("R548_ELF64_COUNT="+libraries.size+" ALIGN16K="+libraries.values.count{it.aligned}+
            " RELRO_PRESENT="+libraries.values.count{it.relro}+" SKIPPED_32BIT="+skipped32)
        if(apk)lines.add("R548_APK_STORED_16K="+storedAligned+" UNALIGNED_OR_LAYOUT_UNVERIFIED="+storedUnaligned)
        for((path,elf) in libraries){
            val abi=native.matchEntire(path)!!.groupValues[1]
            val outside=elf.needed-abiNames.getValue(abi)
            lines.add("R548_ELF_DEPENDENCIES="+path+" NEEDED="+elf.needed.sorted().joinToString(",")+
                " OUTSIDE_PACKAGE="+outside.sorted().joinToString(","))
        }
        return lines
    }
}
