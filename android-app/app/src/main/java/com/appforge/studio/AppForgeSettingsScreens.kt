@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.appforge.studio

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.appforge.studio.i18n.StudioI18n

private fun settingsT(
    languageCode: String,
    key: String
): String = StudioI18n.t(languageCode, key)

private data class SettingsEntry(
    val icon: String,
    val title: String,
    val subtitle: String,
    val onClick: () -> Unit
)

@Composable
internal fun SettingsHubScreen(
    languageCode: String,
    proUnlocked: Boolean,
    onBack: () -> Unit,
    onOpenLanguage: () -> Unit,
    onOpenKeystore: () -> Unit,
    onOpenPro: () -> Unit,
    onOpenOfflinePack: () -> Unit,
    onOpenHowTo: () -> Unit,
    onOpenPlayGuide: () -> Unit,
    onOpenLegal: () -> Unit,
    adminPro: Boolean,
    onClearCache: () -> Unit,
    onOpenAdmin: () -> Unit
) {
    var feedbackOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (feedbackOpen) FeedbackDialog { feedbackOpen = false }
    var showStorage by remember { mutableStateOf(false) }
    if(showStorage) {
        androidx.activity.compose.BackHandler { showStorage=false }
        AppForgeStorageDetailsScreen(onBack={showStorage=false})
        return
    }
    var versionTapCount by remember { mutableIntStateOf(0) }
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val compact = configuration.screenWidthDp < 380
    val tablet = minOf(configuration.screenWidthDp, configuration.screenHeightDp) >= 600
    val wide = configuration.screenWidthDp >= 600
    val maxWidth = if (wide) 880.dp else 10000.dp
    val horizontalPadding = when {
        compact -> 10.dp
        tablet -> 28.dp
        else -> 16.dp
    }

    val entries = listOf(
        SettingsEntry("▣", "Depolama kullanımı", "Uygulama, veri, önbellek ve toplam alan", { showStorage=true }),
        SettingsEntry(
            "🌐",
            settingsT(languageCode, "language"),
            settingsT(languageCode, "system_default"),
            onOpenLanguage
        ),
        SettingsEntry(
            "🔐",
            settingsT(languageCode, "keystore_manager"),
            "JKS / keystore kasası ve parmak izleri",
            onOpenKeystore
        ),
        SettingsEntry(
            "⬇",
            "Modüler Çevrimdışı Derleme V3",
            "Android, Node, Python ve Portable EXE için tek seferlik runtime kurulumu",
            onOpenOfflinePack
        ),
        SettingsEntry(
            "★",
            "Pro durumum",
            if (adminPro) "Aktif · Yönetici" else if (proUnlocked) settingsT(languageCode, "active") else "Standart",
            onOpenPro
        ),
        SettingsEntry(
            "🛒",
            "Satın alımlar ve geri yükleme",
            "Satın alımları ve mevcut hakkını geri yükle.",
            {
                context.startActivity(
                    Intent(
                        context,
                        ProPurchasesActivity::class.java
                    )
                )
            }
        ),
        SettingsEntry(
            "❓",
            settingsT(languageCode, "how_to_use"),
            "AppForge Studio ve Terminal kullanım rehberi",
            onOpenHowTo
        ),
        SettingsEntry(
            "ⓘ",
            settingsT(languageCode, "play_guide"),
            "Google Play yayınlama adımları",
            onOpenPlayGuide
        ),
        SettingsEntry(
            "🛡",
            settingsT(languageCode, "legal"),
            "Kullanım koşulları, gizlilik, cihazda derleme ve AI açıklamaları",
            onOpenLegal
        ),
        SettingsEntry(
            "✉",
            settingsT(languageCode, "send_feedback"),
            APPFORGE_FEEDBACK_EMAIL,
            { feedbackOpen = true }
        ),
        SettingsEntry(
            "🗑",
            settingsT(languageCode, "clear_cache"),
            "Geçici build dosyalarını ve önbellekleri temizler",
            onClearCache
        )
    )

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        settingsT(languageCode, "settings"),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        settingsT(languageCode, "settings_subtitle"),
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) { Text("←") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg)
        )

        LazyColumn(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = maxWidth)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                horizontal = horizontalPadding,
                vertical = if (compact) 10.dp else 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(entries) { item ->
                SettingsCardRow(item)
            }
            item {
                Text(
                    "Sürüm ${BuildConfig.VERSION_NAME} · R612",
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            versionTapCount += 1
                            if (versionTapCount >= 7) {
                                versionTapCount = 0
                                onOpenAdmin()
                            }
                        }
                        .padding(16.dp),
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun SettingsCardRow(entry: SettingsEntry) {
    val compact = LocalConfiguration.current.screenWidthDp < 380

    OutlinedCard(
        onClick = entry.onClick,
        colors = CardDefaults.outlinedCardColors(containerColor = androidx.compose.ui.graphics.Color.Black),
        shape = RoundedCornerShape(if (compact) 18.dp else 22.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 12.dp else 16.dp,
                    vertical = if (compact) 14.dp else 18.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedCard(
                colors = CardDefaults.outlinedCardColors(containerColor = androidx.compose.ui.graphics.Color.Black),
                shape = RoundedCornerShape(16.dp)
            ) {
                Box(
                    modifier = Modifier.size(if (compact) 44.dp else 52.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        entry.icon,
                        fontSize = if (compact) 21.sp else 24.sp
                    )
                }
            }

            androidx.compose.foundation.layout.Spacer(
                Modifier.width(if (compact) 10.dp else 14.dp)
            )

            Column(Modifier.weight(1f)) {
                Text(
                    entry.title,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 16.sp else 18.sp
                )
                Text(
                    entry.subtitle,
                    color = TextSecondary,
                    lineHeight = if (compact) 16.sp else 18.sp,
                    fontSize = if (compact) 12.sp else 14.sp
                )
            }

            Text(
                "›",
                fontSize = if (compact) 24.sp else 28.sp,
                color = TextSecondary
            )
        }
    }
}

@Composable
internal fun LanguageSettingsScreen(
    languageCode: String,
    onBack: () -> Unit,
    onSelect: (String) -> Unit
) {
    val configuration = LocalConfiguration.current
    val compact = configuration.screenWidthDp < 380
    val tablet = minOf(configuration.screenWidthDp, configuration.screenHeightDp) >= 600
    val wide = configuration.screenWidthDp >= 600
    val maxWidth = if (wide) 880.dp else 10000.dp
    val horizontalPadding = when {
        compact -> 10.dp
        tablet -> 28.dp
        else -> 16.dp
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    settingsT(languageCode, "choose_language"),
                    fontWeight = FontWeight.Bold
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) { Text("←") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg)
        )

        LazyColumn(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = maxWidth)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                horizontal = horizontalPadding,
                vertical = if (compact) 10.dp else 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(StudioI18n.languages) { lang ->
                OutlinedCard(
                    onClick = { onSelect(lang.code) },
                    colors = CardDefaults.outlinedCardColors(containerColor = androidx.compose.ui.graphics.Color.Black),
                    shape = RoundedCornerShape(if (compact) 17.dp else 20.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(lang.nativeLabel, fontWeight = FontWeight.Bold)
                            Text(
                                lang.englishLabel,
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        RadioButton(
                            selected = lang.code == languageCode,
                            onClick = { onSelect(lang.code) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun LegalCenterScreen(
    languageCode: String,
    onBack: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val compact = configuration.screenWidthDp < 380
    val tablet = minOf(configuration.screenWidthDp, configuration.screenHeightDp) >= 600
    val wide = configuration.screenWidthDp >= 600
    val maxWidth = if (wide) 860.dp else 10000.dp
    val horizontalPadding = when {
        compact -> 10.dp
        tablet -> 28.dp
        else -> 16.dp
    }

    val sections = listOf(
        Triple(
            "📄",
            settingsT(languageCode, "terms_of_use"),
            "AppForge ile dönüştürdüğün veya derlediğin kaynak, içerik, marka, izin ve dağıtım haklarından sen sorumlusun. Yalnız sana ait olan veya kullanma hakkın bulunan içerikleri işle. AppForge'ın güvenlik, imzalama ve mağaza doğrulamalarını aşmaya çalışma."
        ),
        Triple(
            "☁️",
            "Cihazda build ve proje verileri",
            "Normal AppForge build akışı cihaz üzerinde çalışır. Projeler, build geçmişi ve yerel çıktılar cihazdaki AppForge çalışma alanında tutulur. Yalnız kullanıcının açıkça etkinleştirdiği harici entegrasyonlar kendi işlevleri için ilgili hizmetlerle veri alışverişi yapabilir."
        ),
        Triple(
            "🔐",
            settingsT(languageCode, "privacy_policy"),
            "Temel özellikler için üyelik zorunlu değildir; e-posta veya parola ile AppForge kullanıcı hesabı oluşturulmaz. Projeler ve normal build geçmişi cihazda tutulur. Parolalar, API anahtarları ve keystore parolaları Yerel AI bağlamına eklenmez. Google ile yönetici doğrulaması, GitHub bağlantısı ve Google Play satın alma doğrulaması yalnız ilgili özellik kullanıldığında kendi ayrı güvenlik akışları üzerinden çalışır."
        ),
        Triple(
            "🛒",
            "Google Play ödemeleri",
            "AppForge Pro Ömür Boyu tek seferlik Google Play satın alımıdır. Aylık AppForge Pro aboneliği veya ek kota paketi sunulmaz. Satın alma hakkı Google Play üzerinden doğrulanır. İade veya iptal bu hakkı etkileyebilir. Sunucuda doğrulanmış yöneticiler, yönetici oturumları geçerliyken ayrıca ücret ödemeden Pro kullanır."
        ),
        Triple(
            "✨",
            "Yerel AI ve otomasyon",
            "Yerel AI, desteklenen cihazlarda LiteRT-LM ile cihaz üzerinde çalışır ve AppForge'ın güvenli proje/runtime özetini kullanabilir. Gizli anahtarlar bu özete eklenmez. Yerel model internetteki güncel Play kurallarını veya dış servis durumunu kendiliğinden bilemez; emin olmadığı AppForge özelliğini uydurmaması gerekir."
        ),
        Triple(
            "🔌",
            "Üçüncü taraf hizmetleri ve açık kaynak",
            "Google Play, Firebase, AdMob, GitHub ve benzeri entegrasyonlar yalnız kullandığın özelliğe göre devreye girebilir ve kendi şartlarına tabidir. AppForge içinde kullanılan açık kaynak bileşenlerin lisans koşulları dağıtım ve kullanım sırasında geçerliliğini korur."
        )
    )

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    settingsT(languageCode, "legal_title"),
                    fontWeight = FontWeight.Bold
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) { Text("←") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg)
        )

        LazyColumn(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = maxWidth)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                horizontal = horizontalPadding,
                vertical = if (compact) 10.dp else 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 14.dp)
        ) {
            items(sections) { section ->
                LegalInfoCard(
                    icon = section.first,
                    title = section.second,
                    body = section.third
                )
            }
        }
    }
}

@Composable
internal fun LegalInfoCard(
    icon: String,
    title: String,
    body: String
) {
    val compact = LocalConfiguration.current.screenWidthDp < 380

    OutlinedCard(
        colors = CardDefaults.outlinedCardColors(containerColor = androidx.compose.ui.graphics.Color.Black),
        shape = RoundedCornerShape(if (compact) 19.dp else 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (compact) 13.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "$icon  $title",
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 18.sp else 22.sp
            )
            Text(
                body,
                color = TextSecondary,
                lineHeight = if (compact) 19.sp else 21.sp,
                fontSize = if (compact) 13.sp else 14.sp
            )
        }
    }
}
