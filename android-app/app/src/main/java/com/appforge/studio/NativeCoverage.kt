package com.appforge.studio

import android.content.pm.PackageManager
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.appforge.studio.build.*
import com.appforge.studio.model.ProjectDraft

internal data class NativeCapability(val title:String,val key:String,val hardware:String?=null)
internal object NativeCoverage {
    val entries=listOf(
        NativeCapability("Kamera","camera",PackageManager.FEATURE_CAMERA_ANY),
        NativeCapability("Mikrofon","microphone",PackageManager.FEATURE_MICROPHONE),
        NativeCapability("Konum","location"),
        NativeCapability("QR ve barkod","qrScanner",PackageManager.FEATURE_CAMERA_ANY),
        NativeCapability("NFC etiket kimliği","nfc",PackageManager.FEATURE_NFC),
        NativeCapability("Ağ durumu","networkState"),
        NativeCapability("Bildirim","notifications"),
        NativeCapability("Ekranı açık tutma","wakeLock"),
        NativeCapability("Dosya seçici","fileUpload"),
        NativeCapability("Medya oynatma","mediaPlayerBridge"),
        NativeCapability("Bluetooth","bluetoothApi",PackageManager.FEATURE_BLUETOOTH),
        NativeCapability("Kişiler","contactsApi"),
        NativeCapability("Takvim","calendarApi"),
        NativeCapability("Konum takibi","watchPosition")
    )
    fun rows(draft:ProjectDraft,hardware:(String)->Boolean?):List<String>{
        val selections=FeatureSupportMatrix.selections(draft)
        return entries.map { entry->
            val status=when(FeatureSupportMatrix.feature(draft,entry.key).state){
                FeatureSupportState.MANIFEST_ONLY -> "Yalnız izin"
                FeatureSupportState.EXTERNAL_CONFIG_REQUIRED -> "Dış yapılandırma"
                FeatureSupportState.NORMAL_ENGINE_REQUIRED -> "Normal motor gerekli"
                FeatureSupportState.UNSUPPORTED -> "Bu ayarlarda kullanılamıyor"
                FeatureSupportState.SUPPORTED -> if(selections[entry.key]==true)"Seçili" else "Kapalı"
            }
            val device=entry.hardware?.let{feature->
                when(hardware(feature)){
                    false -> " • donanım yok"
                    true -> " • donanım var"
                    null -> " • donanım N/A"
                }
            }.orEmpty()
            entry.title+" — "+status+device
        }
    }
}

@Composable
internal fun NativeCoverageSummary(draft:ProjectDraft){
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick={expanded=!expanded}){Text(if(expanded)"API kapsamını gizle" else "API kapsamını göster")}
    if(!expanded)return
    val pm=LocalContext.current.packageManager
    val hardware=remember(pm){
        NativeCoverage.entries.mapNotNull{it.hardware}.distinct().associateWith{feature->
            runCatching { pm.hasSystemFeature(feature) }.getOrNull()
        }
    }
    Text("Donanım bu telefona aittir. Seçim, çalışma izni vermez.")
    NativeCoverage.rows(draft){hardware[it]}.forEach{Text(it)}
}
