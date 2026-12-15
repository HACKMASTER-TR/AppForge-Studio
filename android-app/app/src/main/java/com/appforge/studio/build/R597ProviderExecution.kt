package com.appforge.studio.build

/** Common sequential provider boundary. Tasks are trusted application
 * adapters, not executable project declarations. A returned task has passed
 * its adapter and cancellation boundary; final acceptance remains separate. */
internal object R597ProviderExecution {
    enum class Phase { BEGIN, RETURNED }
    data class Step(val id:String,val owner:OfflineModuleId,val after:Set<String>)
    internal fun validate(steps:List<Step>){
        require(steps.size in 1..64)
        val completed=linkedSetOf<String>()
        for(step in steps){
            require(step.id.matches(Regex("[a-z0-9-]{1,64}")) &&
                step.id !in completed && completed.containsAll(step.after)){"R597_PROVIDER_DEPENDENCY_ORDER"}
            completed.add(step.id)
        }
        val windows=setOf(OfflineModuleId.WINDOWS_PORTABLE,OfflineModuleId.WINDOWS_NATIVE)
        val firstWindows=steps.indexOfFirst{it.owner in windows}
        require(firstWindows<0 || steps.drop(firstWindows).all{it.owner in windows}){"R597_WINDOWS_LAST"}
    }
    internal suspend fun run(steps:List<Step>,checkpoint:()->Unit,
        event:(Step,Phase)->Unit={_,_->},execute:suspend (Step)->Unit){
        validate(steps)
        val returned=linkedSetOf<String>()
        for(step in steps){
            checkpoint()
            require(returned.containsAll(step.after))
            event(step,Phase.BEGIN)
            execute(step)
            checkpoint()
            require(returned.add(step.id))
            event(step,Phase.RETURNED)
        }
    }
}
