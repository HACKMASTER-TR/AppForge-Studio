package com.appforge.studio.build

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Fixed storage per metric. A missing endpoint must not borrow an earlier reading. */
internal class R610Range {
    private var n=0
    private var valid=0
    private var first:Double?=null
    private var last:Double?=null
    private var low:Double?=null
    private var high:Double?=null
    fun add(value:Double?){
        val v=value?.takeIf{it.isFinite()}
        if(n++==0)first=v
        last=v
        if(v==null)return
        valid++
        low=minOf(low?:v,v)
        high=maxOf(high?:v,v)
    }
    fun row(name:String,drop:Boolean=false):String{
        fun show(v:Double?)=if(v==null)"UNAVAILABLE" else String.format(Locale.US,"%.2f",v)
        val start=first
        val min=low
        val end=last
        val change=if(start!=null && end!=null)end-start else null
        val loss=if(start!=null && min!=null)start-min else null
        return "METRIC=$name START="+show(first)+" MIN="+show(low)+" MAX="+show(high)+
            " END="+show(last)+" DELTA="+show(change)+" VALID=$valid/$n"+
            (if(drop)" MAX_DROP="+show(loss) else "")
    }
}

internal class R610DeviceStats(private val app:Context):SensorEventListener {
    private val sensors=app.getSystemService(SensorManager::class.java)
    private val memory=app.getSystemService(ActivityManager::class.java)
    private val power=app.getSystemService(PowerManager::class.java)
    private val volume=app.noBackupFilesDir
    private val poll=Executors.newSingleThreadScheduledExecutor{task->
        Thread(task,"r610a-resources").apply{isDaemon=true}
    }
    private val groups=linkedMapOf<String,MutableMap<String,R610Range>>()
    private var arm:String?=null
    private var closed=false
    @Volatile private var ambient:Double?=null
    override fun onSensorChanged(event:SensorEvent){
        if(event.sensor.type==Sensor.TYPE_AMBIENT_TEMPERATURE)
            ambient=event.values.firstOrNull()?.toDouble()?.takeIf{it.isFinite()}
    }
    override fun onAccuracyChanged(sensor:Sensor,accuracy:Int){}
    fun start(){
        runCatching{
            sensors?.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE)?.let{sensor->
                sensors?.registerListener(this,sensor,SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
        sample()
        poll.scheduleWithFixedDelay({sample()},5L,5L,TimeUnit.SECONDS)
    }
    @Synchronized fun begin(name:String){
        arm=name
        sample()
    }
    @Synchronized fun end(){
        sample()
        arm=null
    }
    @Synchronized private fun sample(){
        if(closed)return
        val battery=runCatching{
            app.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Int.MIN_VALUE)
                ?.takeIf{it!=Int.MIN_VALUE}?.div(10.0)
        }.getOrNull()
        val info=runCatching{
            memory?.let{am->ActivityManager.MemoryInfo().also{am.getMemoryInfo(it)}}
        }.getOrNull()
        val mib=1048576.0
        val gib=1073741824.0
        val runtime=Runtime.getRuntime()
        val values=mapOf(
            "BATTERY_C" to battery,
            "AMBIENT_C" to ambient,
            "THERMAL_STATUS" to runCatching{
                if(Build.VERSION.SDK_INT>=29)power?.currentThermalStatus?.takeIf{it in 0..6}?.toDouble() else null
            }.getOrNull(),
            "RAM_TOTAL_MIB" to info?.totalMem?.takeIf{it>0}?.div(mib),
            "RAM_AVAILABLE_MIB" to info?.availMem?.takeIf{it>=0}?.div(mib),
            "APP_PSS_MIB" to runCatching{Debug.getPss().takeIf{it>0}?.div(1024.0)}.getOrNull(),
            "APP_HEAP_USED_MIB" to (runtime.totalMemory()-runtime.freeMemory())/mib,
            "VOLUME_TOTAL_GIB" to runCatching{volume.totalSpace.takeIf{it>0}?.div(gib)}.getOrNull(),
            "VOLUME_FREE_GIB" to runCatching{volume.usableSpace.takeIf{it>=0}?.div(gib)}.getOrNull()
        )
        for(scope in listOfNotNull("TOTAL",arm)){
            val stats=groups.getOrPut(scope){linkedMapOf()}
            for((key,v) in values)stats.getOrPut(key){R610Range()}.add(v)
        }
    }
    fun finish(log:(String)->Unit){
        poll.shutdownNow()
        try{
            synchronized(this){
                sample()
                closed=true
            }
        }finally{runCatching{sensors?.unregisterListener(this)}}
        log("R610A_RESOURCES INTERVAL_S=5 PLUS_BOUNDARIES TEMPERATURE=BATTERY_AND_OPTIONAL_AMBIENT THERMAL_STATUS=ANDROID_LEVEL PSS=APP_PROCESS RAM=DEVICE STORAGE=PRIVATE_VOLUME_DEVICE_WIDE")
        for((scope,stats) in groups)for((key,range) in stats)
            log("R610A_RESOURCE SCOPE=$scope "+range.row(key,key=="VOLUME_FREE_GIB" || key=="RAM_AVAILABLE_MIB"))
    }
}
