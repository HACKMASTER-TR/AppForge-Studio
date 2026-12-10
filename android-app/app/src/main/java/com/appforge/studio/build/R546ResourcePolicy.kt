package com.appforge.studio.build

/** Pure research policy: applies only at a future task boundary.
 * Unknown thermal data never means a cool device; never increases baseline. */
internal object R546ResourcePolicy {
    enum class Pressure { NORMAL, PRESSURE, CRITICAL, UNKNOWN }
    data class Decision(val state: Pressure, val gradleWorkers: Int, val metroWorkers: Int,
                        val cargoJobs: Int, val admitHeavyTask: Boolean)
    // Allow a modest increase only with measured RAM headroom; never use all cores.
    fun installBaseline(availableBytes:Long?):Int=when{
        availableBytes==null->2
        availableBytes>=6L*1024*1024*1024->4
        availableBytes>=4L*1024*1024*1024->3
        else->2
    }
    fun decide(availableBytes: Long?, lowMemory: Boolean?, thermalStatus: Int?,
               processors: Int, baseline: Int): Decision {
        require(processors > 0 && baseline > 0)
        require(availableBytes == null || availableBytes >= 0)
        require(thermalStatus == null || thermalStatus in 0..6)
        val max = minOf(processors, baseline)
        val mib = 1024L * 1024L
        val state = when {
            lowMemory == true || (availableBytes != null && availableBytes < 1024*mib) ||
                (thermalStatus != null && thermalStatus >= 4) -> Pressure.CRITICAL
            (availableBytes != null && availableBytes < 2048*mib) ||
                (thermalStatus != null && thermalStatus >= 3) -> Pressure.PRESSURE
            availableBytes == null || thermalStatus == null || lowMemory == null -> Pressure.UNKNOWN
            else -> Pressure.NORMAL
        }
        val workers = when(state) {
            Pressure.NORMAL -> max
            Pressure.PRESSURE, Pressure.UNKNOWN -> minOf(max, 2)
            Pressure.CRITICAL -> 1
        }
        return Decision(state, workers, workers, workers, state != Pressure.CRITICAL)
    }
}
