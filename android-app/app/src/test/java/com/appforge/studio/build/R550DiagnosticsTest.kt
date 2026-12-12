package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class R550DiagnosticsTest{
    @Test fun boundedTypedHistoryAndPrivacy(){
        val row=R550Diagnostics.Event(1,2,R550Diagnostics.Source.MODULE,R550Diagnostics.Outcome.FAIL,
            R550Diagnostics.Category.TLS,OfflineModuleId.NODE_WEB,3,4)
        var rows=emptyList<R550Diagnostics.Event>()
        repeat(200){rows=R550Diagnostics.append(rows,row.copy(time=it.toLong()))}
        assertEquals(128,rows.size)
        assertEquals(72L,rows.first().time)
        assertEquals(rows,R550Diagnostics.decode(rows.joinToString("\n",transform=R550Diagnostics::encode)))
        assertTrue(runCatching{R550Diagnostics.decode("password=secret")}.isFailure)
    }
    @Test fun categoriesAndZip(){
        assertEquals(R550Diagnostics.Category.STORAGE,R550Diagnostics.classifyText("No space left on device"))
        assertEquals(R550Diagnostics.Category.TLS,R550Diagnostics.classifyText("PKIX path building failed"))
        assertEquals(R550Diagnostics.Category.MEMORY,R550Diagnostics.classify(OutOfMemoryError()))
        assertEquals(R550Diagnostics.Category.UNKNOWN,R550Diagnostics.classifyText("unrecognized message"))
        val report="APPFORGE_R550_DIAGNOSTICS_V1\nADB=NOT_REQUIRED\n"
        val out=ByteArrayOutputStream()
        R550Diagnostics.writeZip(out,report)
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use{
            assertEquals("diagnostics.txt",it.nextEntry.name)
            assertEquals(report,it.readBytes().toString(Charsets.UTF_8))
            assertNull(it.nextEntry)
        }
    }
}
