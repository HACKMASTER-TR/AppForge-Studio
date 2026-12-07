package com.appforge.studio.terminal

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class R540TermuxLaunchContractTest {
    private fun fixture(action:(File,File,File,File,String)->Unit){
        val home=Files.createTempDirectory("r540-launch-").toFile().canonicalFile
        try{
            val native=File(home,"native").apply{check(mkdir())}
            val aliases=File(home,"aliases").apply{check(mkdir())}
            val root=File(home,"root").apply{check(mkdir());check(File(this,".l2s").mkdir());check(File(this,"workspace").mkdir())}
            val temp=File(home,"temp").apply{check(mkdir());check(File(this,"shm").mkdir())}
            val records=listOf("libtermux-proot.so" to "-", "libtermux-loader.so" to "-",
                "libtermux-talloc-so-2.so" to "libtalloc.so.2",
                "libtermux-android-shmem-so.so" to "libandroid-shmem.so").joinToString("\n",postfix="\n"){(name,alias)->
                val file=File(native,name).apply{writeText(name);check(setExecutable(true))}
                val hash=MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString(""){"%02x".format(it.toInt() and 255)}
                listOf(name,alias,hash).joinToString("\t")
            }
            action(native,aliases,root,temp,records)
        }finally{home.deleteRecursively()}
    }
    @Test fun exactGuestEnvironmentAndWorkspace()=fixture{native,aliases,root,temp,records->
        val verified=R540TermuxLaunchContract.verifyNative(native,aliases,records)
        val workspace=File(temp,"work").apply{check(mkdir())}
        val pb=R540TermuxLaunchContract.guestBuilder(verified,root,temp,File(temp,"shm"),workspace,listOf("/bin/sh","-c","pwd"))
        val args=pb.command()
        assertEquals(File(native,"libtermux-proot.so").path,args.first())
        assertTrue(args.contains("--kill-on-exit"))
        assertEquals(1,args.count{it=="/proc:/proc"})
        assertFalse(args.any{it=="/dev:/dev" || it=="/:/host-root"})
        assertTrue(args.contains(workspace.path+":/workspace"))
        assertEquals("/workspace",args[args.indexOf("-w")+1])
        assertEquals(listOf("/usr/bin/env","-i"),args.subList(args.indexOf("/usr/bin/env"),args.indexOf("/usr/bin/env")+2))
        assertEquals(listOf("/bin/sh","-c","pwd"),args.takeLast(3))
        assertEquals(File(root,".l2s").path,pb.environment()["PROOT_L2S_DIR"])
        assertEquals(aliases.path+":"+native.path,pb.environment()["LD_LIBRARY_PATH"])
        assertFalse(pb.environment().containsKey("LD_PRELOAD"))
        assertFalse(pb.environment().containsKey("PROOT_NO_SECCOMP"))
        assertEquals("1",pb.environment()["PROOT_DONT_POLLUTE_ROOTFS"])
        assertEquals(File(native,"libtermux-talloc-so-2.so").toPath(),Files.readSymbolicLink(File(aliases,"libtalloc.so.2").toPath()))
    }
    @Test fun badNativeDigestRejectedBeforeAliases()=fixture{native,aliases,_,_,records->
        File(native,"libtermux-loader.so").appendText("corrupt")
        assertThrows(IllegalArgumentException::class.java){R540TermuxLaunchContract.verifyNative(native,aliases,records)}
        assertTrue(aliases.listFiles()!!.isEmpty())
    }
    @Test fun missingDependencyRejectedBeforeAliases()=fixture{native,aliases,_,_,records->
        val missing=records.lines().filterNot{it.contains("libandroid-shmem.so")}.joinToString("\n")
        assertThrows(IllegalArgumentException::class.java){R540TermuxLaunchContract.verifyNative(native,aliases,missing)}
        assertTrue(aliases.listFiles()!!.isEmpty())
    }
    @Test fun versionAndRootOnlyCommand()=fixture{native,aliases,root,temp,records->
        val verified=R540TermuxLaunchContract.verifyNative(native,aliases,records)
        assertEquals(listOf(File(native,"libtermux-proot.so").path,"--version"),R540TermuxLaunchContract.versionBuilder(verified,root,temp).command())
        val args=R540TermuxLaunchContract.guestBuilder(verified,root,temp,File(temp,"shm"),null,listOf("/usr/bin/apt-get","--version")).command()
        assertEquals("/",args[args.indexOf("-w")+1])
        assertFalse(args.any{it.endsWith(":/workspace")})
        assertTrue(args.contains("/proc:/proc"))
    }
    @Test fun overlappingWorkspaceAndSymlinkedShmRejected()=fixture{native,aliases,root,temp,records->
        val verified=R540TermuxLaunchContract.verifyNative(native,aliases,records)
        val command=listOf("/bin/sh","-c","true")
        assertThrows(IllegalArgumentException::class.java){R540TermuxLaunchContract.guestBuilder(verified,root,temp,File(temp,"shm"),root,command)}
        Files.delete(File(temp,"shm").toPath())
        Files.createSymbolicLink(File(temp,"shm").toPath(),root.toPath())
        assertThrows(IllegalArgumentException::class.java){R540TermuxLaunchContract.guestBuilder(verified,root,temp,File(temp,"shm"),null,command)}
    }
    @Test fun replacedAliasRejectedBeforeLaunch()=fixture{native,aliases,root,temp,records->
        val verified=R540TermuxLaunchContract.verifyNative(native,aliases,records)
        val link=File(aliases,"libtalloc.so.2").toPath()
        Files.delete(link)
        Files.createSymbolicLink(link,File(native,"libtermux-loader.so").toPath())
        assertThrows(IllegalArgumentException::class.java){R540TermuxLaunchContract.versionBuilder(verified,root,temp)}
    }

    @Test fun ownedShmMountpointReadableBeforeGuestAndIncludedInStorageInventory()=fixture{_,_,root,_,_->
        R540TermuxLaunchContract.prepareShmMountpoint(root)
        val shm=File(root,"dev/shm")
        assertEquals(java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"),Files.getPosixFilePermissions(shm.toPath()))
        assertTrue(shm.listFiles()!!.isEmpty())
        val before=com.appforge.studio.build.RuntimeStorageBudget.measure(root)
        R540TermuxLaunchContract.prepareShmMountpoint(root)
        assertEquals(before,com.appforge.studio.build.RuntimeStorageBudget.measure(root))
    }
    @Test fun shmPreparationRejectsSymlinkAndNonemptyMountpoint()=fixture{_,_,root,temp,_->
        val dev=File(root,"dev").apply{check(mkdir())}
        val outside=File(temp,"shm")
        val marker=File(outside,"preserve").apply{writeText("keep")}
        val shm=File(dev,"shm")
        Files.createSymbolicLink(shm.toPath(),outside.toPath())
        assertThrows(IllegalArgumentException::class.java){R540TermuxLaunchContract.prepareShmMountpoint(root)}
        assertEquals("keep",marker.readText())
        Files.delete(shm.toPath())
        R540TermuxLaunchContract.prepareShmMountpoint(root)
        val local=File(shm,"local").apply{writeText("keep local")}
        assertThrows(IllegalArgumentException::class.java){R540TermuxLaunchContract.prepareShmMountpoint(root)}
        assertEquals("keep local",local.readText())
    }
    @Test fun inaccessibleExistingShmRejectedWithoutPermissionChange()=fixture{_,_,root,_,_->
        val shm=File(root,"dev/shm").apply{check(mkdirs())}
        try{
            Files.setPosixFilePermissions(shm.toPath(),emptySet())
            assertThrows(IllegalArgumentException::class.java){R540TermuxLaunchContract.prepareShmMountpoint(root)}
            assertTrue(Files.getPosixFilePermissions(shm.toPath()).isEmpty())
        }finally{
            Files.setPosixFilePermissions(shm.toPath(),java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"))
        }
    }
}
