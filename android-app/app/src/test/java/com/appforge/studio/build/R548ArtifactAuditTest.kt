package com.appforge.studio.build

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class R548ArtifactAuditTest {
    private fun elf(alignment:Long=16384):ByteArray{
        val b=ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        b.put(byteArrayOf(127,69,76,70,2,1,1))
        b.putShort(16,3);b.putShort(18,183);b.putInt(20,1)
        b.putLong(32,64);b.putShort(52,64);b.putShort(54,56);b.putShort(56,3)
        fun segment(p:Int,type:Int,off:Long,address:Long,size:Long,align:Long){
            b.putInt(p,type);b.putLong(p+8,off);b.putLong(p+16,address)
            b.putLong(p+32,size);b.putLong(p+40,size);b.putLong(p+48,align)
        }
        segment(64,1,0,0,512,alignment)
        segment(120,2,256,256,64,8)
        segment(176,0x6474e552,256,256,64,1)
        b.putLong(256,1);b.putLong(264,1)
        b.putLong(272,5);b.putLong(280,384)
        b.putLong(288,10);b.putLong(296,32)
        b.putLong(304,0);b.putLong(312,0)
        val name="libc.so".toByteArray()
        b.position(385);b.put(name)
        return b.array()
    }
    @Test fun elfDependenciesAndAlignmentAreReadFromProgramHeaders(){
        val bytes=elf()
        val proof=R548ArtifactAudit.elf64(bytes.size.toLong(),183){bytes.inputStream()}
        assertTrue(proof.aligned);assertTrue(proof.relro);assertEquals(setOf("libc.so"),proof.needed)
        val small=elf(4096)
        assertFalse(R548ArtifactAudit.elf64(small.size.toLong(),183){small.inputStream()}.aligned)
        assertThrows(IllegalArgumentException::class.java){R548ArtifactAudit.elf64(bytes.size.toLong(),62){bytes.inputStream()}}
    }
    @Test fun malformedDynamicStringMappingIsRejected(){
        val bytes=elf()
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putLong(280,1024)
        assertThrows(IllegalArgumentException::class.java){R548ArtifactAudit.elf64(bytes.size.toLong(),183){bytes.inputStream()}}
    }
    @Test fun officialBundleConfigFieldPathAndUnspecifiedAreDistinct(){
        assertEquals("PAGE_ALIGNMENT_16K",R548ArtifactAudit.bundleAlignment(byteArrayOf(18,4,18,2,16,2)))
        assertEquals("PAGE_ALIGNMENT_4K",R548ArtifactAudit.bundleAlignment(byteArrayOf(18,4,18,2,16,1)))
        assertEquals("UNSPECIFIED",R548ArtifactAudit.bundleAlignment(byteArrayOf(10,0)))
        assertEquals("UNKNOWN_ENUM",R548ArtifactAudit.bundleAlignment(byteArrayOf(18,4,18,2,16,9)))
        assertThrows(IllegalArgumentException::class.java){R548ArtifactAudit.bundleAlignment(byteArrayOf(18,9,18,2,16,2))}
        assertThrows(IllegalArgumentException::class.java){R548ArtifactAudit.bundleAlignment(byteArrayOf(18,0,18,0))}
    }
    @Test fun archiveTraversalAndMissingEntriesAreRejected(){
        val root=Files.createTempDirectory("r548-audit").toFile().canonicalFile
        try{
            val aab=File(root,"output.aab")
            fun zip(name:String){
                ZipOutputStream(aab.outputStream()).use{z->
                    z.putNextEntry(ZipEntry(name));z.write(byteArrayOf(1));z.closeEntry()
                }
            }
            zip("../outside")
            assertThrows(IllegalArgumentException::class.java){R548ArtifactAudit.inspect(aab)}
            zip("BundleConfig.pb")
            assertThrows(IllegalArgumentException::class.java){R548ArtifactAudit.inspect(aab)}
        }finally{root.deleteRecursively()}
    }
    @Test fun bundleNativeEvidenceDoesNotClaimSigningOrOsClosure(){
        val root=Files.createTempDirectory("r548-audit-valid").toFile().canonicalFile
        try{
            val aab=File(root,"output.aab")
            ZipOutputStream(aab.outputStream()).use{z->
                for((name,data) in mapOf("BundleConfig.pb" to byteArrayOf(18,4,18,2,16,2),
                    "base/manifest/AndroidManifest.xml" to byteArrayOf(1),"base/dex/classes.dex" to byteArrayOf(1),
                    "base/lib/arm64-v8a/libtest.so" to elf())){
                    z.putNextEntry(ZipEntry(name));z.write(data);z.closeEntry()
                }
            }
            val lines=R548ArtifactAudit.inspect(aab)
            assertTrue(lines.contains("R548_BUNDLE_CONFIG_ALIGNMENT=PAGE_ALIGNMENT_16K"))
            assertTrue(lines.any{it.contains("OUTSIDE_PACKAGE=libc.so")})
            assertTrue(lines.contains("R548_AAB_SIGNER_POLICY=NOT_CHECKED BUNDLETOOL_VALIDATE=NOT_RUN"))
        }finally{root.deleteRecursively()}
    }
}
