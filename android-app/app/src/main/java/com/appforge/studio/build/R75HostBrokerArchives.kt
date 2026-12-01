package com.appforge.studio.build

import android.content.Context
import android.os.Build
import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.LinuxDistribution
import com.appforge.studio.terminal.LinuxRuntimeLayout
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * Transport cache only: content addresses are not release or install authority.
 * Guest authorization, signed APT metadata and exact request size/hash checks
 * are unchanged. Enumerate only immediate regular SHA-addressed broker files,
 * never walk a guest, generation, project, quarantine or incomplete download.
 */
internal object R75HostBrokerArchives {
    private val filename=Regex("[a-f0-9]{64}[.]archive")
    private const val LIMIT=8192
    fun target(sharedPinnedCache:File?,sha:String,isR2:Boolean):File? {
        if(!isR2 || sharedPinnedCache==null)return null
        require(sha.matches(Regex("[a-f0-9]{64}")) && sharedPinnedCache.name==R70SharedArchives.DIRECTORY)
        val home=requireNotNull(sharedPinnedCache.parentFile)
        return R70SharedArchives.objectFile(R70SharedArchives.directory(home,R72BrokerArchives.DIRECTORY),sha)
    }
    internal fun candidatePaths(home:File,arch:LinuxArchitecture,canceled:()->Unit={}):Map<File,R70SharedArchives.Pin> {
        RecoveryPathAnchor.check(home)
        val sources=linkedMapOf<File,R70SharedArchives.Pin>()
        for(id in OfflineModuleId.entries) {
            canceled()
            val namespace=File(home,"isolated-modules-v1/"+id.name.lowercase(java.util.Locale.ROOT))
            val layout=LinuxRuntimeLayout(File(namespace,"rootfs"),LinuxDistribution.UBUNTU,arch)
            val broker=File(layout.runtimeDirectory,".module-archive-cache-v5")
            RecoveryPathAnchor.check(broker)
            if(!Files.exists(broker.toPath(),LinkOption.NOFOLLOW_LINKS))continue
            require(broker.isDirectory)
            Files.newDirectoryStream(broker.toPath()).use { entries ->
                for(path in entries) {
                    canceled()
                    val name=path.fileName.toString()
                    if(!filename.matches(name))continue
                    val attrs=Files.readAttributes(path,java.nio.file.attribute.BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
                    // Preserve oversized or nonregular objects. R2 transport limit
                    // is 128 MiB; larger vendor archives remain under R70 policy.
                    if(!attrs.isRegularFile || attrs.size() !in 1..V9R2ObjectTransfer.MAX_BYTES)continue
                    require(sources.size<LIMIT){"R75_CANDIDATE_LIMIT"}
                    sources[path.toFile()]=R70SharedArchives.Pin(name,name.removeSuffix(".archive"),attrs.size())
                }
            }
        }
        return sources.toSortedMap(compareBy<File>{it.absolutePath})
    }
    fun migrateInstalled(app:Context,canceled:()->Unit={},progress:(Int,Int)->Unit={_,_->}):R70SharedArchives.Migration {
        val home=RecoveryPathAnchor.androidPlatformPath(app.noBackupFilesDir)
        val arch=LinuxArchitecture.fromAndroidAbis(Build.SUPPORTED_ABIS.toList()) ?:error("Unsupported architecture")
        val candidates=candidatePaths(home,arch,canceled)
        return R70SharedArchives.migrate(home,candidates,canceled,progress,storeName=R72BrokerArchives.DIRECTORY)
    }
}
