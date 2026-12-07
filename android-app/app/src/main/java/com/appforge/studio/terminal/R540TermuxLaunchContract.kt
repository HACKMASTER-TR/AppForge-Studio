package com.appforge.studio.terminal

import com.appforge.studio.build.RecoveryPathAnchor
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest

/**
 * Explicit Termux candidate launcher. The native manifest is produced from
 * exact signed published packages by prepare_native.py and included in the
 * independently signed research APK. No downloads or legacy engine fallback.
 * No normal project/terminal dispatch uses this contract yet.
 */
object R540TermuxLaunchContract {
    private const val LAUNCHER="libtermux-proot.so"
    private const val LOADER="libtermux-loader.so"
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val digestPattern=Regex("[a-f0-9]{64}")
    private val aliasPattern=Regex("lib(?:talloc|android-shmem)\\.so(?:\\.\\d+)*")
    private val guestEnv=listOf("/usr/bin/env","-i",
        "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        "HOME=/root","USER=root","LOGNAME=root","TMPDIR=/tmp","LC_ALL=C",
        "TERM=dumb","DEBIAN_FRONTEND=noninteractive")

    class VerifiedNative internal constructor(internal val directory:File,
        internal val aliases:File,internal val entries:Map<String,String>)

    private fun directory(file:File):File{
        RecoveryPathAnchor.check(file)
        require(file.isAbsolute && Files.isDirectory(file.toPath(),nf)){"R540_TERMUX_DIRECTORY_INVALID"}
        return file
    }
    /** Only called while the unpublished owner is PREPARING, before any guest.
     * PRoot's default glue creates mode-000 directories in the rootfs; the
     * readable empty shm mountpoint prevents concurrent host inventory failure.
     * Never replace links, change existing permissions, or hide actual files. */
    internal fun prepareShmMountpoint(root:File){
        directory(root)
        val permissions=java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")
        val attributes=java.nio.file.attribute.PosixFilePermissions.asFileAttribute(permissions)
        val dev=File(root,"dev")
        RecoveryPathAnchor.check(dev)
        if(!Files.exists(dev.toPath(),nf))Files.createDirectory(dev.toPath(),attributes)
        directory(dev)
        val shm=File(dev,"shm")
        RecoveryPathAnchor.check(shm)
        if(!Files.exists(shm.toPath(),nf))Files.createDirectory(shm.toPath(),attributes)
        directory(shm)
        require(Files.getPosixFilePermissions(shm.toPath(),nf).containsAll(permissions) &&
            Files.isReadable(shm.toPath()) && Files.isExecutable(shm.toPath())){"R540_TERMUX_SHM_MOUNTPOINT_PERMISSIONS"}
        Files.newDirectoryStream(shm.toPath()).use{
            require(!it.iterator().hasNext()){"R540_TERMUX_SHM_MOUNTPOINT_NOT_EMPTY"}
        }
    }

    private fun sha(file:File):String{
        val digest=MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf=ByteArray(65536)
            while(true){val n=input.read(buf);if(n<0)break;if(n>0)digest.update(buf,0,n)}
        }
        return digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }

    /** Validate every manifest entry and dependency alias before making links. */
    @JvmStatic fun verifyNative(nativeDirectory:File,aliasDirectory:File,manifest:String):VerifiedNative{
        val native=directory(nativeDirectory)
        val aliases=directory(aliasDirectory)
        require(!aliases.toPath().startsWith(native.toPath()) && !native.toPath().startsWith(aliases.toPath()))
        require(aliases.listFiles()?.isEmpty()==true && manifest.length in 1..8192)
        val names=linkedSetOf<String>()
        val targets=linkedMapOf<String,String>()
        for(line in manifest.trimEnd('\n').split('\n')){
            val fields=line.split('\t')
            require(fields.size==3 && digestPattern.matches(fields[2]))
            val (name,alias,hash)=fields
            require(names.add(name)){"R540_TERMUX_DUPLICATE_NATIVE"}
            if(alias=="-")require(name in setOf(LAUNCHER,LOADER))
            else{
                require(aliasPattern.matches(alias))
                require(name=="libtermux-"+alias.removePrefix("lib").replace('.','-')+".so")
                require(targets.put(alias,name)==null){"R540_TERMUX_DUPLICATE_ALIAS"}
            }
            val file=File(native,name)
            require(file.canonicalFile.parentFile==native && Files.isRegularFile(file.toPath(),nf) &&
                file.canRead() && sha(file)==hash){"R540_TERMUX_NATIVE_DIGEST:"+name}
        }
        require(names.containsAll(setOf(LAUNCHER,LOADER)) && File(native,LAUNCHER).canExecute())
        require(targets.keys.count{it.startsWith("libtalloc.so")}==1 &&
            targets.keys.count{it.startsWith("libandroid-shmem.so")}==1 && targets.size==2)
        for((alias,name) in targets)Files.createSymbolicLink(File(aliases,alias).toPath(),File(native,name).toPath())
        return VerifiedNative(native,aliases,targets.toMap())
    }

    private fun builder(native:VerifiedNative,root:File,temp:File,args:List<String>):ProcessBuilder{
        directory(native.directory);directory(native.aliases)
        directory(root);directory(temp)
        require(root!=temp && !temp.toPath().startsWith(root.toPath())){"R540_TERMUX_TEMP_OVERLAP"}
        directory(File(root,".l2s"))
        for((alias,name) in native.entries){
            val link=File(native.aliases,alias).toPath()
            require(Files.isSymbolicLink(link) && Files.readSymbolicLink(link)==File(native.directory,name).toPath())
        }
        require(!Files.exists(File(temp,"arm32-not-packaged").toPath(),nf))
        return ProcessBuilder(listOf(File(native.directory,LAUNCHER).absolutePath)+args)
            .directory(root).redirectErrorStream(true).apply{
                // Keep the Android launcher environment distinct from Linux.
                // Remove inherited runtime overrides, including alternate loaders.
                val env=environment()
                env.keys.filter{it.startsWith("PROOT_")||it.startsWith("LD_")}.toList().forEach{env.remove(it)}
                env["LC_ALL"]="C"
                env["TMPDIR"]=temp.absolutePath
                env["PROOT_TMP_DIR"]=temp.absolutePath
                // v5.1.107.104 src/path/glue.c: use private glue instead of
                // creating mode-000 placeholders inside the candidate root.
                env["PROOT_DONT_POLLUTE_ROOTFS"]="1"
                env["PROOT_L2S_DIR"]=File(root,".l2s").absolutePath
                env["PROOT_LOADER"]=File(native.directory,LOADER).absolutePath
                env["PROOT_LOADER_32"]=File(temp,"arm32-not-packaged").absolutePath
                env["LD_LIBRARY_PATH"]=native.aliases.absolutePath+":"+native.directory.absolutePath
            }
    }

    @JvmStatic fun versionBuilder(native:VerifiedNative,root:File,temp:File):ProcessBuilder=
        builder(native,root,temp,listOf("--version"))

    /** Fixed Linux procfs and device bindings, plus explicitly provided workspace.
     * procfs is required for glibc $ORIGIN / JVM executable discovery; Android
     * kernel/SELinux access controls still apply. This is not a sandbox. */
    @JvmStatic fun guestBuilder(native:VerifiedNative,root:File,temp:File,shm:File,
        workspace:File?,guest:List<String>):ProcessBuilder{
        directory(root);directory(temp);directory(shm)
        require(shm.parentFile==temp && shm.name=="shm")
        require(guest.isNotEmpty() && guest.size<=256 && guest.first().startsWith("/") &&
            guest.all{it.length<=16384 && '\u0000' !in it})
        val args=mutableListOf("-0","--link2symlink","--kill-on-exit",
            "-b","/proc:/proc",
            "-b","/dev/null:/dev/null","-b","/dev/zero:/dev/zero",
            "-b","/dev/random:/dev/random","-b","/dev/urandom:/dev/urandom",
            "-b",shm.absolutePath+":/dev/shm")
        if(workspace!=null){
            directory(workspace)
            require(!workspace.toPath().startsWith(root.toPath()) && !root.toPath().startsWith(workspace.toPath()))
            directory(File(root,"workspace"))
            args.addAll(listOf("-b",workspace.absolutePath+":/workspace","-w","/workspace"))
        }else args.addAll(listOf("-w","/"))
        args.addAll(listOf("-r",root.absolutePath))
        return builder(native,root,temp,args+guestEnv+guest)
    }
}
