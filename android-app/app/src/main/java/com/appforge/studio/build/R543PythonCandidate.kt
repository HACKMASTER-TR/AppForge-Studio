package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption

/** Only new unpublished candidate generations opt into the host-tested Python
 * plugin. The legacy asset and existing sealed roots retain their original pin. */
internal object R543PythonCandidate {
    const val BASELINE="17.0.0"
    const val CANDIDATE="17.2.0"
    private const val RECORD="opt/appforge-device/isolated-v3/r543-python-version.txt"
    private val nf=LinkOption.NOFOLLOW_LINKS
    private fun marker(root:File)=RecoveryPathAnchor.checkedAndroidPath(File(root,RECORD))
    fun version(root:File):String {
        val f=marker(root)
        if(!Files.exists(f.toPath(),nf))return BASELINE
        require(Files.isRegularFile(f.toPath(),nf) && f.length()==(CANDIDATE.length+1).toLong()){"R543_PYTHON_PIN_INVALID"}
        require(f.readText()==CANDIDATE+"\n"){"R543_PYTHON_PIN_INVALID"}
        return CANDIDATE
    }
    fun prepareTemplate(runtime:File,version:String) {
        require(version==BASELINE || version==CANDIDATE)
        val file=RecoveryPathAnchor.checkedAndroidPath(File(runtime,"python-template/build.gradle.kts"))
        require(Files.isRegularFile(file.toPath(),nf) && file.length() in 1..4096)
        val old="id(\"com.chaquo.python\") version \""+BASELINE+"\""
        val replacement="id(\"com.chaquo.python\") version \""+version+"\""
        val text=file.readText()
        require(text.indexOf(old)>=0 && text.indexOf(old)==text.lastIndexOf(old)){"R543_PYTHON_TEMPLATE_PIN_MISMATCH"}
        if(version!=BASELINE)file.writeText(text.replace(old,replacement))
    }
    /** Called only after candidate warmup and offline checks, before full seal. */
    fun recordAccepted(root:File) {
        val f=marker(root)
        require(!Files.exists(f.toPath(),nf)){"R543_PYTHON_PIN_EXISTS"}
        require(f.parentFile!!.isDirectory || f.parentFile!!.mkdirs())
        RecoveryPathAnchor.check(f)
        Files.newOutputStream(f.toPath(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use{
            it.write((CANDIDATE+"\n").toByteArray(Charsets.UTF_8))
        }
        RuntimeFileClone.sync(f)
        require(version(root)==CANDIDATE)
    }
}
