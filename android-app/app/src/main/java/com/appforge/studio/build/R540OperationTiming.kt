package com.appforge.studio.build

/** Diagnostic duration only. Monotonic elapsedRealtime includes waits and sleep,
 * excludes previous attempts, and never supplies readiness/activation authority. */
internal class R540OperationTiming(private val operation:String,private val clock:()->Long) {
    private val started=clock()
    private var stageStarted=started
    private var current="START"
    private val completed=linkedMapOf<String,Long>()
    private var uptimeClock:(()->Long)?=null
    private var cpuClock:(()->Long)?=null
    private var initialUptime=0L
    private var initialCpu=0L
    private var stageUptime=0L
    private var stageCpu=0L
    private val awake=linkedMapOf<String,Long>()
    private val cpu=linkedMapOf<String,Long>()
    /** App CPU excludes child processes; uptime excludes deep sleep. */
    @Synchronized fun trackResources(uptime:()->Long,cpuTime:()->Long):R540OperationTiming{
        check(uptimeClock==null && cpuClock==null && current=="START")
        initialUptime=uptime();stageUptime=initialUptime
        initialCpu=cpuTime();stageCpu=initialCpu
        uptimeClock=uptime;cpuClock=cpuTime
        return this
    }
    private fun delta(now:Long,previous:Long)=(now-previous).coerceAtLeast(0L)
    private fun add(target:MutableMap<String,Long>,key:String,value:Long){
        target[key]=Math.addExact(target[key]?:0L,value)
    }
    @Synchronized fun step(next:String){
        require(next.matches(Regex("[A-Z_0-9]+")))
        if(next==current)return
        val now=clock()
        completed[current]=Math.addExact(completed[current]?:0L,(now-stageStarted).coerceAtLeast(0L))
        uptimeClock?.invoke()?.let{value->add(awake,current,delta(value,stageUptime));stageUptime=value}
        cpuClock?.invoke()?.let{value->add(cpu,current,delta(value,stageCpu));stageCpu=value}
        current=next
        stageStarted=now
    }
    @Synchronized fun decorate(report:String):String{
        val now=clock()
        val elapsed=(now-started).coerceAtLeast(0L)
        val times=LinkedHashMap(completed)
        times[current]=Math.addExact(times[current]?:0L,(now-stageStarted).coerceAtLeast(0L))
        val lines=buildString{
            appendLine("R540_TIMING_SCOPE=THIS_ATTEMPT")
            appendLine("R540_TIMING_OPERATION="+operation)
            appendLine("R540_ELAPSED_MS="+elapsed)
            appendLine("R540_ELAPSED_HMS="+format(elapsed))
            for((name,ms) in times)appendLine("R540_STAGE_ELAPSED_MS="+name+" "+ms+" "+format(ms))
            val up=uptimeClock?.invoke()
            val processCpu=cpuClock?.invoke()
            if(up!=null && processCpu!=null){
                val awakeMs=delta(up,initialUptime)
                appendLine("R547_AWAKE_ELAPSED_MS="+awakeMs)
                appendLine("R547_DEVICE_SLEEP_ESTIMATE_MS="+delta(elapsed,awakeMs))
                appendLine("R547_APP_PROCESS_CPU_MS="+delta(processCpu,initialCpu))
                appendLine("R547_CPU_SCOPE=APP_PROCESS_ONLY_INCLUDES_OTHER_APP_THREADS")
                val aw=LinkedHashMap(awake);add(aw,current,delta(up,stageUptime))
                val cp=LinkedHashMap(cpu);add(cp,current,delta(processCpu,stageCpu))
                for(name in times.keys)appendLine("R547_STAGE_RESOURCE_MS="+name+" AWAKE="+(aw[name]?:0L)+" APP_CPU="+(cp[name]?:0L))
            }
            appendLine("R547_GUEST_CPU=NOT_MEASURED")
            appendLine("R547_SYSTEM_CPU_IDLE=NOT_MEASURED")
            appendLine("R547_IO_WAIT=NOT_MEASURED")
            appendLine("R547_THERMAL_DURATION=NOT_MEASURED")
        }
        val end="APPFORGE_R540_CANDIDATE_EVIDENCE_END\n"
        return if(report.endsWith(end))report.removeSuffix(end)+lines+end
            else report.trimEnd('\n')+"\n"+lines
    }
    companion object{
        internal fun format(ms:Long):String{
            val seconds=ms/1000L
            return String.format(java.util.Locale.ROOT,"%02d:%02d:%02d",seconds/3600L,(seconds/60L)%60L,seconds%60L)
        }
    }
}
