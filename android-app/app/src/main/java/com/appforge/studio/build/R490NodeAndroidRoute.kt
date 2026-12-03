package com.appforge.studio.build

import com.appforge.studio.model.ProjectDraft

/** Node output and Android packaging are separate, verified module owners.
 * Only Android-only Node output is supported by this route; no mixed output fallback. */
internal object R490NodeAndroidRoute {
    val owners=listOf(OfflineModuleId.NODE_WEB,OfflineModuleId.ANDROID_CORE)
    fun eligible(draft:ProjectDraft,plan:OfflineModulePlan):Boolean =
        draft.sourceBuildEngine.trim().equals("node-web",true) &&
        plan.error==null &&
        plan.modules.toSet()==setOf(OfflineModuleId.LINUX_RUNTIME,OfflineModuleId.ANDROID_CORE,OfflineModuleId.NODE_WEB) &&
        !RustProjectPolicy.hasRust(draft)
    fun ready(verified:(OfflineModuleId)->Boolean):Boolean=owners.all(verified)
}
