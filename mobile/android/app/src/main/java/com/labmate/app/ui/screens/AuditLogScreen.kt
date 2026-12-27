package com.labmate.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.TabletAndroid
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.Project
import com.labmate.app.logic.AuditLogger
import com.labmate.app.logic.AuditMerge
import com.labmate.app.logic.AuditSatir
import com.labmate.app.logic.IslemGecmisi
import com.labmate.app.ui.theme.*

/**
 * FD-1-revize (Faz 19): ekran **iki kaynağı birleşik** gösterir —
 *  1. proje `islem_gecmisi` (masaüstü `cihaz="Bilgisayar"` + Android
 *     `cihaz="Tablet"` kayıtları, zincir doğrulaması rozetli),
 *  2. yerel `audit_<id>.log.enc/.txt` zinciri (21 CFR dual-write).
 * Birleştirme/dedupe/sıralama [AuditMerge] saf katmanında yapılır.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditLogScreen(
    projectId: String,
    projectName: String,
    key: ByteArray,
    context: android.content.Context,
    onBack: () -> Unit,
    project: Project? = null
) {
    val islemGecmisi = remember(project) { IslemGecmisi.oku(project) }
    val yerelLogs = remember(projectId, key) { AuditLogger.readLogs(context, projectId, key) }
    val logs = remember(islemGecmisi, yerelLogs) {
        AuditMerge.union(
            AuditMerge.fromIslemGecmisi(islemGecmisi),
            AuditMerge.fromYerel(yerelLogs)
        )
    }
    val profilGorunurAd = remember {
        runCatching {
            com.labmate.app.logic.displayName(
                com.labmate.app.logic.preferences.SettingsManager(context).profilOku()
            )
        }.getOrNull().orEmpty()
    }
    val emergencyCount = logs.count { it.isEmergency }
    val dogrulanamayan = logs.count { !it.hashGecerli }
    val isTampered = remember(logs) {
        logs.any { it.kaynak == AuditSatir.KAYNAK_ISLEM && !it.hashGecerli } ||
            !AuditLogger.verifyChainIntegrity(yerelLogs)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("DENETİM İZİ (AUDIT TRAIL)", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            if (emergencyCount > 0) {
                                Spacer(Modifier.width(8.dp))
                                Badge(containerColor = Color(0xFFB00020)) {
                                    Text("$emergencyCount ACİL", fontSize = 9.sp)
                                }
                            }
                            if (dogrulanamayan > 0) {
                                Spacer(Modifier.width(6.dp))
                                Badge(containerColor = Color(0xFFFF6D00)) {
                                    Text("$dogrulanamayan ⚠", fontSize = 9.sp)
                                }
                            }
                        }
                        Text(projectName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBackIosNew, contentDescription = "Geri", tint = MaterialTheme.colorScheme.primary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Emergency banner
            if (emergencyCount > 0) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFFB00020),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Warning, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Bu projede $emergencyCount adet ACİL DURUM kaydı bulunuyor!",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            // Tamper warning banner
            if (isTampered) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFFFF6D00),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Warning, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "⚠️ LOG BÜTÜNLÜĞÜ BOZULMUŞ! Kayıtlar manipüle edilmiş olabilir.",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            if (logs.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.outline)
                        Text("Henüz denetim kaydı bulunmuyor.", color = MaterialTheme.colorScheme.outline)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // AuditMerge.union zaten tarih (dd.MM.yyyy HH:mm:ss) DESC sıralı
                    items(logs) { entry ->
                        AuditEntryCard(entry, profilGorunurAd)
                    }
                }
            }
        }
    }
}

@Composable
fun AuditEntryCard(entry: AuditSatir, varsayilanProfilAdi: String = "") {
    val isEmergency = entry.isEmergency
    val cardBorderColor = if (isEmergency) Color(0xFFB00020) else MaterialTheme.colorScheme.outlineVariant
    val cardBgColor    = if (isEmergency) Color(0x22B00020)  else MaterialTheme.colorScheme.surface
    val accentColor    = if (isEmergency) Color(0xFFB00020)  else MaterialTheme.colorScheme.primary
    val masaustuKayit  = entry.cihaz == IslemGecmisi.CIHAZ_BILGISAYAR
    val gorunenKisi = remember(entry.kim, varsayilanProfilAdi) {
        val ham = entry.kim.trim()
        if (ham.isNotEmpty() && ham != android.os.Build.MODEL) {
            ham
        } else if (varsayilanProfilAdi.isNotBlank()) {
            varsayilanProfilAdi
        } else {
            ham
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cardBgColor),
        border = androidx.compose.foundation.BorderStroke(if (isEmergency) 2.dp else 1.dp, cardBorderColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Emergency header banner
            if (isEmergency) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFB00020), RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Warning, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("ACİL DURUM / CRITICAL", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                }
                Spacer(Modifier.height(8.dp))
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (isEmergency) Icons.Rounded.Warning else Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(entry.tarih, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.width(8.dp))
                // Cihaz ayrımı: masaüstü (Bilgisayar) ↔ Android (Tablet/yerel)
                CihazRozeti(entry.cihaz, masaustuKayit)
                if (gorunenKisi.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = gorunenKisi,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(entry.action, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = accentColor)
            }

            Spacer(Modifier.height(8.dp))

            Text("Hedef: ${entry.target}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            Text("Kullanıcı: ${gorunenKisi.ifBlank { entry.kim }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)

            if (entry.detay.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    entry.detay,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isEmergency) Color(0xFFB00020) else MaterialTheme.colorScheme.tertiary
                )
            }

            Spacer(Modifier.height(8.dp))
            Divider(color = cardBorderColor)
            Spacer(Modifier.height(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.width(4.dp))
                Text(
                    "Hash: ${entry.currentHash.take(16)}...",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    fontSize = 10.sp
                )
                Spacer(Modifier.weight(1f))
                if (!entry.hashGecerli) {
                    // Bozuk kayıt silinmez; yalnızca rozetlenir (21 CFR)
                    Badge(containerColor = Color(0xFFFF6D00)) {
                        Text("⚠ doğrulanamıyor", fontSize = 9.sp, color = Color.White)
                    }
                }
            }
        }
    }
}

/** Cihaz sütunu rozeti — "Bilgisayar" (masaüstü) ↔ "Tablet"/"Yerel" (Android). */
@Composable
private fun CihazRozeti(cihaz: String, masaustuKayit: Boolean) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (masaustuKayit) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.tertiaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (masaustuKayit) Icons.Rounded.Computer else Icons.Rounded.TabletAndroid,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = if (masaustuKayit) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onTertiaryContainer
            )
            Spacer(Modifier.width(4.dp))
            Text(
                cihaz,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = if (masaustuKayit) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onTertiaryContainer
            )
        }
    }
}
