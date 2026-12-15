package com.appforge.studio.build

/** Explicit diagnostic execution only. Not an activation/admission proof.
 * The ordinary capability check remains authoritative. */
internal object R542CandidateExecution {
    data class Plan(val owners:List<OfflineModuleId>,val bundled:Set<OfflineModuleId>) {
        val splitNodeAndroid:Boolean get()=owners==listOf(OfflineModuleId.NODE_WEB,OfflineModuleId.ANDROID_CORE)
    }

    fun plan(engine:String,modules:OfflineModulePlan):Plan {
        require(modules.error==null){"R542_MODULE_PLAN_ERROR"}
        if(engine=="universal-cross-platform"){
            val core=ModuleIsolationV1.request(OfflineModuleId.ANDROID_CORE).dependencyOrder.toSet()
            val required=modules.modules.toSet()
            val bundled=required.intersect(setOf(OfflineModuleId.WINDOWS_PORTABLE))
            require(required-bundled==core){"R542_UNIVERSAL_TARGET_UNSUPPORTED"}
            return Plan(listOf(OfflineModuleId.ANDROID_CORE),bundled)
        }
        val route=R542CandidateRoute.plan(engine,modules)
        val owners=when(route.status){
            R542CandidateRoute.Status.SINGLE_OWNER -> listOf(requireNotNull(route.owner))
            R542CandidateRoute.Status.SPLIT_REQUIRED -> listOf(OfflineModuleId.NODE_WEB,OfflineModuleId.ANDROID_CORE)
            else -> error("R542_ROUTE_"+route.reason)
        }
        require(engine in setOf("node-web","webview-static","android-gradle","python-android","expo","windows-native")){"R542_ENGINE_NOT_ADMITTED"}
        val eligible=when(engine){
            "node-web"->owners==listOf(OfflineModuleId.NODE_WEB) || owners==listOf(OfflineModuleId.NODE_WEB,OfflineModuleId.ANDROID_CORE)
            "webview-static","android-gradle"->owners==listOf(OfflineModuleId.ANDROID_CORE)
            "python-android"->owners==listOf(OfflineModuleId.PYTHON_ANDROID)
            "expo"->owners==listOf(OfflineModuleId.EXPO_REACT_NATIVE)
            "windows-native"->owners==listOf(OfflineModuleId.WINDOWS_NATIVE)
            else->false
        }
        require(eligible){"R542_OWNER_MISMATCH"}
        return Plan(owners,route.bundled)
    }

    /** Return from the producer's verified clone before opening the consumer.
     * A failed producer/postcheck never invokes the next owner. */
    suspend fun <T> sequential(plan:Plan,checkpoint:()->Unit,
        runProducer:suspend(OfflineModuleId)->Unit,
        runConsumer:suspend(OfflineModuleId)->T):T =
        sequentialObserved(plan,checkpoint,runProducer,runConsumer)

    internal suspend fun <T> sequentialObserved(plan:Plan,checkpoint:()->Unit,
        runProducer:suspend(OfflineModuleId)->Unit,runConsumer:suspend(OfflineModuleId)->T,
        event:(R597ProviderExecution.Step,R597ProviderExecution.Phase)->Unit={_,_->}):T{
        require(plan.owners.size==1 || plan.splitNodeAndroid)
        val steps=if(plan.splitNodeAndroid)listOf(
            R597ProviderExecution.Step("node-producer",OfflineModuleId.NODE_WEB,emptySet()),
            R597ProviderExecution.Step("final-consumer",OfflineModuleId.ANDROID_CORE,setOf("node-producer")))
        else listOf(R597ProviderExecution.Step("final-consumer",plan.owners.single(),emptySet()))
        var result:Result<T>?=null
        R597ProviderExecution.run(steps,checkpoint,event){step->
            if(step.id=="node-producer")runProducer(step.owner)
            else result=Result.success(runConsumer(step.owner))
        }
        return requireNotNull(result).getOrThrow()
    }
}
