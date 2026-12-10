package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption

/** A separate candidate-only Android Core lane. Keep the baseline toolchain
 * for imported projects, Python and Expo; no global version replacement. */
internal object R543AndroidCore {
    const val GRADLE="9.9.3"
    private const val RECORD="opt/appforge-device/isolated-v3/r543-android-core.txt"
    private const val PIN="SDK=37.2\nAGP=9.5.3\nGRADLE=9.9.3\nJDK=17\nNATIVE_BT=36.0.0\n"
    private val nf=LinkOption.NOFOLLOW_LINKS
    val archives=listOf(
        R68PinnedAndroidArchives.Archive("platform-37.2_r02.zip",
            "https://dl.google.com/android/repository/platform-37.2_r02.zip",
            "17af98ec1427a1fed9ea278184aba71e53b87eca103655602f9fc64ef11ea4d3",68094624L),
        R68PinnedAndroidArchives.Archive("gradle-9.9.3-bin.zip",
            "https://services.gradle.org/distributions/gradle-9.9.3-bin.zip",
            "4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b",134970743L)
    )
    private fun marker(root:File)=RecoveryPathAnchor.checkedAndroidPath(File(root,RECORD))
    fun enabled(root:File):Boolean {
        val f=marker(root)
        if(!Files.exists(f.toPath(),nf))return false
        require(Files.isRegularFile(f.toPath(),nf) && f.length()==PIN.length.toLong() && f.readText()==PIN){"R543_ANDROID_CORE_PIN_INVALID"}
        return true
    }
    fun recordAccepted(root:File){
        val f=marker(root)
        require(!Files.exists(f.toPath(),nf))
        require(f.parentFile!!.isDirectory || f.parentFile!!.mkdirs())
        RecoveryPathAnchor.check(f)
        Files.newOutputStream(f.toPath(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use{it.write(PIN.toByteArray(Charsets.UTF_8))}
        RuntimeFileClone.sync(f)
        require(enabled(root))
    }
    /** Only generated AppForge web wrappers, never imported Gradle files. */
    fun prepareWrapper(project:File){
        val safeProject=RecoveryPathAnchor.checkedAndroidPath(project)
        val root=File(safeProject,"build.gradle.kts")
        val app=File(safeProject,"app/build.gradle.kts")
        val oldPlugin="id(\"com.android.application\") version \"9.1.1\""
        val oldSdk="compileSdk = 37"
        val changes=listOf(Triple(root,oldPlugin,"id(\"com.android.application\") version \"9.5.3\""),
            Triple(app,oldSdk,"compileSdk { version = release(37) { minorApiLevel = 2 } }\n    buildToolsVersion = \"36.0.0\""))
        val replacements=changes.map{(file,old,new)->
            RecoveryPathAnchor.check(file)
            require(Files.isRegularFile(file.toPath(),nf) && file.length() in 1..65536)
            val text=file.readText()
            require(text.indexOf(old)>=0 && text.indexOf(old)==text.lastIndexOf(old)){"R543_ANDROID_WRAPPER_PIN_MISMATCH"}
            file to text.replace(old,new)
        }
        replacements.forEach{(file,text)->file.writeText(text)}
    }
}
