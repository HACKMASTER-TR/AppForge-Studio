package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import com.appforge.studio.terminal.LinuxArchitecture

class R75HostBrokerArchivesTest {
    @Test fun exactHostDiscoveryAndMigrationDoNotTouchGuestOrPartialFiles() {
        val home=Files.createTempDirectory("r75-host").toFile()
        try {
            fun broker(module:String)=File(home,"isolated-modules-v1/"+module+"/rootfs/ubuntu/arm64/.module-archive-cache-v5").apply{mkdirs()}
            val a=broker("android_core")
            val b=broker("expo_react_native")
            val raw=File(a,"raw").apply{writeText("transport payload")}
            val sha=VerifiedModuleDownload.sha(raw)
            val x=File(a,sha+".archive");assertTrue(raw.renameTo(x))
            val y=File(b,x.name).apply{writeText("transport payload")}
            val partial=File(a,x.name+".part").apply{writeText("partial")}
            val guest=File(a.parentFile,"rootfs/opt/cache/"+x.name).apply{parentFile!!.mkdirs();writeText("transport payload")}
            val wrong=File(b,"b".repeat(64)+".archive").apply{writeText("wrong digest")}
            val symlink=File(a,"c".repeat(64)+".archive")
            Files.createSymbolicLink(symlink.toPath(),guest.toPath())
            val plan=R75HostBrokerArchives.candidatePaths(home,LinuxArchitecture.ARM64)
            assertEquals(setOf(x,y,wrong),plan.keys)
            val result=R70SharedArchives.migrate(home,plan,storeName=R72BrokerArchives.DIRECTORY)
            assertEquals(1,result.moved);assertEquals(1,result.redundant);assertEquals(1,result.skipped)
            assertTrue(guest.isFile && partial.isFile && wrong.isFile && Files.isSymbolicLink(symlink.toPath()))
            assertEquals(0,R75HostBrokerArchives.candidatePaths(home,LinuxArchitecture.ARM64).keys.count{it==x || it==y})
        } finally {home.deleteRecursively()}
    }
    @Test fun previouslyUnreviewedR2HashUsesExistingCommonStore() {
        val home=Files.createTempDirectory("r75-target").toFile()
        try {
            val shared=R70SharedArchives.directory(home)
            val sha="98577316fbb4eb67a2a6e131dd51e1cd78a2f9d2132a4a02827ec088c0156f6c"
            assertNull(R72BrokerArchives.target(shared,sha,true))
            val result=R75HostBrokerArchives.target(shared,sha,true)!!
            assertEquals(File(home,R72BrokerArchives.DIRECTORY+"/"+sha+".archive"),result)
            assertNull(R75HostBrokerArchives.target(shared,sha,false))
            assertNull(R75HostBrokerArchives.target(null,sha,true))
        } finally {home.deleteRecursively()}
    }
    @Test fun foreignBrokerDirectorySymlinkIsRejected() {
        val home=Files.createTempDirectory("r75-anchor").toFile()
        try {
            val parent=File(home,"isolated-modules-v1/android_core/rootfs/ubuntu/arm64").apply{mkdirs()}
            val other=File(home,"foreign").apply{mkdir()}
            Files.createSymbolicLink(File(parent,".module-archive-cache-v5").toPath(),other.toPath())
            assertThrows(IllegalArgumentException::class.java){R75HostBrokerArchives.candidatePaths(home,LinuxArchitecture.ARM64)}
            assertTrue(other.isDirectory)
        } finally {home.deleteRecursively()}
    }
}
