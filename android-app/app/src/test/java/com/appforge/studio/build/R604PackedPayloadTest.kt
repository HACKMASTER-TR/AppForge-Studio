package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermission
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class R604PackedPayloadTest {
    @get:Rule val tmp=TemporaryFolder()
    private fun root(name:String):R604PackedPayload.Root{
        val f=tmp.newFolder(name)
        val bin=File(f,"bin").apply{mkdir()}
        val file=File(bin,"tool").apply{writeText("shared compiler payload ".repeat(4096))}
        Files.setPosixFilePermissions(file.toPath(),setOf(PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE,PosixFilePermission.OWNER_EXECUTE))
        File(f,"empty").writeBytes(byteArrayOf())
        File(f,"cas-member").writeText("projected dependency ".repeat(4096))
        Files.createSymbolicLink(File(f,"alias").toPath(),Paths.get("bin/tool"))
        val store=RuntimeGenerationStore(f)
        val entries=store.snapshot()
        return R604PackedPayload.Root(name,f,store.treeDigest(entries),entries)
    }
    @Test fun deduplicateAndRestoreIndependentExactRoots(){
        val a=root("ANDROID_CORE");val b=root("EXPO_REACT_NATIVE")
        val cas=tmp.newFolder("cas")
        val e=a.entries.getValue("cas-member")
        GZIPOutputStream(File(cas,e.digest).outputStream()).use{it.write(File(a.source,"cas-member").readBytes())}
        val refs=mapOf(e.digest to e.size)
        val zip=File(tmp.root,"payload.zip")
        val stats=R604PackedPayload.create(zip,listOf(a.name,b.name),{if(it==a.name)a else b},cas,refs)
        assertEquals(2,stats.objectCount) // one tool, one empty, both shared
        assertEquals(1,stats.casCount)
        assertTrue(stats.zipBytes<stats.rawBytes)
        ZipFile(zip).use{assertEquals(4,it.size())}
        val clone=File(tmp.root,"clone")
        R604PackedPayload.restore(zip,a.name,a.seal,a.entries,clone,cas,refs)
        assertEquals(a.entries,RuntimeGenerationStore(clone).snapshot())
        File(clone,"bin/tool").writeText("changed")
        assertEquals(a.entries,RuntimeGenerationStore(a.source).snapshot())
        assertFalse(Files.isSameFile(File(clone,"cas-member").toPath(),File(cas,e.digest).toPath()))
        // No fallback if the borrowed CAS object is corrupted.
        File(cas,e.digest).writeText("bad")
        assertThrows(Exception::class.java){
            R604PackedPayload.restore(zip,b.name,b.seal,b.entries,File(tmp.root,"badcas"),cas,refs)
        }
    }
    @Test fun wrongSealAndUnsafePathsCannotMaterialize(){
        val a=root("ANDROID_CORE");val cas=tmp.newFolder("cas")
        val zip=File(tmp.root,"payload.zip")
        R604PackedPayload.create(zip,listOf(a.name),{a},cas,emptyMap())
        for((name,entries) in listOf("escape" to (a.entries+("../escape" to a.entries.getValue("empty"))),
            "symlinkParent" to (a.entries+("alias/write" to a.entries.getValue("empty"))))){
            val dest=File(tmp.root,name)
            assertThrows(IllegalArgumentException::class.java){
                R604PackedPayload.restore(zip,a.name,a.seal,entries,dest,cas,emptyMap())
            }
            assertFalse(dest.exists())
        }
        val dest=File(tmp.root,"wrongseal")
        assertThrows(IllegalArgumentException::class.java){
            R604PackedPayload.restore(zip,a.name,"a".repeat(64),a.entries,dest,cas,emptyMap())
        }
        assertFalse(dest.exists())
    }
    @Test fun corruptedObjectAndMissingObjectFailClosed(){
        val a=root("ANDROID_CORE");val cas=tmp.newFolder("cas")
        val zip=File(tmp.root,"payload.zip")
        R604PackedPayload.create(zip,listOf(a.name),{a},cas,emptyMap())
        val corrupted=File(tmp.root,"corrupt.zip")
        val victim="objects/"+a.entries.getValue("bin/tool").digest
        ZipFile(zip).use{src->ZipOutputStream(corrupted.outputStream()).use{out->
            val entries=src.entries()
            while(entries.hasMoreElements()){
                val e=entries.nextElement()
                out.putNextEntry(ZipEntry(e.name))
                val bytes=src.getInputStream(e).use{it.readBytes()}
                if(e.name==victim)bytes[0]=(bytes[0].toInt() xor 1).toByte()
                out.write(bytes);out.closeEntry()
            }
        }}
        assertThrows(IllegalArgumentException::class.java){
            R604PackedPayload.restore(corrupted,a.name,a.seal,a.entries,File(tmp.root,"bad"),cas,emptyMap())
        }
        val missing=File(tmp.root,"missing.zip")
        ZipFile(zip).use{src->ZipOutputStream(missing.outputStream()).use{out->
            val entries=src.entries()
            while(entries.hasMoreElements()){
                val e=entries.nextElement();if(e.name==victim)continue
                out.putNextEntry(ZipEntry(e.name));src.getInputStream(e).use{it.copyTo(out)};out.closeEntry()
            }
        }}
        assertThrows(IllegalArgumentException::class.java){
            R604PackedPayload.restore(missing,a.name,a.seal,a.entries,File(tmp.root,"missing"),cas,emptyMap())
        }
        // Removal of the source is unnecessary; it remains intact, and
        // deliberately cannot satisfy the failed archive restore.
        assertEquals(a.entries,RuntimeGenerationStore(a.source).snapshot())
        File(a.source,"bin/tool").writeText("tampered")
        val invalid=File(tmp.root,"invalid.zip")
        assertThrows(IllegalArgumentException::class.java){
            R604PackedPayload.create(invalid,listOf(a.name),{a},cas,emptyMap())
        }
        assertFalse(invalid.exists())
    }
}
