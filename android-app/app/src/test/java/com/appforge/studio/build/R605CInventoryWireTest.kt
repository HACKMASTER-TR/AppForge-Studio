package com.appforge.studio.build

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class R605CInventoryWireTest {
    private data class Record(val path:String,val kind:Int,val size:Long=0,val digest:String="",
        val executable:Int=0,val permissions:String="")
    private val root=Record("",0,executable=1,permissions="OWNER_EXECUTE,OWNER_READ")
    private fun wire(vararg rows:Record):ByteArray {
        val bytes=ByteArrayOutputStream()
        DataOutputStream(bytes).use{out->
            out.writeInt(0x41464931);out.writeInt(rows.size)
            fun put(value:String){val encoded=value.toByteArray(Charsets.UTF_8);out.writeInt(encoded.size);out.write(encoded)}
            for(r in rows){
                put(r.path);out.writeByte(r.kind);out.writeLong(r.size);put(r.digest)
                out.writeByte(r.executable);put(r.permissions)
            }
        }
        return bytes.toByteArray()
    }
    @Test fun losslessUnicodeDelimitersAndExactEntryFields(){
        val sha="a".repeat(64)
        val target="outside\npath\t, permissions=ü)"
        val entries=R605CInventoryWire.decode(wire(root,Record("dir",0),
            Record("dir/line\nfile",1,19,sha,1,"OWNER_EXECUTE,OWNER_READ"),
            Record("link",2,digest=target),Record("\uD800\uDC00",1,0,sha),Record("\uE000",1,0,sha)))
        assertEquals(6,entries.size)
        assertEquals(RuntimeGenerationStore.Entry("file",19,sha,true,"OWNER_EXECUTE,OWNER_READ"),entries["dir/line\nfile"])
        assertEquals(RuntimeGenerationStore.Entry("link",0,target,false,""),entries["link"])
        assertEquals(listOf("","dir","dir/line\nfile","link","\uD800\uDC00","\uE000"),entries.keys.toList())
    }
    @Test fun rejectsUntrustedRecordsAndTransport(){
        val sha="a".repeat(64)
        val good=wire(root,Record("file",1,1,sha))
        val cases=listOf(good.copyOf(good.size-1),good+byteArrayOf(0),
            good.copyOf().also{it[0]=0},good.copyOf().also{it[4]=127},
            wire(root,Record("../file",1,1,sha)),wire(root,Record("/absolute",1,1,sha)),
            wire(root,Record("missing/file",1,1,sha)),
            wire(root,Record("z",1,1,sha),Record("a",1,1,sha)),
            wire(root,Record("a",1,1,sha),Record("a",1,1,sha)),
            wire(root,Record("link",2,digest="x"),Record("link/child",1,1,sha)),
            wire(root,Record("x",1,-1,sha)),wire(root,Record("x",1,1,"not-a-hash")),
            wire(root,Record("x",1,1,sha,2)),wire(root,Record("x",1,1,sha,0,"OWNER_READ,OWNER_READ")),
            wire(root,Record("x",2,digest="x",executable=1)),
            wire(root,Record("x",1,1,sha,0,"FOREIGN")),
            wire(Record("",2,digest="bad-root")))
        for((i,raw) in cases.withIndex())assertTrue("accepted invalid wire "+i,runCatching{R605CInventoryWire.decode(raw)}.isFailure)
    }
    @Test fun cancellationIsPropagated(){
        val failure=IllegalStateException("cancel")
        val observed=runCatching{R605CInventoryWire.decode(wire(root)){throw failure}}.exceptionOrNull()
        assertTrue(failure===observed)
    }
}
