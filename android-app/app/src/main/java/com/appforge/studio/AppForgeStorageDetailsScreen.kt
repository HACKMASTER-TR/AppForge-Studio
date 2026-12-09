package com.appforge.studio

import android.app.usage.StorageStatsManager
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import com.appforge.studio.build.R69StorageInventory
import com.appforge.studio.build.R70SharedArchives
import com.appforge.studio.build.BuildModuleUsage
import com.appforge.studio.build.OfflineModules
import com.appforge.studio.build.OfflineModuleId
import java.io.File

private data class AppForgeMeasuredStorage(
    val app:Long?,val data:Long?,val cache:Long?,val total:Long?,
    val diskTotal:Long,val diskFree:Long
)

/** Read-only own-package statistics. No usage-access, all-files or deletion grant. */
@Composable
internal fun AppForgeStorageDetailsScreen(onBack:()->Unit) {
    val context=LocalContext.current
    var report by remember { mutableStateOf<AppForgeMeasuredStorage?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) {
        error=null
        try {
            report=withContext(Dispatchers.IO) {
                val disk=StatFs(context.filesDir.absolutePath)
                val stats=runCatching {
                    val service=context.getSystemService(StorageStatsManager::class.java)
                        ?:throw IllegalStateException("StorageStatsManager unavailable")
                    service.queryStatsForPackage(StorageManager.UUID_DEFAULT,
                        context.packageName,Process.myUserHandle())
                }.getOrNull()
                AppForgeMeasuredStorage(stats?.appBytes,stats?.dataBytes,
                    stats?.cacheBytes,stats?.let {it.appBytes+it.dataBytes},
                    disk.totalBytes,disk.availableBytes)
            }
        } catch(e:Exception) { error="Depolama istatistikleri okunamadı." }
    }
    fun amount(value:Long?):String = if(value==null)"Ölçülemedi"
        else "%.2f GB".format(java.util.Locale.US,value/1000000000.0)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        TextButton(onClick=onBack){Text("← Ayarlara dön")}
        Text("AppForge Studio • Depolama",style=MaterialTheme.typography.titleLarge)
        Text("Android sisteminin yalnızca AppForge paketine ait ölçümleri. Önbellek veri boyutunun içinde bulunabilir.",
            style=MaterialTheme.typography.bodySmall)
        val r=report
        if(r==null)LinearProgressIndicator(Modifier.fillMaxWidth()) else {
            AppForgeStorageRow("Uygulama",amount(r.app))
            AppForgeStorageRow("Veri",amount(r.data))
            AppForgeStorageRow("Önbellek",amount(r.cache))
            HorizontalDivider()
            AppForgeStorageRow("Toplam kullanılan",amount(r.total))
            AppForgeStorageRow("Toplam disk",amount(r.diskTotal))
            AppForgeStorageRow("Kullanılabilir disk",amount(r.diskFree))
            if(r.app==null)Text("Sistem paket istatistikleri bu cihazda erişilebilir değil; rakam uydurulmadı.",
                style=MaterialTheme.typography.bodySmall)
        }
        error?.let {Text(it,color=MaterialTheme.colorScheme.error)}
        OutlinedButton(onClick={refresh++}) {Text("Yeniden ölç")}
        OutlinedButton(onClick={
            val value=com.appforge.studio.build.R516BuildJournal.latestReport(context)
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("Derleme aşama raporu",value))
        },modifier=Modifier.fillMaxWidth()){Text("Son derleme aşama raporunu kopyala")}
        HorizontalDivider()
        R69StorageAnalysis()
        HorizontalDivider()
        R70ArchiveOptimization(onComplete={refresh++})
        HorizontalDivider()
        R70ArchiveOptimization(onComplete={refresh++},r72=true)
        HorizontalDivider()
        R70ArchiveOptimization(onComplete={refresh++},r75=true)
        HorizontalDivider()
        R73GuestArchiveAnalysis()
        HorizontalDivider()
        R74GuestArchiveOptimization(onComplete={refresh++})
        HorizontalDivider()
        R76AptAnalysis()
        HorizontalDivider()
        R78BSealDiagnosis()
        HorizontalDivider()
        R78CTmpDiagnosis()
        HorizontalDivider()
        R78DTmpRecoveryPanel()
        HorizontalDivider()
        R78ECombinedPanel()
        HorizontalDivider()
        R79R86IntegratedPanel()
        HorizontalDivider()
        R87PersistentPanel(onComplete={refresh++})
        HorizontalDivider()
        R88ProjectMatrixPanel(onComplete={refresh++})
        if (com.appforge.studio.BuildConfig.DEBUG) {
            R539DeviceEvidencePanel()
            HorizontalDivider()
            R544StageStoragePanel()
        }
        Text("Analiz salt okunurdur. Arşiv birleştirme yalnızca açık onayla, doğrulanmış host kopyaları üzerinde çalışır.",
            style=MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AppForgeStorageRow(label:String,value:String) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Text(label);Text(value)
    }
}


@Composable
private fun R69StorageAnalysis() {
    val context=LocalContext.current
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var scanProgress by remember { mutableStateOf<R69StorageInventory.Progress?>(null) }
    var report by remember { mutableStateOf<R69StorageInventory.Report?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        if(request<=0)return@LaunchedEffect
        running=true;error=null;report=null;scanProgress=null
        try {
            report=withContext(Dispatchers.IO) {
                val job=currentCoroutineContext()
                fun checkpoint() {
                    job.ensureActive()
                    check(!ModuleInstallOperations.busy.value && BuildModuleUsage.mutationBlockedReason()==null) {
                        "Etkin derleme veya kurulum var; analiz durduruldu."
                    }
                }
                checkpoint()
                R69StorageInventory.scan(File(context.applicationInfo.dataDir),
                    canceled={checkpoint()},progress={scanProgress=it})
            }
        } catch(e:CancellationException){throw e}
          catch(e:Exception){error="Analiz tamamlanamadı: "+(e.message?:"Okuma hatası")}
        finally{running=false}
    }
    fun gb(n:Long)="%.2f GB".format(java.util.Locale("tr","TR"),n/1_000_000_000.0)
    fun label(name:String)=OfflineModuleId.entries.firstOrNull { it.name==name }?.let { OfflineModules.spec(it).title } ?:name
    Text("Gelişmiş depolama analizi",style=MaterialTheme.typography.titleMedium)
    Text("Yalnızca uygulamanın özel alanını okur. 1 MiB ve üzeri araç dosyalarında SHA-256 ile içerik tekrarı araştırılır. Proje içeriği hash'lenmez.",
        style=MaterialTheme.typography.bodySmall)
    if(running) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        scanProgress?.let { p ->
            Text(if(p.hashing)"Doğrulanan dosya verisi: "+gb(p.hashedBytes) else "Taranan öğe: "+p.entries,
                style=MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(onClick={request=0}){Text("Analizi durdur")}
    } else Button(onClick={request=(request+1).coerceAtLeast(1)},modifier=Modifier.fillMaxWidth()){
        Text(if(report==null)"Depolamayı analiz et" else "Yeniden analiz et")
    }
    error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
    report?.let { r ->
        AppForgeStorageRow("Mantıksal dosya boyutu",gb(r.logicalBytes))
        AppForgeStorageRow("Dosya sayısı",r.files.toString())
        AppForgeStorageRow("Symlink (izlenmedi)",r.links.toString())
        AppForgeStorageRow("Ayrılmış blok toplamı",r.allocatedBlockSum?.let{gb(it)}?:"Ölçülemedi / kısmi")
        Text("Blok toplamı ortak reflink/hardlink alanını birden fazla sayabilir.",style=MaterialTheme.typography.bodySmall)
        Text("Modül ve alan",style=MaterialTheme.typography.titleSmall)
        r.byOwner.forEach { AppForgeStorageRow(label(it.name),gb(it.bytes)) }
        Text("Veri türüne göre",style=MaterialTheme.typography.titleSmall)
        r.byCategory.forEach { AppForgeStorageRow(it.name,gb(it.bytes)) }
        Text("İçerik tekrarı analizi",style=MaterialTheme.typography.titleSmall)
        AppForgeStorageRow("Tekrarlı içerik grupları",r.duplicateGroups.toString())
        AppForgeStorageRow("Mantıksal fazla kopyalar",gb(r.logicalExtraBytes))
        AppForgeStorageRow("Hash okunan veri",gb(r.hashedBytes))
        Text("Bu rakam silinebilir alan veya fiziksel tasarruf değildir. Kopyaların sahipliği, bağımlılıkları ve fiziksel blok paylaşımı ayrıca incelenmelidir.",
            style=MaterialTheme.typography.bodySmall)
        if(r.incomplete)Text("Kısmi analiz: "+r.skipped+" öğe atlandı veya tarama sınırına ulaşıldı.",color=MaterialTheme.colorScheme.error)
        if(r.identityUnknown)Text("Bazı inode kimlikleri okunamadı; bağlantılı kopyalar ayrı sayılmış olabilir.",style=MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick={
            val summary=buildString {
                appendLine("AppForge R69 — salt okunur depolama analizi")
                appendLine("Mantıksal toplam: "+gb(r.logicalBytes))
                appendLine("Blok toplamı: "+(r.allocatedBlockSum?.let{gb(it)}?:"ölçülemedi"))
                appendLine("Dosyalar: "+r.files+" | Symlink: "+r.links)
                appendLine("Modüller:");r.byOwner.forEach { appendLine(label(it.name)+": "+gb(it.bytes)) }
                appendLine("Veri türleri:");r.byCategory.forEach { appendLine(it.name+": "+gb(it.bytes)) }
                appendLine("Tekrar grubu: "+r.duplicateGroups+" | Mantıksal fazla kopya: "+gb(r.logicalExtraBytes))
                appendLine("Hash okunan: "+gb(r.hashedBytes)+" | Kısmi: "+r.incomplete+" | Atlanan: "+r.skipped+" | Inode belirsiz: "+r.identityUnknown)
                appendLine("En büyük tekrar grupları (en fazla 20; dosya yolları yok):")
                r.duplicates.forEach { appendLine(it.copies.toString()+" x "+gb(it.bytesPerFile)+" | "+it.owners.joinToString{label(it)}) }
                appendLine("Fiziksel tasarruf veya silme izni değildir.")
            }
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge depolama raporu",summary))
        },modifier=Modifier.fillMaxWidth()){Text("Analiz raporunu kopyala")}
        OutlinedButton(onClick={
            val detail=buildString {
                appendLine("AppForge R71 — ortak çalışma ortamı ön kontrolü")
                appendLine("Toplam: "+gb(r.logicalBytes)+" | Fazla kopya: "+gb(r.logicalExtraBytes))
                appendLine("Kısmi: "+r.incomplete+" | Atlanan: "+r.skipped+" | Inode belirsiz: "+r.identityUnknown)
                appendLine("En büyük "+r.duplicates.size+" grup; her grupta en fazla 20 benzersiz inode.")
                r.duplicates.forEachIndexed { i,d ->
                    appendLine((i+1).toString()+". "+gb(d.bytesPerFile)+" x "+d.copies+" | Fazla: "+gb(d.logicalExtraBytes))
                    appendLine("SHA256="+d.sha256)
                    d.evidence.forEach { e -> appendLine(label(e.owner)+" | "+e.category+" | "+e.relativePath) }
                    if(d.copies>d.evidence.size)appendLine("Diğer kopyalar: "+(d.copies-d.evidence.size))
                }
                appendLine("Salt okunur kanıt; silme, paylaşım veya fiziksel tasarruf izni değildir.")
            }
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R71 ön kontrol",detail))
        },modifier=Modifier.fillMaxWidth()){Text("R71 ayrıntılı tekrar raporunu kopyala")}
    }
}


@Composable
private fun R70ArchiveOptimization(onComplete:()->Unit,r72:Boolean=false,r75:Boolean=false) {
    val context=LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Pair<Int,Int>?>(null) }
    var result by remember { mutableStateOf<R70SharedArchives.Migration?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        if(request==0)return@LaunchedEffect
        running=true;error=null;result=null;progress=null
        try {
            result=withContext(Dispatchers.IO) {
                val job=currentCoroutineContext()
                check(!ModuleInstallOperations.busy.value)
                BuildModuleUsage.mutationLease().use {
                    check(!ModuleInstallOperations.busy.value)
                    if(r75) com.appforge.studio.build.R75HostBrokerArchives.migrateInstalled(context,
                        canceled={job.ensureActive();check(!ModuleInstallOperations.busy.value)},
                        progress={done,total->progress=done to total})
                    else if(r72) com.appforge.studio.build.R72BrokerArchives.migrateInstalled(context,
                        canceled={job.ensureActive();check(!ModuleInstallOperations.busy.value)},
                        progress={done,total->progress=done to total})
                    else R70SharedArchives.migrateInstalled(context,
                        canceled={job.ensureActive();check(!ModuleInstallOperations.busy.value)},
                        progress={done,total->progress=done to total})
                }
            }
            onComplete()
        } catch(e:CancellationException){throw e}
          catch(e:Exception){error="Birleştirme durdu: "+(e.message?:"Doğrulama hatası")+
            ". Tamamlanan atomik arşiv işlemleri korunur."}
        finally{running=false}
    }
    fun gb(n:Long)="%.2f GB".format(java.util.Locale("tr","TR"),n/1_000_000_000.0)
    Text(if(r75)"R75 • Genel host aktarım deposu" else if(r72)"R72 • Ortak R2 aktarım arşivleri" else "Ortak arşiv optimizasyonu",style=MaterialTheme.typography.titleMedium)
    Text(if(r75)"Bilinen host aktarım dizinlerinde SHA-256 adresli, en fazla 128 MiB nesneler doğrulanıp ortaklaştırılır. Kurulu ortamlar korunur." else if(r72)"R71 raporundaki üç doğrulanmış aktarım nesnesi ortaklaştırılır. Misafir APT indeksleri ve kurulu araçlar korunur." else "Hedef: 12 GB. Bu adım yalnızca SHA-256 ile doğrulanan host arşivlerini ortak depoya taşır. Kurulu araçlar, projeler ve geri dönüş kopyaları korunur.",
        style=MaterialTheme.typography.bodySmall)
    if(running) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        progress?.let { Text("Doğrulanan arşiv: "+it.first+"/"+it.second) }
    } else Button(onClick={confirm=true},modifier=Modifier.fillMaxWidth()){Text(if(r75)"R75 host aktarım arşivlerini birleştir" else if(r72)"R72 aktarım arşivlerini birleştir" else "Doğrulanmış arşivleri birleştir")}
    if(confirm)AlertDialog(onDismissRequest={confirm=false},
        title={Text("Ortak arşiv deposu")},
        text={Text("Aynı SHA-256 değerine sahip, bilinen host arşivleri birleştirilecek. Kurulu çalışma ortamına dokunulmayacak. Boşalan alan işlem sonunda ölçülecek.")},
        confirmButton={TextButton(onClick={confirm=false;request++}){Text("Birleştir")}},
        dismissButton={TextButton(onClick={confirm=false}){Text("Vazgeç")}})
    error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
    result?.let { r ->
        AppForgeStorageRow("Aranan dosya",r.planned.toString())
        AppForgeStorageRow("Bulunan dosya",r.found.toString())
        if(r.found==0)Text("Aday bulunamadı; bu sonuç tasarruf veya fiziksel kabul değildir.",color=MaterialTheme.colorScheme.error)
        AppForgeStorageRow("Taşınan tekil arşiv",r.moved.toString())
        AppForgeStorageRow("Kaldırılan doğrulanmış fazla kopya",r.redundant.toString())
        AppForgeStorageRow("Mantıksal azalma",gb(r.logicalRemoved))
        AppForgeStorageRow("Boş alan değişimi",gb(r.freeAfter-r.freeBefore))
        AppForgeStorageRow("Korunan / atlanan",r.skipped.toString())
        AppForgeStorageRow("Reflink testi",when(r.reflink){true->"Destekleniyor";false->"Desteklenmiyor";null->"Ölçülemedi"})
        Text("Boş alan değişimi cihaz genelindedir. Gerçek modül boyutu için depolama analizini tekrar çalıştırın.",style=MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick={
            val text=(if(r75)"AppForge R75" else if(r72)"AppForge R72B" else "AppForge R70")+"\nAranan: "+r.planned+"\nBulunan: "+r.found+"\nTaşınan: "+r.moved+"\nFazla kopya: "+r.redundant+
                "\nMantıksal azalma: "+gb(r.logicalRemoved)+"\nBoş alan değişimi: "+gb(r.freeAfter-r.freeBefore)+
                "\nAtlanan: "+r.skipped+"\nReflink: "+r.reflink
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText(if(r75)"AppForge R75" else if(r72)"AppForge R72" else "AppForge R70",text))
        }){Text("Optimizasyon sonucunu kopyala")}
    }
}

@Composable
private fun R73GuestArchiveAnalysis() {
    val context=LocalContext.current
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0 to 5) }
    var report by remember { mutableStateOf<com.appforge.studio.build.R73GuestArchiveReview.Report?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun gb(n:Long)="%.2f GB".format(java.util.Locale.US,n/1_000_000_000.0)
    LaunchedEffect(request) {
        if(request==0)return@LaunchedEffect
        running=true;report=null;error=null;progress=0 to 5
        try {
            report=withContext(Dispatchers.IO) {
                val job=currentCoroutineContext()
                check(!ModuleInstallOperations.busy.value)
                BuildModuleUsage.mutationLease().use {
                    com.appforge.studio.build.R73GuestArchiveReview.review(context,
                        canceled={job.ensureActive();check(!ModuleInstallOperations.busy.value)},
                        progress={a,b->progress=a to b})
                }
            }
        } catch(e:CancellationException){throw e}
          catch(e:Exception){error="R73 incelemesi tamamlanamadı: "+(e.message?:"Doğrulama hatası")}
        finally{running=false}
    }
    Text("R73 • Kurulu ortam arşivleri",style=MaterialTheme.typography.titleMedium)
    Text("28 bilinen arşiv yolu, ortak arşiv SHA-256 ve aktif generation mühürü incelenir. Dosya silinmez veya mühür değiştirilmez.",
        style=MaterialTheme.typography.bodySmall)
    if(running) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("İncelenen ortam: "+progress.first+"/"+progress.second)
        OutlinedButton(onClick={request=0}){Text("İncelemeyi durdur")}
    } else Button(onClick={request++},modifier=Modifier.fillMaxWidth()){Text("R73 arşiv ve mühür kontrolü")}
    error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
    report?.let { r ->
        AppForgeStorageRow("Aranan arşiv",r.planned.toString())
        AppForgeStorageRow("Eşleşen arşiv",gb(r.verifiedBytes))
        AppForgeStorageRow("Mührü geçerli ortamda eşleşen",gb(r.sealedBytes))
        r.modules.forEach { row->Text(row.id.name+" | READY="+row.ready+" | Mühür="+row.seal) }
        Text("Eşleşen alan silme izni veya gerçek tasarruf değildir.",style=MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick={
            val text=buildString {
                appendLine("AppForge R73 — arşiv/mühür kanıtı")
                appendLine("Aranan: "+r.planned+" | Eşleşen: "+gb(r.verifiedBytes)+" | Mühürlü eşleşen: "+gb(r.sealedBytes))
                r.modules.forEach { row->
                    appendLine(row.id.name+" READY="+row.ready+" SEAL="+row.seal)
                    row.copies.forEach { appendLine(it.name+" | "+it.state+" | "+it.bytes) }
                }
                appendLine("READ_ONLY=YES; DELETE=NO; RESEAL=NO")
            }
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R73",text))
        },modifier=Modifier.fillMaxWidth()){Text("R73 inceleme raporunu kopyala")}
    }
}

@Composable
private fun R74GuestArchiveOptimization(onComplete:()->Unit) {
    val context=LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0 to 5) }
    var report by remember { mutableStateOf<com.appforge.studio.build.R74GuestArchiveCompaction.Report?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun gb(n:Long)="%.2f GB".format(java.util.Locale.US,n/1_000_000_000.0)
    LaunchedEffect(request) {
        if(request==0)return@LaunchedEffect
        running=true;report=null;error=null;progress=0 to 5
        try {
            report=withContext(Dispatchers.IO) {
                val job=currentCoroutineContext()
                check(!ModuleInstallOperations.busy.value)
                BuildModuleUsage.mutationLease().use {
                    com.appforge.studio.build.R74GuestArchiveCompaction.compact(context,
                        canceled={job.ensureActive();check(!ModuleInstallOperations.busy.value)},
                        progress={a,b->progress=a to b})
                }
            }
            onComplete()
        } catch(e:CancellationException){throw e}
          catch(e:Exception){error="R74 durdu: "+(e.message?:"Doğrulama hatası")+". İşlem günlüğü korunur; aynı işlemi tekrar çalıştırın."}
        finally{running=false}
    }
    Text("R74 • Kurulum arşivlerini optimize et",style=MaterialTheme.typography.titleMedium)
    Text("Yalnızca merkezi SHA-256 kopyası doğrulanan kurulum arşivleri kaldırılır. Çalışan araçlar ve geri dönüş kopyaları korunur.",
        style=MaterialTheme.typography.bodySmall)
    if(running) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("Tamamlanan ortam: "+progress.first+"/"+progress.second)
    } else Button(onClick={confirm=true},modifier=Modifier.fillMaxWidth()){Text("R74 arşiv optimizasyonunu başlat / sürdür")}
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("Kurulum arşivlerini optimize et")},
        text={Text("Beş ortamın mühürleri ve merkezi arşivler yeniden doğrulanacak. Yalnızca eşleşen 28 kurulum arşivi kaldırılabilir. Kesilen işlem aynı butonla sürdürülebilir.")},
        confirmButton={TextButton(onClick={confirm=false;request++}){Text("Optimize et")}},
        dismissButton={TextButton(onClick={confirm=false}){Text("Vazgeç")}})
    error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
    report?.let{r->
        AppForgeStorageRow("Kaldırılan arşiv",r.rows.sumOf{it.removed}.toString())
        AppForgeStorageRow("Mantıksal azalma",gb(r.rows.sumOf{it.bytes}))
        AppForgeStorageRow("Boş alan değişimi",gb(r.freeAfter-r.freeBefore))
        r.rows.forEach { Text(it.id.name+" | READY="+it.ready+" | "+gb(it.bytes)) }
        OutlinedButton(onClick={
            val text=buildString {
                appendLine("AppForge R74")
                appendLine("Kaldırılan: "+r.rows.sumOf{it.removed})
                appendLine("Mantıksal azalma: "+gb(r.rows.sumOf{it.bytes}))
                appendLine("Boş alan değişimi: "+gb(r.freeAfter-r.freeBefore))
                r.rows.forEach{appendLine(it.id.name+" READY="+it.ready+" REMOVED="+it.removed+" BYTES="+it.bytes)}
                appendLine("SEALS_VERIFIED=YES; ROLLBACK_COPIES_UNCHANGED=YES")
            }
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R74",text))
        },modifier=Modifier.fillMaxWidth()){Text("R74 optimizasyon raporunu kopyala")}
    }
}

@Composable
private fun R76AptAnalysis() {
    val context=LocalContext.current
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0 to 7) }
    var report by remember { mutableStateOf<com.appforge.studio.build.R76AptStorageReview.Report?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun gb(n:Long)="%.2f GB".format(java.util.Locale.US,n/1_000_000_000.0)
    LaunchedEffect(request) {
        if(request==0)return@LaunchedEffect
        running=true;report=null;error=null;progress=0 to 7
        try {
            report=withContext(Dispatchers.IO) {
                val job=currentCoroutineContext()
                check(!ModuleInstallOperations.busy.value)
                BuildModuleUsage.mutationLease().use {
                    com.appforge.studio.build.R76AptStorageReview.review(context,
                        canceled={job.ensureActive();check(!ModuleInstallOperations.busy.value)},
                        progress={a,b->progress=a to b})
                }
            }
        } catch(e:CancellationException){throw e}
          catch(e:Exception){error="R76 inceleme durdu: "+(e.message?:"Doğrulama hatası")}
        finally{running=false}
    }
    Text("R76 • Ortak APT ön kontrolü",style=MaterialTheme.typography.titleMedium)
    Text("7 ortamın mühürleri, imzalı Ubuntu indeksleri ve SHA-256 adresli paketleri incelenir. Silme veya ortak bağlama yapılmaz.",style=MaterialTheme.typography.bodySmall)
    if(running) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("İncelenen ortam: "+progress.first+"/"+progress.second)
        OutlinedButton(onClick={request=0}){Text("İncelemeyi durdur")}
    } else Button(onClick={request++},modifier=Modifier.fillMaxWidth()){Text("R76 APT ortaklaştırma analizi")}
    error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
    report?.let { r ->
        if(r.roots.any{it.status!="COMPLETE"})Text("Kısmi sonuç: yalnızca tam doğrulanan ortamlar toplama dahil edilir.",color=MaterialTheme.colorScheme.error)
        for(kind in listOf("INDEX","DEB")) {
            val t=r.totals(kind)
            AppForgeStorageRow(kind+" tekrar potansiyeli",gb(t.excess))
        }
        r.roots.forEach { Text(it.id.name+" | READY="+it.ready+" | SEAL="+it.seal+" | METADATA="+it.metadata+" | FILES="+it.copies.size+" | REJECTED="+it.rejected+" | STATUS="+it.status) }
        OutlinedButton(onClick={
            val text=buildString {
                appendLine("AppForge R76B — APT ortaklaştırma kanıtı")
                appendLine("COMPLETE_ROOTS="+r.roots.count{it.status=="COMPLETE"}+"/"+r.roots.size)
                for(kind in listOf("INDEX","DEB")) {
                    val t=r.totals(kind)
                    appendLine(kind+" FILES="+t.files+" BYTES="+t.bytes+" UNIQUE="+t.uniqueBytes+" EXCESS="+t.excess+" UNKNOWN_INODE="+t.unknown)
                }
                r.roots.forEach { row ->
                    appendLine(row.id.name+" READY="+row.ready+" SEAL="+row.seal+" METADATA="+row.metadata+" REJECTED="+row.rejected+" STATUS="+row.status+
                        " INDEX="+row.copies.count{it.kind=="INDEX"}+" DEB="+row.copies.count{it.kind=="DEB"})
                }
                appendLine("READ_ONLY=YES; DELETE=NO; SHARED_MOUNT=NO")
            }
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R76",text))
        },modifier=Modifier.fillMaxWidth()){Text("R76 inceleme raporunu kopyala")}
    }
}

@Composable
private fun R77AptReplay(nativeProof:Boolean=false) {
    val context=LocalContext.current
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0 to 14) }
    var report by remember { mutableStateOf<com.appforge.studio.build.R77AptCasReplay.Report?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        if(request==0)return@LaunchedEffect
        running=true;report=null;error=null;progress=0 to 14
        try {
            report=withContext(Dispatchers.IO) {
                val job=currentCoroutineContext()
                check(!ModuleInstallOperations.busy.value)
                BuildModuleUsage.mutationLease().use {
                    com.appforge.studio.build.R77AptCasReplay.rehearse(context,
                        canceled={job.ensureActive();check(!ModuleInstallOperations.busy.value)},
                        progress={a,b->progress=a to b},nativeProof=nativeProof)
                }
            }
        } catch(e:CancellationException){throw e}
          catch(e:Exception){error=(if(nativeProof)"R78B native prova başarısız: " else "R77 prova başarısız: ")+(e.message?:"Doğrulama hatası")}
        finally{running=false}
    }
    Text(if(nativeProof)"R78B • Geçici Ubuntu kopyasında APT doğrulaması" else "R77 • Ortak APT geri yükleme provası",style=MaterialTheme.typography.titleMedium)
    Text("Geçici SHA-256 deposundan 7 ortamın paket ve indeks kopyaları yeniden oluşturulur. İmzalı metadata yeniden doğrulanır; kurulu ortamlar değiştirilmez.",style=MaterialTheme.typography.bodySmall)
    if(running) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("İnceleme / geri yükleme: "+progress.first+"/"+progress.second)
        OutlinedButton(onClick={request=0}){Text("Provayı durdur")}
    } else Button(onClick={request++},modifier=Modifier.fillMaxWidth()){Text(if(nativeProof)"R78 APT native doğrulamasını başlat" else "R77 çevrimdışı geri yükleme provası")}
    error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
    report?.let{r->
        AppForgeStorageRow("Tamamlanan ortam",r.rows.size.toString()+"/7")
        AppForgeStorageRow("Tekil nesne",r.objects.toString())
        AppForgeStorageRow("Geri oluşturulan dosya",r.rows.sumOf{it.files}.toString())
        OutlinedButton(onClick={
            val text=buildString {
                appendLine(if(nativeProof)"AppForge R78 — APT native proof" else "AppForge R77 — APT CAS replay")
                appendLine("ROOTS="+r.rows.size+"/7 OBJECTS="+r.objects+" UNIQUE_BYTES="+r.uniqueBytes+" RESTORED_BYTES="+r.restoredBytes)
                r.rows.forEach{appendLine(it.id.name+" FILES="+it.files+" BYTES="+it.bytes+" METADATA=PASS SEAL=PASS READY=PASS"+(it.nativeProof?.let{p->" GPGV="+p.releases+" APT_INDEX="+p.indices+" DPKG_DEB="+p.debs} ?: ""))}
                appendLine("TEMP_CLEANUP=PASS; ACTIVE_DELETE=NO; SHARED_MOUNT=NO; DPKG_INSTALL=NOT_TESTED; DPKG_DEB="+(if(nativeProof)"PASS" else "NOT_TESTED"))
            }
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R77",text))
        },modifier=Modifier.fillMaxWidth()){Text(if(nativeProof)"R78 doğrulama raporunu kopyala" else "R77 prova raporunu kopyala")}
    }
}

@Composable
private fun R78BSealDiagnosis() {
    val context=LocalContext.current
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0 to 7) }
    var report by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        if(request==0)return@LaunchedEffect
        running=true;report=null;progress=0 to 7
        try {
            report=withContext(Dispatchers.IO) {
                val job=currentCoroutineContext()
                check(!ModuleInstallOperations.busy.value)
                BuildModuleUsage.mutationLease().use {
                    com.appforge.studio.build.R78BSealReview.report(context,
                        canceled={job.ensureActive();check(!ModuleInstallOperations.busy.value)},
                        progress={a,b->progress=a to b})
                }
            }
        } catch(e:CancellationException){throw e}
          catch(e:Exception){report="R78B_DIAGNOSIS_ERROR="+e.javaClass.simpleName}
        finally{running=false}
    }
    Text("R78B • Mühür uyuşmazlığı teşhisi",style=MaterialTheme.typography.titleMedium)
    Text("Yedi ortamın gerçek mühürleri incelenir. Dosyalar ve mühürler değiştirilmez. Zaman bilgileri yalnızca ipucudur.",style=MaterialTheme.typography.bodySmall)
    if(running) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("İncelenen ortam: "+progress.first+"/"+progress.second)
        OutlinedButton(onClick={request=0}){Text("Durdur")}
    } else Button(onClick={request++},modifier=Modifier.fillMaxWidth()){Text("R78B mühür teşhisini başlat")}
    report?.let { text ->
        Text(text.lineSequence().firstOrNull{it.startsWith("SEAL_PASS=")}?:text.take(120))
        OutlinedButton(onClick={
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R78B",text))
        },modifier=Modifier.fillMaxWidth()){Text("R78B teşhis raporunu kopyala")}
    }
}

@Composable
private fun R78CTmpDiagnosis() {
    val context=LocalContext.current
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        if(request==0)return@LaunchedEffect
        running=true;report=null
        try {
            report=withContext(Dispatchers.IO) {
                val job=currentCoroutineContext()
                check(!ModuleInstallOperations.busy.value)
                BuildModuleUsage.mutationLease().use {
                    com.appforge.studio.build.R78CTmpProof.report(context,
                        canceled={job.ensureActive();check(!ModuleInstallOperations.busy.value)})
                }
            }
        } catch(e:CancellationException){throw e}
          catch(e:Exception){report="R78C_PROOF_ERROR="+e.javaClass.simpleName+" "+(e.message?.takeIf{it.startsWith("R78C_")} ?: "")}
        finally{running=false}
    }
    Text("R78C • Android Core orijinal mühür kanıtı",style=MaterialTheme.typography.titleMedium)
    Text("Yalnız /tmp altındaki sınırlı kayıtlar sanal olarak çıkarılır. Tam SHA-256 eşleşmesi aranır. Hiçbir dosya veya mühür değiştirilmez.",style=MaterialTheme.typography.bodySmall)
    if(running) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        OutlinedButton(onClick={request=0}){Text("Durdur")}
    } else Button(onClick={request++},modifier=Modifier.fillMaxWidth()){Text("R78C orijinal mühür kanıtını başlat")}
    report?.let{value->
        Text(value.lineSequence().firstOrNull{it.startsWith("STATUS=")}?:value.take(120))
        OutlinedButton(onClick={
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R78C",value))
        },modifier=Modifier.fillMaxWidth()){Text("R78C kanıt raporunu kopyala")}
    }
}

@Composable
private fun R78DTmpRecoveryPanel() {
    val context=LocalContext.current
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        if(request==0)return@LaunchedEffect
        running=true;report=null
        try {
            report=withContext(Dispatchers.IO) {
                val job=currentCoroutineContext()
                check(!ModuleInstallOperations.busy.value)
                BuildModuleUsage.mutationLease().use {
                    com.appforge.studio.build.R78DTmpRecovery.run(context,
                        canceled={job.ensureActive();check(!ModuleInstallOperations.busy.value)})
                }
            }
        } catch(e:CancellationException){throw e}
          catch(e:Exception){report="R78D_ERROR="+e.javaClass.simpleName+" "+(e.message?.takeIf{it.startsWith("R78D_")||it.startsWith("R78C_")} ?: "")}
        finally{running=false}
    }
    Text("R78D • Android Core güvenli karantina",style=MaterialTheme.typography.titleMedium)
    Text("Yalnızca R78C ile kanıtlanan tek 2463 baytlık dosya, eski mühür tekrar doğrulanarak taşınır. Dosya ve eski mühür korunur.",style=MaterialTheme.typography.bodySmall)
    if(running)LinearProgressIndicator(Modifier.fillMaxWidth())
    else Button(onClick={confirm=true},modifier=Modifier.fillMaxWidth()){Text("R78D orijinal mührü geri kazan / sürdür")}
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("Kanıtlanan geçici dosyayı karantinaya al")},
        text={Text("Android Core ortamının tamamı tekrar doğrulanır. Eşleşme yoksa işlem durur. Dosya silinmez, yeni mühür yazılmaz.")},
        confirmButton={TextButton(onClick={confirm=false;request++}){Text("Karantinaya al")}},
        dismissButton={TextButton(onClick={confirm=false}){Text("Vazgeç")}})
    report?.let{value->
        Text(value.lineSequence().firstOrNull{it.startsWith("ANDROID_CORE")}?:value.take(160))
        OutlinedButton(onClick={
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R78D",value))
        },modifier=Modifier.fillMaxWidth()){Text("R78D onarım raporunu kopyala")}
    }
}

@Composable
private fun R78ECombinedPanel() {
    val context=LocalContext.current
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0 to 21) }
    var report by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        if(request==0)return@LaunchedEffect
        running=true;report=null;progress=0 to 21
        try {
            report=withContext(Dispatchers.IO) {
                val job=currentCoroutineContext()
                check(!ModuleInstallOperations.busy.value)
                BuildModuleUsage.mutationLease().use {
                    com.appforge.studio.build.R78ECombinedAcceptance.run(context,
                        canceled={job.ensureActive();check(!ModuleInstallOperations.busy.value)},
                        progress={a,b->progress=a to b})
                }
            }
        } catch(e:CancellationException){throw e}
          catch(e:Exception){report="COMBINED=FAIL\nTYPE="+e.javaClass.simpleName}
        finally{running=false}
    }
    Text("R78G • Tek seferde mühür ve native APT doğrulaması",style=MaterialTheme.typography.titleMedium)
    Text("Ön mühür ve metadata kontrolü, bağımsız Ubuntu kopyalarında native test, son mühür kontrolü. Tek işlem ve tek rapor.",style=MaterialTheme.typography.bodySmall)
    if(running) {
        LinearProgressIndicator(progress={progress.first.toFloat()/progress.second},modifier=Modifier.fillMaxWidth())
        Text("Tamamlanan aşama: "+progress.first+"/"+progress.second)
        OutlinedButton(onClick={request=0}){Text("Durdur")}
    } else Button(onClick={request++},modifier=Modifier.fillMaxWidth()){Text("R78G tüm doğrulamaları başlat")}
    report?.let{value->
        Text(value.lineSequence().firstOrNull{it.startsWith("COMBINED=")}?:value.take(120))
        OutlinedButton(onClick={
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R78E",value))
        },modifier=Modifier.fillMaxWidth()){Text("R78G birleşik raporu kopyala")}
    }
}

@Composable
private fun R79R86IntegratedPanel() {
    val context=LocalContext.current
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0 to 43) }
    var report by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        if(request==0)return@LaunchedEffect
        running=true;report=null;progress=0 to 43
        try {
            report=withContext(Dispatchers.IO) {
                val job=currentCoroutineContext()
                check(!ModuleInstallOperations.busy.value)
                BuildModuleUsage.mutationLease().use {
                    com.appforge.studio.build.R79R86Integrated.run(context,
                        canceled={job.ensureActive();check(!ModuleInstallOperations.busy.value)},
                        progress={a,b->progress=a to b})
                }
            }
        } catch(e:CancellationException){throw e}
          catch(e:Exception){report="INTEGRATED=FAIL\nTYPE="+e.javaClass.simpleName}
        finally{running=false}
    }
    Text("R79–R86 • Birleşik depolama aday doğrulaması",style=MaterialTheme.typography.titleMedium)
    Text("Native APT, ortak içerik deposu, bağımsız ortamların birebir yeniden oluşturulması ve işlevsel araç testleri. Kalıcı dosya silme yok.",style=MaterialTheme.typography.bodySmall)
    if(running) {
        LinearProgressIndicator(progress={progress.first.toFloat()/progress.second},modifier=Modifier.fillMaxWidth())
        Text("Tamamlanan aşama: "+progress.first+"/"+progress.second)
        OutlinedButton(onClick={request=0}){Text("Durdur")}
    } else Button(onClick={request++},modifier=Modifier.fillMaxWidth()){Text("R79–R86 birleşik aday testini başlat")}
    report?.let{value->
        Text(value.lineSequence().firstOrNull{it.startsWith("CANDIDATE=")||it.startsWith("INTEGRATED=")}?:value.take(120))
        OutlinedButton(onClick={
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R79-R86",value))
        },modifier=Modifier.fillMaxWidth()){Text("R79–R86 birleşik raporu kopyala")}
    }
}

@Composable
private fun R87PersistentPanel(onComplete:()->Unit) {
    val context=LocalContext.current
    var request by remember { mutableIntStateOf(0) }
    var mode by remember { mutableStateOf("PACK") }
    var confirm by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0 to 7) }
    var report by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        if(request==0)return@LaunchedEffect
        running=true;report=null;progress=0 to 7
        try {
            report=withContext(Dispatchers.IO) {
                val job=currentCoroutineContext()
                check(!ModuleInstallOperations.busy.value)
                BuildModuleUsage.mutationLease().use {
                    val checkpoint={job.ensureActive();check(!ModuleInstallOperations.busy.value)}
                    if(mode=="PACK")com.appforge.studio.build.R87PersistentContent.pack(context,checkpoint){a,b->progress=a to b}
                    else com.appforge.studio.build.R87PersistentContent.restoreAll(context,checkpoint){a,b->progress=a to b}
                }
            }
            onComplete()
        } catch(e:CancellationException){throw e}
          catch(e:Exception){report="R87=FAIL\nTYPE="+e.javaClass.simpleName+"\nREASON="+(e.message?.takeIf{it.matches(Regex("R87_[A-Z0-9_]+"))}?:"UNSPECIFIED")+"\nRECOVERY=USE_RESTORE_ALL_OR_RESUME"}
        finally{running=false}
    }
    Text("R87–R89 • Kalıcı ortak içerik",style=MaterialTheme.typography.titleMedium)
    Text("Yalnız mühürlü, aynı SHA-256 içeriğe sahip araç dosyaları ortak depoya alınır. Derleme öncesi seçilen modül bağımsız olarak geri yüklenir. Geri yükleme geçici veya kalıcı disk artışına neden olabilir. Gerçek proje kabulü ayrıca gerekir.",style=MaterialTheme.typography.bodySmall)
    if(running) {
        LinearProgressIndicator(progress={progress.first.toFloat()/progress.second},modifier=Modifier.fillMaxWidth())
        Text("Ortam: "+progress.first+"/"+progress.second)
    } else {
        Button(onClick={confirm="PACK"},modifier=Modifier.fillMaxWidth()){Text("R87 kalıcı ortaklaştırmayı başlat / sürdür")}
        OutlinedButton(onClick={confirm="RESTORE"},modifier=Modifier.fillMaxWidth()){Text("R87 bütün ortamları geri yükle")}
    }
    confirm?.let{selected->
        AlertDialog(onDismissRequest={confirm=null},title={Text(if(selected=="PACK")"Kalıcı ortak içerik oluştur" else "Bağımsız ortamları geri yükle")},
            text={Text(if(selected=="PACK")"Doğrulanmış ortak nesneler kalıcı diske yazıldıktan sonra yalnız birebir eşleşen kopyalar kaldırılır. Kesintide işlem devam ettirilebilir. Derleme öncesi dosyalar geri yüklenir." else "Eksik dosyalar SHA-256 ve izinleriyle geri yüklenir; artık kullanılmayan doğrulanmış ortak nesneler kaldırılır.")},
            confirmButton={TextButton(onClick={mode=selected;confirm=null;request++}){Text("Onayla")}},
            dismissButton={TextButton(onClick={confirm=null}){Text("Vazgeç")}})
    }
    report?.let{value->
        Text(value.lineSequence().firstOrNull{it.startsWith("R87=")}?:value.take(120))
        OutlinedButton(onClick={
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R87",value))
        },modifier=Modifier.fillMaxWidth()){Text("R87–R89 raporunu kopyala")}
    }
}

@Composable
private fun R88ProjectMatrixPanel(onComplete:()->Unit) {
    val context=LocalContext.current
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(com.appforge.studio.build.R89FinalAcceptance.Mode.STORAGE) }
    var progress by remember { mutableStateOf(0 to 4) }
    var report by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        if(request==0)return@LaunchedEffect
        running=true;report=null;progress=0 to when(mode){com.appforge.studio.build.R89FinalAcceptance.Mode.STORAGE->4;com.appforge.studio.build.R89FinalAcceptance.Mode.NATIVE,com.appforge.studio.build.R89FinalAcceptance.Mode.EXPO->2;com.appforge.studio.build.R89FinalAcceptance.Mode.FULL->8}
        try {
            report=withContext(Dispatchers.IO) {
                val job=currentCoroutineContext()
                check(!ModuleInstallOperations.busy.value)
                BuildModuleUsage.mutationLease().use {
                    com.appforge.studio.build.R89FinalAcceptance.run(context,
                        mode=mode,canceled={job.ensureActive();check(!ModuleInstallOperations.busy.value)},
                        progress={a,b->progress=a to b})
                }
            }
            onComplete()
        } catch(e:CancellationException){throw e}
          catch(e:Exception){report="R90=FAIL\nTYPE="+e.javaClass.simpleName}
        finally{running=false}
        report?.let{value->
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R240–R269",com.appforge.studio.build.R340FailureReport.payload(value)))
        }
    }
    Text("R240–R269 • Birleşik depolama optimizasyonu",style=MaterialTheme.typography.titleMedium)
    Text("Hızlı Ninja/CMake testi NPM ve Gradle kullanmaz. Expo testi doğrulanmış NPM paketlerini yeniden kullanır. Tam kabul yalnızca tüm modüller ve 6 GB sınırı doğrulanırsa geçer.",style=MaterialTheme.typography.bodySmall)
    if(running) {
        LinearProgressIndicator(progress={progress.first.toFloat()/progress.second},modifier=Modifier.fillMaxWidth())
        Text("Aşama: "+progress.first+"/"+progress.second)
        OutlinedButton(onClick={request=0}){Text("Durdur")}
    } else {
        Button(onClick={mode=com.appforge.studio.build.R89FinalAcceptance.Mode.STORAGE;request++},modifier=Modifier.fillMaxWidth()){Text("Depolama testi ve optimizasyon")}
        Button(onClick={mode=com.appforge.studio.build.R89FinalAcceptance.Mode.NATIVE;request++},modifier=Modifier.fillMaxWidth()){Text("Hızlı Ninja / CMake testi")}
        Button(onClick={mode=com.appforge.studio.build.R89FinalAcceptance.Mode.EXPO;request++},modifier=Modifier.fillMaxWidth()){Text("Sadece Expo testi")}
        OutlinedButton(onClick={mode=com.appforge.studio.build.R89FinalAcceptance.Mode.FULL;request++},modifier=Modifier.fillMaxWidth()){Text("Tam kabul • 7 modül")}
    }
    report?.let{value->
        Text(value.lineSequence().firstOrNull{it.startsWith("FINAL_CANDIDATE=")}?:value.take(120))
        OutlinedButton(onClick={
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R88-R89",com.appforge.studio.build.R340FailureReport.payload(value)))
            android.widget.Toast.makeText(context,"Rapor panoya kopyalandı",android.widget.Toast.LENGTH_SHORT).show()
        },modifier=Modifier.fillMaxWidth()){Text(if(value.lineSequence().any{it.contains(" PROJECT=FAIL")||it.contains(" NATIVE=FAIL")||it.startsWith("R90=FAIL")})"Hata kaydını kopyala" else "Son raporu kopyala")}
    }
}


@Composable
private fun R539DeviceEvidencePanel() {
    val context = LocalContext.current
    var running by remember { mutableStateOf(false) }
    var completed by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        try {
            val evidence = withContext(Dispatchers.IO) {
                com.appforge.studio.build.R539DeviceEvidence.run(context) { count, _ -> completed = count }
            }
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R539", evidence))
            message = "Derleme raporu panoya kopyalandı. Fiziksel çıktı çalıştırma testi ayrıca yapılır."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = e.message ?: "R539 kanıtı oluşturulamadı."
        } finally {
            running = false
        }
    }
    Text("R539 çevrimdışı proje testleri")
    if (running) {
        Text("$completed / 10")
        OutlinedButton(onClick = { running = false }) { Text("Durdur") }
    } else {
        Button(onClick = { completed = 0; message = ""; running = true }) {
            Text("Ağ kapalıyken sabit projeleri test et")
        }
    }
    if (message.isNotEmpty()) Text(message)
}


@Composable
private fun R544StageStoragePanel() {
    val context=LocalContext.current
    var stages by remember { mutableStateOf<List<String>>(emptyList()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var request by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refresh) {
        try {
            stages=withContext(Dispatchers.IO){com.appforge.studio.build.R540MigrationStage.existingStageIds(context)}
            if(selected !in stages)selected=null
        } catch(e:CancellationException){throw e}
          catch(e:Exception){report="R544_STORAGE=FAIL\nSTAGE_LIST_ERROR="+e.javaClass.simpleName}
    }
    LaunchedEffect(request) {
        if(request<=0)return@LaunchedEffect
        val id=selected?:return@LaunchedEffect
        running=true;report=null
        try {
            report=withContext(Dispatchers.IO){
                val job=currentCoroutineContext()
                com.appforge.studio.build.R544StoragePlan.stageReport(context,id){job.ensureActive()}
            }
        } catch(e:CancellationException){throw e}
          catch(e:Exception){report="R544_STORAGE=FAIL\nTYPE="+e.javaClass.simpleName+"\nREASON="+(e.message?.takeIf{it.matches(Regex("R[0-9]+_[A-Z0-9_]+"))}?:"UNSPECIFIED")}
        finally {running=false}
    }
    Text("R544 • Aday motor depolama incelemesi",style=MaterialTheme.typography.titleMedium)
    Text("Mühürlü 8 Linux kökünde salt okunur ölçüm. Tahmini tekrar boyutu, gerçek kazanım değildir; hiçbir dosya silinmez.",style=MaterialTheme.typography.bodySmall)
    if(running){
        LinearProgressIndicator(Modifier.fillMaxWidth())
        OutlinedButton(onClick={request=0}){Text("Durdur")}
    }else{
        OutlinedButton(onClick={refresh++}){Text("Adayları yenile")}
        for(id in stages)Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            RadioButton(selected==id,onClick={selected=id;report=null})
            Text(id,style=MaterialTheme.typography.bodySmall)
        }
        Button(enabled=selected!=null,onClick={request++},modifier=Modifier.fillMaxWidth()){Text("Seçili adayı ölç")}
    }
    report?.let{value->
        Text(value.lineSequence().lastOrNull{it.isNotBlank()}?:value,style=MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick={
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                android.content.ClipData.newPlainText("AppForge R544",value))
        },modifier=Modifier.fillMaxWidth()){Text("R544 raporunu kopyala")}
    }
}
