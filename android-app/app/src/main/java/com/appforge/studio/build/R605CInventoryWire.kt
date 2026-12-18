package com.appforge.studio.build

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.ByteBuffer

/** Versioned, bounded, lossless IPC format. No path is executed or written. */
internal object R605CInventoryWire {
    private const val MAX_BYTES=64*1024*1024
    private const val MAX_STRING=65536
    private val permissions=setOf("GROUP_EXECUTE","GROUP_READ","GROUP_WRITE",
        "OTHERS_EXECUTE","OTHERS_READ","OTHERS_WRITE","OWNER_EXECUTE","OWNER_READ","OWNER_WRITE")
    private val sha=Regex("[0-9a-f]{64}")
    internal fun decode(raw:ByteArray,check:()->Unit={}):Map<String,RuntimeGenerationStore.Entry>{
        return decodeAt(raw,0,check)
    }
    internal fun decodeProfile(raw:ByteArray,profile:R606Profile,check:()->Unit):Map<String,RuntimeGenerationStore.Entry>{
        require(raw.size in 20..MAX_BYTES)
        val header=ByteBuffer.wrap(raw)
        require(header.int==0x41465031){"R606_PROFILE_VERSION"}
        profile.hashNs=header.long.also{require(it>=0)}
        return decodeAt(raw,12,check)
    }
    private fun decodeAt(raw:ByteArray,offset:Int,check:()->Unit):Map<String,RuntimeGenerationStore.Entry>{
        require(raw.size in 8..MAX_BYTES){"R605C_WIRE_SIZE"}
        val input=DataInputStream(ByteArrayInputStream(raw,offset,raw.size-offset))
        require(input.readInt()==0x41464931){"R605C_WIRE_VERSION"}
        val count=input.readInt()
        require(count in 1..250000 && count<=input.available()/22){"R605C_WIRE_COUNT"}
        fun string():String{
            val length=input.readInt()
            require(length in 0..MAX_STRING && length<=input.available()){"R605C_WIRE_STRING"}
            val bytes=ByteArray(length)
            input.readFully(bytes)
            val value=Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            require('\u0000' !in value){"R605C_WIRE_NUL"}
            return value
        }
        val entries=sortedMapOf<String,RuntimeGenerationStore.Entry>()
        var previous:String?=null
        repeat(count){index->
            check()
            val relative=string()
            require(if(index==0)relative.isEmpty() else relative.isNotEmpty() &&
                relative.split('/').none{it.isEmpty() || it=="." || it==".."}){"R605C_WIRE_PATH"}
            require(previous?.let{it<relative}?:true){"R605C_WIRE_ORDER"}
            val kind=when(input.readUnsignedByte()){
                0->"directory";1->"file";2->"link";else->error("R605C_WIRE_KIND")
            }
            val size=input.readLong()
            val digest=string()
            val executable=when(input.readUnsignedByte()){0->false;1->true;else->error("R605C_WIRE_EXEC")}
            val mode=string()
            val bits=if(mode.isEmpty())emptyList() else mode.split(',')
            require(bits==bits.distinct().sorted() && bits.all{it in permissions}){"R605C_WIRE_MODE"}
            require(when(kind){
                "directory"->size==0L && digest.isEmpty()
                "file"->size>=0 && sha.matches(digest)
                "link"->size==0L && digest.isNotEmpty() && !executable && mode.isEmpty()
                else->false
            }){"R605C_WIRE_ENTRY"}
            if(index==0)require(kind=="directory"){"R605C_WIRE_ROOT"}
            else require(entries[relative.substringBeforeLast('/',"")]?.kind=="directory"){"R605C_WIRE_PARENT"}
            require(entries.put(relative,RuntimeGenerationStore.Entry(kind,size,digest,executable,mode))==null)
            previous=relative
        }
        require(input.available()==0){"R605C_WIRE_TRAILING_BYTES"}
        check()
        return entries
    }
}
