package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/** Same-directory output staging: preserve the old artifact until a verified
 * new file is atomically published. No fallback to delete+rename. */
internal object R544AtomicOutput {
    private val nf=LinkOption.NOFOLLOW_LINKS
    fun createPart(target:File):File {
        val parent=requireNotNull(target.absoluteFile.parentFile)
        require(Files.isDirectory(parent.toPath(),nf))
        require(!Files.exists(target.toPath(),nf)||Files.isRegularFile(target.toPath(),nf))
        return Files.createTempFile(parent.toPath(),".appforge-exe-",".part").toFile()
    }
    fun publish(part:File,target:File,beforeMove:()->Unit={}) {
        require(part.absoluteFile.parentFile==target.absoluteFile.parentFile)
        require(part.name.startsWith(".appforge-exe-")&&part.name.endsWith(".part"))
        require(Files.isRegularFile(part.toPath(),nf)&&part.length()>0)
        require(!Files.exists(target.toPath(),nf)||Files.isRegularFile(target.toPath(),nf))
        RuntimeFileClone.sync(part)
        beforeMove()
        Files.move(part.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        RuntimeFileClone.sync(requireNotNull(target.absoluteFile.parentFile),true)
    }
}
