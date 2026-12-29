package com.labmate.app.ui.components.erlen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.EnvanterKayit
import com.labmate.app.data.ErlenEventType
import com.labmate.app.data.ErlenFlask
import com.labmate.app.data.ErlenFlaskStatus
import com.labmate.app.data.ErlenMediaCategory
import com.labmate.app.data.ErlenMediaEvent
import com.labmate.app.data.ErlenPopulationRecord
import com.labmate.app.data.Experiment
import com.labmate.app.data.ExperimentSetupContainer
import com.labmate.app.data.PopulationFormat
import com.labmate.app.data.Project
import com.labmate.app.data.ProjectFile
import com.labmate.app.logic.ErlenKulturMantigi
import com.labmate.app.logic.InventoryStore
import com.labmate.app.ui.viewmodel.LabMateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** Kapasite hızlı önayarları (mL). */
val ERLEN_KAPASITE_ONAYARLARI = listOf(100.0, 250.0, 500.0, 1000.0, 2000.0)

/** Özel besiyeri renk paleti. */
val ERLEN_OZEL_RENK_PALETI = listOf(
    "#E9C46A",
    "#D8EEF8",
    "#C97D3A",
    "#81C784",
    "#EF9A9A",
    "#CE93D8",
    "#80CBC4",
    "#90A4AE"
)

private val CEKIM_AMACLARI = listOf(
    "Örnek Alma (OD/CFU)",
    "Pasaj / Alt Kültür",
    "Hasat",
    "Analiz / HPLC",
    "Diğer"
)

/** Ortak Besiyeri Kaynağı Seçici durum modeli (0=Hazır, 1=Özel, 2=Envanter). */
data class SeciliBesiyeriKaynak(
    val mod: Int = 0,
    val ad: String = "LB Broth",
    val renkHex: String = "#E9C46A",
    val envanterId: String? = null
)

/**
 * Ortak Besiyeri Kaynağı Seçici Bileşeni:
 * - **Hazır**: [ErlenKulturMantigi.HAZIR_SIVI_BESIYERLERI] dropdown seçimi
 * - **Özel**: Serbest düz metin besiyeri adı + seçilebilir renk noktaları
 * - **Envanter**: Gerçek envanter kayıtlarından aramalı/seçilebilir liste
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BesiyeriKaynakSecici(
    secim: SeciliBesiyeriKaynak,
    onSecimDegisti: (SeciliBesiyeriKaynak) -> Unit,
    envanterKayitlari: List<EnvanterKayit>,
    baslik: String = "Besiyeri Kaynağı",
    modifier: Modifier = Modifier
) {
    var hazirAcik by remember { mutableStateOf(false) }
    var envanterArama by remember { mutableStateOf("") }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (baslik.isNotBlank()) {
            Text(
                text = baslik,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 3 Mod FilterChip satırı
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = secim.mod == 0,
                onClick = {
                    val ilk = ErlenKulturMantigi.HAZIR_SIVI_BESIYERLERI.firstOrNull {
                        it.ad.equals(secim.ad, ignoreCase = true)
                    } ?: ErlenKulturMantigi.HAZIR_SIVI_BESIYERLERI.first()
                    onSecimDegisti(
                        SeciliBesiyeriKaynak(
                            mod = 0,
                            ad = ilk.ad,
                            renkHex = ilk.renkHex,
                            envanterId = null
                        )
                    )
                },
                label = { Text("Hazır", fontSize = 12.sp) },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = secim.mod == 1,
                onClick = {
                    onSecimDegisti(
                        secim.copy(
                            mod = 1,
                            envanterId = null
                        )
                    )
                },
                label = { Text("Özel", fontSize = 12.sp) },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = secim.mod == 2,
                onClick = {
                    onSecimDegisti(secim.copy(mod = 2))
                },
                label = {
                    Text(
                        if (envanterKayitlari.isNotEmpty()) "Envanter (${envanterKayitlari.size})" else "Envanter",
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                modifier = Modifier.weight(1.25f)
            )
        }

        when (secim.mod) {
            // ── 1. HAZIR BESİYERLERİ DROPDOWN ──
            0 -> {
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { hazirAcik = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(Color(ErlenKulturMantigi.parseHexColorArgb(secim.renkHex)))
                                .border(0.8.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = secim.ad.ifBlank { "Hazır besiyeri seçin" },
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                    }

                    DropdownMenu(
                        expanded = hazirAcik,
                        onDismissRequest = { hazirAcik = false }
                    ) {
                        ErlenKulturMantigi.HAZIR_SIVI_BESIYERLERI.forEach { hazir ->
                            DropdownMenuItem(
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(Color(ErlenKulturMantigi.parseHexColorArgb(hazir.renkHex)))
                                            .border(0.8.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                    )
                                },
                                text = { Text(hazir.ad, fontSize = 13.sp) },
                                onClick = {
                                    onSecimDegisti(
                                        SeciliBesiyeriKaynak(
                                            mod = 0,
                                            ad = hazir.ad,
                                            renkHex = hazir.renkHex,
                                            envanterId = null
                                        )
                                    )
                                    hazirAcik = false
                                }
                            )
                        }
                    }
                }
            }

            // ── 2. ÖZEL DÜZ METİN + RENK NOKTALARI ──
            1 -> {
                OutlinedTextField(
                    value = secim.ad,
                    onValueChange = { yeniAd ->
                        onSecimDegisti(
                            secim.copy(
                                mod = 1,
                                ad = yeniAd,
                                envanterId = null
                            )
                        )
                    },
                    label = { Text("Özel Besiyeri / Takviye Adı") },
                    placeholder = { Text("Örn: Minimal Tuz + %1 Gliserol, IPTG 1 mM") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Renk:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ERLEN_OZEL_RENK_PALETI.forEach { hex ->
                            val secili = secim.renkHex.equals(hex, ignoreCase = true)
                            val renk = Color(ErlenKulturMantigi.parseHexColorArgb(hex))
                            Box(
                                modifier = Modifier
                                    .size(if (secili) 28.dp else 24.dp)
                                    .clip(CircleShape)
                                    .background(renk)
                                    .border(
                                        width = if (secili) 2.5.dp else 1.dp,
                                        color = if (secili) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        onSecimDegisti(secim.copy(renkHex = hex, envanterId = null))
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (secili) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = "Seçili renk",
                                        tint = Color.Black.copy(alpha = 0.75f),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ── 3. ENVANTER SEÇİCİ (ARAMALI) ──
            2 -> {
                if (envanterKayitlari.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                "Bu proje veya laboratuvarda görünür envanter kaydı bulunamadı. Envanter sekmesinden stok ekleyebilir veya Hazır / Özel modunu kullanabilirsiniz.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = envanterArama,
                        onValueChange = { envanterArama = it },
                        label = { Text("Envanterde ara (ad, lokasyon…)") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (envanterArama.isNotEmpty()) {
                                IconButton(onClick = { envanterArama = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Temizle", modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp)
                    )

                    val filtrelenmis = remember(envanterKayitlari, envanterArama) {
                        val q = envanterArama.trim().lowercase(Locale.ROOT)
                        if (q.isEmpty()) envanterKayitlari
                        else envanterKayitlari.filter {
                            it.ad.lowercase(Locale.ROOT).contains(q) ||
                                it.lokasyon.lowercase(Locale.ROOT).contains(q) ||
                                it.notlar.lowercase(Locale.ROOT).contains(q)
                        }
                    }

                    if (!secim.envanterId.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Inventory2,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    "Seçili Envanter: ${secim.ad}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 176.dp)
                    ) {
                        if (filtrelenmis.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "Aramayla eşleşen envanter kaydı yok.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                filtrelenmis.forEachIndexed { idx, kayit ->
                                    val secili = secim.envanterId == kayit.eid
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                if (secili) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                                else Color.Transparent
                                            )
                                            .clickable {
                                                onSecimDegisti(
                                                    SeciliBesiyeriKaynak(
                                                        mod = 2,
                                                        ad = kayit.ad,
                                                        renkHex = ErlenKulturMantigi.renkHexBul(kayit.ad),
                                                        envanterId = kayit.eid
                                                    )
                                                )
                                            }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            if (secili) Icons.Rounded.Check else Icons.Rounded.Inventory2,
                                            contentDescription = null,
                                            tint = if (secili) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = kayit.ad,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = if (secili) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val altBilgi = buildString {
                                                append("${formatDeger(kayit.miktar)} ${kayit.birim}".trim())
                                                if (kayit.lokasyon.isNotBlank()) append(" · ${kayit.lokasyon}")
                                            }
                                            Text(
                                                text = altBilgi,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (kayit.labKapsami) Color(0xFF1D9E75).copy(alpha = 0.14f)
                                            else MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                text = if (kayit.labKapsami) "Lab" else "Proje",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (kayit.labKapsami) Color(0xFF1D9E75)
                                                else MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (idx < filtrelenmis.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Sıvı Besiyeri Erlen Düzeneği (`setupType == "ERLEN"`) İnteraktif İzleyicisi.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ErlenSetupViewer(
    project: Project,
    experiment: Experiment,
    setupFile: ProjectFile,
    container: ExperimentSetupContainer,
    viewModel: LabMateViewModel,
    isEditMode: Boolean = false
) {
    val context = LocalContext.current
    val erlens = remember(container) { container.erlens?.toList() ?: emptyList() }

    // Proje + Lab görünür envanter kayıtlarını yükle
    var envanterKayitlari by remember { mutableStateOf<List<EnvanterKayit>>(emptyList()) }
    LaunchedEffect(project.id) {
        envanterKayitlari = withContext(Dispatchers.IO) {
            try {
                InventoryStore.init(context)
                EnvanterKayit.gorunurOlanlar(project.id)
                    .sortedBy { it.ad.lowercase(Locale.ROOT) }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    var selectedFlaskId by remember(setupFile.id) {
        mutableStateOf(erlens.firstOrNull()?.id)
    }
    LaunchedEffect(erlens) {
        if (erlens.isEmpty()) {
            selectedFlaskId = null
        } else if (selectedFlaskId == null || erlens.none { it.id == selectedFlaskId }) {
            selectedFlaskId = erlens.first().id
        }
    }

    val activeFlask = erlens.find { it.id == selectedFlaskId } ?: erlens.firstOrNull()

    var activeSubTab by remember(setupFile.id) { mutableIntStateOf(0) }
    var showCreateFlaskDialog by remember { mutableStateOf(false) }
    var editingFlask by remember { mutableStateOf<ErlenFlask?>(null) }
    var deletingFlask by remember { mutableStateOf<ErlenFlask?>(null) }
    var summaryFlask by remember { mutableStateOf<ErlenFlask?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ── 1. ÇOKLU ERLEN SEÇİCİ ŞERİDİ ────────────────────────────────────
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    erlens.forEach { flask ->
                        val isSelected = flask.id == activeFlask?.id
                        val curVol = ErlenKulturMantigi.toplamHacimMl(flask)
                        val mixColor = Color(ErlenKulturMantigi.karisimRengiArgb(flask.components))
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedFlaskId = flask.id },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(mixColor)
                                        .border(0.7.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                )
                            },
                            label = {
                                Text(
                                    "${flask.code} · ${formatDeger(curVol)}/${formatDeger(flask.capacityMl)} mL",
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        )
                    }

                    FilledTonalButton(
                        onClick = { showCreateFlaskDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Yeni Erlen", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Seçili erlen üst özet & düzenle/sil aksiyonları
                if (activeFlask != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = buildString {
                                        append(activeFlask.code)
                                        if (activeFlask.label.isNotBlank()) append(" — ${activeFlask.label}")
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = durumRengi(activeFlask.status).copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = ErlenFlaskStatus.baslik(activeFlask.status),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = durumRengi(activeFlask.status),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (activeFlask.organismName.isNotBlank()) {
                                Text(
                                    text = "Organizma: ${activeFlask.organismName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(
                                onClick = { editingFlask = activeFlask },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Edit,
                                    contentDescription = "Erleni Düzenle",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { deletingFlask = activeFlask },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "Erleni Sil",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── BOŞ DURUM ───────────────────────────────────────────────────────
        if (activeFlask == null) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Rounded.Science,
                        contentDescription = null,
                        modifier = Modifier.size(54.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    )
                    Text(
                        "Bu düzenekte henüz erlen yok",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Sıvı besiyeri kültürü, homojen çekim ve büyüme eğrisi takibi için ilk erleninizi ekleyin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = { showCreateFlaskDialog = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("İlk Erleni Ekle")
                    }
                }
            }
        } else {
            // ── 2. KONİK ERLEN & KAPASİTE KARTI ─────────────────────────────
            ErlenKapasiteVeBilesimKarti(
                flask = activeFlask,
                onFlaskClick = { summaryFlask = activeFlask },
                onUpdateFlask = { updated ->
                    viewModel.updateErlenFlask(project.id, setupFile.id, updated)
                }
            )

            // ── 3. ALT SEKMELER (Ortam & Çekim | Popülasyon | Geçmiş) ───────
            val altSekmeler = listOf(
                Triple("Ortam & Çekim", Icons.Rounded.WaterDrop, 0),
                Triple("Popülasyon", Icons.Rounded.AutoGraph, 1),
                Triple("Geçmiş", Icons.Rounded.History, 2)
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                TabRow(
                    selectedTabIndex = activeSubTab,
                    containerColor = Color.Transparent,
                    contentColor = Color(0xFF1D9E75),
                    divider = {}
                ) {
                    altSekmeler.forEach { (baslik, ikon, idx) ->
                        Tab(
                            selected = activeSubTab == idx,
                            onClick = { activeSubTab = idx },
                            text = {
                                Text(
                                    baslik,
                                    fontSize = 12.sp,
                                    fontWeight = if (activeSubTab == idx) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            icon = { Icon(ikon, contentDescription = baslik, modifier = Modifier.size(18.dp)) }
                        )
                    }
                }
            }

            when (activeSubTab) {
                0 -> ErlenOrtamVeCekimSekmesi(
                    flask = activeFlask,
                    envanterKayitlari = envanterKayitlari,
                    onWithdrawAndReplenish = { withdrawMl, purpose, autoReplenish, kaynak, addEstPop, note ->
                        viewModel.withdrawAndReplenishErlen(
                            projectId = project.id,
                            fileId = setupFile.id,
                            flaskId = activeFlask.id,
                            withdrawMl = withdrawMl,
                            purpose = purpose,
                            autoReplenish = autoReplenish,
                            mediaName = if (autoReplenish) kaynak.ad else null,
                            colorHex = if (autoReplenish) kaynak.renkHex else null,
                            inventoryId = if (autoReplenish) kaynak.envanterId else null,
                            addEstPop = addEstPop,
                            note = note
                        )
                    },
                    onAddOrTopUpMedia = { kaynak, amountOrTargetMl, isTopUp, addEstPop, note ->
                        viewModel.addOrTopUpErlenMedia(
                            projectId = project.id,
                            fileId = setupFile.id,
                            flaskId = activeFlask.id,
                            mediaName = kaynak.ad,
                            colorHex = kaynak.renkHex,
                            inventoryId = kaynak.envanterId,
                            amountOrTargetMl = amountOrTargetMl,
                            isTopUp = isTopUp,
                            addEstPop = addEstPop,
                            note = note
                        )
                    }
                )

                1 -> ErlenPopulasyonSekmesi(
                    flask = activeFlask,
                    onSavePopulation = { record, isUpdate ->
                        viewModel.saveErlenPopulation(
                            projectId = project.id,
                            fileId = setupFile.id,
                            flaskId = activeFlask.id,
                            record = record,
                            isUpdate = isUpdate
                        )
                    },
                    onDeletePopulation = { recordId ->
                        viewModel.deleteErlenPopulation(
                            projectId = project.id,
                            fileId = setupFile.id,
                            flaskId = activeFlask.id,
                            recordId = recordId
                        )
                    }
                )

                2 -> ErlenGecmisSekmesi(flask = activeFlask)
            }
        }

        Spacer(Modifier.height(72.dp))
    }

    // ── DİYALOGLAR ──────────────────────────────────────────────────────────
    if (showCreateFlaskDialog) {
        val nextCode = remember(erlens) { ErlenKulturMantigi.sonrakiErlenKodu(erlens) }
        ErlenOlusturDuzenleDiyalogu(
            baslangicFlask = null,
            varsayilanKod = nextCode,
            envanterKayitlari = envanterKayitlari,
            onDismiss = { showCreateFlaskDialog = false },
            onConfirm = { yeniFlask ->
                viewModel.addErlenFlask(project.id, setupFile.id, yeniFlask)
                selectedFlaskId = yeniFlask.id
                showCreateFlaskDialog = false
            }
        )
    }

    if (editingFlask != null) {
        val hedef = editingFlask!!
        ErlenOlusturDuzenleDiyalogu(
            baslangicFlask = hedef,
            varsayilanKod = hedef.code,
            envanterKayitlari = envanterKayitlari,
            onDismiss = { editingFlask = null },
            onConfirm = { guncel ->
                viewModel.updateErlenFlask(project.id, setupFile.id, guncel)
                editingFlask = null
            }
        )
    }

    if (deletingFlask != null) {
        val silinecek = deletingFlask!!
        AlertDialog(
            onDismissRequest = { deletingFlask = null },
            title = { Text("Erleni Sil", fontWeight = FontWeight.Bold) },
            text = {
                Text("'${silinecek.code}' erlenini ve tüm hacim/popülasyon geçmişini silmek istediğinize emin misiniz?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteErlenFlask(project.id, setupFile.id, silinecek.id)
                        deletingFlask = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Sil") }
            },
            dismissButton = {
                TextButton(onClick = { deletingFlask = null }) { Text("İptal") }
            }
        )
    }

    if (summaryFlask != null) {
        ErlenHizliOzetDiyalogu(
            flask = summaryFlask!!,
            onDismiss = { summaryFlask = null }
        )
    }
}

// ── 2. KONİK ERLEN & KAPASİTE / BİLEŞİM KARTI ───────────────────────────────
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ErlenKapasiteVeBilesimKarti(
    flask: ErlenFlask,
    onFlaskClick: () -> Unit,
    onUpdateFlask: (ErlenFlask) -> Unit
) {
    val totalVol = remember(flask.components) { ErlenKulturMantigi.toplamHacimMl(flask) }
    val fillPct = remember(flask.components, flask.capacityMl) { ErlenKulturMantigi.dolulukYuzdesi(flask) }
    val snapshot = remember(flask.components) { ErlenKulturMantigi.bilesimSnapshotOlustur(flask.components) }

    var customCapText by remember(flask.id, flask.capacityMl) {
        mutableStateOf(formatDeger(flask.capacityMl))
    }
    var sliderRpm by remember(flask.id, flask.shakingRpm) {
        mutableStateOf(flask.shakingRpm.toFloat().coerceIn(0f, 350f))
    }
    var sliderTemp by remember(flask.id, flask.temperatureC) {
        mutableStateOf(flask.temperatureC.toFloat().coerceIn(4f, 65f))
    }

    val parsedCap = customCapText.trim().replace(",", ".").toDoubleOrNull()
    val capError = when {
        parsedCap == null || !parsedCap.isFinite() || parsedCap <= 0.0 -> "Geçerli pozitif bir kapasite girin."
        parsedCap < totalVol - 1e-4 -> "Kapasite mevcut hacimden (${formatDeger(totalVol)} mL) küçük olamaz."
        else -> null
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 520.dp
                if (wide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.width(175.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            LabErlenmeyer(
                                flask = flask,
                                modifier = Modifier.width(168.dp),
                                onClick = onFlaskClick
                            )
                            Text(
                                "${formatDeger(totalVol)} / ${formatDeger(flask.capacityMl)} mL (%${fillPct.roundToInt()})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (fillPct > 45.0) Color(0xFFEF6C00) else Color(0xFF1D9E75)
                            )
                            Text(
                                "Özet için dokunun",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            KapasiteVeKosulKontrolleri(
                                flask = flask,
                                totalVol = totalVol,
                                customCapText = customCapText,
                                onCustomCapTextChange = { customCapText = it },
                                capError = capError,
                                parsedCap = parsedCap,
                                sliderRpm = sliderRpm,
                                onSliderRpmChange = { sliderRpm = it },
                                sliderTemp = sliderTemp,
                                onSliderTempChange = { sliderTemp = it },
                                onUpdateFlask = onUpdateFlask
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LabErlenmeyer(
                                flask = flask,
                                modifier = Modifier.width(142.dp),
                                onClick = onFlaskClick
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    "${formatDeger(totalVol)} mL",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    "Kapasite: ${formatDeger(flask.capacityMl)} mL · Doluluk %${fillPct.roundToInt()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (fillPct > 45.0) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xFFEF6C00).copy(alpha = 0.14f)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Warning,
                                                contentDescription = null,
                                                tint = Color(0xFFEF6C00),
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                "Havalandırma için %20–40 önerilir",
                                                fontSize = 10.5.sp,
                                                color = Color(0xFFEF6C00),
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        "Erlen görseline dokunarak hızlı özeti açabilirsiniz.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        KapasiteVeKosulKontrolleri(
                            flask = flask,
                            totalVol = totalVol,
                            customCapText = customCapText,
                            onCustomCapTextChange = { customCapText = it },
                            capError = capError,
                            parsedCap = parsedCap,
                            sliderRpm = sliderRpm,
                            onSliderRpmChange = { sliderRpm = it },
                            sliderTemp = sliderTemp,
                            onSliderTempChange = { sliderTemp = it },
                            onUpdateFlask = onUpdateFlask
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            // ── ANLIK HOMOJEN BİLEŞİM ÇUBUĞU + BİLEŞEN LİSTESİ ──────────────
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Anlık Homojen Bileşim",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "${flask.components.size} bileşen · ${formatDeger(totalVol)} mL",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (snapshot.isEmpty()) {
                    Text(
                        "Erlen şu an boş — Ortam & Çekim sekmesinden besiyeri ekleyebilirsiniz.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    // Segmentli yatay karışım çubuğu
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(7.dp))
                    ) {
                        snapshot.forEach { comp ->
                            val w = comp.percent.toFloat().coerceAtLeast(1f)
                            Box(
                                modifier = Modifier
                                    .weight(w)
                                    .fillMaxHeight()
                                    .background(Color(ErlenKulturMantigi.parseHexColorArgb(comp.colorHex)))
                            )
                        }
                    }

                    // Bileşen döküm satırları
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val compMap = flask.components.associateBy { it.mediaName.lowercase(Locale.ROOT) }
                        snapshot.forEach { item ->
                            val rawComp = compMap[item.mediaName.lowercase(Locale.ROOT)]
                            val isInventory = !rawComp?.inventoryId.isNullOrBlank() ||
                                rawComp?.category == ErlenMediaCategory.INVENTORY
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(11.dp)
                                        .clip(CircleShape)
                                        .background(Color(ErlenKulturMantigi.parseHexColorArgb(item.colorHex)))
                                        .border(0.7.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                )
                                Text(
                                    text = item.mediaName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isInventory) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color(0xFF1D9E75).copy(alpha = 0.14f)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Inventory2,
                                                contentDescription = null,
                                                tint = Color(0xFF1D9E75),
                                                modifier = Modifier.size(11.dp)
                                            )
                                            Text(
                                                "Envanter",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFF1D9E75)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${formatDeger(item.volumeMl)} mL",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "%${formatDeger(item.percent, 1)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(44.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KapasiteVeKosulKontrolleri(
    flask: ErlenFlask,
    totalVol: Double,
    customCapText: String,
    onCustomCapTextChange: (String) -> Unit,
    capError: String?,
    parsedCap: Double?,
    sliderRpm: Float,
    onSliderRpmChange: (Float) -> Unit,
    sliderTemp: Float,
    onSliderTempChange: (Float) -> Unit,
    onUpdateFlask: (ErlenFlask) -> Unit
) {
    // Kapasite hızlı önayarları
    Text(
        "Erlen Kapasitesi (mL)",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ERLEN_KAPASITE_ONAYARLARI.forEach { preset ->
            val enabled = preset >= totalVol - 1e-4
            val selected = kotlin.math.abs(flask.capacityMl - preset) < 0.5
            FilterChip(
                selected = selected,
                enabled = enabled,
                onClick = {
                    onCustomCapTextChange(formatDeger(preset))
                    onUpdateFlask(flask.copy(capacityMl = preset))
                },
                label = { Text("${preset.toInt()} mL", fontSize = 11.5.sp) }
            )
        }
    }

    // Özel kapasite girişi + Kaydet
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = customCapText,
            onValueChange = onCustomCapTextChange,
            label = { Text("Özel Kapasite (mL)") },
            isError = capError != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.weight(1f)
        )
        FilledTonalButton(
            enabled = capError == null && parsedCap != null && kotlin.math.abs(parsedCap - flask.capacityMl) > 1e-3,
            onClick = {
                val cap = parsedCap ?: return@FilledTonalButton
                onUpdateFlask(flask.copy(capacityMl = cap))
            },
            shape = RoundedCornerShape(10.dp)
        ) {
            Text("Kaydet", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    if (capError != null) {
        Text(capError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
    }

    // Çalkalama (RPM) kaydırıcısı
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Text("Çalkalama Hızı", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "${sliderRpm.roundToInt()} RPM",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = sliderRpm,
            onValueChange = { onSliderRpmChange(it) },
            onValueChangeFinished = {
                val newRpm = (sliderRpm / 5f).roundToInt() * 5
                onSliderRpmChange(newRpm.toFloat())
                if (newRpm != flask.shakingRpm) {
                    onUpdateFlask(flask.copy(shakingRpm = newRpm))
                }
            },
            valueRange = 0f..350f
        )
    }

    // Sıcaklık (°C) kaydırıcısı
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Rounded.Thermostat, contentDescription = null, tint = Color(0xFFD85A30), modifier = Modifier.size(16.dp))
                Text("İnkübasyon Sıcaklığı", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            }
            val tempGoster = (sliderTemp * 2f).roundToInt() / 2.0
            Text(
                "${formatDeger(tempGoster, 1)} °C",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFD85A30)
            )
        }
        Slider(
            value = sliderTemp,
            onValueChange = { onSliderTempChange(it) },
            onValueChangeFinished = {
                val newTemp = (sliderTemp * 2f).roundToInt() / 2.0
                onSliderTempChange(newTemp.toFloat())
                if (kotlin.math.abs(newTemp - flask.temperatureC) > 0.05) {
                    onUpdateFlask(flask.copy(temperatureC = newTemp))
                }
            },
            valueRange = 4f..65f
        )
    }
}

// ── SEKME 1: ORTAM & ÇEKİM ──────────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ErlenOrtamVeCekimSekmesi(
    flask: ErlenFlask,
    envanterKayitlari: List<EnvanterKayit>,
    onWithdrawAndReplenish: (
        withdrawMl: Double,
        purpose: String,
        autoReplenish: Boolean,
        kaynak: SeciliBesiyeriKaynak,
        addEstPop: Boolean,
        note: String
    ) -> Unit,
    onAddOrTopUpMedia: (
        kaynak: SeciliBesiyeriKaynak,
        amountOrTargetMl: Double,
        isTopUp: Boolean,
        addEstPop: Boolean,
        note: String
    ) -> Unit
) {
    val totalVol = remember(flask.components) { ErlenKulturMantigi.toplamHacimMl(flask) }
    val dominantComp = remember(flask.components) { flask.components.maxByOrNull { it.volumeMl } }

    // ── Kart A: Homojen Ortam Çekimi durumları ──
    var withdrawText by remember(flask.id) { mutableStateOf("") }
    var purpose by remember(flask.id) { mutableStateOf(CEKIM_AMACLARI.first()) }
    var purposeExpanded by remember { mutableStateOf(false) }
    var withdrawNote by remember(flask.id) { mutableStateOf("") }
    var autoReplenish by remember(flask.id) { mutableStateOf(false) }
    var addEstPopWithdraw by remember(flask.id) { mutableStateOf(true) }
    var replenishSource by remember(flask.id) {
        mutableStateOf(
            SeciliBesiyeriKaynak(
                mod = if (!dominantComp?.inventoryId.isNullOrBlank()) 2 else 0,
                ad = dominantComp?.mediaName?.ifBlank { "LB Broth" } ?: "LB Broth",
                renkHex = dominantComp?.colorHex ?: "#E9C46A",
                envanterId = dominantComp?.inventoryId
            )
        )
    }

    val withdrawVal = withdrawText.trim().replace(",", ".").toDoubleOrNull()
    val cekimOnizleme = remember(
        flask,
        withdrawVal,
        autoReplenish,
        replenishSource
    ) {
        if (withdrawVal == null) null
        else ErlenKulturMantigi.homojenCekimOnizleme(
            flask = flask,
            withdrawMl = withdrawVal,
            autoReplenish = autoReplenish,
            replenishMediaName = if (autoReplenish) replenishSource.ad else null,
            replenishColorHex = if (autoReplenish) replenishSource.renkHex else null,
            replenishInventoryId = if (autoReplenish) replenishSource.envanterId else null
        )
    }

    // ── Kart B: Besiyeri Ekle / Hedefe Tamamla durumları ──
    var isTopUpMode by remember(flask.id) { mutableStateOf(false) }
    var addMediaAmountText by remember(flask.id) { mutableStateOf("") }
    var addMediaNote by remember(flask.id) { mutableStateOf("") }
    var addEstPopMedia by remember(flask.id) { mutableStateOf(true) }
    var addMediaSource by remember(flask.id) {
        mutableStateOf(
            SeciliBesiyeriKaynak(
                mod = 0,
                ad = dominantComp?.mediaName?.ifBlank { "LB Broth" } ?: "LB Broth",
                renkHex = dominantComp?.colorHex ?: "#E9C46A",
                envanterId = null
            )
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // ═══════════════════════════════════════════════════════════════════
        // KART A: HOMOJEN ORTAM ÇEKİMİ + OPSİYONEL OTOMATİK TAMAMLAMA
        // ═══════════════════════════════════════════════════════════════════
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.LocalDrink, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Homojen Ortam Çekimi", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Tüm bileşenler mevcut oranları korunarak çekilir.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Çekilecek hacim + hızlı yüzde chip'leri
                OutlinedTextField(
                    value = withdrawText,
                    onValueChange = { withdrawText = it },
                    label = { Text("Çekilecek Hacim (mL) — Mevcut: ${formatDeger(totalVol)} mL") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(10, 25, 50).forEach { pct ->
                        val amt = totalVol * (pct / 100.0)
                        FilterChip(
                            selected = withdrawVal != null && totalVol > 0.0 && kotlin.math.abs(withdrawVal - amt) < 0.05,
                            enabled = totalVol > 0.0,
                            onClick = { withdrawText = formatDeger(amt, 2) },
                            label = { Text("%$pct (${formatDeger(amt, 1)} mL)", fontSize = 11.5.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Amaç seçici dropdown
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { purposeExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            "Amaç: $purpose",
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(expanded = purposeExpanded, onDismissRequest = { purposeExpanded = false }) {
                        CEKIM_AMACLARI.forEach { secenek ->
                            DropdownMenuItem(
                                text = { Text(secenek, fontSize = 13.sp) },
                                onClick = {
                                    purpose = secenek
                                    purposeExpanded = false
                                }
                            )
                        }
                    }
                }

                // Otomatik tamamlama Switch
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Çekilen Hacmi Otomatik Besiyeri ile Tamamla",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Yarı-sürekli kültür (fed-batch / chemostat) için eşit hacimde taze ortam ekler.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = autoReplenish,
                                onCheckedChange = { autoReplenish = it }
                            )
                        }

                        AnimatedVisibility(visible = autoReplenish) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                BesiyeriKaynakSecici(
                                    secim = replenishSource,
                                    onSecimDegisti = { replenishSource = it },
                                    envanterKayitlari = envanterKayitlari,
                                    baslik = "Tamamlanacak Taze Besiyeri"
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "Tahmini seyrelme popülasyonunu geçmişe ekle",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = addEstPopWithdraw,
                                        onCheckedChange = { addEstPopWithdraw = it }
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = withdrawNote,
                    onValueChange = { withdrawNote = it },
                    label = { Text("İşlem Notu (opsiyonel)") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // Canlı Homojen Azalma Önizleme Kutusu
                if (cekimOnizleme != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (cekimOnizleme.gecerli) {
                            Color(0xFF1D9E75).copy(alpha = 0.09f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (cekimOnizleme.gecerli) Color(0xFF1D9E75).copy(alpha = 0.35f)
                            else MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (!cekimOnizleme.gecerli) {
                                Text(
                                    cekimOnizleme.hataMesaji ?: "Geçersiz çekim miktarı.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Medium
                                )
                            } else {
                                Text(
                                    "Canlı Homojen İşlem Önizlemesi",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1D9E75)
                                )
                                Text(
                                    buildString {
                                        append("Hacim: ${formatDeger(cekimOnizleme.hacimOnceMl)} mL → ${formatDeger(cekimOnizleme.hacimSonraMl)} mL")
                                        if (autoReplenish) {
                                            append("  |  Seyrelme: ×${formatDeger(cekimOnizleme.seyrelmeOrani, 3)}")
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (cekimOnizleme.yeniSnapshot.isNotEmpty()) {
                                    Text(
                                        "Yeni bileşim: " + cekimOnizleme.yeniSnapshot.joinToString(" · ") {
                                            "${it.mediaName} ${formatDeger(it.volumeMl, 1)} mL (%${formatDeger(it.percent, 1)})"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (autoReplenish && cekimOnizleme.tahminiYeniCfuMl != null) {
                                    Text(
                                        "Tahmini seyrelmiş yoğunluk: ${formatBilimselKisa(cekimOnizleme.tahminiYeniCfuMl)} CFU/mL",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }

                val cekimHazir = cekimOnizleme?.gecerli == true &&
                    (!autoReplenish || replenishSource.ad.trim().isNotEmpty())

                Button(
                    enabled = cekimHazir,
                    onClick = {
                        val amt = withdrawVal ?: return@Button
                        onWithdrawAndReplenish(
                            amt,
                            purpose,
                            autoReplenish,
                            replenishSource,
                            addEstPopWithdraw,
                            withdrawNote.trim()
                        )
                        withdrawText = ""
                        withdrawNote = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        if (autoReplenish) "Çek & Otomatik Besiyeriyle Tamamla" else "Homojen Çekimi Uygula",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // ═══════════════════════════════════════════════════════════════════
        // KART B: BESİYERİ EKLE / HEDEF HACME TAMAMLA
        // ═══════════════════════════════════════════════════════════════════
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.WaterDrop, contentDescription = null, tint = Color(0xFF1D9E75))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Besiyeri Ekle / Hedef Hacme Tamamla", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Doğrudan hacim ekleyin veya belirlenen hedef hacme tamamlayın.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Mod seçici
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !isTopUpMode,
                        onClick = { isTopUpMode = false },
                        label = { Text("Hacim Ekle (+mL)", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = isTopUpMode,
                        onClick = { isTopUpMode = true },
                        label = { Text("Hedef Hacme Tamamla (→mL)", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.weight(1.25f)
                    )
                }

                // Ortak Besiyeri Kaynağı Seçici (Hazır / Özel / Envanter)
                BesiyeriKaynakSecici(
                    secim = addMediaSource,
                    onSecimDegisti = { addMediaSource = it },
                    envanterKayitlari = envanterKayitlari,
                    baslik = "Eklenecek Besiyeri / Takviye"
                )

                OutlinedTextField(
                    value = addMediaAmountText,
                    onValueChange = { addMediaAmountText = it },
                    label = {
                        Text(
                            if (isTopUpMode) "Hedef Toplam Hacim (mL) — Kapasite: ${formatDeger(flask.capacityMl)} mL"
                            else "Eklenecek Hacim (mL) — Boş Alan: ${formatDeger((flask.capacityMl - totalVol).coerceAtLeast(0.0))} mL"
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                if (isTopUpMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(20, 40, 50).forEach { pct ->
                            val targetMl = flask.capacityMl * (pct / 100.0)
                            FilterChip(
                                selected = false,
                                enabled = targetMl > totalVol + 1e-4,
                                onClick = { addMediaAmountText = formatDeger(targetMl, 1) },
                                label = { Text("%$pct (${formatDeger(targetMl, 0)} mL)", fontSize = 11.5.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Canlı önizleme (eksik hacim + yeni doluluk + seyrelme oranı)
                val addVal = addMediaAmountText.trim().replace(",", ".").toDoubleOrNull()
                val addPreviewError: String?
                val eklenecekMlPreview: Double
                val yeniToplamPreview: Double
                val seyrelmePreview: Double

                if (addVal == null) {
                    addPreviewError = null
                    eklenecekMlPreview = 0.0
                    yeniToplamPreview = totalVol
                    seyrelmePreview = 1.0
                } else if (!addVal.isFinite() || addVal <= 0.0) {
                    addPreviewError = "Hacim sıfırdan büyük olmalıdır."
                    eklenecekMlPreview = 0.0
                    yeniToplamPreview = totalVol
                    seyrelmePreview = 1.0
                } else if (isTopUpMode) {
                    val delta = addVal - totalVol
                    eklenecekMlPreview = delta
                    yeniToplamPreview = addVal
                    seyrelmePreview = if (totalVol > 1e-6 && addVal > 1e-6) (totalVol / addVal).coerceIn(0.0, 1.0) else 1.0
                    addPreviewError = when {
                        addVal > flask.capacityMl + 1e-6 -> "Hedef hacim kapasiteyi (${formatDeger(flask.capacityMl)} mL) aşıyor."
                        delta <= 1e-6 -> "Mevcut hacim (${formatDeger(totalVol)} mL) zaten hedefe eşit veya üzerinde."
                        else -> null
                    }
                } else {
                    eklenecekMlPreview = addVal
                    yeniToplamPreview = totalVol + addVal
                    seyrelmePreview = if (totalVol > 1e-6 && yeniToplamPreview > 1e-6) (totalVol / yeniToplamPreview).coerceIn(0.0, 1.0) else 1.0
                    addPreviewError = if (yeniToplamPreview > flask.capacityMl + 1e-6) {
                        "Toplam hacim (${formatDeger(yeniToplamPreview)} mL) kapasiteyi (${formatDeger(flask.capacityMl)} mL) aşıyor."
                    } else null
                }

                if (addVal != null) {
                    val yeniDolulukPct = (yeniToplamPreview / flask.capacityMl.coerceAtLeast(1.0) * 100.0).coerceIn(0.0, 999.0)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (addPreviewError == null) Color(0xFF1D9E75).copy(alpha = 0.09f)
                        else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                        border = BorderStroke(
                            1.dp,
                            if (addPreviewError == null) Color(0xFF1D9E75).copy(alpha = 0.35f)
                            else MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (addPreviewError != null) {
                                Text(
                                    addPreviewError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Medium
                                )
                            } else {
                                Text(
                                    if (isTopUpMode) "Hedef Tamamlama Önizlemesi" else "Besiyeri Ekleme Önizlemesi",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1D9E75)
                                )
                                Text(
                                    "Eklenecek: +${formatDeger(eklenecekMlPreview, 2)} mL ${addMediaSource.ad.ifBlank { "(ad girin)" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Yeni hacim: ${formatDeger(yeniToplamPreview, 1)} mL (%${yeniDolulukPct.roundToInt()} dolu)" +
                                        if (totalVol > 1e-6) "  |  Seyrelme: ×${formatDeger(seyrelmePreview, 3)}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Tahmini seyrelme popülasyonunu geçmişe ekle",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = addEstPopMedia,
                        onCheckedChange = { addEstPopMedia = it }
                    )
                }

                OutlinedTextField(
                    value = addMediaNote,
                    onValueChange = { addMediaNote = it },
                    label = { Text("Not (opsiyonel)") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                val eklemeHazir = addVal != null && addPreviewError == null && addMediaSource.ad.trim().isNotEmpty()
                Button(
                    enabled = eklemeHazir,
                    onClick = {
                        val v = addVal ?: return@Button
                        onAddOrTopUpMedia(
                            addMediaSource,
                            v,
                            isTopUpMode,
                            addEstPopMedia,
                            addMediaNote.trim()
                        )
                        addMediaAmountText = ""
                        addMediaNote = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D9E75))
                ) {
                    Text(
                        if (isTopUpMode) "Hedef Hacme Tamamla" else "Besiyeri Ekle",
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

// ── SEKME 2: POPÜLASYON & BÜYÜME EĞRİSİ ─────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ErlenPopulasyonSekmesi(
    flask: ErlenFlask,
    onSavePopulation: (record: ErlenPopulationRecord, isUpdate: Boolean) -> Unit,
    onDeletePopulation: (recordId: String) -> Unit
) {
    val kinetik = remember(flask.populationHistory, flask.odToCfuFactor) {
        ErlenKulturMantigi.hesaplaBuyumeKinetigi(flask.populationHistory, flask.odToCfuFactor)
    }
    val totalVol = remember(flask.components) { ErlenKulturMantigi.toplamHacimMl(flask) }
    val siraliGecmis = remember(flask.populationHistory) {
        flask.populationHistory.sortedWith(
            compareByDescending<ErlenPopulationRecord> { it.elapsedHours }.thenByDescending { it.timestamp }
        )
    }
    val sonKayit = siraliGecmis.firstOrNull()
    val toplamHucre = remember(kinetik.sonCfuMl, totalVol) {
        val cfu = kinetik.sonCfuMl
        if (cfu != null && cfu > 0.0 && totalVol > 0.0) cfu * totalVol else null
    }

    var chartModeOd by remember(flask.id) { mutableStateOf(false) }

    // Çoklu format giriş / güncelleme formu durumları
    var editingRecord by remember(flask.id) { mutableStateOf<ErlenPopulationRecord?>(null) }
    var selectedFormat by remember(flask.id) { mutableStateOf(PopulationFormat.OD600) }
    var formatMenuOpen by remember { mutableStateOf(false) }
    var valueText by remember(flask.id) { mutableStateOf("") }
    var mantissaText by remember(flask.id) { mutableStateOf("1.5") }
    var exponentText by remember(flask.id) { mutableStateOf("8") }
    var elapsedHoursText by remember(flask.id) {
        mutableStateOf(formatDeger(ErlenKulturMantigi.gecenSaatHesapla(flask), 2))
    }
    var popNote by remember(flask.id) { mutableStateOf("") }

    val bilimselMi = PopulationFormat.bilimselGosterimMi(selectedFormat)
    val parsedRaw = valueText.trim().replace(",", ".").toDoubleOrNull()
    val parsedMant = mantissaText.trim().replace(",", ".").toDoubleOrNull()
    val parsedExp = exponentText.trim().toIntOrNull()
    val parsedHours = elapsedHoursText.trim().replace(",", ".").toDoubleOrNull()

    val effectiveRaw = if (bilimselMi) {
        if (parsedMant != null && parsedExp != null && parsedMant > 0.0) {
            parsedMant * 10.0.pow(parsedExp.toDouble())
        } else null
    } else parsedRaw

    val previewCfu = remember(selectedFormat, effectiveRaw, parsedMant, parsedExp, flask.odToCfuFactor) {
        if (effectiveRaw == null) null
        else ErlenKulturMantigi.normalizeToCfuMl(
            format = selectedFormat,
            rawValue = effectiveRaw,
            mantissa = if (bilimselMi) parsedMant else null,
            exponent = if (bilimselMi) parsedExp else null,
            odToCfuFactor = flask.odToCfuFactor
        )
    }

    val formGecerli = effectiveRaw != null &&
        (if (selectedFormat == PopulationFormat.LOG10_CFU) effectiveRaw.isFinite() else effectiveRaw > 0.0) &&
        parsedHours != null && parsedHours >= 0.0

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // ── 4 KPI KARTI (2×2) ──
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ErlenKpiKart(
                etiket = "Son Yoğunluk",
                deger = sonKayit?.let { ErlenKulturMantigi.formatPopDegeri(it) } ?: "—",
                altBilgi = kinetik.sonCfuMl?.let { "${formatBilimselKisa(it)} CFU/mL" } ?: "Ölçüm yok",
                renk = Color(0xFF1D9E75),
                modifier = Modifier.weight(1f)
            )
            ErlenKpiKart(
                etiket = "Toplam Hücre (C×V)",
                deger = toplamHucre?.let { formatBilimselKisa(it) } ?: "—",
                altBilgi = "${formatDeger(totalVol)} mL içinde",
                renk = Color(0xFF378ADD),
                modifier = Modifier.weight(1f)
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ErlenKpiKart(
                etiket = "Büyüme Hızı (μ)",
                deger = kinetik.muSaat?.let { "${formatDeger(it, 3)} sa⁻¹" } ?: "—",
                altBilgi = if (kinetik.olcumSayisi < 2) "≥2 ölçüm gerekir" else "${kinetik.olcumSayisi} kayıt",
                renk = Color(0xFF7F77DD),
                modifier = Modifier.weight(1f)
            )
            ErlenKpiKart(
                etiket = "Katlanma Süresi (t_d)",
                deger = kinetik.katlanmaDakika?.let { dk ->
                    if (dk >= 120.0) "${formatDeger(dk / 60.0, 2)} sa" else "${formatDeger(dk, 1)} dk"
                } ?: "—",
                altBilgi = "ln(2) / μ",
                renk = Color(0xFFBA7517),
                modifier = Modifier.weight(1f)
            )
        }

        // ── BÜYÜME EĞRİSİ GRAFİĞİ KARTI ──
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Büyüme Eğrisi", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = !chartModeOd,
                            onClick = { chartModeOd = false },
                            label = { Text("Log₁₀ CFU", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = chartModeOd,
                            onClick = { chartModeOd = true },
                            label = { Text("OD₆₀₀", fontSize = 11.sp) }
                        )
                    }
                }

                ErlenBuyumeGrafigi(
                    records = flask.populationHistory,
                    mediaEvents = flask.mediaHistory,
                    odToCfuFactor = flask.odToCfuFactor,
                    modeOd600 = chartModeOd,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                )

                // Grafik lejantı
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LejantElemani(renk = Color(0xFF1D9E75), metin = "Gerçek ölçüm", iciDolu = true)
                    LejantElemani(renk = Color(0xFFEF6C00), metin = "Tahmini seyrelme", iciDolu = false)
                    LejantElemani(renk = Color(0xFFEF6C00).copy(alpha = 0.7f), metin = "¦ Ortam seyreltme", iciDolu = true)
                }
            }
        }

        // ── ÇOKLU FORMAT GİRİŞ / GÜNCELLEME FORMU ──
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                width = if (editingRecord != null) 1.5.dp else 1.dp,
                color = if (editingRecord != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (editingRecord != null) "Popülasyon Kaydını Güncelle" else "Yeni Popülasyon Ölçümü Ekle",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (editingRecord != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                    if (editingRecord != null) {
                        TextButton(
                            onClick = {
                                editingRecord = null
                                valueText = ""
                                popNote = ""
                                elapsedHoursText = formatDeger(ErlenKulturMantigi.gecenSaatHesapla(flask), 2)
                            }
                        ) { Text("İptal") }
                    }
                }

                // Format seçici
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { formatMenuOpen = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            "Format: ${PopulationFormat.baslik(selectedFormat)}",
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(expanded = formatMenuOpen, onDismissRequest = { formatMenuOpen = false }) {
                        PopulationFormat.tumBasliklar().forEach { (key, label) ->
                            DropdownMenuItem(
                                text = { Text(label, fontSize = 13.sp) },
                                onClick = {
                                    selectedFormat = key
                                    formatMenuOpen = false
                                }
                            )
                        }
                    }
                }

                if (bilimselMi) {
                    // Bilimsel ikili giriş: Katsayı × 10^Üs
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = mantissaText,
                            onValueChange = { mantissaText = it },
                            label = { Text("Katsayı") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        Text("× 10^", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        OutlinedTextField(
                            value = exponentText,
                            onValueChange = { exponentText = it },
                            label = { Text("Üs") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = valueText,
                        onValueChange = { valueText = it },
                        label = { Text("Ölçüm Değeri (${PopulationFormat.birim(selectedFormat)})") },
                        placeholder = {
                            Text(
                                when (selectedFormat) {
                                    PopulationFormat.OD600 -> "Örn: 0.65"
                                    PopulationFormat.LOG10_CFU -> "Örn: 8.40"
                                    PopulationFormat.MCFARLAND -> "Örn: 0.5"
                                    PopulationFormat.DCW_GL -> "Örn: 0.35"
                                    else -> "Değer"
                                }
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = elapsedHoursText,
                        onValueChange = { elapsedHoursText = it },
                        label = { Text("Süre (saat)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(0.9f)
                    )
                    OutlinedTextField(
                        value = popNote,
                        onValueChange = { popNote = it },
                        label = { Text("Not (opsiyonel)") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1.4f)
                    )
                }

                // Canlı Eşdeğer Önizlemesi
                if (previewCfu != null && previewCfu > 0.0) {
                    val eqLog10 = log10(previewCfu)
                    val eqOd = previewCfu / flask.odToCfuFactor.coerceAtLeast(1.0)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Eşdeğer: ${formatBilimselKisa(previewCfu)} CFU/mL  ·  log₁₀ ${formatDeger(eqLog10, 2)}  ·  ≈ ${formatDeger(eqOd, 3)} OD₆₀₀",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }

                Button(
                    enabled = formGecerli,
                    onClick = {
                        val raw = effectiveRaw ?: return@Button
                        val saat = parsedHours ?: return@Button
                        val existing = editingRecord
                        val kayit = ErlenPopulationRecord(
                            id = existing?.id ?: UUID.randomUUID().toString(),
                            timestamp = existing?.timestamp ?: System.currentTimeMillis(),
                            elapsedHours = saat,
                            format = selectedFormat,
                            rawValue = raw,
                            mantissa = if (bilimselMi) parsedMant else null,
                            exponent = if (bilimselMi) parsedExp else null,
                            normalizedCfuMl = previewCfu ?: 0.0,
                            isEstimated = false,
                            isEdited = existing != null,
                            linkedMediaEventId = existing?.linkedMediaEventId,
                            note = popNote.trim()
                        )
                        onSavePopulation(kayit, existing != null)
                        editingRecord = null
                        valueText = ""
                        popNote = ""
                        elapsedHoursText = formatDeger(ErlenKulturMantigi.gecenSaatHesapla(flask), 2)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        if (editingRecord != null) "Kaydı Güncelle" else "Ölçümü Kaydet",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // ── POPÜLASYON GEÇMİŞİ LİSTESİ ──
        Text(
            "Popülasyon Geçmişi (${siraliGecmis.size})",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold
        )

        if (siraliGecmis.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Henüz popülasyon ölçümü kaydedilmedi. Yukarıdaki formdan ilk OD₆₀₀ veya CFU/mL kaydını ekleyin.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                siraliGecmis.forEach { rec ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(
                            1.dp,
                            if (editingRecord?.id == rec.id) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        ErlenKulturMantigi.formatPopDegeri(rec),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (rec.isEstimated) {
                                        KucukRozet("Tahmini", Color(0xFFEF6C00))
                                    }
                                    if (rec.isEdited) {
                                        KucukRozet("Güncellendi", Color(0xFF7F77DD))
                                    }
                                }
                                Text(
                                    "t = ${formatDeger(rec.elapsedHours, 2)} sa · ${formatTarihSaat(rec.timestamp)}" +
                                        if (rec.normalizedCfuMl > 0.0) " · ${formatBilimselKisa(rec.normalizedCfuMl)} CFU/mL" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (rec.note.isNotBlank()) {
                                    Text(
                                        rec.note,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            IconButton(
                                onClick = {
                                    editingRecord = rec
                                    selectedFormat = rec.format
                                    if (PopulationFormat.bilimselGosterimMi(rec.format)) {
                                        val (m, e) = if (rec.mantissa != null && rec.exponent != null) {
                                            rec.mantissa!! to rec.exponent!!
                                        } else {
                                            ErlenKulturMantigi.bilimselAyristir(rec.rawValue)
                                        }
                                        mantissaText = formatDeger(m, 3)
                                        exponentText = e.toString()
                                    } else {
                                        valueText = formatDeger(rec.rawValue, 4)
                                    }
                                    elapsedHoursText = formatDeger(rec.elapsedHours, 2)
                                    popNote = rec.note
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Edit,
                                    contentDescription = "Kaydı Düzenle",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (editingRecord?.id == rec.id) editingRecord = null
                                    onDeletePopulation(rec.id)
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "Kaydı Sil",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── BÜYÜME EĞRİSİ CANVAS GRAFİĞİ ───────────────────────────────────────────
@OptIn(ExperimentalTextApi::class)
@Composable
private fun ErlenBuyumeGrafigi(
    records: List<ErlenPopulationRecord>,
    mediaEvents: List<ErlenMediaEvent>,
    odToCfuFactor: Double,
    modeOd600: Boolean,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val safeFactor = if (odToCfuFactor.isFinite() && odToCfuFactor > 0.0) odToCfuFactor else 8e8

    val points = remember(records, modeOd600, safeFactor) {
        records
            .sortedWith(compareBy<ErlenPopulationRecord> { it.elapsedHours }.thenBy { it.timestamp })
            .mapNotNull { rec ->
                val yVal = if (modeOd600) {
                    if (rec.format == PopulationFormat.OD600 && rec.rawValue.isFinite()) rec.rawValue
                    else if (rec.normalizedCfuMl > 0.0) rec.normalizedCfuMl / safeFactor
                    else null
                } else {
                    if (rec.normalizedCfuMl > 0.0) log10(rec.normalizedCfuMl) else null
                }
                if (yVal != null && yVal.isFinite()) Triple(rec.elapsedHours, yVal, rec.isEstimated) else null
            }
    }

    val dilutionTimes = remember(mediaEvents) {
        mediaEvents
            .filter { it.dilutionRatio < 0.999 && (it.deltaAddMl > 0.0 || it.eventType == ErlenEventType.AUTO_REPLENISH) }
            .map { it.elapsedHours }
    }

    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val axisLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val surfaceColor = MaterialTheme.colorScheme.surface
    val lineColor = Color(0xFF1D9E75)
    val estColor = Color(0xFFEF6C00)

    if (points.isEmpty()) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "Büyüme eğrisi için en az 1 popülasyon ölçümü ekleyin.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f))
    ) {
        val padLeft = 44.dp.toPx()
        val padRight = 14.dp.toPx()
        val padTop = 14.dp.toPx()
        val padBottom = 28.dp.toPx()

        val chartW = (size.width - padLeft - padRight).coerceAtLeast(10f)
        val chartH = (size.height - padTop - padBottom).coerceAtLeast(10f)

        val allTimes = points.map { it.first } + dilutionTimes
        val minT = (allTimes.minOrNull() ?: 0.0).coerceAtMost(0.0)
        val rawMaxT = allTimes.maxOrNull() ?: 1.0
        val maxT = if (rawMaxT - minT < 0.1) minT + 1.0 else rawMaxT * 1.05

        val minYRaw = points.minOf { it.second }
        val maxYRaw = points.maxOf { it.second }
        val ySpan = (maxYRaw - minYRaw).takeIf { it > 1e-4 } ?: if (modeOd600) 0.5 else 1.0
        val minY = (minYRaw - ySpan * 0.12).coerceAtLeast(0.0)
        val maxY = maxYRaw + ySpan * 0.15

        fun mapX(t: Double): Float = padLeft + (((t - minT) / (maxT - minT)).toFloat().coerceIn(0f, 1f)) * chartW
        fun mapY(y: Double): Float = padTop + chartH - (((y - minY) / (maxY - minY)).toFloat().coerceIn(0f, 1f)) * chartH

        // Yatay grid & Y eksen etiketleri
        val ySteps = 4
        for (i in 0..ySteps) {
            val frac = i / ySteps.toFloat()
            val gy = padTop + chartH * (1f - frac)
            drawLine(
                color = gridColor,
                start = Offset(padLeft, gy),
                end = Offset(padLeft + chartW, gy),
                strokeWidth = 1f
            )
            val valAtY = minY + (maxY - minY) * frac
            val label = textMeasurer.measure(
                text = formatDeger(valAtY, if (modeOd600) 2 else 1),
                style = TextStyle(color = axisLabelColor, fontSize = 9.sp)
            )
            drawText(
                textLayoutResult = label,
                topLeft = Offset((padLeft - label.size.width - 6f).coerceAtLeast(2f), gy - label.size.height / 2f)
            )
        }

        // X eksen etiketleri (3 nokta)
        val xSteps = 3
        for (i in 0..xSteps) {
            val frac = i / xSteps.toFloat()
            val gx = padLeft + chartW * frac
            val tVal = minT + (maxT - minT) * frac
            val label = textMeasurer.measure(
                text = "${formatDeger(tVal, 1)}s",
                style = TextStyle(color = axisLabelColor, fontSize = 9.sp)
            )
            drawText(
                textLayoutResult = label,
                topLeft = Offset(
                    (gx - label.size.width / 2f).coerceIn(padLeft, size.width - label.size.width - 2f),
                    padTop + chartH + 6f
                )
            )
        }

        // Ortam yenileme / seyrelme dikey kesikli olay çizgileri
        dilutionTimes.forEach { t ->
            val dx = mapX(t)
            drawLine(
                color = estColor.copy(alpha = 0.72f),
                start = Offset(dx, padTop),
                end = Offset(dx, padTop + chartH),
                strokeWidth = 1.6f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
            )
        }

        // Büyüme eğrisi çizgisi
        if (points.size >= 2) {
            val curvePath = Path().apply {
                points.forEachIndexed { idx, (t, y, _) ->
                    val px = mapX(t)
                    val py = mapY(y)
                    if (idx == 0) moveTo(px, py) else lineTo(px, py)
                }
            }
            drawPath(
                path = curvePath,
                color = lineColor,
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        // Veri noktaları
        points.forEach { (t, y, isEst) ->
            val center = Offset(mapX(t), mapY(y))
            if (isEst) {
                drawCircle(color = surfaceColor, radius = 4.6.dp.toPx(), center = center)
                drawCircle(
                    color = estColor,
                    radius = 4.6.dp.toPx(),
                    center = center,
                    style = Stroke(width = 2.2.dp.toPx())
                )
            } else {
                drawCircle(color = surfaceColor, radius = 5.2.dp.toPx(), center = center)
                drawCircle(color = lineColor, radius = 3.8.dp.toPx(), center = center)
            }
        }
    }
}

// ── SEKME 3: ORTAM DEĞİŞİM GEÇMİŞİ ──────────────────────────────────────────
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ErlenGecmisSekmesi(flask: ErlenFlask) {
    val olaylar = remember(flask.mediaHistory) {
        flask.mediaHistory.sortedByDescending { it.timestamp }
    }
    val toplamCekilen = remember(flask.mediaHistory) {
        flask.mediaHistory.sumOf { it.deltaWithdrawMl }
    }
    val toplamEklenen = remember(flask.mediaHistory) {
        flask.mediaHistory.sumOf { it.deltaAddMl }
    }
    val baslangicHacmi = remember(flask.mediaHistory) {
        flask.mediaHistory.firstOrNull { it.eventType == ErlenEventType.INITIAL_FILL }?.deltaAddMl
            ?: ErlenKulturMantigi.toplamHacimMl(flask)
    }
    val yenilenmeOraniPct = remember(flask.mediaHistory, baslangicHacmi) {
        val sonradanEklenen = flask.mediaHistory
            .filter { it.eventType != ErlenEventType.INITIAL_FILL }
            .sumOf { it.deltaAddMl }
        if (baslangicHacmi > 1e-6) (sonradanEklenen / baslangicHacmi) * 100.0 else 0.0
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 3 KPI kartı
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ErlenKpiKart(
                etiket = "Toplam Çekilen",
                deger = "${formatDeger(toplamCekilen, 1)} mL",
                altBilgi = "Çekim toplamı",
                renk = Color(0xFFEF6C00),
                modifier = Modifier.weight(1f)
            )
            ErlenKpiKart(
                etiket = "Toplam Eklenen",
                deger = "${formatDeger(toplamEklenen, 1)} mL",
                altBilgi = "Dolum dahil",
                renk = Color(0xFF1D9E75),
                modifier = Modifier.weight(1f)
            )
            ErlenKpiKart(
                etiket = "Ortam Yenilenme",
                deger = "%${yenilenmeOraniPct.roundToInt()}",
                altBilgi = "Ek besiyeri / V₀",
                renk = Color(0xFF378ADD),
                modifier = Modifier.weight(1f)
            )
        }

        if (olaylar.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Bu erlen için henüz ortam değişim kaydı yok.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                olaylar.forEach { ev ->
                    val tipRengi = olayTipiRengi(ev.eventType)
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                KucukRozet(ErlenEventType.baslik(ev.eventType), tipRengi)
                                Text(
                                    "t = ${formatDeger(ev.elapsedHours, 2)} sa · ${formatTarihSaat(ev.timestamp)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Text(
                                buildString {
                                    append("${formatDeger(ev.volumeBeforeMl, 1)} mL → ${formatDeger(ev.volumeAfterMl, 1)} mL")
                                    if (ev.deltaWithdrawMl > 0.0) append("  |  −${formatDeger(ev.deltaWithdrawMl, 1)} mL")
                                    if (ev.deltaAddMl > 0.0) append("  |  +${formatDeger(ev.deltaAddMl, 1)} mL")
                                    if (ev.dilutionRatio < 0.999) append("  |  ×${formatDeger(ev.dilutionRatio, 3)}")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold
                            )

                            if (!ev.addedMediaName.isNullOrBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        "Eklenen: ${ev.addedMediaName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium
                                    )
                                    if (!ev.addedInventoryId.isNullOrBlank()) {
                                        KucukRozet("Envanter", Color(0xFF1D9E75))
                                    }
                                }
                            }

                            val aciklama = listOf(ev.purpose, ev.note)
                                .filter { it.isNotBlank() }
                                .joinToString(" — ")
                            if (aciklama.isNotBlank()) {
                                Text(
                                    aciklama,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            // Bileşim snapshot chip'leri
                            if (ev.compositionSnapshot.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    ev.compositionSnapshot.forEach { snap ->
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(ErlenKulturMantigi.parseHexColorArgb(snap.colorHex)))
                                                )
                                                Text(
                                                    "${snap.mediaName} ${formatDeger(snap.volumeMl, 1)} mL (%${formatDeger(snap.percent, 0)})",
                                                    fontSize = 10.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── DİYALOG: YENİ ERLEN OLUŞTUR / ERLEN DÜZENLE ─────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ErlenOlusturDuzenleDiyalogu(
    baslangicFlask: ErlenFlask?,
    varsayilanKod: String,
    envanterKayitlari: List<EnvanterKayit>,
    onDismiss: () -> Unit,
    onConfirm: (ErlenFlask) -> Unit
) {
    val yeniMi = baslangicFlask == null
    var kod by remember { mutableStateOf(baslangicFlask?.code ?: varsayilanKod) }
    var etiket by remember { mutableStateOf(baslangicFlask?.label ?: "") }
    var organizma by remember { mutableStateOf(baslangicFlask?.organismName ?: "") }
    var kapasiteText by remember { mutableStateOf(formatDeger(baslangicFlask?.capacityMl ?: 500.0)) }
    var baslangicHacimText by remember { mutableStateOf("100") }
    var sicaklikText by remember { mutableStateOf(formatDeger(baslangicFlask?.temperatureC ?: 37.0, 1)) }
    var rpmText by remember { mutableStateOf((baslangicFlask?.shakingRpm ?: 180).toString()) }
    var durum by remember { mutableStateOf(baslangicFlask?.status ?: ErlenFlaskStatus.INCUBATING) }
    var durumAcik by remember { mutableStateOf(false) }
    var notlar by remember { mutableStateOf(baslangicFlask?.notes ?: "") }
    var besiyeriKaynak by remember { mutableStateOf(SeciliBesiyeriKaynak()) }

    val mevcutHacim = remember(baslangicFlask) {
        baslangicFlask?.let { ErlenKulturMantigi.toplamHacimMl(it) } ?: 0.0
    }
    val capVal = kapasiteText.trim().replace(",", ".").toDoubleOrNull()
    val initVolVal = baslangicHacimText.trim().replace(",", ".").toDoubleOrNull() ?: 0.0
    val tempVal = sicaklikText.trim().replace(",", ".").toDoubleOrNull() ?: 37.0
    val rpmVal = rpmText.trim().toIntOrNull() ?: 180

    val hata: String? = when {
        kod.trim().isEmpty() -> "Erlen kodu boş olamaz."
        capVal == null || capVal <= 0.0 -> "Geçerli bir kapasite girin."
        !yeniMi && capVal < mevcutHacim - 1e-4 -> "Kapasite mevcut hacimden (${formatDeger(mevcutHacim)} mL) küçük olamaz."
        yeniMi && (initVolVal < 0.0 || initVolVal > capVal) -> "Başlangıç hacmi 0 ile kapasite arasında olmalıdır."
        yeniMi && initVolVal > 0.0 && besiyeriKaynak.ad.trim().isEmpty() -> "Başlangıç besiyeri adı girin."
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (yeniMi) "Yeni Erlen Ekle" else "Erlen Düzenle (${baslangicFlask!!.code})",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = kod,
                        onValueChange = { kod = it },
                        label = { Text("Kod*") },
                        singleLine = true,
                        modifier = Modifier.weight(0.75f)
                    )
                    OutlinedTextField(
                        value = etiket,
                        onValueChange = { etiket = it },
                        label = { Text("Etiket") },
                        placeholder = { Text("Kontrol / Doz 1") },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f)
                    )
                }

                OutlinedTextField(
                    value = organizma,
                    onValueChange = { organizma = it },
                    label = { Text("Organizma / Suş") },
                    placeholder = { Text("Örn: E. coli BL21(DE3)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Kapasite Önayarları (mL)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ERLEN_KAPASITE_ONAYARLARI.forEach { preset ->
                        FilterChip(
                            selected = capVal != null && kotlin.math.abs(capVal - preset) < 0.5,
                            onClick = { kapasiteText = formatDeger(preset) },
                            label = { Text("${preset.toInt()}", fontSize = 11.5.sp) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = kapasiteText,
                        onValueChange = { kapasiteText = it },
                        label = { Text("Kapasite (mL)*") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (yeniMi) {
                        OutlinedTextField(
                            value = baslangicHacimText,
                            onValueChange = { baslangicHacimText = it },
                            label = { Text("Başlangıç (mL)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (yeniMi) {
                    BesiyeriKaynakSecici(
                        secim = besiyeriKaynak,
                        onSecimDegisti = { besiyeriKaynak = it },
                        envanterKayitlari = envanterKayitlari,
                        baslik = "Başlangıç Besiyeri"
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sicaklikText,
                        onValueChange = { sicaklikText = it },
                        label = { Text("Sıcaklık (°C)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = rpmText,
                        onValueChange = { rpmText = it },
                        label = { Text("Çalkalama (RPM)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (!yeniMi) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { durumAcik = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Durum: ${ErlenFlaskStatus.baslik(durum)}", modifier = Modifier.weight(1f))
                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(expanded = durumAcik, onDismissRequest = { durumAcik = false }) {
                            ErlenFlaskStatus.tumBasliklar().forEach { (k, v) ->
                                DropdownMenuItem(
                                    text = { Text(v, fontSize = 13.sp) },
                                    onClick = {
                                        durum = k
                                        durumAcik = false
                                    }
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = notlar,
                    onValueChange = { notlar = it },
                    label = { Text("Notlar") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )

                if (hata != null) {
                    Text(hata, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = hata == null,
                onClick = {
                    val safeCap = capVal ?: return@Button
                    val result = if (yeniMi) {
                        ErlenKulturMantigi.varsayilanErlenOlustur(
                            kod = kod.trim(),
                            kapasiteMl = safeCap,
                            baslangicHacimMl = initVolVal,
                            baslangicBesiyeri = besiyeriKaynak.ad.trim(),
                            renkHex = besiyeriKaynak.renkHex,
                            envanterId = besiyeriKaynak.envanterId,
                            etiket = etiket.trim(),
                            sicaklikC = tempVal,
                            rpm = rpmVal.coerceAtLeast(0),
                            organizma = organizma.trim()
                        ).copy(notes = notlar.trim())
                    } else {
                        baslangicFlask!!.copy(
                            code = kod.trim(),
                            label = etiket.trim(),
                            organismName = organizma.trim(),
                            capacityMl = safeCap,
                            temperatureC = tempVal,
                            shakingRpm = rpmVal.coerceAtLeast(0),
                            status = durum,
                            notes = notlar.trim()
                        )
                    }
                    onConfirm(result)
                }
            ) {
                Text(if (yeniMi) "Ekle" else "Kaydet")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("İptal") }
        }
    )
}

// ── DİYALOG: HIZLI BİLEŞİM & SON ÖLÇÜM ÖZETİ ───────────────────────────────
@Composable
private fun ErlenHizliOzetDiyalogu(
    flask: ErlenFlask,
    onDismiss: () -> Unit
) {
    val totalVol = remember(flask.components) { ErlenKulturMantigi.toplamHacimMl(flask) }
    val fillPct = remember(flask.components, flask.capacityMl) { ErlenKulturMantigi.dolulukYuzdesi(flask) }
    val snapshot = remember(flask.components) { ErlenKulturMantigi.bilesimSnapshotOlustur(flask.components) }
    val kinetik = remember(flask.populationHistory, flask.odToCfuFactor) {
        ErlenKulturMantigi.hesaplaBuyumeKinetigi(flask.populationHistory, flask.odToCfuFactor)
    }
    val sonKayit = remember(flask.populationHistory) {
        flask.populationHistory.maxWithOrNull(
            compareBy<ErlenPopulationRecord> { it.elapsedHours }.thenBy { it.timestamp }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "${flask.code}${if (flask.label.isNotBlank()) " — ${flask.label}" else ""}",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LabErlenmeyer(flask = flask, modifier = Modifier.width(148.dp))
                Text(
                    "${formatDeger(totalVol)} / ${formatDeger(flask.capacityMl)} mL (%${fillPct.roundToInt()}) · ${formatDeger(flask.temperatureC, 1)}°C · ${flask.shakingRpm} RPM",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (flask.organismName.isNotBlank()) {
                    Text("Organizma: ${flask.organismName}", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Anlık Bileşim", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    if (snapshot.isEmpty()) {
                        Text("Boş", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        snapshot.forEach { s ->
                            Text(
                                "• ${s.mediaName}: ${formatDeger(s.volumeMl, 1)} mL (%${formatDeger(s.percent, 1)})",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
                HorizontalDivider()
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Son Popülasyon & Kinetik", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Son ölçüm: ${sonKayit?.let { ErlenKulturMantigi.formatPopDegeri(it) } ?: "Kayıt yok"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (kinetik.muSaat != null) {
                        Text("Büyüme hızı μ: ${formatDeger(kinetik.muSaat, 3)} sa⁻¹", style = MaterialTheme.typography.bodySmall)
                    }
                    if (kinetik.katlanmaDakika != null) {
                        Text("Katlanma süresi t_d: ${formatDeger(kinetik.katlanmaDakika, 1)} dk", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Kapat") }
        }
    )
}

// ── YARDIMCI UI BİLEŞENLERİ & FORMATLAYICILAR ──────────────────────────────
@Composable
private fun ErlenKpiKart(
    etiket: String,
    deger: String,
    altBilgi: String,
    renk: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = renk.copy(alpha = 0.09f),
        border = BorderStroke(1.dp, renk.copy(alpha = 0.24f))
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                etiket,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                deger,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = renk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                altBilgi,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun KucukRozet(metin: String, renk: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = renk.copy(alpha = 0.15f)
    ) {
        Text(
            text = metin,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = renk,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun LejantElemani(renk: Color, metin: String, iciDolu: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (iciDolu) renk else Color.Transparent)
                .border(1.5.dp, renk, CircleShape)
        )
        Text(metin, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun durumRengi(status: String): Color = when (status) {
    ErlenFlaskStatus.INCUBATING -> Color(0xFF1D9E75)
    ErlenFlaskStatus.PREPARED -> Color(0xFF378ADD)
    ErlenFlaskStatus.PAUSED -> Color(0xFFBA7517)
    ErlenFlaskStatus.COMPLETED -> Color(0xFF7F77DD)
    ErlenFlaskStatus.CONTAMINATED -> Color(0xFFE53935)
    else -> Color(0xFF888780)
}

private fun olayTipiRengi(eventType: String): Color = when (eventType) {
    ErlenEventType.INITIAL_FILL -> Color(0xFF378ADD)
    ErlenEventType.WITHDRAW -> Color(0xFFEF6C00)
    ErlenEventType.ADD_MEDIA -> Color(0xFF1D9E75)
    ErlenEventType.AUTO_REPLENISH -> Color(0xFF7F77DD)
    ErlenEventType.TOP_UP -> Color(0xFF00897B)
    else -> Color(0xFF888780)
}

private fun formatDeger(deger: Double, maxOndalik: Int = 2): String {
    if (!deger.isFinite()) return "0"
    val s = String.format(Locale.US, "%.${maxOndalik}f", deger)
    return if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
}

private fun formatBilimselKisa(deger: Double): String {
    if (!deger.isFinite() || deger <= 0.0) return "0"
    val (m, e) = ErlenKulturMantigi.bilimselAyristir(deger)
    val ust = e.toString().map { ch ->
        when (ch) {
            '-' -> '⁻'
            '0' -> '⁰'
            '1' -> '¹'
            '2' -> '²'
            '3' -> '³'
            '4' -> '⁴'
            '5' -> '⁵'
            '6' -> '⁶'
            '7' -> '⁷'
            '8' -> '⁸'
            '9' -> '⁹'
            else -> ch
        }
    }.joinToString("")
    return "${formatDeger(m, 2)} × 10$ust"
}

private fun formatTarihSaat(millis: Long): String {
    return try {
        SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(millis))
    } catch (_: Exception) {
        ""
    }
}
