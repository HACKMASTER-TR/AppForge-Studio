package com.appforge.studio

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun FeedbackDialog(close: () -> Unit) {
    val context = LocalContext.current
    var kind by rememberSaveable { mutableStateOf(FeedbackKind.BUG) }
    var message by rememberSaveable { mutableStateOf("") }
    var includeDevice by rememberSaveable { mutableStateOf(false) }
    var image by rememberSaveable { mutableStateOf<Uri?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { selected ->
        if (selected != null) {
            val ok = selected.scheme == "content" && selected.authority != context.packageName + ".fileprovider" &&
                runCatching { context.contentResolver.getType(selected)?.startsWith("image/") == true }.getOrDefault(false)
            image = selected.takeIf { ok }
            error = if (ok) null else "Görsel okunamadı. Yeniden seçin."
        }
    }
    val device = remember {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · AppForge ${version ?: "R612"}"
    }
    val draft = FeedbackDraft(kind, message, device.takeIf { includeDevice })
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Geri bildirim") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(APPFORGE_FEEDBACK_EMAIL)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    FeedbackKind.entries.forEach { item ->
                        TextButton(onClick = { kind = item }) {
                            Text(if (kind == item) "✓ ${item.label}" else item.label)
                        }
                    }
                }
                Text(draft.subject, style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(value = message, onValueChange = { if (it.length <= 2000) message = it },
                    label = { Text("Mesajınız") }, minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
                Text("${message.length}/2000", style = MaterialTheme.typography.labelSmall)
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(checked = includeDevice, onCheckedChange = { includeDevice = it })
                    Text("Cihaz ve sürüm bilgilerini ekle\n$device", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = {
                    if (image != null) image = null
                    else runCatching { picker.launch("image/*") }.onFailure { error = "Görsel seçici açılamadı." }
                }) { Text(if (image == null) "Ekran görüntüsü ekle" else "Ekli görseli kaldır") }
                Text("Kişisel bilgileri gizleyin. E-postayı açınca alıcıyı ve varsa eki kontrol edip Gönder’e dokunun.",
                    style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = draft.valid, onClick = {
                runCatching {
                    val attachment = image
                    val mail = if (attachment == null) {
                        Intent(Intent.ACTION_SENDTO, Uri.parse(draft.mailto()))
                    } else {
                        Intent(Intent.ACTION_SEND).apply {
                            type = context.contentResolver.getType(attachment)?.takeIf { it.startsWith("image/") }
                                ?: kotlin.error("Missing image")
                            selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                            putExtra(Intent.EXTRA_STREAM, attachment)
                            clipData = ClipData.newUri(context.contentResolver, "Görsel", attachment)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    }
                    mail.putExtra(Intent.EXTRA_EMAIL, arrayOf(APPFORGE_FEEDBACK_EMAIL))
                    mail.putExtra(Intent.EXTRA_SUBJECT, draft.subject)
                    mail.putExtra(Intent.EXTRA_TEXT, draft.body)
                    context.startActivity(mail)
                }.onSuccess { close() }.onFailure {
                    error = "E-posta açılamadı. Posta uygulamasını kontrol edin veya eki kaldırıp yeniden deneyin."
                }
            }) { Text("E-postayı aç") }
        },
        dismissButton = { TextButton(onClick = close) { Text("İptal") } }
    )
}
