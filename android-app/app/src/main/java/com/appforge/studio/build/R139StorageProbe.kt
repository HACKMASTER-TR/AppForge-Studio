package com.appforge.studio.build

import android.content.Context
import android.os.StatFs
import java.io.File

/** Volume counters are not app ownership evidence. No external files are read
 * or deleted; compare the same filesystem counters before and after. */
internal object R139StorageProbe {
    fun sample(app:Context,phase:String,canceled:()->Unit={}):String {
        require(phase in setOf("BEFORE","AFTER"))
        canceled()
        val privateRoot=RecoveryPathAnchor.androidPlatformPath(File(app.applicationInfo.dataDir))
        val usage=RuntimeStorageBudget.measure(privateRoot,canceled)
        val stat=StatFs(privateRoot.path)
        val cache=RuntimeStorageBudget.measure(RecoveryPathAnchor.androidPlatformPath(app.cacheDir),canceled)
        return "R139_VOLUME="+phase+" AVAILABLE_BYTES="+stat.availableBytes+" FREE_BYTES="+stat.freeBytes+
            " TOTAL_BYTES="+stat.totalBytes+" PRIVATE_LOGICAL_BYTES="+usage.logicalBytes+
            " PRIVATE_ALLOCATED="+(usage.allocatedBytes?.toString()?:"UNKNOWN")+" CACHE_LOGICAL_BYTES="+cache.logicalBytes+
            " EXTERNAL_USAGE=NOT_MEASURED\n"
    }
}
