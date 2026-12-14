package com.appforge.studio.build

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Structured bounded executor for trusted task adapters, not a shell or
 * project dispatcher. Failed work stops new admission; already running work
 * drains. A resource-blocked return is not success and has no resume authority. */
internal object R565TaskExecutor {
    enum class State { COMPLETE, FAILED, BLOCKED }
    data class Result(val state:State,val completed:Set<String>,val failed:Set<String>,val pending:Set<String>)
    private data class Event(val id:String,val ok:Boolean)
    internal suspend fun run(tasks:List<R564Orchestration.Task>,profile:R564Orchestration.Profile,
        budget:()->R564Orchestration.Budget,verifiedCompleted:Set<String> = emptySet(),
        execute:suspend (R564Orchestration.Task)->Boolean):Result=coroutineScope{
        R564Orchestration.validate(tasks)
        val byId=tasks.associateBy{it.id}
        require(verifiedCompleted.all{it in byId && verifiedCompleted.containsAll(byId.getValue(it).after)})
        val completed=linkedSetOf<String>().apply{addAll(verifiedCompleted)}
        val failed=linkedSetOf<String>()
        val running=linkedSetOf<String>()
        val events=Channel<Event>(Channel.UNLIMITED)
        try{
            while(completed.size+failed.size<tasks.size){
                val next=if(failed.isEmpty())R564Orchestration.admit(tasks,completed,running,profile,budget()) else emptyList()
                for(id in next){
                    require(running.add(id))
                    launch{
                        val ok=try{execute(byId.getValue(id))}
                        catch(e:CancellationException){
                            // A task-local cancellation is failure; parent cancellation still cancels the scope.
                            false
                        }
                        catch(e:Exception){false}
                        events.send(Event(id,ok))
                    }
                }
                if(running.isEmpty())break
                val event=events.receive()
                require(running.remove(event.id))
                if(event.ok)completed.add(event.id) else failed.add(event.id)
            }
            val pending=byId.keys-completed-failed
            val state=when{
                failed.isNotEmpty()->State.FAILED
                pending.isNotEmpty()->State.BLOCKED
                else->State.COMPLETE
            }
            Result(state,completed.toSet(),failed.toSet(),pending)
        }finally{events.close()}
    }
}
