package com.appforge.studio.build

/** Deterministic admission policy only. Does not dispatch commands or change
 * BuildModuleUsage leases. Budgets include running reservations; unknown
 * telemetry admits nothing. Running tasks are never canceled by this policy. */
internal object R564Orchestration {
    enum class Profile(val slots:Int){ ECONOMY(1),BALANCED(2),PERFORMANCE(4) }
    data class Task(val id:String,val owner:OfflineModuleId,val after:Set<String>,
        val ramMiB:Long,val scratchMiB:Long,val resources:Set<String>)
    data class Budget(val ramMiB:Long?,val scratchMiB:Long?,val thermal:Int?)
    private val token=Regex("[A-Za-z0-9_.:-]{1,120}")
    internal fun validate(tasks:List<Task>){
        require(tasks.size in 1..4096 && tasks.map{it.id}.distinct().size==tasks.size)
        val ids=tasks.map{it.id}.toSet()
        require(tasks.all{token.matches(it.id) && it.id !in it.after && it.after.all{dep->dep in ids} &&
            it.ramMiB in 1..1_000_000 && it.scratchMiB in 0..1_000_000 &&
            it.resources.isNotEmpty() && it.resources.all{r->token.matches(r)}})
        val done=mutableSetOf<String>()
        val remaining=tasks.toMutableList()
        while(remaining.isNotEmpty()){
            val ready=remaining.filter{done.containsAll(it.after)}
            require(ready.isNotEmpty()){"R564_DEPENDENCY_CYCLE"}
            done.addAll(ready.map{it.id});remaining.removeAll(ready.toSet())
        }
    }
    internal fun admit(tasks:List<Task>,complete:Set<String>,running:Set<String>,
        profile:Profile,budget:Budget):List<String>{
        validate(tasks)
        val byId=tasks.associateBy{it.id}
        require(complete.all{it in byId} && running.all{it in byId} && complete.intersect(running).isEmpty())
        require((complete+running).all{complete.containsAll(byId.getValue(it).after)})
        val ram=budget.ramMiB?:return emptyList()
        val scratch=budget.scratchMiB?:return emptyList()
        val thermal=budget.thermal?:return emptyList()
        require(ram>=0 && scratch>=0 && thermal in 0..6)
        val limit=when{
            thermal>=4->0
            thermal>=2->1
            else->profile.slots
        }
        var slots=(limit-running.size).coerceAtLeast(0)
        val active=running.map{byId.getValue(it)}
        var leftRam=ram-active.sumOf{it.ramMiB}
        var leftScratch=scratch-active.sumOf{it.scratchMiB}
        val used=active.flatMap{it.resources}.toMutableSet()
        val result=mutableListOf<String>()
        for(task in tasks){
            if(slots==0)break
            if(task.id in complete || task.id in running || !complete.containsAll(task.after))continue
            if(task.ramMiB>leftRam || task.scratchMiB>leftScratch || task.resources.any{it in used})continue
            slots--;leftRam-=task.ramMiB;leftScratch-=task.scratchMiB
            used.addAll(task.resources);result.add(task.id)
        }
        return result
    }
}
