package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig

/** Explicit lossless re-encoding of existing verified CAS objects.
 * Historical audit is deliberately separate from current APK acceptance.
 * Each encoder publication is atomic; cancellation can retain completed
 * re-encodings. No directory, quarantine, stage or archive retirement. */
internal object R565StorageMaintenance {
    internal fun run(app:Context,approved:Boolean,check:()->Unit={},progress:(String)->Unit={}):String{
        require(BuildConfig.DEBUG && approved)
        val before=R553StorageOptimization.appSize(app)
        progress("VERIFY_R563_BEFORE")
        val pre=R564StorageAudit.historical(app,R564StorageAudit.STAGE,check,progress)
        check()
        progress("REENCODE")
        val result=R553StorageOptimization.run(app,true,check,progress)
        check()
        progress("VERIFY_R563_AFTER")
        val post=R564StorageAudit.historical(app,R564StorageAudit.STAGE,check,progress)
        val after=R553StorageOptimization.appSize(app)
        return buildString{
            appendLine("R565_STORAGE_MAINTENANCE=PASS")
            appendLine("R565_HISTORICAL_PRE_POST=PASS")
            appendLine("R565_APP_TOTAL_BEFORE="+(before?.total?:"UNKNOWN"))
            appendLine("R565_APP_TOTAL_AFTER="+(after?.total?:"UNKNOWN"))
            appendLine("R565_APP_DELTA_BYTES="+(if(before!=null && after!=null) (before.total-after.total).toString() else "UNKNOWN"))
            appendLine("R565_TARGET="+R559AcceptanceCheckpoint.targetStatus(before?.total,after?.total))
            append(pre);appendLine();append(result);appendLine();append(post)
            appendLine("R565_QUARANTINE_RETIREMENT=NOT_RUN")
            appendLine("R565_CURRENT_APK_ACCEPTANCE=NOT_RUN")
            appendLine("DELETE=NO")
            appendLine("PRODUCTION_ACTIVATION=NO")
        }
    }
}
