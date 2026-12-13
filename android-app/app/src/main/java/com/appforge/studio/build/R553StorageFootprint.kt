package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import java.io.File

/** Metadata-only inventory, not a content proof or cleanup authorization. */
internal object R553StorageFootprint {
    internal fun run(context:Context,check:()->Unit={},progress:(Long)->Unit={}):String{
        require(BuildConfig.DEBUG)
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            check()
            val before=R553StorageOptimization.appSize(app)
            val report=R69StorageInventory.scan(File(app.applicationInfo.dataDir),
                canceled=check,progress={progress(it.entries)},hashDuplicates=false)
            check()
            val after=R553StorageOptimization.appSize(app)
            require(report.hashedBytes==0L && report.duplicates.isEmpty())
            buildString{
                appendLine("R553_STORAGE_FOOTPRINT="+(if(report.incomplete)"PARTIAL" else "COMPLETE"))
                appendLine("R553_APP_TOTAL_BEFORE="+(before?.total?.toString()?:"UNKNOWN"))
                appendLine("R553_APP_TOTAL_AFTER="+(after?.total?.toString()?:"UNKNOWN"))
                appendLine("R553_APP_DATA_BYTES="+(after?.data?.toString()?:"UNKNOWN"))
                appendLine("R553_APP_CACHE_BYTES="+(after?.cache?.toString()?:"UNKNOWN"))
                appendLine("R553_CACHE_INCLUDED_IN_DATA=YES")
                appendLine("R553_PRIVATE_LOGICAL_BYTES="+report.logicalBytes)
                appendLine("R553_PRIVATE_ALLOCATED_BLOCK_SUM="+(report.allocatedBlockSum?.toString()?:"UNKNOWN"))
                appendLine("R553_ALLOCATED_BLOCK_SCOPE=MAY_OVERLAP_HARDLINKS_REFLINKS")
                appendLine("R553_FILES="+report.files)
                appendLine("R553_SYMLINKS_NOT_FOLLOWED="+report.links)
                appendLine("R553_SKIPPED="+report.skipped)
                for(bucket in report.byOwner)appendLine("R553_OWNER="+bucket.name+" BYTES="+bucket.bytes+" FILES="+bucket.files)
                for(bucket in report.byCategory)appendLine("R553_CATEGORY="+bucket.name+" BYTES="+bucket.bytes+" FILES="+bucket.files)
                appendLine("R553_HASHED_BYTES=0")
                appendLine("R553_DUPLICATE_CONTENT_PROOF=NOT_RUN")
                appendLine("R553_DELETE=NO")
                appendLine("PRODUCTION_ACTIVATION=NO")
            }
        }
    }
}
