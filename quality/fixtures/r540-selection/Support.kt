package com.appforge.studio.build
import java.io.File
import java.nio.file.Files
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
internal object RecoveryPathAnchor {
 fun check(file:File){var f:File?=file.absoluteFile;while(f!=null){require(!Files.isSymbolicLink(f.toPath()));f=f.parentFile};require(file.absoluteFile==file.canonicalFile)}
}
internal object RuntimeFileClone {fun sync(file:File,directory:Boolean=false){FileChannel.open(file.toPath(),StandardOpenOption.READ).use{it.force(true)}}}
internal object RuntimeMutationLock {fun acquire(parent:File):java.io.Closeable {val c=FileChannel.open(File(parent,".runtime-mutation.lock").toPath(),StandardOpenOption.CREATE,StandardOpenOption.WRITE);val l=c.tryLock()?:error("busy");return java.io.Closeable{l.release();c.close()}}}
