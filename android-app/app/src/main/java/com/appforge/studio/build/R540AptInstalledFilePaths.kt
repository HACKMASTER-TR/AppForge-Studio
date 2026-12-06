package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Read-only installed-file hashing for a quiescent Termux candidate.
 * Not for metadata, archive, lock, workspace or legacy path verification.
 * Never follows arbitrary guest symlinks or caller-supplied host paths.
 */
internal class R540AptInstalledFilePaths(root:File){
    private val base=root.toPath()
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val store=base.resolve(".l2s")
    private val members:Map<Path,Path>
    private val mergedUsr=setOf("bin","sbin","lib","lib32","lib64","libx32")
    var hardlinkReads=0
        private set
    var mergedUsrReads=0
        private set
    init{
        RecoveryPathAnchor.check(root)
        require(base.isAbsolute && Files.isDirectory(base,nf))
        members=TermuxLinkRebase.validatedLocalMembers(base)
    }
    fun file(guestPath:String):File{
        val relative=guestPath.removePrefix("/")
        require(guestPath.startsWith("/") && relative.isNotBlank() &&
            relative.split('/').none{it in setOf("",".","..",".l2s")}){"R540_APT_INSTALLED_PATH_INVALID:"+guestPath}
        val parts=relative.split('/')
        var target=base.resolve(relative)
        // Ubuntu merged-/usr aliases are the only supported symlink ancestors.
        // Interpret these exact aliases as guest paths, never host absolute paths.
        val first=base.resolve(parts.first())
        if(parts.size>1 && parts.first() in mergedUsr && Files.isSymbolicLink(first)){
            val expected="usr/"+parts.first()
            val raw=Files.readSymbolicLink(first).toString()
            require(raw==expected||raw=="/"+expected){"R540_APT_MERGED_USR_INVALID:"+guestPath}
            target=base.resolve(expected).resolve(parts.drop(1).joinToString("/"))
            mergedUsrReads++
        }
        try{
            RecoveryPathAnchor.check(target.parent.toFile())
            require(target.startsWith(base) && !target.startsWith(store))
            if(!Files.isSymbolicLink(target)){
                RecoveryPathAnchor.check(target.toFile())
                require(Files.isRegularFile(target,nf))
                return target.toFile()
            }
            val backing=requireNotNull(members[target]){"R540_APT_UNVALIDATED_LINK:"+guestPath}
            val intermediate=Files.readSymbolicLink(target)
            require(intermediate.isAbsolute && intermediate.parent==store &&
                Files.isSymbolicLink(intermediate) && Files.readSymbolicLink(intermediate)==backing)
            require(backing.parent==store && Files.isRegularFile(backing,nf))
            RecoveryPathAnchor.check(backing.toFile())
            hardlinkReads++
            return backing.toFile()
        }catch(e:Exception){
            throw IllegalArgumentException("R540_APT_INSTALLED_PATH_REJECTED:"+guestPath,e)
        }
    }
}
