package com.appforge.studio.build

import java.nio.ByteBuffer

/** Versioned, bounded, lossless IPC format. No path is executed or written. */
internal object R605CInventoryWire {
    private const val MAX_BYTES=64*1024*1024
    private const val MAX_STRING=65536
    private val permissions=listOf("GROUP_EXECUTE","GROUP_READ","GROUP_WRITE",
        "OTHERS_EXECUTE","OTHERS_READ","OTHERS_WRITE","OWNER_EXECUTE","OWNER_READ","OWNER_WRITE")
    private val modes=Array(512){mask->
        val bits=intArrayOf(8,32,16,1,4,2,64,256,128)
        permissions.filterIndexed{i,_->(mask and bits[i])!=0}.joinToString(",")
    }
    private val sha=Regex("[0-9a-f]{64}")
    internal fun decode(raw:ByteArray,check:()->Unit={}):Map<String,RuntimeGenerationStore.Entry>{
        return decodeAt(ByteBuffer.wrap(raw),check)
    }
    internal fun decodeProfile(raw:ByteArray,profile:R606Profile,check:()->Unit):Map<String,RuntimeGenerationStore.Entry>{
        return decodeBuffer(ByteBuffer.wrap(raw),profile,check)
    }
    // No slice or view escapes. Only decoded Strings and scalar fields survive.
    internal fun decodeBuffer(buffer:ByteBuffer,profile:R606Profile,check:()->Unit):Map<String,RuntimeGenerationStore.Entry>{
        val input=buffer.asReadOnlyBuffer().order(java.nio.ByteOrder.BIG_ENDIAN)
        require(input.remaining() in 20..MAX_BYTES)
        profile.counts.wireBytes=input.remaining()
        profile.counts.legacyWireBytes=input.remaining().toLong()
        require(input.int==0x41465031){"R606_PROFILE_VERSION"}
        profile.hashNs=input.long.also{require(it>=0)}
        return decodeAt(input,check,profile)
    }
    private fun decodeAt(input:ByteBuffer,check:()->Unit,profile:R606Profile?=null):Map<String,RuntimeGenerationStore.Entry>{
        require(input.remaining() in 8..MAX_BYTES){"R605C_WIRE_SIZE"}
        val version=input.int
        val compact=version==0x41464932
        require(compact || version==0x41464931){"R605C_WIRE_VERSION"}
        val count=input.int
        require(count in 1..250000 && count<=input.remaining()/(if(compact)20 else 22)){"R605C_WIRE_COUNT"}
        fun octet()=input.get().toInt() and 255
        val decoder=Charsets.UTF_8.newDecoder()
        fun string():String{
            val length=input.int
            require(length in 0..MAX_STRING && length<=input.remaining()){"R605C_WIRE_STRING"}
            if(length==0)return ""
            val end=input.position()+length
            val limit=input.limit()
            input.limit(end)
            val value=decoder.decode(input).toString()
            input.limit(limit)
            require(input.position()==end)
            require('\u0000' !in value){"R605C_WIRE_NUL"}
            return value
        }
        val entries=sortedMapOf<String,RuntimeGenerationStore.Entry>()
        var previous:String?=null
        repeat(count){index->
            check()
            val relative=string()
            require(if(index==0)relative.isEmpty() else relative.isNotEmpty() &&
                !relative.startsWith('/') && !relative.endsWith('/') && "//" !in relative &&
                relative!="." && relative!=".." && !relative.startsWith("./") && !relative.startsWith("../") &&
                !relative.endsWith("/.") && !relative.endsWith("/..") && "/./" !in relative && "/../" !in relative){"R605C_WIRE_PATH"}
            require(previous?.let{it<relative}?:true){"R605C_WIRE_ORDER"}
            val kind=when(octet()){
                0->"directory";1->"file";2->"link";else->error("R605C_WIRE_KIND")
            }
            val size=input.long
            val digest=string()
            val executable=when(octet()){0->false;1->true;else->error("R605C_WIRE_EXEC")}
            val mode=if(compact){
                val mask=input.short.toInt() and 65535
                require(mask in modes.indices){"R607_WIRE_MODE"}
                val value=modes[mask]
                if(profile!=null)profile.counts.legacyWireBytes+=2L+value.length
                value
            }else string().also{value->
                val bits=if(value.isEmpty())emptyList() else value.split(',')
                require(bits==bits.distinct().sorted() && bits.all{it in permissions}){"R605C_WIRE_MODE"}
            }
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
        require(input.remaining()==0){"R605C_WIRE_TRAILING_BYTES"}
        check()
        return entries
    }
}
