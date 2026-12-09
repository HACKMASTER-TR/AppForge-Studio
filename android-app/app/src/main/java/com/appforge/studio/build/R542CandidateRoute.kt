package com.appforge.studio.build

/**
 * R542 shadow routing: compute the smallest explicitly requested owner whose
 * own sealed dependency closure covers the entire guest build. Do not borrow
 * an unrelated engine, activate a candidate or bypass existing readiness.
 * Bundled artifacts are independent of the guest root.
 */
internal object R542CandidateRoute {
    enum class Status { BUNDLED_ONLY, SINGLE_OWNER, SPLIT_REQUIRED, BLOCKED }
    data class Plan(val status:Status,val owner:OfflineModuleId?,val required:Set<OfflineModuleId>,
        val bundled:Set<OfflineModuleId>,val reason:String) {
        fun witness():String = "R542_CANDIDATE_ROUTE="+status.name+
            " OWNER="+(owner?.name?:"NONE")+" REQUIRED="+required.map{it.name}.sorted().joinToString(",")+
            " BUNDLED="+bundled.map{it.name}.sorted().joinToString(",")+" REASON="+reason+
            " DISPATCH=SHADOW_ONLY ACTIVATION=NO"
    }
    private val bundledIds=setOf(OfflineModuleId.FAST_HTML,OfflineModuleId.WINDOWS_PORTABLE)

    fun plan(engine:String,modules:OfflineModulePlan):Plan {
        val required=modules.modules.toSet()
        val bundled=required.intersect(bundledIds)
        val guest=required-bundled
        fun blocked(reason:String)=Plan(Status.BLOCKED,null,required,bundled,reason)
        if(modules.error!=null)return blocked("MODULE_PLAN_ERROR")
        if(required.isEmpty())return blocked("EMPTY_PLAN")
        if(engine=="universal-cross-platform")return blocked("PER_TARGET_PLAN_REQUIRED")
        if(OfflineModuleId.FAST_HTML in bundled && required.size!=1)return blocked("MIXED_FAST_HTML")
        if(guest.isEmpty())return Plan(Status.BUNDLED_ONLY,null,required,bundled,"NO_GUEST_OWNER")
        if(OfflineModuleId.LINUX_RUNTIME !in guest)return blocked("INCOMPLETE_LINUX_CLOSURE")
        val nodeAndroid=ModuleIsolationV1.request(OfflineModuleId.NODE_WEB).dependencyOrder.toSet()+
            ModuleIsolationV1.request(OfflineModuleId.ANDROID_CORE).dependencyOrder
        if(engine=="node-web" && guest==nodeAndroid)
            return Plan(Status.SPLIT_REQUIRED,null,required,bundled,"NODE_TO_ANDROID_HANDOFF")
        // Do not implicitly use Expo's larger root to satisfy Node+Android.
        // Only a requested owner, with all its dependencies present in this
        // exact plan, may be a candidate for later verified dispatch.
        val owners=guest.filter { id ->
            ModuleIsolationV1.request(id).dependencyOrder.toSet()-bundledIds==guest
        }
        if(owners.size!=1)return blocked("NO_SINGLE_REQUESTED_OWNER")
        return Plan(Status.SINGLE_OWNER,owners.single(),required,bundled,"CLOSURE_MATCH")
    }
}
