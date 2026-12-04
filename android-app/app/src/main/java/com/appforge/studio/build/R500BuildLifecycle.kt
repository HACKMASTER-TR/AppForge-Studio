package com.appforge.studio.build

import com.appforge.studio.isTerminalBuildStatus

/** Shared publication and presentation rules for every local build engine. */
internal object R500BuildLifecycle {
    fun publicStatus(raw:String,workerFinished:Boolean):String =
        if(!workerFinished && isTerminalBuildStatus(raw)) "Derleme sonlandırılıyor" else raw

    fun allowReentry(currentId:String?,currentStatus:String,busy:Boolean,referenceId:String):Boolean {
        if(referenceId.isBlank()) return false
        if(currentId==referenceId && isTerminalBuildStatus(currentStatus)) return false
        if(busy && currentId!=referenceId) return false
        return true
    }

    fun presentationStatus(status:String,reentryPending:Boolean):String =
        if(reentryPending && !isTerminalBuildStatus(status)) "running" else status
}
