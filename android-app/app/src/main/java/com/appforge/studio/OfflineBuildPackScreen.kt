@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.appforge.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.appforge.studio.build.*
import com.appforge.studio.model.ProjectDraft
import kotlinx.coroutines.*

/** App-scoped operation state survives navigation/rotation; process death is never reported READY. */
internal object ModuleInstallOperations {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    val activeProgress=kotlinx.coroutines.flow.MutableStateFlow<ModuleProgress?>(null)
    val installTarget=kotlinx.coroutines.flow.MutableStateFlow<OfflineModuleId?>(null)
    val completedInstall=kotlinx.coroutines.flow.MutableStateFlow<OfflineModuleId?>(null)
    val diagnosticOperation=kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val startedAt=kotlinx.coroutines.flow.MutableStateFlow(0L)
    val updates=kotlinx.coroutines.flow.MutableStateFlow<Map<OfflineModuleId,ModuleProgress>>(emptyMap())
    val busy=kotlinx.coroutines.flow.MutableStateFlow(false)
    val stopPending=kotlinx.coroutines.flow.MutableStateFlow(false)
    val r540Prefetch=kotlinx.coroutines.flow.MutableStateFlow(false)
    val r540Bytes=kotlinx.coroutines.flow.MutableStateFlow(0L)
    val r540OfflineProgress=kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
    val r540Result=kotlinx.coroutines.flow.MutableStateFlow("")
    val r540Evidence=kotlinx.coroutines.flow.MutableStateFlow("")
    internal data class ClipboardReport(val id:Long,val report:String)
    private val clipboardSequence=java.util.concurrent.atomic.AtomicLong()
    val r540PendingClipboard=kotlinx.coroutines.flow.MutableStateFlow<ClipboardReport?>(null)
    @Volatile private var r540Timing:R540OperationTiming?=null
    private fun publishR540Report(rawReport:String){
        val report=r540Timing?.decorate(rawReport) ?: rawReport
        require(report.isNotBlank())
        r540Evidence.value=report
        r540PendingClipboard.value=ClipboardReport(clipboardSequence.incrementAndGet(),report)
        R550Diagnostics.operationReport(rawReport)
    }
    private var recoveredCrashShown=false
    @Synchronized internal fun queueCrashDiagnostic(report:String,automatic:Boolean){
        if(busy.value || (automatic && recoveredCrashShown))return
        if(automatic && r540PendingClipboard.value!=null)return
        recoveredCrashShown=true
        // A diagnostic has its own clipboard delivery; never replace an operation report.
        if(r540Evidence.value.isBlank())r540Evidence.value=report
        r540PendingClipboard.value=ClipboardReport(clipboardSequence.incrementAndGet(),report)
    }
    internal fun acknowledgeR540Clipboard(item:ClipboardReport){
        r540PendingClipboard.compareAndSet(item,null)
    }
    private fun r540Failure(context:android.content.Context,stage:String,event:ModuleProgress?,error:Exception,selectedStageId:String?=null) {
        R550Diagnostics.failure(error,event?.moduleId)
        val report=R540FailureDiagnostic.report(stage,event?.moduleId?.name,event?.phase?.name,error)
        val selected=selectedStageId?.takeIf{it.matches(Regex("stage-[0-9a-f-]{36}"))}
        publishR540Report(report+(if(selected!=null)"R540_SELECTED_STAGE="+selected+"\n" else ""))
        r540Result.value="R540 başarısız • "+stage+" • "+error.javaClass.simpleName
        // Explicit debug module-center operation only. Never put candidate errors in active journal.
        android.util.Log.e("AppForgeR540",r540Evidence.value)

    }
    @Volatile private var offlineToken:String?=null
    @Volatile private var offlineStopReason="UNREPORTED"
    @Volatile private var offlineForegroundToken:String?=null
    internal fun offlineServiceReady(token:String){if(ownsOffline(token))offlineForegroundToken=token}
    internal fun ownsOffline(token:String):Boolean = offlineToken==token && busy.value
    @Synchronized internal fun offlineServiceStopped(token:String,reason:String){
        if(!ownsOffline(token))return
        offlineStopReason=reason
        job?.cancel()
    }
    private var job:Job?=null
    private val elapsedTracker=ModuleElapsedTracker()
    private var journal:ModuleOperationJournal?=null
    @Synchronized fun restore(context:android.content.Context) {
        if(journal!=null)return
        DownloadNetwork.configure(context)
        DownloadNetwork.prepareJournal()
        journal=ModuleOperationJournal(RecoveryPathAnchor.androidPlatformPath(java.io.File(context.noBackupFilesDir,"offline-module-v3/operation.json")))
        updates.value=journal!!.restoreStrict()
        DownloadCoordinator.reconcileModules(updates.value)
    }
    val journalError=kotlinx.coroutines.flow.MutableStateFlow("")
    fun history():List<String> = journal?.history().orEmpty()
    private fun persist(){try{journal?.save(updates.value);journalError.value=""}catch(e:Exception){journalError.value="İşlem günlüğü yazılamadı; güvenli devam garantisi yok. Depolamayı kontrol edin.";throw e}}
    @Volatile private var lastEventAt=0L
    @Synchronized private fun publish(event:ModuleProgress) {
        val now=android.os.SystemClock.elapsedRealtime()
        lastEventAt=now
        val timed=elapsedTracker.observe(event,now)
        val previous=updates.value[timed.moduleId]
        if(previous?.operationId!=timed.operationId || previous?.phase!=timed.phase)
            R550Diagnostics.module(timed)
        activeProgress.value=timed;updates.value=updates.value+(timed.moduleId to timed);persist()
    }
    private fun saveTotalElapsed(context:android.content.Context, module:OfflineModuleId) {
        val started=startedAt.value
        if(started<=0L)return
        val total=(android.os.SystemClock.elapsedRealtime()-started).coerceAtLeast(0L)
        context.getSharedPreferences("appforge-module-duration-v551",android.content.Context.MODE_PRIVATE)
            .edit().putLong(module.name,total).apply()
    }
    @Volatile private var pauseRequested=false
    private var downloadControl=DownloadControl()
    @Synchronized fun start(context:android.content.Context, selected:OfflineModuleId, consent:Boolean) {
        if(busy.value)return
        try{restore(context)}catch(e:Exception){journalError.value="İndirme kaydı reddedildi; kurulum başlamadı: ${e.message}";DownloadNetwork.restorePreference();return}
        installTarget.value=selected
        completedInstall.value=null
        diagnosticOperation.value=null
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        busy.value=true;pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        try {ModuleDownloadService.start(context.applicationContext)}catch(e:RuntimeException) {
            busy.value=false;DownloadNetwork.restorePreference()
            updates.value=updates.value+(selected to ModuleProgress(selected,"start-denied",ModulePhase.ERROR,detail="Android arka plan hizmetini başlatmadı; uygulama önplandayken yeniden deneyin."))
            runCatching{persist()};return
        }
        val operationNetworkContext=DownloadNetwork.takeOperationConsent()
        job=scope.launch(operationNetworkContext) {
            val stalledWatch=launch {
                while(isActive) {
                    delay(1000)
                    synchronized(this@ModuleInstallOperations) {
                        activeProgress.value?.let { event ->
                            val expired=DownloadCoordinator.withoutStaleRates(event,android.os.SystemClock.elapsedRealtime()-lastEventAt)
                            if(expired!=event)publish(expired)
                        }
                    }
                }
            }
            try {
                var retries=0
                var cleanRetries=0
                while(true) {
                    val last=java.util.concurrent.atomic.AtomicReference<ModuleProgress?>(null)
                    try {
                        OfflineBuildPackManager.installModules(context.applicationContext,setOf(selected),consent,downloadControl){event->
                            last.set(event);diagnosticOperation.value=event.operationId;publish(event)
                        }
                        publish(ModuleProgress(selected,last.get()?.operationId?:"final-integrity",ModulePhase.VERIFYING,
                            detail="Etkin modül son kez kontrol ediliyor."))
                        check(OfflineBuildPackManager.moduleReady(context.applicationContext,selected) &&
                            !OfflineBuildPackManager.hasPendingLifecycle(context.applicationContext,selected)) {
                            "Otomatik son bütünlük kontrolü başarısız; modül hazır değil."
                        }
                        publish(ModuleProgress(selected,last.get()?.operationId?:"final-integrity",ModulePhase.READY,
                            detail="Doğrulanmış kurulum • paketler ve etkin modül bütünlüğü kontrol edildi."))
                        completedInstall.value=selected
                        break
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception) {
                        val event=last.get()
                        if(event?.phase!=ModulePhase.WAITING_CONNECTION) {
                            val reason=e.message.orEmpty()
                            val securityOrCapacity=listOf("STORAGE_BUDGET","ED25519","SHA-256","SIGNATURE",
                                "CERTIFICATE","LICENSE","LISANS","PERMISSION","INTEGRITY").any {
                                reason.contains(it,ignoreCase=true)
                            }
                            if(securityOrCapacity || cleanRetries>=2)throw e
                            cleanRetries++
                            publish(ModuleProgress(selected,event?.operationId?:"clean-retry",
                                ModulePhase.PREPARING,detail="Kurulum tamamlanmadı; geçici ortam temizlenerek " +
                                    "önbellekteki doğrulanmış paketlerle yeniden başlatılıyor ($cleanRetries/2)."))
                            delay(1200L*cleanRetries)
                            continue
                        }
                        if(retries>=5)throw e
                        retries++
                        val started=android.os.SystemClock.elapsedRealtime()
                        while(!OfflineBuildPackManager.hasValidatedInternet(context.applicationContext)) {
                            downloadControl.checkpoint()
                            currentCoroutineContext().ensureActive()
                            require(android.os.SystemClock.elapsedRealtime()-started<24L*60*1000){"Bağlantı bekleme süresi doldu; kısmi arşiv korunur. Devam et ile tekrar deneyin."}
                            val waiting=event.copy(phase=ModulePhase.WAITING_CONNECTION,bytesTotal=null,estimatedRemainingMs=null,speedBytesPerSecond=null,averageSpeedBytesPerSecond=null,detail="Bağlantı bekleniyor; onaylı işlem bağlantı gelince güvenle yeniden denenecek. Bekleme: ${(android.os.SystemClock.elapsedRealtime()-started)/1000} sn")
                            publish(waiting)
                            delay(1000)
                        }
                        val retry=event.copy(phase=ModulePhase.RECONNECTING,detail="Bağlantı geldi; kaynak kimliği, kısmi dosya ve hash yeniden doğrulanıyor. Deneme $retries/5")
                        publish(retry)
                        delay((1000L shl (retries-1)).coerceAtMost(30000L))
                    }
                }
            } catch(e:CancellationException) {
                val previous=activeProgress.value?.takeIf{it.moduleId==selected}
                publish(ModuleProgress(selected,previous?.operationId?:"canceled",if(e is DownloadNetwork.PolicyBlocked)ModulePhase.WAITING_CONNECTION else if(pauseRequested)ModulePhase.PAUSED else ModulePhase.CANCELED,errorCode=if(e is DownloadNetwork.PolicyBlocked)"NETWORK_POLICY" else null,detail=if(e is DownloadNetwork.PolicyBlocked)"Ağ politikası/onay bekleniyor; kısmi dosya korunur. Devam et ile tekrar doğrulayın." else if(pauseRequested)"Duraklatıldı; doğrulanmamış kısmi dosya devam için korunur." else "İptal edildi; çalışan modüller korunur."))
            } catch(e:Exception) {
                // Preserve the manager's connection-wait/error state for this operation.
                if(activeProgress.value?.takeIf { it.moduleId==selected }?.phase !in setOf(ModulePhase.WAITING_CONNECTION,ModulePhase.ERROR))
                publish(ModuleProgress(selected,activeProgress.value?.takeIf{it.moduleId==selected}?.operationId?:"failed",ModulePhase.ERROR,errorCode=e.javaClass.simpleName,detail=e.message?:"Kurulum başarısız."))
            } finally {stalledWatch.cancel();saveTotalElapsed(context,selected);try{runCatching{persist()}}finally{activeProgress.value=null;busy.value=false;DownloadNetwork.restorePreference()}}
        }
    }
    /** Explicit test channel: do not change existing one-tap legacy installs. */
    @Synchronized fun startIsolated(context:android.content.Context, selected:OfflineModuleId,
                                    consent:Boolean) {
        if (busy.value) return
        if (!com.appforge.studio.BuildConfig.DEBUG) return
        try { restore(context) } catch(e:Exception) {
            journalError.value="İzole işlem günlüğü doğrulanamadı: ${e.message}";return
        }
        installTarget.value=selected
        completedInstall.value=null
        diagnosticOperation.value=null
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        busy.value=true;pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        try { ModuleDownloadService.start(context.applicationContext) }
        catch(e:RuntimeException) {
            busy.value=false
            journalError.value="İzole kurulum hizmeti açılamadı: ${e.message}"
            DownloadNetwork.restorePreference();return
        }
        val networkContext=DownloadNetwork.takeOperationConsent()
        job=scope.launch(networkContext) {
            val operation="isolated-${java.util.UUID.randomUUID()}"
            try {
                IsolatedModuleInstallerV3.installSelected(context.applicationContext,
                    selected,consent,downloadControl) { event ->
                        diagnosticOperation.value=event.operationId
                        publish(event)
                    }
                check(IsolatedModuleInstallerV3.ready(context.applicationContext,selected) &&
                    (selected!=OfflineModuleId.RUST_ANDROID_NDK || (R460RustAndroidTarget.available(context.applicationContext) &&
                        R508Pyo3Seed.ready(context.applicationContext)))) {
                    "İzole kurulum tüm fiziksel kontrolleri geçmeden hazır olamaz."
                }
                publish(ModuleProgress(selected,operation,ModulePhase.READY,
                    detail="Bağımsız Ubuntu + APT/dpkg + cihaz fonksiyon testleri PASS."))
                completedInstall.value=selected
            } catch(e:CancellationException) {
                publish(ModuleProgress(selected,operation,ModulePhase.CANCELED,
                    detail="İzole işlem iptal edildi; eski modüller ve kullanıcı dosyaları korunur."))
            } catch(e:Exception) {
                val interrupted=generateSequence(e as Throwable?) { it.cause }.any {
                    it is java.net.SocketException || it is java.net.SocketTimeoutException ||
                        it is java.io.EOFException
                }
                publish(ModuleProgress(selected,operation,
                    if(interrupted)ModulePhase.WAITING_CONNECTION else ModulePhase.ERROR,
                    errorCode=e.javaClass.simpleName,
                    detail=if(interrupted)
                        "Bağlantı koptu; R2 kısmi baytları korunur, READY verilmedi. " +
                            "Ağ bağlantısını doğrulayın; yalnız güvenli kalan indirme devam ettirilebilir."
                    else (e.message?:"İzole kurulum başarısız")+
                        " • Eski doğrulanmış modüller değiştirilmedi."))
            } finally {
                saveTotalElapsed(context,selected)
                activeProgress.value=null;busy.value=false;stopPending.value=false
                DownloadNetwork.restorePreference()
            }
        }
    }

    /** Explicit diagnostic only. Candidate events never enter active module receipts/journal. */
    @Synchronized fun startR540Prefetch(context:android.content.Context,resumeStageId:String?,sdkConsent:Boolean,freshStageSnapshot:List<String>?=null,retryInterruptedExpo:Boolean=false,storageMigration:Boolean=false) {
        if(busy.value || !BuildConfig.DEBUG || !sdkConsent || !android.os.Build.SUPPORTED_ABIS.contains("arm64-v8a")) {
            DownloadNetwork.restorePreference();return
        }
        val timing=R540OperationTiming("PREPARATION",android.os.SystemClock::elapsedRealtime)
            .trackResources(android.os.SystemClock::uptimeMillis,android.os.Process::getElapsedCpuTime)
        r540Timing=timing
        timing.step("RESTORE_JOURNAL")
        try {restore(context)}catch(e:Exception){journalError.value="R540: indirme günlüğü doğrulanamadı.";r540Failure(context,"RESTORE_JOURNAL",null,e);DownloadNetwork.restorePreference();return}
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        busy.value=true;r540Prefetch.value=true;r540Bytes.value=0;r540Result.value=""
        r540OfflineProgress.value=null;r540Evidence.value="";r540PendingClipboard.value=null;activeProgress.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        timing.step("DOWNLOAD_SERVICE")
        try {ModuleDownloadService.start(context.applicationContext)}catch(e:RuntimeException){
            busy.value=false;r540Prefetch.value=false
            r540Result.value="Android indirme hizmetini başlatamadı."
            publishR540Report("R540_PREPARATION=FAIL\nSTAGE=DOWNLOAD_SERVICE\nERROR="+e.javaClass.simpleName+"\nPRODUCTION_ACTIVATION=NO")
            DownloadNetwork.restorePreference();return
        }
        val networkContext=DownloadNetwork.takeOperationConsent()
        job=scope.launch(networkContext) {
            var stage="STAGE_CHOICE"
            timing.step(stage)
            fun advance(next:String){timing.step(next);stage=next;r540Result.value="Aday hazırlığı • "+next}
            try {
                val app=context.applicationContext
                // Recheck the explicit choice before any archive acquisition.
                val existing=R540MigrationStage.existingStageIds(app)
                require(if(freshStageSnapshot!=null)resumeStageId==null && existing.isNotEmpty() && existing==freshStageSnapshot
                    else if(resumeStageId==null)existing.isEmpty() else resumeStageId in existing){"R540_STAGE_CHOICE_CHANGED"}
                if(resumeStageId==null){
                    if(storageMigration)R557StorageMigration.requireExtraSlot(app,existing)
                    else R540MigrationStage.requireFreshStageBudget(app,existing)
                }
                advance("R2_DELTA")
                val count=R540ArchivePrefetch.fetch(app,true,downloadControl,onStep={advance(it)}){done,_->r540Bytes.value=done}
                require(count==10)
                advance("UNIFIED_PREPARATION")
                val candidate=R540MigrationStage.prepareAll(app,true,sdkConsent,downloadControl,resumeStageId,freshStageSnapshot=freshStageSnapshot,onStep={advance(it)},retryInterruptedExpo=retryInterruptedExpo,storageMigration=storageMigration){event->
                    // Never publish candidate READY to the active module journal.
                    activeProgress.value=if(event.phase==ModulePhase.READY)event.copy(phase=ModulePhase.VERIFYING) else event
                }
                r540Result.value="Aday hazır: "+candidate.checkedHome(app).name+" • Ağları kapatıp çevrimdışı kabulü başlatın. Etkinleştirme yok."
                val storageReport=com.appforge.studio.build.R593StorageReceipt.read(candidate.checkedHome(app))?.let{
                    com.appforge.studio.build.R593StorageReceipt.report(it,com.appforge.studio.build.R553StorageOptimization.appSize(app)?.total)
                }.orEmpty()
                publishR540Report("R540_PREPARATION=PASS\nR540_STAGE="+candidate.checkedHome(app).name+"\nR540_DELTA_ARCHIVES="+count+"/10\nR540_BUILD_MATRIX=NOT_RUN\nPRODUCTION_ACTIVATION=NO\n"+storageReport)
            } catch(e:CancellationException) {
                r540Result.value="İşlem durduruldu; doğrulanmış arşivler korundu."
                publishR540Report("R540_PREPARATION=CANCELED\nSTAGE="+stage+"\nPRODUCTION_ACTIVATION=NO")
            } catch(e:Exception) {
                r540Failure(context,stage,activeProgress.value,e,selectedStageId=resumeStageId)
            } finally {
                activeProgress.value=null;r540Prefetch.value=false;busy.value=false;stopPending.value=false
                DownloadNetwork.restorePreference()
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR540Offline(context:android.content.Context,stageId:String,retainArtifacts:Boolean=false,integrationOnly:Boolean=false,pythonOnly:Boolean=false,expoOnly:Boolean=false,donorProbe:Boolean=false,normalPython:Boolean=false,historicalRequalification:Boolean=false,packedTrial:Boolean=false) {
        if(busy.value || !BuildConfig.DEBUG || !android.os.Build.SUPPORTED_ABIS.contains("arm64-v8a"))return
        val app=context.applicationContext
        require(listOf(integrationOnly,pythonOnly,expoOnly,donorProbe,historicalRequalification,packedTrial).count{it}<=1)
        require(!historicalRequalification || (stageId in setOf(R564StorageAudit.STAGE,R603StorageRetirement.KEEP) && retainArtifacts))
        require(!packedTrial || (stageId==R603StorageRetirement.KEEP && retainArtifacts))
        require(!donorProbe || !retainArtifacts)
        require(!normalPython || pythonOnly)
        val timing=R540OperationTiming(if(integrationOnly)"TARGETED_INTEGRATION" else if(pythonOnly)"TARGETED_PYTHON" else if(expoOnly)"TARGETED_EXPO" else if(donorProbe)"DONOR_PROBE" else if(packedTrial)"R604_PACKED_TRIAL" else if(historicalRequalification)"R567_REQUALIFICATION" else "OFFLINE_MATRIX",android.os.SystemClock::elapsedRealtime)
            .trackResources(android.os.SystemClock::uptimeMillis,android.os.Process::getElapsedCpuTime)
        r540Timing=timing
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        timing.step("OFFLINE_SERVICE")
        val token=java.util.UUID.randomUUID().toString()
        val diagnosticMode=if(donorProbe)"DONOR_PROBE" else if(integrationOnly)"TARGETED_INTEGRATION" else if(pythonOnly)"TARGETED_PYTHON" else if(expoOnly)"TARGETED_EXPO" else if(packedTrial)"R604_PACKED_TRIAL" else if(historicalRequalification)"R567_REQUALIFICATION" else "OFFLINE_MATRIX"
        try{R549CrashJournal.begin(app,token,stageId,diagnosticMode)}
        catch(e:Exception){r540Failure(app,"CRASH_JOURNAL_START",null,e,stageId);return}
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=0
        r540Result.value="";r540Evidence.value="";r540PendingClipboard.value=null;pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        offlineForegroundToken=null
        offlineToken=token
        offlineStopReason="UNREPORTED"
        val partial=linkedMapOf<String,String>()
        var current="INPUT_VERIFY"
        try {R540OfflineService.start(app,token)} catch(e:RuntimeException){
            offlineToken=null;busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null
            R549CrashJournal.terminalBestEffort(app,token,"FAIL",e)
            r540Failure(app,"OFFLINE_SERVICE",null,e,stageId);return
        }
        job=scope.launch(start=CoroutineStart.ATOMIC) {
            try {
                current="FOREGROUND_READY"
                R549CrashJournal.step(app,token,current)
                check(withTimeoutOrNull(15_000L){
                    while(offlineForegroundToken!=token){check(ownsOffline(token));delay(50L)}
                    true
                }==true){"R561_FOREGROUND_READY_TIMEOUT"}
                current="INPUT_VERIFY"
                R549CrashJournal.step(app,token,current)
                val stage=R540MigrationStage.reopen(app,stageId)
                val report=if(integrationOnly)R539DeviceEvidence.runIntegrationOnly(app,stage,onStage={name->
                    current=name;timing.step(name);R549CrashJournal.step(app,token,name)
                    r540Result.value="Hedefli entegrasyon • "+name
                },onResult={id,row->partial[id.name]=row},checkpoint={downloadControl.checkpoint()}){done,_->r540OfflineProgress.value=done}
                else if(pythonOnly)R539DeviceEvidence.runPythonOnly(app,stage,normalPython=normalPython,onStage={name->
                    current=name;timing.step(name);R549CrashJournal.step(app,token,name)
                    r540Result.value="Hedefli Python • "+name
                },onResult={id,row->partial[id.name]=row},checkpoint={downloadControl.checkpoint()}){done,_->r540OfflineProgress.value=done}
                else if(expoOnly)R539DeviceEvidence.runExpoOnly(app,stage,onStage={name->
                    current=name;timing.step(name);R549CrashJournal.step(app,token,name)
                    r540Result.value="Hedefli Expo • "+name
                },onResult={id,row->partial[id.name]=row},checkpoint={downloadControl.checkpoint()}){done,_->r540OfflineProgress.value=done}
                else if(donorProbe)R539DeviceEvidence.runDonorProbe(app,stage,onStage={name->
                    current=name;timing.step(name);R549CrashJournal.step(app,token,name)
                    r540Result.value="Eski motor uyumluluk testi • "+name
                },onResult={id,row->partial[id.name]=row},checkpoint={downloadControl.checkpoint()}){done,_->r540OfflineProgress.value=done}
                else if(packedTrial)R539DeviceEvidence.runPackedCandidate(app,stage,
                    progress={done,_->r540OfflineProgress.value=done},onStage={name->
                        current=name;timing.step(name);R549CrashJournal.step(app,token,name)
                        r540Result.value="Sıkıştırılmış motor denemesi • "+name+" • "+partial.size+"/10"
                    },onResult={id,row->partial[id.name]=row},checkpoint={downloadControl.checkpoint()})
                else if(historicalRequalification)R539DeviceEvidence.runHistoricalCandidate(app,stage,
                    progress={done,_->r540OfflineProgress.value=done},onStage={name->
                        current=name;timing.step(name);R549CrashJournal.step(app,token,name)
                        r540Result.value="Yeni APK bağımsız kabul • "+name+" • "+partial.size+"/10"
                    },onResult={id,row->partial[id.name]=row},checkpoint={downloadControl.checkpoint()})
                else stage.verifyOffline(app,onStage={name->
                    current=name
                    timing.step(name)
                    R549CrashJournal.step(app,token,name)
                    r540Result.value="Çevrimdışı kabul • "+name+" • "+partial.size+"/10"
                },onResult={id,row->partial[id.name]=row},checkpoint={downloadControl.checkpoint()},retainArtifacts=retainArtifacts){done,_->
                    r540OfflineProgress.value=done
                }
                publishR540Report(report)
                val passed=report.lineSequence().count{it.matches(Regex("[A-Z_]+ PROJECT=PASS .+"))}
                val matrix=report.lineSequence().any{it=="R540_BUILD_MATRIX=PASS"}
                val integration=report.lineSequence().any{it=="R541_INTEGRATION_BUILD=PASS"}
                r540Result.value=(if(integrationOnly)"Hedefli Node/JNI: "+(if(integration)"PASS" else "FAIL")+" • Tam matris yeniden çalışmadı" else
                    if(pythonOnly)"Hedefli Python: "+(if(report.lineSequence().any{it=="R541_PYTHON_BUILD=PASS"})"PASS" else "FAIL")+" • Tam matris yeniden çalışmadı" else
                    if(expoOnly)"Hedefli Expo: "+(if(report.lineSequence().any{it=="R547_EXPO_BUILD=PASS"})"PASS" else "FAIL")+" • Tam matris yeniden çalışmadı" else
                    if(donorProbe)"Eski motor uyumluluk testi: "+(if(report.lineSequence().any{it=="R549_DONOR_PROBE=PASS"})"PASS" else "FAIL")+" • "+passed+" motor" else
                    "Çevrimdışı çıktı matrisi: "+passed+"/10 • "+(if(matrix)"PASS" else "FAIL")+" • Entegrasyon: "+(if(integration)"PASS" else "FAIL"))+
                    " • Hedef cihazda çıktı çalıştırma yapılmadı; etkinleştirme yok."
                R549CrashJournal.terminal(app,token,if(donorProbe){
                    if(report.lineSequence().any{it=="R549_DONOR_PROBE=PASS"})"PASS" else "FAIL"
                }else if(integrationOnly){if(integration)"PASS" else "FAIL"}
                else if(pythonOnly){if(report.lineSequence().any{it=="R541_PYTHON_BUILD=PASS"})"PASS" else "FAIL"}
                else if(expoOnly){if(report.lineSequence().any{it=="R547_EXPO_BUILD=PASS"})"PASS" else "FAIL"}
                else if(matrix && integration)"PASS" else "FAIL")
            } catch(e:CancellationException) {
                R549CrashJournal.terminalBestEffort(app,token,"CANCELED",e)
                r540Result.value="Çevrimdışı kabul durduruldu; aday korundu."
                val reason=when(downloadControl.request){
                    DownloadControl.Request.CANCEL->"USER_CANCEL"
                    DownloadControl.Request.PAUSE->"USER_PAUSE"
                    else->if(offlineStopReason!="UNREPORTED")offlineStopReason
                        else if(e is TimeoutCancellationException)"COROUTINE_TIMEOUT" else "UNCLASSIFIED_CANCELLATION"
                }
                publishR540Report(buildString{
                    appendLine("R540_BUILD_MATRIX=CANCELED")
                    appendLine("R540_STAGE="+stageId)
                    appendLine("R540_CANCEL_REASON="+reason)
                    appendLine("R540_LAST_STEP="+current)
                    appendLine("R540_PARTIAL_RESULTS="+partial.size+"/10")
                    partial.values.forEach{appendLine(it)}
                    appendLine("PRODUCTION_ACTIVATION=NO")
                })
            } catch(e:Exception) {
                R549CrashJournal.terminalBestEffort(app,token,"FAIL",e)
                r540Failure(context,current,activeProgress.value,e,stageId)
            } catch(e:Error){
                // Preserve fatal semantics, but attempt a bounded local record.
                R549CrashJournal.terminalBestEffort(app,token,"FATAL",e)
                throw e
            } finally {
                offlineForegroundToken=null
                busy.value=false;offlineToken=null
                activeProgress.value=null;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    /** Explicit diagnostic pointer exercise only; no production dispatch changes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR549SelectionRehearsal(context:android.content.Context,stageId:String){
        if(busy.value || !BuildConfig.DEBUG)return
        val app=context.applicationContext
        val timing=R540OperationTiming("SELECTION_REHEARSAL",android.os.SystemClock::elapsedRealtime)
        r540Timing=timing
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=null
        r540Result.value="Atomik geçiş provası";r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        job=scope.launch(start=CoroutineStart.ATOMIC){
            try{
                val coroutine=currentCoroutineContext()
                val report=R549SelectionRehearsal.run(app,stageId,true,
                    check={coroutine.ensureActive();downloadControl.checkpoint()},
                    onStep={timing.step(it);r540Result.value="Atomik geçiş provası • "+it})
                publishR540Report(report)
                r540Result.value="Atomik geçiş ve geri alma provası: PASS • Üretim değişmedi"
            }catch(e:CancellationException){
                publishR540Report("R549_SELECTION_REHEARSAL=CANCELED\nPRODUCTION_ACTIVATION=NO")
                r540Result.value="Geçiş provası durduruldu"
            }catch(e:Exception){
                r540Failure(app,"SELECTION_REHEARSAL",null,e,stageId)
            }finally{
                busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    /** Cheap compatibility planning only, no installation or execution. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR553FrozenEngineReview(context:android.content.Context,stageId:String){
        if(busy.value || !BuildConfig.DEBUG)return
        val app=context.applicationContext
        r540Timing=R540OperationTiming("FROZEN_ENGINE_REVIEW",android.os.SystemClock::elapsedRealtime)
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=null
        r540Result.value="Motor giriş kimlikleri karşılaştırılıyor";r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        job=scope.launch(start=CoroutineStart.ATOMIC){
            try{
                val coroutine=currentCoroutineContext()
                val report=R553FrozenEngineReview.run(app,stageId){coroutine.ensureActive();downloadControl.checkpoint()}
                publishR540Report(report)
                r540Result.value="Motor giriş karşılaştırması tamamlandı • Kurulum yapılmadı"
            }catch(e:CancellationException){
                publishR540Report("R553_FROZEN_ENGINE_REVIEW=CANCELED\nR553_REINSTALL=NOT_RUN\nPRODUCTION_ACTIVATION=NO")
                r540Result.value="Motor giriş karşılaştırması durduruldu"
            }catch(e:Exception){
                r540Failure(app,"FROZEN_ENGINE_REVIEW",null,e,stageId)
            }finally{
                busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    val r549GcPreview=kotlinx.coroutines.flow.MutableStateFlow<R549CandidateObjectGc.Preview?>(null)
    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR553VerityProbe(context:android.content.Context){
        if(busy.value || !BuildConfig.DEBUG)return
        val app=context.applicationContext
        r540Timing=R540OperationTiming("VERITY_PROBE",android.os.SystemClock::elapsedRealtime)
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=null
        r540Result.value="Çekirdek dosya koruması deneniyor";r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        job=scope.launch(start=CoroutineStart.ATOMIC){
            try{
                val coroutine=currentCoroutineContext()
                publishR540Report(R553VerityProbe.run(app){coroutine.ensureActive();downloadControl.checkpoint()})
                r540Result.value="Dosya koruma denemesi tamamlandı • Sonuç raporda"
            }catch(e:CancellationException){
                publishR540Report("R553_VERITY_PROBE=CANCELED\nPRODUCTION_ACTIVATION=NO")
            }catch(e:Exception){
                r540Failure(app,"VERITY_PROBE",null,e)
            }finally{
                busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR553StorageFootprint(context:android.content.Context){
        if(busy.value || !BuildConfig.DEBUG)return
        val app=context.applicationContext
        r540Timing=R540OperationTiming("STORAGE_FOOTPRINT",android.os.SystemClock::elapsedRealtime)
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=null
        r540Result.value="Depolama boyutları ölçülüyor";r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        job=scope.launch(start=CoroutineStart.ATOMIC){
            try{
                val coroutine=currentCoroutineContext()
                val report=R553StorageFootprint.run(app,
                    check={coroutine.ensureActive();downloadControl.checkpoint()},
                    progress={r540Result.value="Depolama ölçümü • "+it+" kayıt"})
                publishR540Report(report)
                r540Result.value="Depolama ölçümü tamamlandı • İçerik hash işlemi yok"
            }catch(e:CancellationException){
                publishR540Report("R553_STORAGE_FOOTPRINT=CANCELED\nDELETE=NO\nPRODUCTION_ACTIVATION=NO")
                r540Result.value="Depolama ölçümü durduruldu"
            }catch(e:Exception){
                r540Failure(app,"STORAGE_FOOTPRINT",null,e)
            }finally{
                busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR555SharedEnginePlan(context:android.content.Context){
        if(busy.value || !BuildConfig.DEBUG)return
        val app=context.applicationContext
        r540Timing=R540OperationTiming("SHARED_ENGINE_PLAN",android.os.SystemClock::elapsedRealtime)
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=null
        r540Result.value="Ortak motor dosyaları doğrulanıyor";r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        job=scope.launch(start=CoroutineStart.ATOMIC){
            try{
                val coroutine=currentCoroutineContext()
                val report=R555SharedEnginePlan.run(app,
                    check={coroutine.ensureActive();downloadControl.checkpoint()},
                    progress={r540Result.value="Ortak motor • "+it})
                publishR540Report(report)
                r540Result.value="Ortak motor planı tamamlandı • Dosyalar değiştirilmedi"
            }catch(e:CancellationException){
                publishR540Report("R555_SHARED_ENGINE_PLAN=CANCELED\nDELETE=NO\nPRODUCTION_ACTIVATION=NO")
                r540Result.value="Ortak motor planı durduruldu"
            }catch(e:Exception){
                r540Failure(app,"SHARED_ENGINE_PLAN",null,e)
            }finally{
                busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    /** Explicit read-only research; the existing foreground/wake and clipboard route is reused. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR605CInventoryTrial(context:android.content.Context,stageId:String){
        if(busy.value || !BuildConfig.DEBUG)return
        val app=context.applicationContext
        val token=java.util.UUID.randomUUID().toString()
        if(app.getSystemService(android.net.ConnectivityManager::class.java)?.allNetworks?.isEmpty()!=true){
            r540Result.value="R613 için uçak modunu açıp Wi-Fi’yi kapatın."
            return
        }
        val timing=R540OperationTiming("R613_FULL_VERIFICATION_TRIAL",android.os.SystemClock::elapsedRealtime)
            .trackResources(android.os.SystemClock::uptimeMillis,android.os.Process::getElapsedCpuTime)
        r540Timing=timing
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        timing.step("R613_FOREGROUND_SERVICE")
        try{R549CrashJournal.begin(app,token,stageId,"R613_FULL_VERIFICATION_TRIAL")}
        catch(e:Exception){r540Failure(app,"R613_JOURNAL_START",null,e,stageId);return}
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=0
        r540Result.value="Rust/JVM • 8 motor + iki tur çevrimdışı derleme";r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        offlineForegroundToken=null;offlineToken=token;offlineStopReason="UNREPORTED"
        var current="R613_FOREGROUND_READY"
        try{R540OfflineService.start(app,token)}
        catch(e:RuntimeException){
            offlineToken=null;busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null
            R549CrashJournal.terminalBestEffort(app,token,"FAIL",e)
            r540Failure(app,"R613_FOREGROUND_SERVICE",null,e,stageId);return
        }
        job=scope.launch(start=CoroutineStart.ATOMIC){
            val report=StringBuilder()
            fun finish(status:String){
                report.appendLine("R613="+status)
                report.appendLine("APPFORGE_ENGINE_MUTATION=NO USER_DATA_DELETION=NO PRODUCTION_ACTIVATION=NO")
                publishR540Report(report.toString())
            }
            try{
                R549CrashJournal.step(app,token,current)
                check(withTimeoutOrNull(15_000L){
                    while(offlineForegroundToken!=token){check(ownsOffline(token));delay(50L)}
                    true
                }==true){"R613_FOREGROUND_READY_TIMEOUT"}
                val coroutine=currentCoroutineContext()
                val nativeOk=R605CInventoryTrial.run(app,stageId,
                    check={coroutine.ensureActive();downloadControl.checkpoint()},
                    progress={name,done->
                        current="R613_"+name;timing.step(current);R549CrashJournal.step(app,token,current)
                        r540Result.value="R613 • "+name+" • "+done+"/28"
                        r540OfflineProgress.value=(done*10/28).coerceIn(0,10)
                    },log={report.appendLine(it)})
                R549CrashJournal.terminal(app,token,"PASS")
                finish(if(nativeOk)"PASS" else "JVM_FALLBACK")
                r540Result.value=when{
                    !nativeOk -> "JVM ile tamamlandı • Rust kullanılamadı"
                    !report.contains("R610_CONTENT SET=15/15 MATCH=15 DIFFERENT=0 ") -> "R613 • Derlemeler geçti • İçerik farkları raporda"
                    else -> "R613 PASS • 8 motor • 2 × 10 derleme"
                }
            }catch(e:CancellationException){
                R549CrashJournal.terminalBestEffort(app,token,"CANCELED",e)
                report.appendLine("R613_LAST_STEP="+current)
                report.appendLine("R613_PIPELINE=INCOMPLETE")
                finish("CANCELED");r540Result.value="Rust ortak çekirdek testi durduruldu"
            }catch(e:Exception){
                R549CrashJournal.terminalBestEffort(app,token,"FAIL",e)
                R550Diagnostics.failure(e,null)
                report.appendLine(R540FailureDiagnostic.report(current,null,null,e))
                report.appendLine("R613_PIPELINE=INCOMPLETE")
                finish("FAIL")
                val firstFailure=report.lineSequence().firstOrNull{it.startsWith("R613_FIRST_PROJECT_FAILURE ")}
                r540Result.value="R613 • Başarısız • "+(firstFailure?.substringAfter("OWNER=") ?: current)
            }catch(e:Error){
                R549CrashJournal.terminalBestEffort(app,token,"FATAL",e);throw e
            }finally{
                offlineForegroundToken=null;busy.value=false;offlineToken=null
                activeProgress.value=null;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR558RetirementReview(context:android.content.Context,keep:String){
        if(busy.value || !BuildConfig.DEBUG)return
        val app=context.applicationContext
        r540Timing=R540OperationTiming("RETIREMENT_REVIEW",android.os.SystemClock::elapsedRealtime)
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=null
        r540Result.value="Korumalı adaylar ölçülüyor";r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        job=scope.launch(start=CoroutineStart.ATOMIC){
            try{
                val coroutine=currentCoroutineContext()
                val report=R558RetirementReview.run(app,keep,
                    check={coroutine.ensureActive();downloadControl.checkpoint()},
                    progress={r540Result.value="Tasfiye incelemesi • "+it})
                publishR540Report(report)
                r540Result.value="Tasfiye incelemesi tamamlandı • Silme yok"
            }catch(e:CancellationException){
                publishR540Report("R558_RETIREMENT_REVIEW=CANCELED\nDELETE=NO\nPRODUCTION_ACTIVATION=NO")
                r540Result.value="Tasfiye incelemesi durduruldu"
            }catch(e:Exception){
                r540Failure(app,"RETIREMENT_REVIEW",null,e)
            }finally{
                busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR559AcceptanceCheckpoint(context:android.content.Context,keep:String){
        if(busy.value || !BuildConfig.DEBUG)return
        val app=context.applicationContext
        r540Timing=R540OperationTiming("ACCEPTANCE_CHECKPOINT",android.os.SystemClock::elapsedRealtime)
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=null
        r540Result.value="Aday kabul kanıtı doğrulanıyor";r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        job=scope.launch(start=CoroutineStart.ATOMIC){
            try{
                val coroutine=currentCoroutineContext()
                val report=R559AcceptanceCheckpoint.run(app,keep,
                    check={coroutine.ensureActive();downloadControl.checkpoint()},
                    progress={r540Result.value="Kabul kontrolü • "+it})
                publishR540Report(report)
                r540Result.value="Kabul kontrolü tamamlandı • Fiziksel çalıştırma ayrı"
            }catch(e:CancellationException){
                publishR540Report("R559_ACCEPTANCE_CHECKPOINT=CANCELED\nDELETE=NO\nPRODUCTION_ACTIVATION=NO")
                r540Result.value="Kabul kontrolü durduruldu"
            }catch(e:Exception){
                r540Failure(app,"ACCEPTANCE_CHECKPOINT",null,e)
            }finally{
                busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR564StorageAudit(context:android.content.Context,keep:String){
        if(busy.value || !BuildConfig.DEBUG)return
        val app=context.applicationContext
        r540Timing=R540OperationTiming("R564_STORAGE_AUDIT",android.os.SystemClock::elapsedRealtime)
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=null
        r540Result.value="R563 tarihsel kanıtı ve depolama denetleniyor";r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        job=scope.launch(start=CoroutineStart.ATOMIC){
            try{
                val coroutine=currentCoroutineContext()
                val report=R564StorageAudit.run(app,keep,
                    check={coroutine.ensureActive();downloadControl.checkpoint()},
                    progress={r540Result.value="Depolama geçiş denetimi • "+it})
                publishR540Report(report)
                r540Result.value="Geçiş denetimi tamamlandı • Silme yok"
            }catch(e:CancellationException){
                publishR540Report("R564_STORAGE_AUDIT=CANCELED\nDELETE=NO\nPRODUCTION_ACTIVATION=NO")
                r540Result.value="Geçiş denetimi durduruldu"
            }catch(e:Exception){
                r540Failure(app,"R564_STORAGE_AUDIT",null,e)
            }finally{
                busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR566Batch(context:android.content.Context,mode:String){
        if(busy.value || !BuildConfig.DEBUG)return
        require(mode in setOf("PREVIEW","APPLY","PARALLEL","RETIRE_PREVIEW","RELEASE_REHEARSAL","HOLD_OLD","RESTORE_OLD","RECOVER_LEGACY_HOLD","FINAL_PREVIEW","FINAL_APPLY","R603_HOLD","R603_RESTORE","R603_PREVIEW","R603_APPLY"))
        val app=context.applicationContext
        r549GcPreview.value=null
        r540Timing=R540OperationTiming("R566_"+mode,android.os.SystemClock::elapsedRealtime)
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=null
        r540Result.value="R566 • "+mode;r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        job=scope.launch(start=CoroutineStart.ATOMIC){
            try{
                val coroutine=currentCoroutineContext()
                val check={coroutine.ensureActive();downloadControl.checkpoint()}
                val progress:(String)->Unit={r540Result.value="R566 • "+it}
                val report=when(mode){
                    "R603_HOLD","R603_RESTORE","R603_PREVIEW","R603_APPLY"->R603StorageRetirement.run(app,mode.removePrefix("R603_"),true,check,progress)
                    "PARALLEL"->R566ParallelProbe.run(app,check,progress)
                    "HOLD_OLD","RESTORE_OLD","RECOVER_LEGACY_HOLD"->R574RetirementHolding.run(app,mode!="HOLD_OLD",true,check,progress,recoverLegacy=mode=="RECOVER_LEGACY_HOLD")
                    "FINAL_PREVIEW","FINAL_APPLY"->R576FinalRetirement.run(app,mode=="FINAL_APPLY",mode=="FINAL_APPLY",check,progress)
                    "RETIRE_PREVIEW","RELEASE_REHEARSAL"->R573RetirementPlan.run(app,mode=="RELEASE_REHEARSAL",mode=="RELEASE_REHEARSAL",check,progress)
                    else->R566QuarantineCleanup.run(app,mode=="APPLY",mode=="APPLY",check,progress)
                }
                publishR540Report(report)
                r540Result.value="R566 işlem sonucu raporda"
            }catch(e:CancellationException){
                publishR540Report("R566_OPERATION=CANCELED\nR566_PARTIAL_RETIREMENT_POSSIBLE="+(mode in setOf("APPLY","FINAL_APPLY","R603_APPLY"))+"\nPRODUCTION_ACTIVATION=NO")
            }catch(e:Exception){
                r540Failure(app,"R566_"+mode,null,e)
            }finally{
                busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR553StorageOptimization(context:android.content.Context){
        if(busy.value || !BuildConfig.DEBUG)return
        val app=context.applicationContext
        r549GcPreview.value=null
        val timing=R540OperationTiming("STORAGE_OPTIMIZATION",android.os.SystemClock::elapsedRealtime)
            .trackResources(android.os.SystemClock::uptimeMillis,android.os.Process::getElapsedCpuTime)
        r540Timing=timing
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=null
        r540Result.value="Doğrulanmış ortak nesneler sıkıştırılıyor";r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        job=scope.launch(start=CoroutineStart.ATOMIC){
            try{
                val coroutine=currentCoroutineContext()
                val report=R553StorageOptimization.run(app,true,
                    check={coroutine.ensureActive();downloadControl.checkpoint()},
                    progress={step->
                        timing.step(if(step.startsWith("COMPRESS"))"COMPRESS" else step)
                        r540Result.value="6 GB hedefi • "+step
                    })
                publishR540Report(report)
                r540Result.value="Kayıpsız sıkıştırma tamamlandı • Gerçek hedef sonucu raporda"
            }catch(e:CancellationException){
                publishR540Report("R553_STORAGE_OPTIMIZATION=CANCELED\nR553_PARTIAL_REENCODE=POSSIBLE\nROOT_MUTATION=NO\nPRODUCTION_ACTIVATION=NO\n")
                r540Result.value="Sıkıştırma durduruldu • Tamamlanmış nesneler korunur"
            }catch(e:Exception){
                r540Failure(app,"STORAGE_OPTIMIZATION",null,e)
            }finally{
                busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR565StorageMaintenance(context:android.content.Context){
        if(busy.value || !BuildConfig.DEBUG)return
        val app=context.applicationContext
        r549GcPreview.value=null
        val timing=R540OperationTiming("R565_STORAGE_MAINTENANCE",android.os.SystemClock::elapsedRealtime)
            .trackResources(android.os.SystemClock::uptimeMillis,android.os.Process::getElapsedCpuTime)
        r540Timing=timing
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=null
        r540Result.value="R563 kanıtı ve ortak nesne sıkıştırması";r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        job=scope.launch(start=CoroutineStart.ATOMIC){
            try{
                val coroutine=currentCoroutineContext()
                val report=R565StorageMaintenance.run(app,true,
                    check={coroutine.ensureActive();downloadControl.checkpoint()},
                    progress={step->
                        timing.step(if(step.startsWith("COMPRESS"))"COMPRESS" else step)
                        r540Result.value="R565 • "+step
                    })
                publishR540Report(report)
                r540Result.value="Kayıpsız sıkıştırma tamamlandı • Gerçek hedef sonucu raporda"
            }catch(e:CancellationException){
                publishR540Report("R565_STORAGE_MAINTENANCE=CANCELED\nR553_PARTIAL_REENCODE=POSSIBLE\nROOT_MUTATION=NO\nPRODUCTION_ACTIVATION=NO\n")
                r540Result.value="Sıkıştırma durduruldu • Tamamlanmış nesneler korunur"
            }catch(e:Exception){
                r540Failure(app,"R565_STORAGE_MAINTENANCE",null,e)
            }finally{
                busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR549ObjectReview(context:android.content.Context){
        if(busy.value || !BuildConfig.DEBUG)return
        val app=context.applicationContext
        r549GcPreview.value=null
        r540Timing=R540OperationTiming("REFERENCE_GC_REVIEW",android.os.SystemClock::elapsedRealtime)
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=null
        r540Result.value="Aday nesne referansları denetleniyor";r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        job=scope.launch(start=CoroutineStart.ATOMIC){
            try{
                val coroutine=currentCoroutineContext()
                val preview=R549CandidateObjectGc.preview(app){coroutine.ensureActive();downloadControl.checkpoint()}
                r549GcPreview.value=preview
                publishR540Report(preview.report())
                r540Result.value="Referans denetimi: PASS • Silme yapılmadı"
            }catch(e:R549CandidateObjectGc.QuarantineBlocked){
                publishR540Report(e.report())
                r540Result.value="Referans denetimi: BLOCKED • Expo karantinası korunuyor; silme yok"
            }catch(e:CancellationException){
                publishR540Report("R549_GC_REVIEW=CANCELED\nDELETE=NO")
                r540Result.value="Referans denetimi durduruldu"
            }catch(e:Exception){
                r540Failure(app,"REFERENCE_GC_REVIEW",null,e)
            }finally{
                busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun startR549ObjectApply(context:android.content.Context,approved:R549CandidateObjectGc.Preview){
        if(busy.value || !BuildConfig.DEBUG || r549GcPreview.value!==approved || approved.plan.candidates.isEmpty())return
        r549GcPreview.value=null
        val app=context.applicationContext
        r540Timing=R540OperationTiming("REFERENCE_GC_APPLY",android.os.SystemClock::elapsedRealtime)
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        installTarget.value=null;completedInstall.value=null;diagnosticOperation.value=null
        activeProgress.value=null;busy.value=true;r540Prefetch.value=true;r540OfflineProgress.value=null
        r540Result.value="Onaylanan nesneler yeniden doğrulanıyor";r540Evidence.value="";r540PendingClipboard.value=null
        pauseRequested=false;downloadControl=DownloadControl();stopPending.value=false
        job=scope.launch(start=CoroutineStart.ATOMIC){
            var count=0;var bytes=0L
            fun summary(status:String)="R549_GC_APPLY="+status+"\nR549_GC_REMOVED_OBJECTS="+count+
                "\nR549_GC_REMOVED_LOGICAL_BYTES="+bytes+"\nR549_GC_SHARED_ARCHIVES=PROTECTED\n"
            try{
                val coroutine=currentCoroutineContext()
                val result=R549CandidateObjectGc.apply(app,approved,true,
                    check={coroutine.ensureActive();downloadControl.checkpoint()},
                    removed={row->count++;bytes=Math.addExact(bytes,row.bytes)})
                require(result.objects==count && result.logicalBytes==bytes)
                publishR540Report(summary("PASS"))
                r540Result.value="Temizlik tamamlandı • "+count+" nesne"
            }catch(e:CancellationException){
                publishR540Report(summary("CANCELED"))
                r540Result.value="Temizlik durduruldu • Yeni denetim gerekli"
            }catch(e:Exception){
                publishR540Report(summary("FAIL")+"ERROR="+e.javaClass.simpleName+"\nDETAIL="+(e.message?:"UNREPORTED")+"\n")
                r540Result.value="Temizlik durdu • Yeni denetim gerekli"
            }finally{
                busy.value=false;r540Prefetch.value=false;r540OfflineProgress.value=null;stopPending.value=false
            }
        }
    }

    @Synchronized fun lifecycle(context:android.content.Context,id:OfflineModuleId,action:String) {
        require(action in setOf("remove","rollback"));if(busy.value)return
        try{restore(context)}catch(e:Exception){journalError.value="İndirme kaydı reddedildi; yaşam döngüsü işlemi başlamadı: ${e.message}";return}
        installTarget.value=null
        completedInstall.value=null
        diagnosticOperation.value=null
        startedAt.value=android.os.SystemClock.elapsedRealtime()
        busy.value=true
        try{ModuleDownloadService.start(context.applicationContext)}catch(e:RuntimeException){busy.value=false;journalError.value="Android yaşam döngüsü hizmetini başlatmadı: ${e.message}";return}
        job=scope.launch {
            val operation=java.util.UUID.randomUUID().toString()
            fun recordLifecycle(event:ModuleProgress){diagnosticOperation.value=event.operationId;DownloadCoordinator.modulePhase(event);publish(event)}
            try {
                recordLifecycle(ModuleProgress(id,operation,if(action=="remove")ModulePhase.REMOVING else ModulePhase.ROLLING_BACK,detail="Onaylı işlem: bağımlılık, sahiplik, kullanım ve generation bütünlüğü yeniden doğrulanıyor."))
                if(action=="remove")OfflineBuildPackManager.removeOwnedModule(context.applicationContext,id)
                else OfflineBuildPackManager.rollbackModule(context.applicationContext,id)
                val resultPhase=if(action=="remove" || OfflineBuildPackManager.installedVersion(context,id)==null)ModulePhase.REMOVED else if(OfflineBuildPackManager.moduleReady(context,id))ModulePhase.READY else ModulePhase.PREPARING
                recordLifecycle(ModuleProgress(id,operation,resultPhase,
                    detail=if(action=="remove")"Modül kaydı güvenle kaldırıldı. Arşivlenen runtime/host dosyaları korunur; kullanıcı kaynakları silinmedi." else if(resultPhase==ModulePhase.READY)"Önceki generation SHA-256 envanteriyle doğrulanarak etkinleştirildi." else "Önceki ortam dosyaları geri getirildi; güncel motor önkontrolü geçmeden HAZIR sayılmaz."))
            } catch(e:CancellationException){recordLifecycle(ModuleProgress(id,operation,ModulePhase.PAUSED,detail="İşlem kesildi; yeniden açılışta generation günlüğü ve dosyalar doğrulanacak."));throw e}
            catch(e:Exception){recordLifecycle(ModuleProgress(id,operation,ModulePhase.ERROR,errorCode=e.javaClass.simpleName,detail="İşlem engellendi: ${e.message}"))}
            finally{activeProgress.value=null;busy.value=false}
        }
    }
    @Synchronized fun serviceStopped(){if(offlineToken!=null)return;pauseRequested=true;job?.cancel()}
    // R540 unified preparation/acceptance is deliberately not manually stoppable.
    // Keep lifecycle/OS cancellation and ordinary module controls independent.
    @Synchronized fun cancel(){if(r540Prefetch.value || offlineToken!=null)return;pauseRequested=false;downloadControl.requestCancel();showStopPending()}
    private fun showStopPending(){
        stopPending.value=true
        val event=activeProgress.value?:return
        val stopping=event.copy(speedBytesPerSecond=null,averageSpeedBytesPerSecond=null,estimatedRemainingMs=null,
            detail="Durdurma istendi; çalışan paket işlemi güvenli kontrol noktasına ulaşınca duracak. "+event.detail)
        if(r540Prefetch.value)activeProgress.value=stopping else publish(stopping)
    }
    @Synchronized fun pause(){if(r540Prefetch.value || offlineToken!=null)return;pauseRequested=true;downloadControl.requestPause();showStopPending()}
}

@Composable internal fun OfflineBuildPackScreen(onBack:()->Unit,firstRun:Boolean=false,onFirstRunComplete:((Boolean)->Unit)?=null,project:ProjectDraft?=null,onRustPrepared:((ProjectDraft)->Unit)?=null) {
    val section="modules" // Only module installation UI is exposed.
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val journalError by ModuleInstallOperations.journalError.collectAsState()
    val events by ModuleInstallOperations.updates.collectAsState()
    val busy by ModuleInstallOperations.busy.collectAsState()
    val stopPending by ModuleInstallOperations.stopPending.collectAsState()
    val r540Prefetch by ModuleInstallOperations.r540Prefetch.collectAsState()
    val r540OfflineProgress by ModuleInstallOperations.r540OfflineProgress.collectAsState()
    val r540Result by ModuleInstallOperations.r540Result.collectAsState()
    val r540Evidence by ModuleInstallOperations.r540Evidence.collectAsState()
    val r540PendingClipboard by ModuleInstallOperations.r540PendingClipboard.collectAsState()
    val clipboardView=LocalView.current
    var clipboardFocused by remember(clipboardView){mutableStateOf(clipboardView.hasWindowFocus())}
    var r540ClipboardStatus by remember{mutableStateOf("")}
    DisposableEffect(clipboardView){
        val observer=clipboardView.viewTreeObserver
        val listener=android.view.ViewTreeObserver.OnWindowFocusChangeListener{focused->clipboardFocused=focused}
        observer.addOnWindowFocusChangeListener(listener)
        clipboardFocused=clipboardView.hasWindowFocus()
        onDispose{if(observer.isAlive)observer.removeOnWindowFocusChangeListener(listener)}
    }
    LaunchedEffect(r540PendingClipboard,clipboardFocused,busy){
        val pending=r540PendingClipboard ?: return@LaunchedEffect
        if(busy || !clipboardFocused || !clipboardView.hasWindowFocus())return@LaunchedEffect
        r540ClipboardStatus=runCatching{
            val clipboard=requireNotNull(context.getSystemService(android.content.ClipboardManager::class.java))
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("R540 raporu",pending.report))
            ModuleInstallOperations.acknowledgeR540Clipboard(pending)
            "R540 raporu panoya kopyalandı."
        }.getOrElse{"Otomatik kopyalama başarısız; R540 raporunu kopyala butonunu kullanın."}
    }
    LaunchedEffect(busy){if(busy)r540ClipboardStatus=""}
    var r549CrashReading by remember{mutableStateOf(false)}
    var r550Reading by remember{mutableStateOf(false)}
    var r550Report by remember{mutableStateOf<String?>(null)}
    var r550Dialog by remember{mutableStateOf(false)}
    var r550Exporting by remember{mutableStateOf(false)}
    var r550ExportStatus by remember{mutableStateOf("")}
    val r550Save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")){uri->
        val report=r550Report
        if(uri!=null && report!=null){
            r550Exporting=true
            scope.launch{
                try{
                    withContext(Dispatchers.IO){
                        requireNotNull(context.contentResolver.openOutputStream(uri,"w")).use{out->
                            R550Diagnostics.writeZip(out,report)
                        }
                    }
                    r550ExportStatus="Teşhis ZIP dışarı aktarıldı"
                }catch(e:CancellationException){throw e}
                 catch(e:Exception){r550ExportStatus="Teşhis dışa aktarımı başarısız: "+e.javaClass.simpleName}
                finally{r550Exporting=false}
            }
        }
    }
    LaunchedEffect(Unit){
        if(BuildConfig.DEBUG && !ModuleInstallOperations.busy.value){
            val report=withContext(Dispatchers.IO){
                runCatching{R549CrashJournal.report(context.applicationContext,interruptedOnly=true)}.getOrNull()
            }
            if(report!=null)ModuleInstallOperations.queueCrashDiagnostic(report,true)
        }
    }
    var r540Confirm by remember{mutableStateOf(false)}
    // R605 UI: expanded sections are presentation state only, never readiness or authorization.
    var r605TestSection by remember{mutableStateOf("")}
    var r605ReportOpen by remember{mutableStateOf(false)}
    var r540Stages by remember{mutableStateOf<List<String>>(emptyList())}
    var r547StageLabels by remember{mutableStateOf<Map<String,String>>(emptyMap())}
    var r540Selected by remember{mutableStateOf<String?>(null)}
    var r540Fresh by remember{mutableStateOf(false)}
    var r557StorageMigration by remember{mutableStateOf(false)}
    var r545RetryExpo by remember{mutableStateOf(false)}
    var r540SdkConsent by remember{mutableStateOf(false)}
    var r540Inspecting by remember{mutableStateOf(false)}
    val r549GcPreview by ModuleInstallOperations.r549GcPreview.collectAsState()
    var r549GcConfirm by remember{mutableStateOf<R549CandidateObjectGc.Preview?>(null)}
    var r553CompressConfirm by remember{mutableStateOf(false)}
    var r565CompressConfirm by remember{mutableStateOf(false)}
    var r566RetireConfirm by remember{mutableStateOf(false)}
    var r573ReleaseConfirm by remember{mutableStateOf(false)}
    var r574HoldConfirm by remember{mutableStateOf<String?>(null)}
    var r576FinalConfirm by remember{mutableStateOf(false)}
    var r576RuntimeAttested by remember{mutableStateOf(false)}
    var r603Confirm by remember{mutableStateOf<String?>(null)}
    var r603RuntimeAttested by remember{mutableStateOf(false)}
    var r541Retain by rememberSaveable{mutableStateOf(false)}
    var r541History by remember{mutableStateOf<List<String>>(emptyList())}
    var r541HistoryOpen by remember{mutableStateOf(false)}
    var r554Installing by remember{mutableStateOf(false)}
    var r554ApkPendingArchive by rememberSaveable{mutableStateOf<String?>(null)}
    var r554ApkPendingPath by rememberSaveable{mutableStateOf<String?>(null)}
    val r541Latest=r541History.firstOrNull()
    var r541Pending by rememberSaveable{mutableStateOf<String?>(null)}
    var r541Exporting by remember{mutableStateOf(false)}
    var r541Status by remember{mutableStateOf("")}
    LaunchedEffect(busy){
        if(!busy)r541History=withContext(Dispatchers.IO){
            runCatching{R568ArtifactHistory.history(context.noBackupFilesDir)}.getOrDefault(emptyList())
        }
    }
    val r541Save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")){uri->
        val name=r541Pending
        r541Pending=null
        if(uri!=null && name!=null){
            r541Exporting=true
            scope.launch{
                try{
                    val hash=withContext(Dispatchers.IO){
                        val job=currentCoroutineContext()
                        val file=R568ArtifactHistory.resolve(context.noBackupFilesDir,name){job.ensureActive()}
                        val resolver=context.contentResolver
                        val result=requireNotNull(resolver.openOutputStream(uri,"w")).use{output->
                            R541ArtifactExport.copy(file,output){job.ensureActive()}
                        }
                        val readback=requireNotNull(resolver.openInputStream(uri)).use{input->
                            R541ArtifactExport.digest(input,file.length()){job.ensureActive()}
                        }
                        require(result==readback){"R541_EXPORT_READBACK_MISMATCH"}
                        result
                    }
                    r541Status="ZIP doğrulandı • SHA256="+hash
                }catch(e:CancellationException){throw e}
                 catch(e:Exception){r541Status="ZIP aktarımı doğrulanamadı. Hedefteki eksik dosyayı kullanmayın; özel arşiv korundu."}
                finally{r541Exporting=false}
            }
        }
    }
    val r554ApkSave=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")){uri->
        val name=r554ApkPendingArchive;val path=r554ApkPendingPath
        r554ApkPendingArchive=null;r554ApkPendingPath=null
        if(uri!=null && name!=null && path!=null){
            r554Installing=true
            scope.launch{
                try{
                    val hash=withContext(Dispatchers.IO){
                        val job=currentCoroutineContext()
                        val apk=R554DiagnosticApk.prepare(context,name,path){job.ensureActive()}
                        val resolver=context.contentResolver
                        val result=requireNotNull(resolver.openOutputStream(uri,"w")).use{output->
                            R541ArtifactExport.copy(apk,output){job.ensureActive()}
                        }
                        val readback=requireNotNull(resolver.openInputStream(uri)).use{input->
                            R541ArtifactExport.digest(input,apk.length()){job.ensureActive()}
                        }
                        require(result==readback){"R554_APK_EXPORT_READBACK"}
                        result
                    }
                    r541Status=R541ArtifactExport.apkDisplayName(path)+" doğrulandı • SHA256="+hash
                }catch(e:CancellationException){throw e}
                 catch(e:Exception){r541Status="APK aktarımı doğrulanamadı. Hedefteki eksik dosyayı kullanmayın; arşiv korundu."}
                finally{r554Installing=false}
            }
        }
    }
    var r541HtmlBusy by remember{mutableStateOf(false)}
    var r541HtmlStatus by remember{mutableStateOf("")}
    var r541HtmlRoute by rememberSaveable{mutableStateOf<String?>(null)}
    val r541HtmlSave=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")){uri->
        val route=r541HtmlRoute
        r541HtmlRoute=null
        if(uri!=null && route in setOf("file","https") && !busy && !r541HtmlBusy){
            r541HtmlBusy=true
            scope.launch{
                try{
                    val report=withContext(Dispatchers.IO){
                        val job=currentCoroutineContext()
                        val app=context.applicationContext
                        // Diagnostic-only build from fixed local bytes: network
                        // state is not an acceptance criterion here.
                        fun checkProbe(){job.ensureActive()}
                        checkProbe()
                        val parent=RecoveryPathAnchor.checkedAndroidPath(app.cacheDir)
                        val workspace=java.nio.file.Files.createTempDirectory(parent.toPath(),"r541-html-").toFile()
                        try{
                            val source=java.io.File(workspace,"source").apply{check(mkdir())}
                            val page=java.io.File(source,"index.html").apply{
                                writeText("<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><title>R541 Safe Area</title><style>html,body{margin:0;background:#07101F;color:#FFFFFF;font:16px sans-serif}main{box-sizing:border-box;min-height:100vh;display:flex;flex-direction:column;justify-content:space-between;text-align:center}header,footer{padding:12px;background:#174A63;color:#FFFFFF}p{margin:16px 8px;font-weight:bold}input{margin:8px;padding:8px;max-width:80%}</style></head><body><main><header>SAFE AREA TOP</header><section><p>APPFORGE_R539_HTML_42</p><input aria-label='Keyboard test' placeholder='Klavye testi'></section><footer>SAFE AREA BOTTOM</footer></main></body></html>")
                            }
                            // A minimal valid empty WASM module selects the existing
                            // HTTPS asset route; the tested HTML bytes stay identical.
                            if(route=="https")java.io.File(source,"route.wasm").writeBytes(byteArrayOf(0,97,115,109,1,0,0,0))
                            val packageId="com.appforge.r541.htmlprobe187"+route
                            val draft=ProjectDraft(appName="R541 HTML "+route,
                                packageName=packageId,importedFolder=source.path,startPage=page.path)
                            val apk=FastHtmlApkPackager.build(app,draft,java.io.File(workspace,"build"))
                            checkProbe()
                            val hash=VerifiedModuleDownload.sha(apk)
                            val resolver=context.contentResolver
                            val copied=requireNotNull(resolver.openOutputStream(uri,"w")).use{out->
                                R541ArtifactExport.copy(apk,out){checkProbe()}
                            }
                            val readback=requireNotNull(resolver.openInputStream(uri)).use{input->
                                R541ArtifactExport.digest(input,apk.length()){checkProbe()}
                            }
                            require(hash==copied && copied==readback){"R541_HTML_EXPORT_HASH"}
                            "R541_HTML_PROBE=BUILD_EXPORT_PASS\nOFFLINE_ACCEPTANCE=NOT_RUN\nROUTE="+route+"\nPACKAGE="+packageId+"\nAPK_SHA256="+hash+"\nAPK_BYTES="+apk.length()+"\nRUNTIME=NOT_RUN\nACTIVATION=NO"
                        }finally{workspace.deleteRecursively()}
                    }
                    r541HtmlStatus=report
                    runCatching{
                        val clipboard=requireNotNull(context.getSystemService(android.content.ClipboardManager::class.java))
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("R541 HTML",report))
                    }
                }catch(e:CancellationException){throw e}
                 catch(e:Exception){r541HtmlStatus="R541_HTML_PROBE=FAIL • "+e.javaClass.simpleName+" • Hedefteki eksik dosyayı kullanmayın."}
                finally{r541HtmlBusy=false}
            }
        }
    }
    val preparing by ProjectDependencyPreparation.busy.collectAsState()
    var networkPolicy by remember{mutableStateOf(DownloadNetwork.policy)}
    var confirmAnyNetwork by remember{mutableStateOf(false)}
    var mobileModule by remember{mutableStateOf<OfflineModuleId?>(null)}
    var mobileIsolated by remember{mutableStateOf(false)}
    val usageRevision by BuildModuleUsage.changes.collectAsState()
    val mutationRevision by BuildModuleUsage.mutationChanges.collectAsState()
    var recovered by remember{mutableStateOf(false)}
    var pendingLifecycle by remember { mutableStateOf<Pair<OfflineModuleId,String>?>(null) }
    // Process-scoped display cache survives screen navigation and background/resume.
    // It never replaces live readiness checks used by installs, builds or lifecycle actions.
    var ready by remember { mutableStateOf(InstalledReadinessPresentationCache.peek()?.ready.orEmpty()) }
    var existingFiles by remember { mutableStateOf(InstalledReadinessPresentationCache.peek()?.existingFiles.orEmpty()) }
    var refreshRevision by remember { mutableIntStateOf(0) }
    var scannedRefreshRevision by remember { mutableIntStateOf(0) }
    var downloadedModules by remember{mutableStateOf(InstalledReadinessPresentationCache.peek()?.downloadedModules.orEmpty())}
    var chosen by remember { mutableStateOf<OfflineModuleId?>(null) }
    var actionDialog by remember { mutableStateOf<OfflineModuleId?>(null) }
    var windowsTestDialog by remember { mutableStateOf(false) }
    var protectedModules by remember { mutableStateOf<Set<OfflineModuleId>>(emptySet()) }
    var inspectionComplete by remember { mutableStateOf(false) }
    BackHandler(enabled=!firstRun) { onBack() }
    var selectedName by rememberSaveable { mutableStateOf(OfflineModuleId.NODE_WEB.name) }
    var moduleMenuOpen by remember { mutableStateOf(false) }
    var prefetchBusy by remember { mutableStateOf(false) }
    var moduleDetails by rememberSaveable { mutableStateOf(false) }
    var recoveryConfirm by remember { mutableStateOf(false) }
    var stageConfirm by remember { mutableStateOf(false) }
    var ubuntuFetchConfirm by remember { mutableStateOf(false) }
    var ubuntuFetchStatus by remember { mutableStateOf("") }
    var stageMessage by remember { mutableStateOf("") }
    var recoveryBusy by remember { mutableStateOf(false) }
    var recoveryMessage by remember { mutableStateOf("") }
    val liveProgress by ModuleInstallOperations.activeProgress.collectAsState()
    val installTarget by ModuleInstallOperations.installTarget.collectAsState()
    val completedInstall by ModuleInstallOperations.completedInstall.collectAsState()
    val diagnosticOperation by ModuleInstallOperations.diagnosticOperation.collectAsState()
    val startedAt by ModuleInstallOperations.startedAt.collectAsState()
    var elapsedSeconds by remember(startedAt) { mutableLongStateOf(0L) }
    LaunchedEffect(busy,startedAt) {
        while(busy && startedAt>0L) {
            elapsedSeconds=(android.os.SystemClock.elapsedRealtime()-startedAt)/1000
            delay(1000)
        }
    }
    var sdkConsent by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf("") }
    var reviewedStoragePlan by remember{mutableStateOf<RuntimeGenerationStore.CleanupPlan?>(null)}
    var confirmPrune by remember{mutableStateOf(false)}
    var confirmDuplicateQuarantine by remember{mutableStateOf(false)}
    var duplicateQuarantineBusy by remember{mutableStateOf(false)}
    var duplicateQuarantineBytes by remember(confirmDuplicateQuarantine){mutableStateOf<Long?>(null)}
    var duplicateQuarantineError by remember(confirmDuplicateQuarantine){mutableStateOf<String?>(null)}
    var pruneBytes by remember(confirmPrune){mutableStateOf<Long?>(null)}
    var pruneReason by remember(confirmPrune){mutableStateOf<String?>(null)}
    val selected=OfflineModuleId.entries.firstOrNull { it.name==selectedName } ?: OfflineModuleId.NODE_WEB
    var recordedVersion by remember(selected) { mutableStateOf<String?>(null) }
    var updateRequired by remember(selected) { mutableStateOf(false) }
    var isolatedReady by remember(selected) { mutableStateOf(false) }
    var protectedCandidate by remember(selected) { mutableStateOf(false) }
    var lifecycle by remember(selected) { mutableStateOf<ModuleLifecycleStatus?>(null) }
    var aptState by remember(selected) { mutableStateOf("") }
    var migrationReason by remember(selected) { mutableStateOf<String?>(null) }
    var portableReady by remember { mutableStateOf(false) }
    var installPlan by remember(chosen) { mutableStateOf<List<OfflineModuleId>?>(null) }
    val plan=remember(project){project?.let{OfflineModules.forProject(it)}}

    LaunchedEffect(Unit){withContext(Dispatchers.IO){runCatching{ModuleInstallOperations.restore(context)}.onFailure{detail="İndirme günlüğü reddedildi: ${it.message}"};runCatching{OfflineBuildPackManager.recoverPending(context)}.onFailure{detail="Kurtarma güvenli biçimde durdu: ${it.message}"}};recovered=true}
    val readinessChanges=events.mapValues { it.value.phase==ModulePhase.READY }
    LaunchedEffect(recovered,busy,mutationRevision,refreshRevision,readinessChanges) {
        if(!recovered || busy)return@LaunchedEffect
        inspectionComplete=false
        protectedModules=withContext(Dispatchers.IO) {
            OfflineModules.all.filter { IsolatedModuleInstallerV3.hasProtectedCandidate(context,it.id) }.map { it.id }.toSet()
        }
        val cached=if(refreshRevision==scannedRefreshRevision)
            InstalledReadinessPresentationCache.cached(mutationRevision,readinessChanges)
        else null
        if(cached!=null) {
            ready=cached.ready
            existingFiles=cached.existingFiles
            downloadedModules=cached.downloadedModules
            inspectionComplete=true
            return@LaunchedEffect
        }
        // A genuine mutation, a changed operation journal or an explicit user refresh
        // invalidates the display; ordinary ON_RESUME/navigation does not.
        ready=emptyMap()
        val inspected=withContext(Dispatchers.IO) {
            // UI combines signed legacy READY and independently accepted signed roots.
            // Build authorization still checks its own trust gate before use.
            val statuses=OfflineBuildPackManager.installedReadiness(context).toMutableMap()
            OfflineModules.all.forEach { module ->
                if (statuses[module.id] != true &&
                    IsolatedModuleInstallerV3.ready(context,module.id))
                    statuses[module.id]=true
            }
            if(statuses[OfflineModuleId.RUST_ANDROID_NDK]==true &&
                (!R460RustAndroidTarget.available(context) || !R508Pyo3Seed.ready(context))) statuses[OfflineModuleId.RUST_ANDROID_NDK]=false
            val files=OfflineModules.all.filter {
                OfflineBuildPackManager.hasExistingFiles(context,it.id)
            }.map { it.id }.toSet()
            val downloads=DownloadCoordinator.verifiedDownloadedModules()
            InstalledReadinessPresentationCache.Snapshot(
                statuses,files,downloads,mutationRevision,readinessChanges)
        }
        InstalledReadinessPresentationCache.publish(inspected)
        existingFiles=inspected.existingFiles
        downloadedModules=inspected.downloadedModules
        ready=inspected.ready
        scannedRefreshRevision=refreshRevision
        inspectionComplete=true
    }
    LaunchedEffect(selected,recovered,busy,events[selected]?.phase,refreshRevision) {
        if(!recovered || busy)return@LaunchedEffect
        val recorded=withContext(Dispatchers.IO) {
            OfflineBuildPackManager.installedVersion(context,selected) to
                OfflineBuildPackManager.updateAvailable(context,selected)
        }
        recordedVersion=recorded.first
        updateRequired=recorded.second
        val isolatedState=withContext(Dispatchers.IO) {
            IsolatedModuleInstallerV3.ready(context,selected) to
                IsolatedModuleInstallerV3.hasProtectedCandidate(context,selected)
        }
        isolatedReady=isolatedState.first
        protectedCandidate=isolatedState.second
    }
    LaunchedEffect(section,selected,moduleDetails,recovered,busy,usageRevision,refreshRevision) {
        lifecycle=null
        aptState=""
        portableReady=false
        if(section!="modules" || !recovered || busy)return@LaunchedEffect
        if(moduleDetails) {
            val result=withContext(Dispatchers.IO) {
                runCatching { OfflineBuildPackManager.lifecycleStatus(context,selected) } to
                    runCatching { OfflineBuildPackManager.aptSummary(context,selected) }
            }
            lifecycle=result.first.getOrNull()
            aptState=result.second.fold(
                { it?.let { summary -> summary.detail+"\n"+summary.versions.joinToString("\n") }.orEmpty() },
                { "APT kilidi doğrulanamadı: ${it.message}" }
            )
        }
        if(selected==OfflineModuleId.WINDOWS_PORTABLE)
            portableReady=withContext(Dispatchers.IO){OfflineBuildPackManager.moduleReady(context,selected)}
    }
    LaunchedEffect(chosen) {
        val id=chosen ?: return@LaunchedEffect
        val result=withContext(Dispatchers.IO) {
            runCatching {
                if(id==OfflineModuleId.RUST_ANDROID_NDK && IsolatedModuleInstallerV3.ready(context,id) &&
                    (!R460RustAndroidTarget.available(context) || !R508Pyo3Seed.ready(context)))
                    return@runCatching Pair<String?,List<OfflineModuleId>>(null,listOf(id))
                val blocked=OfflineBuildPackManager.aptMigrationBlockedReason(context,id)
                require(!IsolatedModuleInstallerV3.hasProtectedCandidate(context,id)) {
                    "Korunan yarım kurulum var; güvenli kurtarma gerekli."
                }
                if(id !in setOf(OfflineModuleId.FAST_HTML,OfflineModuleId.WINDOWS_PORTABLE,
                        OfflineModuleId.LINUX_RUNTIME,OfflineModuleId.NODE_WEB))
                    V9R2ReleaseStore.load(context)
                blocked to OfflineModules.resolve(setOf(id))
            }
        }
        result.fold({ (blocked,modules) ->
            if(blocked!=null) {
                migrationReason=blocked
                detail=blocked
                chosen=null
            } else {
                migrationReason=null
                installPlan=modules
            }
        }, {
            detail="Kurulum ön kontrolü başarısız: ${it.message}"
            chosen=null
        })
    }
    LaunchedEffect(confirmDuplicateQuarantine) {
        if(!confirmDuplicateQuarantine)return@LaunchedEffect
        val result=withContext(Dispatchers.IO){runCatching{OfflineBuildPackManager.duplicateCleanupPlan(context)}}
        reviewedStoragePlan=result.getOrNull()
        duplicateQuarantineBytes=result.getOrNull()?.logicalBytes
        duplicateQuarantineError=result.exceptionOrNull()?.message
    }
    LaunchedEffect(confirmPrune) {
        if(!confirmPrune)return@LaunchedEffect
        val result=withContext(Dispatchers.IO){runCatching{OfflineBuildPackManager.snapshotCleanupPlan(context)}}
        reviewedStoragePlan=result.getOrNull()
        pruneBytes=result.getOrNull()?.logicalBytes
        pruneReason=result.exceptionOrNull()?.message
    }
    fun begin(id:OfflineModuleId) {
        if(DownloadNetwork.policy==DownloadNetworkPolicy.WIFI_PREFERRED && !DownloadNetwork.allowed()){
            mobileIsolated=false;mobileModule=id;return
        }
        ModuleInstallOperations.start(context,id,sdkConsent)
    }
    fun beginIsolated(id:OfflineModuleId) {
        if(DownloadNetwork.policy==DownloadNetworkPolicy.WIFI_PREFERRED && !DownloadNetwork.allowed()){
            mobileIsolated=true;mobileModule=id;return
        }
        ModuleInstallOperations.startIsolated(context,id,sdkConsent)
    }
    if(recoveryConfirm) AlertDialog(
        onDismissRequest={recoveryConfirm=false},
        title={Text("İzole Ubuntu hazırlığını onayla")},
        text={Text(
            "Doğrulanmış Ubuntu arşivi indirilebilir ve ek depolama kullanılır. "+
            "Yeni ortam ayrı dizine kurulur. Mevcut Node.js, R2 paketleri, "+
            "modül kayıtları ve projeler değiştirilmez. "+
            "Bu işlem Python kurulumunu henüz etkinleştirmez."
        )},
        confirmButton={
            TextButton(
                enabled=!busy && !preparing && !recoveryBusy,
                onClick={
                    recoveryConfirm=false
                    recoveryBusy=true
                    recoveryMessage="İzole Ubuntu hazırlığı başladı."
                    scope.launch {
                        try {
                            val result=withContext(Dispatchers.IO) {
                                DeviceBuildRuntimeV3.prepareIsolatedRecovery(
                                    context
                                ) { progress ->
                                    scope.launch {
                                        recoveryMessage=progress
                                    }
                                }
                            }
                            recoveryMessage=result+
                                " • Eski Node.js çalışmaya devam ediyor."
                        } catch(e:Exception) {
                            recoveryMessage=
                                "İzole hazırlık engellendi: ${e.message}. "+
                                "Mevcut ortam değiştirilmedi."
                        } finally {
                            recoveryBusy=false
                        }
                    }
                }
            ){Text("İzole ortamı hazırla")}
        },
        dismissButton={
            TextButton(onClick={recoveryConfirm=false}){
                Text("Vazgeç")
            }
        }
    )
    if(ubuntuFetchConfirm) AlertDialog(
        onDismissRequest={ubuntuFetchConfirm=false},
        title={Text("Eksik Ubuntu paketlerini indir")},
        text={Text(
            "Kaydedilmiş ağ politikanız uygulanır. "+
            "Ed25519 sürümü ve APK SHA-256 kataloğuyla yalnız eksik R2 paketleri alınacak. "+
            "Ubuntu Snapshot ağına başvurulmaz. "+
            "İndirmeden sonra imzalı Ubuntu APT indeksleri de "+
            "doğrulanacak. Modül kurulumu veya runtime geçişi "+
            "yapılmayacak."
        )},
        confirmButton={
            TextButton(
                enabled=!busy && !preparing &&
                    !recoveryBusy && !prefetchBusy,
                onClick={
                    ubuntuFetchConfirm=false
                    recoveryBusy=true
                    ubuntuFetchStatus="Ubuntu indirmesi hazırlanıyor..."
                    scope.launch {
                        try {
                            ubuntuFetchStatus=withContext(Dispatchers.IO) {
                                val packageResult=DeviceBuildRuntimeV3
                                    .prefetchIsolatedUbuntuPackages(context){status->
                                        scope.launch{ubuntuFetchStatus=status}
                                    }
                                val signedResult=DeviceBuildRuntimeV3
                                    .verifyIsolatedAptMetadata(context){status->
                                        scope.launch{ubuntuFetchStatus=status}
                                    }
                                packageResult+"\n"+signedResult
                            }
                        } catch(e:Exception) {
                            ubuntuFetchStatus=
                                "Ubuntu paket/İmzalı APT doğrulaması engellendi: "+
                                (e.message?:"Bilinmeyen hata")+
                                " • Aktif Node.js korunuyor."
                        } finally {
                            recoveryBusy=false
                        }
                    }
                }
            ){Text("Paketleri ve APT imzalarını doğrula")}
        },
        dismissButton={
            TextButton(onClick={ubuntuFetchConfirm=false}){
                Text("Vazgeç")
            }
        }
    )
    if(stageConfirm) AlertDialog(
        onDismissRequest={stageConfirm=false},
        title={Text("İzole R2 paket aktarımı")},
        text={Text(
            "Mevcut SHA-256 doğrulanmış R2 paketleri temiz Ubuntu "+
            "önbelleğine kopyalanacak. Ağ indirmesi, dpkg kurulumu, "+
            "aktif runtime değişikliği ve modül READY işlemi yapılmaz."
        )},
        confirmButton={
            TextButton(
                enabled=!busy && !preparing && !recoveryBusy &&
                    !prefetchBusy,
                onClick={
                    stageConfirm=false
                    recoveryBusy=true
                    stageMessage="R2 paketleri doğrulanıyor..."
                    scope.launch {
                        try {
                            stageMessage=withContext(Dispatchers.IO) {
                                DeviceBuildRuntimeV3.stageIsolatedR2Cache(
                                    context
                                )
                            }
                        } catch(e:Exception) {
                            stageMessage="İzole R2 hazırlığı engellendi: "+
                                (e.message?:"Bilinmeyen hata")+
                                " • Aktif runtime değiştirilmedi."
                        } finally {
                            recoveryBusy=false
                        }
                    }
                }
            ){Text("Paketleri doğrula ve aktar")}
        },
        dismissButton={
            TextButton(onClick={stageConfirm=false}){
                Text("Vazgeç")
            }
        }
    )
    if(confirmAnyNetwork || mobileModule!=null)AlertDialog(onDismissRequest={confirmAnyNetwork=false;mobileModule=null},title={Text("Mobil veri kullanım onayı")},text={
        Text("Mobil veri ve ölçümlü bağlantı kullanılabilir. Toplam kalan boyut bilinmiyor; yeni alt bağımlılıklar gerekebilir. Dosya bazındaki doğrulanmış miktarlar indirme geçmişinde gösterilir.")
    },confirmButton={TextButton(enabled=!busy && !preparing,onClick={
        val id=mobileModule;mobileModule=null;confirmAnyNetwork=false
        if(id!=null){
            DownloadNetwork.allowMobileOnce()
            if(mobileIsolated)ModuleInstallOperations.startIsolated(context,id,sdkConsent)
            else ModuleInstallOperations.start(context,id,sdkConsent)
            mobileIsolated=false
        } else {networkPolicy=DownloadNetworkPolicy.ALLOW_ANY;DownloadNetwork.select(networkPolicy)}
    }){Text(if(mobileModule!=null)"Yalnız bu işlem için izin ver" else "Bu ağ tercihini kaydet")}},dismissButton={TextButton(onClick={confirmAnyNetwork=false;mobileModule=null}){Text("Reddet; kaydı koru")}})
    pendingLifecycle?.let{(id,action)->
        val permission=if(id!=selected)null else if(action=="remove")lifecycle?.remove else lifecycle?.rollback
        AlertDialog(onDismissRequest={pendingLifecycle=null},title={Text(if(action=="remove")"Modülü kaldırmayı onayla" else "Önceki sürüme dönmeyi onayla")},
            text={Text("${OfflineModules.spec(id).title}: sahiplik, bağımlılar, aktif kullanım ve bütünlük tekrar kontrol edilir. Kullanıcı kaynakları/anahtarları korunur. Rootfs son geçişten sonra değişmişse bütün ortam geri alma engellenir. Runtime ve Portable kaldırılması dosyaları arşivler; disk boşalttığı varsayılmaz.")},
            confirmButton={TextButton(enabled=!busy && permission?.allowed==true,onClick={pendingLifecycle=null;ModuleInstallOperations.lifecycle(context,id,action)}){Text("Onayla")}},
            dismissButton={TextButton(onClick={pendingLifecycle=null}){Text("Vazgeç")}})
    }
    if(confirmDuplicateQuarantine)AlertDialog(
        onDismissRequest={confirmDuplicateQuarantine=false},
        title={Text("Aynı içerikli ayrılmış Ubuntu kopyalarını temizle")},
        text={Text(duplicateQuarantineError ?: duplicateQuarantineBytes?.let {
            "SHA-256 ve dosya öznitelikleriyle aktif ortamla birebir aynı olduğu doğrulanan ${it/1024/1024} MiB temizlenebilir. " +
            "Farklı veya doğrulanamayan .v3-discard klasörleri, rootfs, geri alma sürümleri ve paket önbelleği korunur."
        } ?: "Ayrılmış ortamlar karşılaştırılıyor; bu kontrol büyük depolamada uzun sürebilir…")},
        confirmButton={TextButton(enabled=!busy && !preparing && !duplicateQuarantineBusy && duplicateQuarantineBytes!=null && duplicateQuarantineBytes!!>0,onClick={
            confirmDuplicateQuarantine=false
            duplicateQuarantineBusy=true
            scope.launch {
                try {
                    detail=withContext(Dispatchers.IO){runCatching{OfflineBuildPackManager.executeDuplicateCleanup(context,requireNotNull(reviewedStoragePlan))}
                        .fold({"${it/1024/1024} MiB birebir aynı ayrılmış kopya temizlendi; diğerleri korundu."},
                            {"Güvenli temizlik engellendi: ${it.message}"})}
                } finally { duplicateQuarantineBusy=false }
            }
        }){Text("Yalnız birebir kopyaları temizle")}},
        dismissButton={TextButton(onClick={confirmDuplicateQuarantine=false}){Text("Vazgeç")}}
    )
    if(confirmPrune)AlertDialog(
        onDismissRequest={confirmPrune=false},
        title={Text("Kullanılmayan eski sürümleri temizle")},
        text={Text(pruneReason ?: pruneBytes?.let {
            "${it/1024/1024} MiB doğrulanmış dosya. Etkin ortam ve korunan geri alma sürümleri saklanır."
        } ?: "Eski ortam kopyaları denetleniyor…")},
        confirmButton={TextButton(enabled=!busy && pruneBytes!=null,onClick={
            confirmPrune=false
            scope.launch {
                detail=withContext(Dispatchers.IO){runCatching{OfflineBuildPackManager.executeDuplicateCleanup(context,requireNotNull(reviewedStoragePlan))}
                    .fold({"${it/1024/1024} MiB eski snapshot temizlendi."},{"Temizleme engellendi: ${it.message}"})}
            }
        }){Text("Onayla ve temizle")}},
        dismissButton={TextButton(onClick={confirmPrune=false}){Text("Vazgeç")}}
    )
    if(chosen!=null) {
        val id=chosen!!
        val modules=installPlan
        val needsSdk=modules?.any {
            it==OfflineModuleId.ANDROID_CORE || it==OfflineModuleId.EXPO_REACT_NATIVE ||
                it==OfflineModuleId.RUST_ANDROID_NDK
        }==true
        AlertDialog(onDismissRequest={chosen=null},title={Text("Kurulumu onayla")},text={Column {
            Text(if(modules==null)"Kurulum planı hazırlanıyor…" else
                "Seçilen modül: "+OfflineModules.spec(id).title)
            if(id==OfflineModuleId.RUST_ANDROID_NDK && isolatedReady)
                Text("Mevcut ortam korunur; yalnız eksik sabit Rust hedefi ve kilitli PyO3 crate arşivleri tamamlanır. Modül yeniden kurulmaz.")
            if(needsSdk){
                Text("Bu işlemde Android SDK kurulumu veya güncellemesi gerekirse lisans onayı kullanılır.")
                TextButton(onClick={android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("https://developer.android.com/studio/terms")).also{context.startActivity(it)}}){Text("Android SDK lisansını incele")}
                Row{Checkbox(sdkConsent,{sdkConsent=it});Text("SDK lisansını kabul ediyorum")}
            }
        }},confirmButton={Row {
            if (id in setOf(OfflineModuleId.FAST_HTML,OfflineModuleId.WINDOWS_PORTABLE,
                    OfflineModuleId.LINUX_RUNTIME)) {
                // LINUX_RUNTIME installs only the versioned, verified Ubuntu base.
                // Other native modules remain isolated: never use shared APT/dpkg here.
                TextButton(enabled=!busy && !preparing && modules!=null && (!needsSdk||sdkConsent),
                    onClick={chosen=null;begin(id)}) {
                    Text(if(id==OfflineModuleId.LINUX_RUNTIME) "Linux temel ortamını kur" else "Kur ve doğrula")
                }
            } else if (com.appforge.studio.BuildConfig.DEBUG) {
                TextButton(enabled=!busy && !preparing && modules!=null && (!needsSdk||sdkConsent),
                    onClick={chosen=null;beginIsolated(id)}) {
                    Text("Bağımsız kur ve test et")
                }
            } else {
                Text("Bağımsız kurulum fiziksel kabul sürümünde kullanılabilir.")
            }
        }},dismissButton={TextButton(onClick={chosen=null}){Text("Vazgeç")}})
    }
    // R66: the only visible module control is its own button/progress track.
    // Keep SDK/network/apt consent, diagnostic and stop actions in dialogs.
    val consentEvent=liveProgress?.takeIf { busy && it.errorCode=="APT_DOWNLOAD_CONSENT" }
    if(consentEvent!=null) AlertDialog(
        onDismissRequest={},
        title={Text("APT paket onayı")},
        text={Text(consentEvent.detail)},
        confirmButton={TextButton(enabled=!stopPending,onClick={
            runCatching{AptDownloadConsent.approve(consentEvent.operationId)}
                .onFailure{detail=it.message?:"APT onayı başarısız"}
        }){Text("Onayla")}},
        dismissButton={if(!r540Prefetch)TextButton(enabled=!stopPending,onClick={ModuleInstallOperations.cancel()}){Text("İptal")}}
    )
    actionDialog?.let { id ->
        val active=busy && installTarget==id
        val event=if(active)liveProgress else events[id]
        AlertDialog(onDismissRequest={actionDialog=null},
            title={Text(OfflineModules.spec(id).title)},
            text={Text(event?.detail?.ifBlank{null} ?: "Kurulum işlemi")},
            confirmButton={TextButton(onClick={actionDialog=null}){Text("Kapat")}},
            dismissButton={if(active && !r540Prefetch) Row {
                TextButton(enabled=!stopPending,onClick={ModuleInstallOperations.pause();actionDialog=null}){Text("Duraklat")}
                TextButton(enabled=!stopPending,onClick={ModuleInstallOperations.cancel();actionDialog=null}){Text("İptal")}
            }})
    }
    if(windowsTestDialog) AlertDialog(onDismissRequest={windowsTestDialog=false},
        title={Text("Windows Portable Host")},
        text={WindowsModuleSmokeCard()},
        confirmButton={TextButton(onClick={windowsTestDialog=false}){Text("Kapat")}})
    if(r540Confirm)AlertDialog(onDismissRequest={r540Confirm=false},
        title={Text("Motor testleri")},
        text={Column(Modifier.heightIn(max=480.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            if(r540Stages.isEmpty())Text("Henüz test edilecek aday yok. Kurulum bölümünden hazırlayın.")
            else Text("Test edilecek adayı seçin.")
            for(id in r540Stages)Row(verticalAlignment=Alignment.CenterVertically) {
                RadioButton(selected=r540Selected==id,onClick={r540Selected=id;r540Fresh=false;r557StorageMigration=false})
                Column(Modifier.weight(1f)){
                    Text(id,style=MaterialTheme.typography.bodySmall)
                    Text(r547StageLabels[id].orEmpty(),style=MaterialTheme.typography.labelSmall)
                }
            }
            if(r540Selected!=null)Row(verticalAlignment=Alignment.CenterVertically) {
                Checkbox(r541Retain,{r541Retain=it})
                Text("15 doğrulanmış test çıktısını ZIP olarak sakla")
            }
            if(r540Selected!=null)Text("Kabul testlerinden önce ağları kapatın.",style=MaterialTheme.typography.bodySmall)
            if(r540Selected!=null)Button(modifier=Modifier.fillMaxWidth(),enabled=!busy && !preparing,onClick={
                val id=requireNotNull(r540Selected)
                r540Confirm=false
                ModuleInstallOperations.startR540Offline(context,id,r541Retain)
            }){Text("Tam çevrimdışı test")}
            if(r540Selected==R603StorageRetirement.KEEP){
                TextButton(enabled=!busy && !preparing,onClick={
                    r540Confirm=false
                    ModuleInstallOperations.startR540Offline(context,R603StorageRetirement.KEEP,retainArtifacts=true,historicalRequalification=true)
                }){Text("Yeni APK ile bağımsız tam kabul")}
            }
            if(r540Selected==R564StorageAudit.STAGE){
                TextButton(enabled=!busy && !preparing,onClick={
                    r540Confirm=false;ModuleInstallOperations.startR540Offline(context,R564StorageAudit.STAGE,retainArtifacts=true,historicalRequalification=true)
                }){Text("Yeni APK ile bağımsız tam kabul")}
            }
            TextButton(enabled=!busy && !preparing,onClick={
                r540Confirm=false
                ModuleInstallOperations.startR553StorageFootprint(context)
            }){Text("Depolamayı ölç")}
            if(r540Selected!=null)OutlinedButton(enabled=!busy && !preparing,onClick={
                val id=requireNotNull(r540Selected)
                r540Confirm=false
                ModuleInstallOperations.startR605CInventoryTrial(context,id)
            },modifier=Modifier.fillMaxWidth()){Text("Ortak çekirdek testi • Rust / JVM (R613, 8 motor + A/B)")}
            OutlinedButton(enabled=!busy && !preparing,onClick={r605TestSection=if(r605TestSection=="targeted")"" else "targeted"},modifier=Modifier.fillMaxWidth()){
                Text("Hedefli ve gelişmiş testler "+if(r605TestSection=="targeted")"−" else "+")
            }
            if(r605TestSection=="targeted")Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(2.dp)){
                if(r540Selected!=null)TextButton(enabled=!busy && !preparing,onClick={
                    val id=requireNotNull(r540Selected)
                    r540Confirm=false
                    ModuleInstallOperations.startR540Offline(context,id,retainArtifacts=true,integrationOnly=true)
                }){Text("Ağlar kapalı — yalnız Node/JNI testi")}
                if(r540Selected!=null)TextButton(enabled=!busy && !preparing,onClick={
                    val id=requireNotNull(r540Selected)
                    r540Confirm=false
                    ModuleInstallOperations.startR540Offline(context,id,retainArtifacts=true,pythonOnly=true)
                }){Text("Ağlar kapalı — yalnız Python testi")}
                if(r540Selected!=null)TextButton(enabled=!busy && !preparing,onClick={
                    val id=requireNotNull(r540Selected)
                    r540Confirm=false
                    ModuleInstallOperations.startR540Offline(context,id,retainArtifacts=true,pythonOnly=true,normalPython=true)
                }){Text("Ağlar kapalı — normal Python uygulaması (R553)")}
                if(r540Selected!=null)TextButton(enabled=!busy && !preparing,onClick={
                    val id=requireNotNull(r540Selected)
                    r540Confirm=false
                    ModuleInstallOperations.startR540Offline(context,id,expoOnly=true)
                }){Text("Ağlar kapalı — yalnız Expo testi • R613")}
                if(r540Selected!=null)TextButton(enabled=!busy && !preparing,onClick={
                    val id=requireNotNull(r540Selected)
                    r540Confirm=false
                    ModuleInstallOperations.startR540Offline(context,id,donorProbe=true)
                }){Text("Ağlar kapalı — eski motor uyumluluğunu test et")}
                if(r540Selected!=null)TextButton(enabled=!busy && !preparing,onClick={
                    val id=requireNotNull(r540Selected)
                    r540Confirm=false
                    ModuleInstallOperations.startR549SelectionRehearsal(context,id)
                }){Text("Atomik geçiş ve geri alma provası — üretim değişmez")}
                if(r540Selected!=null)TextButton(enabled=!busy && !preparing,onClick={
                    val id=requireNotNull(r540Selected)
                    r540Confirm=false
                    ModuleInstallOperations.startR553FrozenEngineReview(context,id)
                }){Text("Sabit motor uyumluluk ön incelemesi — kurulum yok")}
    
                if(r540Selected==R603StorageRetirement.KEEP){
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false
                        ModuleInstallOperations.startR540Offline(context,R603StorageRetirement.KEEP,retainArtifacts=true,packedTrial=true)
                    }){Text("R604 ağlar kapalı — sıkıştırılmış ortak motor denemesi (silme yok)")}
                }
                if(r540Selected==R564StorageAudit.STAGE){
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;ModuleInstallOperations.startR566Batch(context,"PARALLEL")
                    }){Text("R586 Node + Rust + Python + Expo / Android + Windows — kesintiden devam")}
                }
                TextButton(enabled=!busy && !preparing,onClick={
                    r540Confirm=false
                    ModuleInstallOperations.startR553VerityProbe(context)
                }){Text("Çekirdek dosya koruma testi — fs-verity")}
                if(!busy)OutlinedButton(enabled=!r549CrashReading,onClick={
                    r540Confirm=false;r549CrashReading=true
                    scope.launch{
                        try{
                            val report=withContext(Dispatchers.IO){
                                R549CrashJournal.report(context.applicationContext,interruptedOnly=false)
                            }
                            ModuleInstallOperations.queueCrashDiagnostic(requireNotNull(report),false)
                        }catch(e:Exception){
                            if(e is CancellationException)throw e
                            detail="Kapanış teşhisi okunamadı: "+e.javaClass.simpleName
                        }finally{r549CrashReading=false}
                    }
                },modifier=Modifier.fillMaxWidth()){Text("Son kapanış / çökme teşhisini kopyala")}
                if(!busy)for(route in listOf("file","https"))OutlinedButton(enabled=!r541HtmlBusy && !r541Exporting && !preparing && r541HtmlRoute==null,onClick={
                    r540Confirm=false;r541HtmlRoute=route
                    r541HtmlSave.launch("R541-FastHTML-v187-"+route+"-"+java.util.UUID.randomUUID().toString().take(8)+".apk")
                },modifier=Modifier.fillMaxWidth()){Text("R541 Fast HTML "+route.uppercase()+" teşhisi")}
            }
            OutlinedButton(enabled=!busy && !preparing,onClick={r605TestSection=if(r605TestSection=="maintenance")"" else "maintenance"},modifier=Modifier.fillMaxWidth()){
                Text("Depolama ve güvenli bakım "+if(r605TestSection=="maintenance")"−" else "+")
            }
            if(r605TestSection=="maintenance")Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(2.dp)){
                TextButton(enabled=!busy && !preparing && r540Stages.isNotEmpty(),onClick={
                    r540Confirm=false
                    ModuleInstallOperations.startR549ObjectReview(context)
                }){Text("Referans kontrollü depolama denetimi — silme yok")}
                TextButton(enabled=!busy && !preparing && r540Stages.isNotEmpty(),onClick={
                    r540Confirm=false
                    ModuleInstallOperations.startR555SharedEnginePlan(context)
                }){Text("Ortak motor dosyaları — SHA-256 paylaşım planı")}
                if(r540Selected!=null)TextButton(enabled=!busy && !preparing,onClick={
                    val keep=requireNotNull(r540Selected)
                    r540Confirm=false
                    ModuleInstallOperations.startR558RetirementReview(context,keep)
                }){Text("Eski aday ve karantina tasfiye incelemesi — silme yok")}
                if(r540Selected!=null)TextButton(enabled=!busy && !preparing,onClick={
                    val keep=requireNotNull(r540Selected)
                    r540Confirm=false
                    ModuleInstallOperations.startR559AcceptanceCheckpoint(context,keep)
                }){Text("6 GB kabul kontrolü — tam matris ve 15 çıktı doğrulaması")}
                if(r540Selected==R603StorageRetirement.KEEP){
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;r603Confirm="R603_HOLD"
                    }){Text("R603 eski aday ve yarım Expo karantinasını geri alınabilir ayır")}
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;r603Confirm="R603_RESTORE"
                    }){Text("R603 ayrılan verileri geri getir — silme yok")}
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;ModuleInstallOperations.startR566Batch(context,"R603_PREVIEW")
                    }){Text("R603 kalıcı tasfiye — tam kanıt önizlemesi")}
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;r603RuntimeAttested=false;r603Confirm="R603_APPLY"
                    }){Text("R603 eski aday ve yarım Expo karantinasını kalıcı sil")}
                }
                if(r540Selected==R564StorageAudit.STAGE)TextButton(enabled=!busy && !preparing,onClick={
                    r540Confirm=false
                    ModuleInstallOperations.startR564StorageAudit(context,requireNotNull(r540Selected))
                }){Text("R564 birleşik depolama geçiş denetimi — silme yok")}
                if(r540Selected==R564StorageAudit.STAGE){
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;ModuleInstallOperations.startR566Batch(context,"RETIRE_PREVIEW")
                    }){Text("R573 eski iki aday — tasfiye sırası önizlemesi")}
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;r573ReleaseConfirm=true
                    }){Text("R573 eski prova referansını arşivle ve bırak")}
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;r574HoldConfirm="HOLD_OLD"
                    }){Text("R574 eski iki adayı geri alınabilir olarak ayır")}
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;r574HoldConfirm="RESTORE_OLD"
                    }){Text("R574 ayrılan adayları eski yollarına geri getir")}
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;r574HoldConfirm="RECOVER_LEGACY_HOLD"
                    }){Text("R602 yarım kalan eski ayırmayı geri al — silme yok")}
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;ModuleInstallOperations.startR566Batch(context,"FINAL_PREVIEW")
                    }){Text("R576 kalıcı tasfiye — tam kanıt önizlemesi")}
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;r576RuntimeAttested=false;r576FinalConfirm=true
                    }){Text("R576 eski iki adayı kalıcı sil")}
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;ModuleInstallOperations.startR566Batch(context,"PREVIEW")
                    }){Text("R566 yarım kalan karantina tasfiye önizlemesi")}
                    TextButton(enabled=!busy && !preparing,onClick={
                        r540Confirm=false;r566RetireConfirm=true
                    }){Text("R566 önizlenen karantinayı tasfiye et")}
                }
                if(r540Selected==R564StorageAudit.STAGE)TextButton(enabled=!busy && !preparing,onClick={
                    r540Confirm=false;r565CompressConfirm=true
                }){Text("R565 R563 kanıtı korumalı sıkıştırma")}
                TextButton(enabled=!busy && !preparing && r540Stages.isNotEmpty(),onClick={
                    r540Confirm=false;r553CompressConfirm=true
                }){Text("6 GB hedefi — doğrulanmış ortak nesneleri sıkıştır")}
                val gc=r549GcPreview
                if(gc!=null && gc.plan.candidates.isNotEmpty())TextButton(enabled=!busy && !preparing,onClick={
                    r540Confirm=false;r549GcConfirm=gc
                }){Text("Denetlenen "+gc.plan.candidates.size+" nesneyi temizle")}
            }
            OutlinedButton(enabled=!busy && !preparing,onClick={r605TestSection=if(r605TestSection=="setup")"" else "setup"},modifier=Modifier.fillMaxWidth()){
                Text("Kurulum seçenekleri "+if(r605TestSection=="setup")"−" else "+")
            }
            if(r605TestSection=="setup")Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(2.dp)){
                Text("Yalnız tanılama: eksik imzalı/sabit paketler ve kilitli proje bağımlılıkları hazırlanır. Mobil veri kullanılabilir; mevcut motorlar etkin kalır.")
                if(r540Stages.isNotEmpty())Row(verticalAlignment=Alignment.CenterVertically) {
                    RadioButton(selected=r540Fresh,onClick={r540Fresh=true;r540Selected=null})
                    Text("Eski adayları koru, yeni aday oluştur")
                }
                if(r540Fresh && (r540Stages.size==2 || r540Stages==listOf(R564StorageAudit.STAGE)))Row(verticalAlignment=Alignment.CenterVertically){
                    Checkbox(r557StorageMigration,{r557StorageMigration=it})
                    Text(if(r540Stages.size==1)"R578 ortak depo geçişi: eski iki adayın tamamlanmış tasfiye kaydı gerekir. Korunan adayın yanında sıfırdan, bağışçı kökü kullanmadan yeni aday oluştur. Geçici alan artar." else "R557 ortak depo geçişi: iki eski adayı koru, yeterli alan varsa tek ek aday oluştur. Geçici alan artar; silme ve etkinleştirme yok.")
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(r540SdkConsent,{r540SdkConsent=it});Text("Android SDK lisansını kabul ediyorum")
                }
                if(r540Selected!=null)Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(r545RetryExpo,{r545RetryExpo=it})
                    Text("R562: Mevcut aday kimliğini güvenli doğrula; yarım kalan motorları silmeden ayır, yalnız eksikleri hazırla.")
                }
            }
        }},
        confirmButton={if(r605TestSection=="setup")TextButton(enabled=!busy && !preparing && r540SdkConsent && (r540Stages.isEmpty() || r540Selected!=null || r540Fresh),onClick={
            r540Confirm=false
            DownloadNetwork.allowMobileOnce()
            ModuleInstallOperations.startR540Prefetch(context,r540Selected,r540SdkConsent,if(r540Fresh)r540Stages.toList() else null,retryInterruptedExpo=r540Selected!=null && r545RetryExpo,storageMigration=r540Fresh && r557StorageMigration)
        }){Text(if(r540Fresh)"Yeni aday oluştur" else if(r540Stages.isEmpty())"Hazırla" else "Seçilen adayı sürdür")}else TextButton(onClick={r540Confirm=false}){Text("Kapat")}},
        dismissButton={if(r605TestSection=="setup")TextButton(onClick={r540Confirm=false}){Text("Vazgeç")}})
    if(r541HistoryOpen)AlertDialog(onDismissRequest={r541HistoryOpen=false},
        title={Text("Doğrulanmış test arşivleri")},
        text={LazyColumn(Modifier.heightIn(max=420.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            items(r541History,key={it}){name->
                Column {
                    val kind=when{
                        R568ArtifactHistory.isWeb(name)->"Node + Rust + Android + Windows (APK/EXE ZIP)"
                        R568ArtifactHistory.isNew(name)->"Yeni APK bağımsız tam kabul"
                        name.startsWith("R541-expo-")->"Expo APK + AAB"
                        name.startsWith("R541-python-")->"Python APK + AAB"
                        name.startsWith("R541-target-")->"Node / Rust JNI"
                        else->"Tam çıktı matrisi"
                    }
                    Text(kind,style=MaterialTheme.typography.titleSmall)
                    Text(name,style=MaterialTheme.typography.bodySmall)
                    TextButton(enabled=!busy && !r541Exporting && r541Pending==null,onClick={
                        r541HistoryOpen=false;r541Pending=name;r541Save.launch(R568ArtifactHistory.displayName(name))
                    }){Text("ZIP dışarı aktar")}
                    for(apkPath in R568ArtifactHistory.apkPaths(name)){
                    Text(R541ArtifactExport.apkDisplayName(apkPath),style=MaterialTheme.typography.bodyMedium)
                    TextButton(
                        enabled=!busy && !r554Installing && !r541Exporting && r541Pending==null && r554ApkPendingArchive==null,onClick={
                        r541HistoryOpen=false;r554Installing=true
                        scope.launch{
                            try{
                                if(!context.packageManager.canRequestPackageInstalls()){
                                    r541Status="Android ayarlarında AppForge için bilinmeyen uygulama yükleme iznini açın; ardından tekrar seçin."
                                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        android.net.Uri.parse("package:"+context.packageName)))
                                }else{
                                    val apk=withContext(Dispatchers.IO){
                                        val job=currentCoroutineContext()
                                        R554DiagnosticApk.prepare(context,name,apkPath){job.ensureActive()}
                                    }
                                    val uri=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".fileprovider",apk)
                                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply{
                                        setDataAndType(uri,"application/vnd.android.package-archive")
                                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        clipData=android.content.ClipData.newRawUri("AppForge test APK",uri)
                                    })
                                    r541Status="APK doğrulandı; Android kurulum ekranı açıldı. Kurulum ve çalışma sonucu henüz doğrulanmadı."
                                }
                            }catch(e:CancellationException){throw e}
                             catch(e:Exception){r541Status="Test APK kurulumu başlatılamadı: "+e.javaClass.simpleName}
                            finally{r554Installing=false}
                        }
                    }){Text("APK kur")}
                    TextButton(enabled=!busy && !r554Installing && !r541Exporting && r541Pending==null &&
                        r554ApkPendingArchive==null,onClick={
                        r541HistoryOpen=false;r554ApkPendingArchive=name;r554ApkPendingPath=apkPath
                        r554ApkSave.launch(R541ArtifactExport.apkDisplayName(apkPath))
                    }){Text("APK dışarı aktar")}
                    }
                }
            }
        }},confirmButton={TextButton(onClick={r541HistoryOpen=false}){Text("Kapat")}})
    r603Confirm?.let{mode->
        AlertDialog(onDismissRequest={r603Confirm=null;r603RuntimeAttested=false},
            title={Text(when(mode){"R603_HOLD"->"R603 geri alınabilir ayırma";"R603_RESTORE"->"R603 özgün konumlara geri getir";else->"R603 kalıcı tasfiye"})},
            text={Column{
                Text(when(mode){
                    "R603_HOLD"->"R602C tarihsel 10/10 ve 15/15 kanıtı, tam kök ve içerik SHA-256 doğrulaması gerekir. Yalnız eski aday ile PREPARING kayıtlı tek Expo karantinası silinmeden ayrılır. Ortak nesneler korunur."
                    "R603_RESTORE"->"Ayırma sırasında kanıtlanan içerik özgün yollarına geri taşınır. Kalıcı silme başladıysa geri alma engellenir."
                    else->"Geri alınamaz. R603 ayırma sonrası taze tam kabul ZIP'ini cihazlarda sınayın, R603 önizleme yapın ve telefonu yeniden başlatın. Yalnız doğrulanmış eski aday ve yarım Expo karantinası silinir. Kısmen silinmiş ağaçlar otomatik silinmez."
                })
                if(mode=="R603_APPLY")Row{Checkbox(r603RuntimeAttested,{r603RuntimeAttested=it});Text("Yeni ZIP çıktılarının tümünü fiziksel olarak sınadım; eski adayı ve yarım Expo karantinasını kalıcı silmeyi onaylıyorum.")}
            }},
            confirmButton={TextButton(enabled=!busy && !preparing && (mode!="R603_APPLY" || r603RuntimeAttested),onClick={
                r603Confirm=null;r603RuntimeAttested=false;ModuleInstallOperations.startR566Batch(context,mode)
            }){Text("Onayla ve doğrula")}},
            dismissButton={TextButton(onClick={r603Confirm=null;r603RuntimeAttested=false}){Text("Vazgeç")}})
    }
    if(r576FinalConfirm)AlertDialog(onDismissRequest={r576FinalConfirm=false},
        title={Text("Eski iki aday kalıcı olarak silinecek")},
        text={Column{
            Text("Bu işlem geri alınamaz. Önce R574 ile ayırın, ağlar kapalıyken R567 tam kabulü yeniden çalıştırın, yeni çıktıları cihazda sınayın, R576 önizlemesini yapın ve telefonu yeniden başlatın. Yalnız iki eski aday silinir. Ortak nesneler ve çalışan aday korunur. Kesinti olursa aynı onayla tamamen silinmiş adaylar ve bütünlüğü değişmemiş kalan adaylar için güvenli devam mümkündür. Kısmen silinmiş içerik korumalı kalır.")
            Row{Checkbox(r576RuntimeAttested,{r576RuntimeAttested=it});Text("Yeni çıktıları fiziksel olarak doğruladım ve eski iki adayı kalıcı silmeyi onaylıyorum.")}
        }},
        confirmButton={TextButton(enabled=r576RuntimeAttested && !busy && !preparing,onClick={
            r576FinalConfirm=false;r576RuntimeAttested=false;ModuleInstallOperations.startR566Batch(context,"FINAL_APPLY")
        }){Text("Kalıcı sil")}},
        dismissButton={TextButton(onClick={r576FinalConfirm=false}){Text("Vazgeç")}})
    r574HoldConfirm?.let{mode->
        AlertDialog(onDismissRequest={r574HoldConfirm=null},
            title={Text(if(mode=="HOLD_OLD")"Eski iki adayı geri alınabilir ayır" else if(mode=="RECOVER_LEGACY_HOLD")"Eski ayırma kanıtını koruyarak geri al" else "Ayrılan adayları geri getir")},
            text={Text(if(mode=="HOLD_OLD")"Yeni APK'nın tam matris ve 15 çıktı kanıtı, boş prova/üretim seçimi ve kesin bağımlılık sırası doğrulanır. İki eski aday silinmeden ayrı koruma alanına taşınır; bu işlem depolama kazandırmaz. Koruma alanı varken yeni aday hazırlığı ve ortak nesne tasfiyesi engellenir." else if(mode=="RECOVER_LEGACY_HOLD")"Eski mühür uyuşmazlığı geçerli kabul edilmez. Eski plan ve gözlenen SHA-256 değerleri kalıcı kayda alınır. Yalnız ayrılmış adaylar özgün konumlarına taşınır ve taşımadan önceki gözlenen içerik doğrulanır. Dosya silinmez. Yeni APK ile taze R567 ve yeni ayırma onayı gerekir." else "Ayrılan adaylar özgün yollarına ters bağımlılık sırasıyla geri taşınır. Dosya silinmez ve üretim seçimi değişmez.")},
            confirmButton={TextButton(enabled=!busy && !preparing,onClick={
                r574HoldConfirm=null;ModuleInstallOperations.startR566Batch(context,mode)
            }){Text("Onayla ve doğrula")}},
            dismissButton={TextButton(onClick={r574HoldConfirm=null}){Text("Vazgeç")}})
    }
    if(r573ReleaseConfirm)AlertDialog(onDismissRequest={r573ReleaseConfirm=false},
        title={Text("Eski prova geri alma referansını bırak")},
        text={Text("Yeni APK'nın R567 tam matris ve 15 çıktı arşivi yeniden doğrulanır. Yalnız eski karışık adayın prova geri alma işaretçisi arşivlenip kaldırılır. Eski prova geri alma seçeneği artık görünmez; motor dosyaları ve üretim seçimi silinmez/değişmez.")},
        confirmButton={TextButton(enabled=!busy && !preparing,onClick={
            r573ReleaseConfirm=false;ModuleInstallOperations.startR566Batch(context,"RELEASE_REHEARSAL")
        }){Text("Doğrula, arşivle ve bırak")}},
        dismissButton={TextButton(onClick={r573ReleaseConfirm=false}){Text("Vazgeç")}})
    if(r566RetireConfirm)AlertDialog(onDismissRequest={r566RetireConfirm=false},
        title={Text("Yarım kalan karantinayı kalıcı sil")},
        text={Text("Yeni APK'nın bağımsız tam matris ve 15 çıktı kanıtı gerekir. Yalnız önceki açılışta tam içerik SHA-256 ile önizlenen PREPARING kayıtlı, R563 kabul adayındaki yarım kurulum kopyaları silinir. Telefon önizlemeden sonra yeniden başlatılmış olmalıdır. Silme geri alınamaz. Doğrulanmış, bilinmeyen ve bağışçı adaylar korunur.")},
        confirmButton={TextButton(enabled=!busy && !preparing,onClick={
            r566RetireConfirm=false;ModuleInstallOperations.startR566Batch(context,"APPLY")
        }){Text("Onayla ve sil")}},
        dismissButton={TextButton(onClick={r566RetireConfirm=false}){Text("Vazgeç")}})
    if(r565CompressConfirm)AlertDialog(onDismissRequest={r565CompressConfirm=false},
        title={Text("R565 doğrulanmış ortak nesne sıkıştırması")},
        text={Text("R563 tarihsel kanıtı önce ve sonra doğrulanır. Yalnız mevcut ortak nesneler kayıpsız yeniden kodlanır. Karantina, motor kökleri, arşivler ve seçim korunur.")},
        confirmButton={TextButton(enabled=!busy && !preparing,onClick={
            r565CompressConfirm=false;ModuleInstallOperations.startR565StorageMaintenance(context)
        }){Text("Doğrula ve sıkıştır")}},
        dismissButton={TextButton(onClick={r565CompressConfirm=false}){Text("Vazgeç")}})
    if(r553CompressConfirm)AlertDialog(onDismissRequest={r553CompressConfirm=false},
        title={Text("Kayıpsız ortak nesne sıkıştırması")},
        text={Text("Mevcut mühürlü kökler, karantina, arşivler ve seçim korunur. Yalnız doğrulanmış içerik adresli nesnelerin kodlaması atomik olarak değiştirilir. 6 GB bir hedeftir; ölçüm sonucu raporlanır.")},
        confirmButton={TextButton(enabled=!busy && !preparing,onClick={
            r553CompressConfirm=false;ModuleInstallOperations.startR553StorageOptimization(context)
        }){Text("Doğrula ve sıkıştır")}},
        dismissButton={TextButton(onClick={r553CompressConfirm=false}){Text("Vazgeç")}})
    r549GcConfirm?.let{approved->
        AlertDialog(onDismissRequest={r549GcConfirm=null},
            title={Text("Sahipsiz aday nesneleri sil")},
            text={Text(approved.plan.candidates.size.toString()+" doğrulanmış nesne, "+approved.bytes+
                " mantıksal bayt. Kalıcı silme öncesi tüm referanslar tekrar denetlenir. Aktif/geri alma motorları ve ortak arşivler korunur. Plan değişirse işlem başlamaz.")},
            confirmButton={TextButton(enabled=!busy && !preparing && r549GcPreview===approved,onClick={
                r549GcConfirm=null;ModuleInstallOperations.startR549ObjectApply(context,approved)
            }){Text("Doğrula ve sil")}},
            dismissButton={TextButton(onClick={r549GcConfirm=null}){Text("Vazgeç")}})
    }
    if(r550Dialog)AlertDialog(onDismissRequest={r550Dialog=false},
        title={Text("AppForge Teşhis Merkezi")},
        text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Yerel, salt okunur teşhis. Ölçülmeyen değerler hazır veya sağlıklı sayılmaz.")
            Text(r550Report.orEmpty(),style=MaterialTheme.typography.bodySmall)
            if(r550ExportStatus.isNotBlank())Text(r550ExportStatus)
            OutlinedButton(enabled=!r550Exporting && r550Report!=null,onClick={
                r550Save.launch("AppForge-Diagnostics-"+System.currentTimeMillis()+".zip")
            }){Text("Teşhis ZIP dışarı aktar")}
        }},
        confirmButton={TextButton(onClick={r550Report?.let{ModuleInstallOperations.queueCrashDiagnostic(it,false)};r550Dialog=false}){Text("Raporu kopyala")}},
        dismissButton={TextButton(onClick={r550Dialog=false}){Text("Kapat")}})
    val problem=journalError.ifBlank{detail}
    if(problem.isNotBlank()) AlertDialog(onDismissRequest={detail=""},title={Text("Kurulum bildirimi")},
        text={Text(problem)},confirmButton={TextButton(onClick={detail="";ModuleInstallOperations.journalError.value=""}){Text("Kapat")}})
    Scaffold(containerColor=Color.Black){padding->
        LazyColumn(modifier=Modifier.fillMaxSize().padding(padding),
            contentPadding=PaddingValues(horizontal=16.dp,vertical=12.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if(BuildConfig.DEBUG && !firstRun && project==null && android.os.Build.SUPPORTED_ABIS.contains("arm64-v8a"))item(key="r540-archive-delta") {
                Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(r540Prefetch) {
                        val done=r540OfflineProgress
                        if(done==null)LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
                        else LinearProgressIndicator(progress={(done/10f).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                        Text("Geçen süre: "+R540OperationTiming.format(elapsedSeconds*1000L),style=MaterialTheme.typography.bodySmall)
                    } else {
                        Button(enabled=recovered && inspectionComplete && !busy && !preparing && !prefetchBusy && !recoveryBusy && chosen==null && !r540Inspecting,
                            onClick={
                                r540Inspecting=true
                                scope.launch {
                                    try {
                                        val candidates=withContext(Dispatchers.IO){
                                            val ids=R540MigrationStage.existingStageIds(context)
                                            ids to ids.associateWith{R540MigrationStage.expoStageLabel(context,it)}
                                        }
                                        r540Stages=candidates.first;r547StageLabels=candidates.second
                                        r540Selected=null;r540Fresh=false;r557StorageMigration=false;r540SdkConsent=false;r545RetryExpo=false;r605TestSection=if(r540Stages.isEmpty())"setup" else "";r540Confirm=true
                                    } catch(e:Exception){detail="R540 aday listesi doğrulanamadı."}
                                    finally {r540Inspecting=false}
                                }
                            },modifier=Modifier.fillMaxWidth()){Text("Motor testleri")}
                    }
                    if(!busy)OutlinedButton(enabled=!r550Reading && !preparing && !r550Exporting,onClick={
                        r550Reading=true;r550ExportStatus=""
                        scope.launch{
                            try{
                                val report=withContext(Dispatchers.IO){R550Diagnostics.report(context.applicationContext)}
                                r550Report=report;r550Dialog=true
                                ModuleInstallOperations.queueCrashDiagnostic(report,false)
                            }catch(e:CancellationException){throw e}
                             catch(e:Exception){detail="Teşhis merkezi: "+e.javaClass.simpleName}
                            finally{r550Reading=false}
                        }
                    },modifier=Modifier.fillMaxWidth()){Text(if(r550Reading)"Teşhis hazırlanıyor" else "Teşhis merkezi")}
                    if(r540Result.isNotBlank())Text(r540Result,style=MaterialTheme.typography.bodySmall)
                    if(!busy && !r540Prefetch && (r540Evidence.isNotBlank() || r541Latest!=null || r541History.isNotEmpty())){
                        OutlinedButton(onClick={r605ReportOpen=!r605ReportOpen},modifier=Modifier.fillMaxWidth()){
                            Text(if(r605ReportOpen)"Test sonuçlarını gizle" else "Test sonuçları")
                        }
                        if(r605ReportOpen)Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                            if(r540Evidence.isNotBlank() && !r540Prefetch)OutlinedButton(onClick={
                                r540ClipboardStatus=runCatching{
                                    val clipboard=requireNotNull(context.getSystemService(android.content.ClipboardManager::class.java))
                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("R540 raporu",r540Evidence))
                                    ModuleInstallOperations.r540PendingClipboard.value?.takeIf{it.report==r540Evidence}
                                        ?.let(ModuleInstallOperations::acknowledgeR540Clipboard)
                                    "R540 raporu panoya kopyalandı."
                                }.getOrElse{"Panoya kopyalanamadı."}
                            },modifier=Modifier.fillMaxWidth()){Text("R540 raporunu kopyala")}
                            if(r540ClipboardStatus.isNotBlank() && !r540Prefetch)Text(r540ClipboardStatus,style=MaterialTheme.typography.bodySmall)
                            if(!busy && r541Latest!=null)OutlinedButton(enabled=!r541Exporting && r541Pending==null,onClick={
                                val name=requireNotNull(r541Latest)
                                r541Pending=name
                                r541Save.launch(R568ArtifactHistory.displayName(name))
                            },modifier=Modifier.fillMaxWidth()){Text("Test ZIP dosyasını dışarı aktar")}
                            if(!busy && r541Latest!=null)Text(requireNotNull(r541Latest),style=MaterialTheme.typography.bodySmall)
                            if(!busy && r541History.isNotEmpty())OutlinedButton(enabled=!r541Exporting && r541Pending==null,onClick={
                                r541HistoryOpen=true
                            },modifier=Modifier.fillMaxWidth()){Text("Test çıktı geçmişi ("+r541History.size+")")}
                            if(r541Status.isNotBlank() && !busy)Text(r541Status,style=MaterialTheme.typography.bodySmall)
                        }
                    }
                    if(r541HtmlBusy)LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
                    if(r541HtmlStatus.isNotBlank() && !busy)Text(r541HtmlStatus,style=MaterialTheme.typography.bodySmall)
                }
            }
            items(OfflineModules.all,key={it.id.name}) { module ->
                val id=module.id
                val running=busy && installTarget==id
                val installed=!running && ready[id]==true
                val event=if(running) liveProgress else events[id]
                val protected=id in protectedModules
                val supported=id in setOf(OfflineModuleId.FAST_HTML,OfflineModuleId.WINDOWS_PORTABLE,OfflineModuleId.LINUX_RUNTIME) ||
                    (com.appforge.studio.BuildConfig.DEBUG && DeviceBuildRuntimeV3.platformError()==null)
                val canInstall=recovered && inspectionComplete && chosen==null &&
                    !installed && !protected && !busy && !preparing && !prefetchBusy && !recoveryBusy && supported
                R66ModuleRow(module=module,installed=installed,running=running,
                    scanning=!inspectionComplete && !running && !installed,
                    blocked=protected || !supported, event=event,
                    enabled=canInstall || running || (installed && id==OfflineModuleId.WINDOWS_PORTABLE),
                    onClick={
                        when {
                            running -> actionDialog=id
                            installed && id==OfflineModuleId.WINDOWS_PORTABLE -> windowsTestDialog=true
                            canInstall -> {
                                selectedName=id.name
                                installPlan=null
                                sdkConsent=false
                                chosen=id
                            }
                        }
                    },
                    onError={actionDialog=id})
            }
            if(project!=null && (!FastHtmlApkPolicy.isCandidate(project) || RustProjectPolicy.hasRust(project)))
                item { ProjectDependencyPreparationCard(project,onRustPrepared) }
            if(firstRun)item {
                Button(onClick={onFirstRunComplete?.invoke(true)},modifier=Modifier.fillMaxWidth()) {
                    Text("Araç indirmeden devam et",textAlign=TextAlign.Center)
                }
            }
        }
    }
}


@Composable private fun WindowsModuleSmokeCard() {
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    var smoke by remember{mutableStateOf<java.io.File?>(null)}
    var busy by remember{mutableStateOf(false)}
    var detail by remember{mutableStateOf("")}
    val save=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        if(uri!=null && smoke?.isFile==true)scope.launch {
            detail=withContext(Dispatchers.IO){runCatching {context.contentResolver.openOutputStream(uri,"w")!!.use{output->smoke!!.inputStream().use{it.copyTo(output)}}}.fold({"Windows test dosyası kaydedildi; fiziksel Windows'ta açın."},{"Kaydetme hatası: ${it.message}"})}
        }
    }
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Button(enabled=!busy && !ModuleInstallOperations.busy.value,onClick={busy=true;scope.launch {
            runCatching {WindowsPortableExePackager.createAcceptanceSmoke(context){}}.onSuccess{smoke=it;detail="Cihaz-local test EXE'si oluşturuldu; Windows çalışması henüz doğrulanmadı."}.onFailure{detail=it.message?:"EXE testi başarısız"};busy=false
        }}){Text("CİHAZ EXE KABUL DOSYASI OLUŞTUR")}
        if(smoke?.isFile==true)OutlinedButton(onClick={save.launch("AppForge-Windows-Smoke.exe")}){Text("WINDOWS TEST EXE'SİNİ KAYDET")}
        if(detail.isNotBlank())Text(detail)
    }
}

private fun ModulePhase.turkishLabel():String = when(this) {
    ModulePhase.RESOLVING -> "Bağımlılıklar hesaplanıyor"
    ModulePhase.STORAGE_CHECK -> "Depolama kontrol ediliyor"
    ModulePhase.AWAITING_CONSENT -> "Kullanıcı onayı bekleniyor"
    ModulePhase.CONNECTING -> "Bağlantı hazırlanıyor"
    ModulePhase.DOWNLOADING -> "İndiriliyor"
    ModulePhase.VERIFYING -> "Bütünlük doğrulanıyor"
    ModulePhase.EXTRACTING -> "Arşiv açılıyor"
    ModulePhase.INSTALLING -> "Kuruluyor"
    ModulePhase.PREPARING -> "Bağımlılıklar hazırlanıyor"
    ModulePhase.OFFLINE_TEST -> "Çevrimdışı kontrol ediliyor"
    ModulePhase.READY -> "Hazır"
    ModulePhase.REMOVING -> "Kaldırma doğrulanıyor"
    ModulePhase.REMOVED -> "Kaldırıldı"
    ModulePhase.ROLLING_BACK -> "Önceki generation'a dönülüyor"
    ModulePhase.PAUSED -> "Duraklatıldı"
    ModulePhase.WAITING_CONNECTION -> "Bağlantı bekleniyor; yeniden deneyin"
    ModulePhase.RECONNECTING -> "Yeniden bağlanıyor"
    ModulePhase.CANCELED -> "İptal edildi"
    ModulePhase.ERROR -> "Hata oluştu"
}

@Composable private fun ModuleCompactHeader(title:String,verified:Boolean,expanded:Boolean,onDetails:()->Unit) {
    Column {
        Text(title,style=MaterialTheme.typography.titleMedium)
        Text(if(verified)"Doğrulanmış kurulum" else "Kurulum doğrulanmadı",style=MaterialTheme.typography.bodySmall)
        TextButton(onClick=onDetails,modifier=Modifier.heightIn(min=48.dp)){Text(if(expanded)"Ayrıntıları kapat" else "Ayrıntıları aç")}
    }
}
