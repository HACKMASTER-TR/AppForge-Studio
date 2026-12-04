package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.SimpleFileVisitor
import java.nio.file.FileVisitResult
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** Only the current completed Expo worker's disposable workspace. No broad cache deletion. */
internal object R516WorkspaceCleanup {
    fun clean(cache:File,id:String,artifacts:List<File>):Boolean {
        require(id.matches(Regex("local-[0-9a-f]{20}")))
        val parent=RecoveryPathAnchor.checkedAndroidPath(File(cache,"device-build"))
        val root=File(parent,id)
        RecoveryPathAnchor.check(root)
        val path=root.toPath()
        if(artifacts.any{RecoveryPathAnchor.checkedAndroidPath(it).toPath().startsWith(path)})return false
        if(!Files.exists(path,LinkOption.NOFOLLOW_LINKS))return true
        require(Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS))
        // Default walkFileTree does not follow symbolic links; deletes only the link itself.
        Files.walkFileTree(path,object:SimpleFileVisitor<Path>(){
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult {
                Files.delete(file);return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir:Path,exc:java.io.IOException?):FileVisitResult {
                if(exc!=null)throw exc
                Files.delete(dir);return FileVisitResult.CONTINUE
            }
        })
        return !Files.exists(path,LinkOption.NOFOLLOW_LINKS)
    }
}
