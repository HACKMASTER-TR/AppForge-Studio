package com.appforge.studio

import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import com.appforge.studio.build.R549CrashJournal

/** Explicit offline diagnostic only. No network, boot restart or activation authority. */
class R540OfflineService:Service() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    private var owner:String?=null
    private var monitor:Job?=null
    private var wake:PowerManager.WakeLock?=null
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        val token=intent?.getStringExtra("token")
        if(token==null || !ModuleInstallOperations.ownsOffline(token)){
            if(owner==null)stopSelf(startId)
            return START_NOT_STICKY
        }
        owner=token
        R549CrashJournal.serviceBestEffort(applicationContext,token,"START_COMMAND")
        val manager=getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Çevrimdışı kabul",NotificationManager.IMPORTANCE_LOW))
        fun notification():android.app.Notification {
            val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val done=ModuleInstallOperations.r540OfflineProgress.value?:0
            return NotificationCompat.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("AppForge • çevrimdışı kabul")
                .setContentText(ModuleInstallOperations.r540Result.value.take(160).ifBlank{"Aday doğrulanıyor"})
                .setProgress(10,done,false).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).build()
        }
        try {
            ServiceCompat.startForeground(this,ID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            R549CrashJournal.serviceBestEffort(applicationContext,token,"FOREGROUND_STARTED")
            wake?.let{if(it.isHeld)it.release()}
            wake=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"AppForge:R540Offline").apply{
                setReferenceCounted(false);acquire(6*60*60*1000L)
            }
            ModuleInstallOperations.offlineServiceReady(token)
        }catch(e:RuntimeException){
            R549CrashJournal.serviceBestEffort(applicationContext,token,"START_FAILED_"+e.javaClass.simpleName)
            ModuleInstallOperations.offlineServiceStopped(token,"OFFLINE_SERVICE_START_FAILED")
            stopSelf(startId);return START_NOT_STICKY
        }
        monitor?.cancel()
        monitor=scope.launch {
            var nextHeartbeat=0L
            while(ModuleInstallOperations.ownsOffline(token)){
                runCatching{manager.notify(ID,notification())}
                val now=SystemClock.elapsedRealtime()
                if(now>=nextHeartbeat){
                    nextHeartbeat=now+15_000L
                    val held=wake?.isHeld==true
                    withContext(Dispatchers.IO){
                        runCatching{
                            val process=ActivityManager.RunningAppProcessInfo()
                            ActivityManager.getMyMemoryState(process)
                            val power=getSystemService(PowerManager::class.java)
                            R549CrashJournal.heartbeat(applicationContext,token,process.importance,held,
                                power.isInteractive,power.isPowerSaveMode,power.isIgnoringBatteryOptimizations(packageName),
                                manager.areNotificationsEnabled())
                        }
                    }
                }
                delay(1000)
            }
            if(owner==token){
                owner=null
                wake?.let{if(it.isHeld)it.release()};wake=null
                stopForeground(STOP_FOREGROUND_REMOVE);stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }
    override fun onTaskRemoved(rootIntent:Intent?){
        owner?.let{R549CrashJournal.taskRemovedBestEffort(applicationContext,it)}
        super.onTaskRemoved(rootIntent)
    }
    override fun onDestroy(){
        owner?.let{
            R549CrashJournal.serviceBestEffort(applicationContext,it,"DESTROYED")
            ModuleInstallOperations.offlineServiceStopped(it,"OFFLINE_SERVICE_DESTROYED")
        }
        wake?.let{if(it.isHeld)it.release()};wake=null
        scope.cancel();super.onDestroy()
    }
    companion object {
        private const val CHANNEL="appforge-r540-offline"
        private const val ID=7315
        internal fun start(context:Context,token:String){
            ContextCompat.startForegroundService(context,Intent(context,R540OfflineService::class.java).putExtra("token",token))
        }
    }
}
