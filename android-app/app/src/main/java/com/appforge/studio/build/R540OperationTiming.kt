package com.appforge.studio.build

/** Diagnostic duration only. Monotonic elapsedRealtime includes waits and sleep,
 * excludes previous attempts, and never supplies readiness/activation authority. */
internal class R540OperationTiming(private val operation:String,private val clock:()->Long) {
    private val started=clock()
    private var stageStarted=started
    private var current="START"
    private val completed=linkedMapOf<String,Long>()
    @Synchronized fun step(next:String){
        require(next.matches(Regex("[A-Z_0-9]+")))
        if(next==current)return
        val now=clock()
        completed[current]=Math.addExact(completed[current]?:0L,(now-stageStarted).coerceAtLeast(0L))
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
