package com.labmate.app.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.labmate.app.data.*
import com.labmate.app.logic.*
import com.labmate.app.ui.components.petri.HAZIR_PETRI_BESIYERLERI
import com.labmate.app.ui.components.petri.PetriDishCanvas
import com.labmate.app.ui.components.petri.besiyeriZemini
import com.labmate.app.ui.viewmodel.LabMateViewModel
import kotlinx.coroutines.delay
import java.util.UUID

/**
 * Modern, adaptif ve dokunmatik etkileşimli Petri Düzeneği (`setupType == "PETRI"`) İzleyicisi.
 */
@Composable
fun PetriSetupViewer(
    project: Project,
    experiment: Experiment,
    setupFile: ProjectFile,
    container: ExperimentSetupContainer,
    viewModel: LabMateViewModel,
    isEditMode: Boolean = false
) {
    val petris = remember(container) { container.petris?.toList() ?: emptyList() }

    // Canlı sayaç: Sadece en az 1 petri inkübasyondaysa periyodik olarak güncellenir
    var simdi by remember { mutableStateOf(System.currentTimeMillis()) }
    val aktifInkubasyonVar = remember(petris) { petris.any { it.status == PetriIncubationStatus.INCUBATING } }

    LaunchedEffect(aktifInkubasyonVar) {
        if (!aktifInkubasyonVar) return@LaunchedEffect
        while (true) {
            simdi = System.currentTimeMillis()
            delay(15000L) // 15 saniyede bir hafif güncelleme (performans dostu)
        }
    }

    var zonHedefi by remember { mutableStateOf<PetriDish?>(null) }
    var pasajHedefi by remember { mutableStateOf<PetriDish?>(null) }
    var cryoHedefi by remember { mutableStateOf<PetriDish?>(null) }
    var silinecek by remember { mutableStateOf<PetriDish?>(null) }
    var soyHedefi by remember { mutableStateOf<PetriDish?>(null) }
    var duzenHedef by remember { mutableStateOf<PetriDish?>(null) }
    var duzenYeni by remember { mutableStateOf(false) }

    // Hızlı tek eleman zon giriş popup'ı
    var hizliZonEleman by remember { mutableStateOf<Pair<PetriDish, PetriGeometri.YerlesimElemani>?>(null) }
    // Büyük petri önizleme diyaloğu
    var buyukOnizlemePetri by remember { mutableStateOf<PetriDish?>(null) }

    val toplam = petris.size
    val inkubasyonda = petris.count { it.status == PetriIncubationStatus.INCUBATING }
    val hedefiDolan = petris.count { hesaplaPetriInkubasyonDurumu(it, simdi).isTargetReached }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 600.dp

        Column(modifier = Modifier.fillMaxSize()) {

            // ── 1. ÜST İSTATİSTİK & HIZLI EYLEM ÇUBUĞU ────────────────────────
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.50f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IstatistikRozeti(
                            etiket = "Toplam Petri",
                            deger = "$toplam",
                            icon = Icons.Rounded.Biotech,
                            renk = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        IstatistikRozeti(
                            etiket = "İnkübasyonda",
                            deger = "$inkubasyonda",
                            icon = Icons.Rounded.Timer,
                            renk = Color(0xFF1D9E75),
                            modifier = Modifier.weight(1f)
                        )
                        IstatistikRozeti(
                            etiket = "Hedefi Dolan",
                            deger = "$hedefiDolan",
                            icon = Icons.Rounded.NotificationsActive,
                            renk = if (hedefiDolan > 0) Color(0xFFE65100) else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Hızlı Aksiyon Satırı
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = {
                                viewModel.startAllPetrisIncubation(project.id, experiment.id, setupFile.id)
                            },
                            enabled = petris.any { it.status == PetriIncubationStatus.PREPARED || it.status == PetriIncubationStatus.PAUSED },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Tümünü Başlat", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }

                        Button(
                            onClick = { duzenYeni = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Yeni Petri", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // ── 2. PETRİ LİSTESİ / GRİD ─────────────────────────────────────
            if (petris.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Science, contentDescription = null, modifier = Modifier.size(54.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                        Text("Bu düzenekte henüz petri kabı yok", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                        Button(onClick = { duzenYeni = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("İlk Petriyi Ekle")
                        }
                    }
                }
            } else if (isWideScreen) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 340.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(petris, key = { it.id }) { petri ->
                        PetriKarti(
                            petri = petri,
                            simdi = simdi,
                            viewModel = viewModel,
                            projectId = project.id,
                            experimentId = experiment.id,
                            setupFileId = setupFile.id,
                            onPasaj = { pasajHedefi = petri },
                            onCryo = { cryoHedefi = petri },
                            onZon = { zonHedefi = petri },
                            onDuzenle = { duzenHedef = petri },
                            onSil = { silinecek = petri },
                            onSoyBilgisi = { soyHedefi = petri },
                            onElementClick = { hizliZonEleman = petri to it },
                            onPetriClick = { buyukOnizlemePetri = petri }
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(petris, key = { it.id }) { petri ->
                        PetriKarti(
                            petri = petri,
                            simdi = simdi,
                            viewModel = viewModel,
                            projectId = project.id,
                            experimentId = experiment.id,
                            setupFileId = setupFile.id,
                            onPasaj = { pasajHedefi = petri },
                            onCryo = { cryoHedefi = petri },
                            onZon = { zonHedefi = petri },
                            onDuzenle = { duzenHedef = petri },
                            onSil = { silinecek = petri },
                            onSoyBilgisi = { soyHedefi = petri },
                            onElementClick = { hizliZonEleman = petri to it },
                            onPetriClick = { buyukOnizlemePetri = petri }
                        )
                    }
                }
            }
        }
    }

    // ── 3. DİYALOGLAR ────────────────────────────────────────────────────────
    zonHedefi?.let { petri ->
        ZonVeDiskYonetimDialog(
            petri = petri,
            viewModel = viewModel,
            projectId = project.id,
            experimentId = experiment.id,
            setupFileId = setupFile.id,
            onDismiss = { zonHedefi = null }
        )
    }

    pasajHedefi?.let { petri ->
        PasajDialog(
            kaynakPetri = petri,
            mevcutDuzen = setupFile,
            project = project,
            experiment = experiment,
            viewModel = viewModel,
            onDismiss = { pasajHedefi = null }
        )
    }

    cryoHedefi?.let { petri ->
        CryoStokDialog(
            kaynakPetri = petri,
            setupFile = setupFile,
            project = project,
            experiment = experiment,
            viewModel = viewModel,
            onDismiss = { cryoHedefi = null }
        )
    }

    if (duzenYeni || duzenHedef != null) {
        PetriDuzenleDialog(
            petri = duzenHedef,
            mevcutKodlar = petris.map { it.code },
            project = project,
            onKaydet = { yeniPetri ->
                if (duzenHedef == null) {
                    viewModel.addPetriDishToSetup(project.id, experiment.id, setupFile.id, yeniPetri)
                } else {
                    viewModel.updatePetriDishInSetup(project.id, experiment.id, setupFile.id, yeniPetri)
                }
                duzenYeni = false
                duzenHedef = null
            },
            onDismiss = {
                duzenYeni = false
                duzenHedef = null
            }
        )
    }

    silinecek?.let { petri ->
        AlertDialog(
            onDismissRequest = { silinecek = null },
            icon = { Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("${petri.code} Silinsin mi?") },
            text = { Text("Bu petri kabı ve üzerindeki tüm ekim/zon kayıtları düzenekten kaldırılacak.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deletePetriDishFromSetup(project.id, experiment.id, setupFile.id, petri.id)
                        silinecek = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Sil")
                }
            },
            dismissButton = {
                TextButton(onClick = { silinecek = null }) { Text("Vazgeç") }
            }
        )
    }

    soyHedefi?.let { petri ->
        SoyAgaciDialog(petri = petri, onDismiss = { soyHedefi = null })
    }

    // Hızlı tek eleman zon giriş popup'ı
    hizliZonEleman?.let { (petri, eleman) ->
        HizliZonGirisDialog(
            petri = petri,
            eleman = eleman,
            viewModel = viewModel,
            projectId = project.id,
            experimentId = experiment.id,
            setupFileId = setupFile.id,
            onDismiss = { hizliZonEleman = null }
        )
    }

    // Büyük petri önizleme diyaloğu
    buyukOnizlemePetri?.let { petri ->
        BuyukPetriOnizlemeDialog(
            petri = petri,
            simdi = simdi,
            onDismiss = { buyukOnizlemePetri = null }
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// PETRİ KARTI
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun PetriKarti(
    petri: PetriDish,
    simdi: Long,
    viewModel: LabMateViewModel,
    projectId: String,
    experimentId: String,
    setupFileId: String,
    onPasaj: () -> Unit,
    onCryo: () -> Unit,
    onZon: () -> Unit,
    onDuzenle: () -> Unit,
    onSil: () -> Unit,
    onSoyBilgisi: () -> Unit,
    onElementClick: (PetriGeometri.YerlesimElemani) -> Unit,
    onPetriClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val bilgi = remember(petri, simdi) { hesaplaPetriInkubasyonDurumu(petri, simdi) }
    val durumRenk = durumRengi(petri.status)
    var menuAcik by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = BorderStroke(
            1.dp,
            if (bilgi.isTargetReached && petri.status == PetriIncubationStatus.INCUBATING)
                Color(0xFFE65100)
            else
                MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {

            // ── Başlık Satırı ──────────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        petri.code,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }

                // Pasaj / Soy Ağacı Rozeti
                val pasajMetni = if (petri.parentRef != null) {
                    "Kaynak: ${petri.parentRef?.petriCode?.ifBlank { "?" } ?: "?"}"
                } else {
                    "Pasaj #${petri.passageNumber}"
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (petri.parentRef != null) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onSoyBilgisi() }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (petri.parentRef != null) {
                            Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                        Text(
                            pasajMetni,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (petri.parentRef != null) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                // Durum Rozeti
                Surface(
                    shape = RoundedCornerShape(percent = 50),
                    color = durumRenk.copy(alpha = 0.14f)
                ) {
                    Text(
                        PetriIncubationStatus.baslik(petri.status),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = durumRenk,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }

                // Taşma Menüsü (Düzenle / Sil)
                Box {
                    IconButton(onClick = { menuAcik = true }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Daha fazla", modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = menuAcik, onDismissRequest = { menuAcik = false }) {
                        DropdownMenuItem(
                            text = { Text("Düzenle") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                            onClick = { menuAcik = false; onDuzenle() }
                        )
                        DropdownMenuItem(
                            text = { Text("Sil", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menuAcik = false; onSil() }
                        )
                    }
                }
            }

            // ── Görsel (Canvas) + Künye Satırı ──────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Tıklanabilir Dairesel Petri Çizimi
                Box(
                    modifier = Modifier
                        .size(118.dp)
                        .semantics { contentDescription = "${petri.code} petri kabı, ${PetriInoculationType.baslik(petri.inoculationType)}" }
                ) {
                    PetriDishCanvas(
                        petri = petri,
                        nowMillis = simdi,
                        onElementClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onElementClick(it)
                        },
                        onPetriClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPetriClick()
                        }
                    )
                }

                // Sağ Künye Bilgileri
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val ornekAd = petri.sampleName.trim().ifBlank { petri.label.trim().ifBlank { "Örnek tanımlanmadı" } }
                    Text(
                        ornekAd,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    // Ekim Tipi Chip
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                    ) {
                        Text(
                            PetriInoculationType.baslik(petri.inoculationType),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    // Besiyeri & Sıcaklık
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        val zemin = besiyeriZemini(petri.mediaName)
                        Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(zemin))
                        Text(
                            petri.mediaName.ifBlank { "Besiyeri belirtilmemiş" },
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        "${petri.incubationTempC?.let { "$it°C" } ?: "-"} • ${petri.incubationCondition}",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Kuyucuk / Disk sayaç rozeti
                    val kAdet = petri.agarWells.size
                    val dAdet = petri.antibioticDiscs.size
                    if (kAdet > 0 || dAdet > 0) {
                        Text(
                            listOfNotNull(
                                if (dAdet > 0) "$dAdet Disk" else null,
                                if (kAdet > 0) "$kAdet Kuyu" else null
                            ).joinToString(" • "),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // ── Canlı İnkübasyon İlerleme Çubuğu ve Süre Metni ──────────────
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LinearProgressIndicator(
                    progress = { bilgi.progress },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                    color = if (bilgi.isTargetReached) Color(0xFFE65100) else Color(0xFF1D9E75),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (bilgi.isTargetReached) Icons.Rounded.NotificationsActive else Icons.Rounded.Timer,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = if (bilgi.isTargetReached) Color(0xFFE65100) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            if (bilgi.isTargetReached)
                                "${bilgi.formattedElapsed} (Hedef: ${bilgi.targetDurationHours} sa ✓)"
                            else
                                "${bilgi.formattedElapsed} / Hedef: ${bilgi.targetDurationHours} sa",
                            fontSize = 11.sp,
                            fontWeight = if (bilgi.isTargetReached) FontWeight.Bold else FontWeight.Normal,
                            color = if (bilgi.isTargetReached) Color(0xFFE65100) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // İnkübasyon Tek Tıkla Başlat / Duraklat / Bitir Butonu
                    when (petri.status) {
                        PetriIncubationStatus.PREPARED -> {
                            TextButton(
                                onClick = { viewModel.startPetriIncubation(projectId, experimentId, setupFileId, petri.id) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("Başlat", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        PetriIncubationStatus.INCUBATING -> {
                            TextButton(
                                onClick = { viewModel.finishPetriIncubation(projectId, experimentId, setupFileId, petri.id) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFF1D9E75))
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("Bitir", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        PetriIncubationStatus.PAUSED -> {
                            TextButton(
                                onClick = { viewModel.startPetriIncubation(projectId, experimentId, setupFileId, petri.id) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("Devam", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        else -> { /* Tamamlandı */ }
                    }
                }
            }

            // ── Alt Eylemler Satırı (Pasaj, Cryo, Zon) ──────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Pasaj Al
                OutlinedButton(
                    onClick = onPasaj,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.AccountTree, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pasaj", fontSize = 11.5.sp, maxLines = 1)
                }

                // Cryo Al
                OutlinedButton(
                    onClick = onCryo,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.AcUnit, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Cryo", fontSize = 11.5.sp, maxLines = 1)
                }

                // Zon / MİK / Disk
                FilledTonalButton(
                    onClick = onZon,
                    modifier = Modifier.weight(1.3f),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.Straighten, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Zon & Disk", fontSize = 11.5.sp, maxLines = 1, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// HIZLI ZON GİRİŞ DİYALOĞU (Diske dokunulunca açılan tek tıkla popup)
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun HizliZonGirisDialog(
    petri: PetriDish,
    eleman: PetriGeometri.YerlesimElemani,
    viewModel: LabMateViewModel,
    projectId: String,
    experimentId: String,
    setupFileId: String,
    onDismiss: () -> Unit
) {
    var zonMetin by remember { mutableStateOf(eleman.zonMm?.let { if (it == it.toLong().toFloat()) it.toLong().toString() else it.toString() } ?: "") }
    var yorum by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${eleman.kod} Zon Çapı (mm)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (eleman.isKuyucuk) "Agar Kuyucuğu: ${eleman.kod}" else "Antibiyotik Diski: ${eleman.kod}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = zonMetin,
                    onValueChange = { zonMetin = it },
                    label = { Text("Zon Çapı (mm)") },
                    placeholder = { Text("Ör: 28 veya 0 (zon yok)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                // Duyarlılık Hızlı Seçim (S / I / R)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("S" to "Duyarlı", "I" to "Orta", "R" to "Dirençli").forEach { (kod, ad) ->
                        FilterChip(
                            selected = yorum == kod,
                            onClick = { yorum = if (yorum == kod) null else kod },
                            label = { Text("$kod ($ad)", fontSize = 11.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val deger = zonMetin.trim().replace(',', '.').toDoubleOrNull()
                    if (eleman.isKuyucuk) {
                        val guncelKuyular = petri.agarWells.map { w ->
                            if (w.id == eleman.id) w.copy(zoneDiameterMm = deger) else w
                        }
                        val guncel = petri.copy(agarWells = java.util.concurrent.CopyOnWriteArrayList(guncelKuyular))
                        viewModel.updatePetriDishInSetup(projectId, experimentId, setupFileId, guncel)
                    } else {
                        val guncelDiskler = petri.antibioticDiscs.map { d ->
                            if (d.id == eleman.id) d.copy(zoneDiameterMm = deger, interpretation = yorum) else d
                        }
                        val guncel = petri.copy(antibioticDiscs = java.util.concurrent.CopyOnWriteArrayList(guncelDiskler))
                        viewModel.updatePetriDishInSetup(projectId, experimentId, setupFileId, guncel)
                    }
                    onDismiss()
                }
            ) {
                Text("Kaydet")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Vazgeç") }
        }
    )
}

// ═══════════════════════════════════════════════════════════════════════════
// BÜYÜK DETAYLI PETRİ ÖNİZLEME DİYALOĞU
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun BuyukPetriOnizlemeDialog(
    petri: PetriDish,
    simdi: Long,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().padding(10.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${petri.code} — Detaylı Görünüm",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Kapat")
                    }
                }

                // Büyük Dairesel Çizim
                Box(modifier = Modifier.size(240.dp)) {
                    PetriDishCanvas(petri = petri, nowMillis = simdi)
                }

                // Künye ve Lejant Bilgisi
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Ekim Tipi: ${PetriInoculationType.baslik(petri.inoculationType)}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Besiyeri: ${petri.mediaName.ifBlank { "-" }}", fontSize = 12.5.sp)
                    Text("Koşul: ${petri.incubationTempC ?: "-"}°C • ${petri.incubationCondition}", fontSize = 12.5.sp)

                    if (petri.antibioticDiscs.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Antibiyotik Diskleri & Zonlar:", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        petri.antibioticDiscs.forEach { disc ->
                            val zon = disc.zoneDiameterMm?.let { "${it.toInt()} mm" } ?: "Ölçüm yok"
                            Text("• ${disc.discCode} (${disc.antibioticName} ${disc.dose}): $zon", fontSize = 12.sp)
                        }
                    }

                    if (petri.agarWells.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Agar Kuyucukları:", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        petri.agarWells.forEach { well ->
                            val zon = well.zoneDiameterMm?.let { "${it.toInt()} mm" } ?: "Ölçüm yok"
                            Text("• ${well.wellCode} (${well.testPurpose} - ${well.substanceName}): $zon", fontSize = 12.sp)
                        }
                    }
                }

                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("Kapat")
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// KUYUCUK, ANTİBİYOTİK PLAKLARI & ZON ÇAPI YÖNETİM DİYALOĞU
// ═══════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ZonVeDiskYonetimDialog(
    petri: PetriDish,
    viewModel: LabMateViewModel,
    projectId: String,
    experimentId: String,
    setupFileId: String,
    onDismiss: () -> Unit
) {
    var seciliSekme by remember { mutableStateOf(0) } // 0: Diskler, 1: Kuyucuklar
    var discs by remember(petri) { mutableStateOf(petri.antibioticDiscs.toList()) }
    var wells by remember(petri) { mutableStateOf(petri.agarWells.toList()) }

    // Yeni disk ekleme form alanları
    var yeniDiskAd by remember { mutableStateOf("") }
    var yeniDiskDoz by remember { mutableStateOf("10 µg") }
    var yeniDiskKod by remember { mutableStateOf("") }

    // Yeni kuyucuk form alanları
    var yeniKuyuAd by remember { mutableStateOf("") }
    var yeniKuyuDoz by remember { mutableStateOf("") }
    var yeniKuyuHacim by remember { mutableStateOf("50") }
    var yeniKuyuAmac by remember { mutableStateOf("MİK") }

    val hazirAntibiyotikler = listOf(
        Triple("AMP", "Ampisilin", "10 µg"),
        Triple("CIP", "Siprofloksasin", "5 µg"),
        Triple("GEN", "Gentamisin", "10 µg"),
        Triple("CTX", "Sefotaksim", "30 µg"),
        Triple("MEM", "Meropenem", "10 µg"),
        Triple("VAN", "Vankomisin", "30 µg")
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {

                // Başlık
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("${petri.code} — Zon & Disk & Kuyucuk", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(petri.sampleName.ifBlank { "Örnek" }, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Kapat")
                    }
                }

                // Canlı Küçük Önizleme (Petri üzerinde anında yerleşim görünümü)
                Box(
                    modifier = Modifier.fillMaxWidth().height(110.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val onizlemePetri = remember(petri, discs, wells) {
                        petri.copy(
                            antibioticDiscs = java.util.concurrent.CopyOnWriteArrayList(discs),
                            agarWells = java.util.concurrent.CopyOnWriteArrayList(wells)
                        )
                    }
                    Box(modifier = Modifier.size(105.dp)) {
                        PetriDishCanvas(petri = onizlemePetri)
                    }
                }

                // Sekmeler: Diskler & Kuyucuklar
                TabRow(selectedTabIndex = seciliSekme) {
                    Tab(
                        selected = seciliSekme == 0,
                        onClick = { seciliSekme = 0 },
                        text = { Text("Antibiyotik Diskleri (${discs.size})", fontSize = 12.sp) }
                    )
                    Tab(
                        selected = seciliSekme == 1,
                        onClick = { seciliSekme = 1 },
                        text = { Text("Agar Kuyucukları (${wells.size})", fontSize = 12.sp) }
                    )
                }

                // İçerik Listesi
                Box(modifier = Modifier.weight(1f)) {
                    if (seciliSekme == 0) {
                        // ── DİSKLER SEKME İÇERİĞİ ───────────────────────────
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Kaç Disk Yerleştirilsin? (Maks. 5):", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "${discs.size} / 5",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (discs.size >= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        (1..5).forEach { hedefSayi ->
                                            FilterChip(
                                                selected = discs.size == hedefSayi,
                                                onClick = {
                                                    if (discs.size < hedefSayi) {
                                                        val eklenecekler = hazirAntibiyotikler
                                                            .filter { hazir -> discs.none { it.discCode == hazir.first } }
                                                            .take(hedefSayi - discs.size)
                                                            .map { (kod, ad, doz) -> PetriAntibioticDisc(discCode = kod, antibioticName = ad, dose = doz) }
                                                        discs = (discs + eklenecekler).take(5)
                                                    } else if (discs.size > hedefSayi) {
                                                        discs = discs.take(hedefSayi)
                                                    }
                                                },
                                                label = { Text("$hedefSayi Disk", fontSize = 11.sp) }
                                            )
                                        }
                                    }

                                    Spacer(Modifier.height(2.dp))
                                    Text("Hızlı Hazır Disk Ekle:", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        hazirAntibiyotikler.forEach { (kod, ad, doz) ->
                                            val eklenebilir = discs.size < 5
                                            SuggestionChip(
                                                onClick = {
                                                    if (discs.size < 5) {
                                                        val yeniD = PetriAntibioticDisc(
                                                            discCode = kod,
                                                            antibioticName = ad,
                                                            dose = doz
                                                        )
                                                        discs = discs + yeniD
                                                    }
                                                },
                                                enabled = eklenebilir,
                                                label = { Text("$kod ($doz)", fontSize = 11.sp) }
                                            )
                                        }
                                    }
                                    if (discs.size >= 5) {
                                        Text(
                                            "Maksimum 5 disk sınırına ulaşıldı. Yeni disk eklemek için önce var olan bir diski silin.",
                                            fontSize = 10.5.sp,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }

                            items(discs) { disc ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${disc.discCode} — ${disc.antibioticName}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                            Text("Doz: ${disc.dose}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }

                                        // Zon mm girişi
                                        OutlinedTextField(
                                            value = disc.zoneDiameterMm?.let { if (it == it.toLong().toDouble()) it.toLong().toString() else it.toString() } ?: "",
                                            onValueChange = { str ->
                                                val sayi = str.trim().replace(',', '.').toDoubleOrNull()
                                                discs = discs.map { if (it.id == disc.id) it.copy(zoneDiameterMm = sayi) else it }
                                            },
                                            label = { Text("Zon mm", fontSize = 10.sp) },
                                            modifier = Modifier.width(85.dp),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true
                                        )

                                        IconButton(onClick = { discs = discs.filter { it.id != disc.id } }, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Sil", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // ── KUYUCUKLAR SEKME İÇERİĞİ ────────────────────────
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Kuyucuklar (MİK / MBK)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    TextButton(onClick = {
                                        val yeniNo = wells.size + 1
                                        wells = wells + PetriAgarWell(wellCode = "K$yeniNo", testPurpose = "MİK", volumeUl = 50.0)
                                    }) {
                                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("+ Kuyucuk Ekle", fontSize = 12.sp)
                                    }
                                }
                            }

                            items(wells) { well ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(well.wellCode, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)

                                            OutlinedTextField(
                                                value = well.substanceName,
                                                onValueChange = { str ->
                                                    wells = wells.map { if (it.id == well.id) it.copy(substanceName = str) else it }
                                                },
                                                placeholder = { Text("Madde / Antibiyotik", fontSize = 11.sp) },
                                                modifier = Modifier.weight(1f),
                                                singleLine = true
                                            )

                                            OutlinedTextField(
                                                value = well.zoneDiameterMm?.let { if (it == it.toLong().toDouble()) it.toLong().toString() else it.toString() } ?: "",
                                                onValueChange = { str ->
                                                    val sayi = str.trim().replace(',', '.').toDoubleOrNull()
                                                    wells = wells.map { if (it.id == well.id) it.copy(zoneDiameterMm = sayi) else it }
                                                },
                                                label = { Text("Zon mm", fontSize = 9.sp) },
                                                modifier = Modifier.width(80.dp),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true
                                            )

                                            IconButton(onClick = { wells = wells.filter { it.id != well.id } }, modifier = Modifier.size(24.dp)) {
                                                Icon(Icons.Rounded.Delete, contentDescription = "Sil", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                            }
                                        }

                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            OutlinedTextField(
                                                value = well.concentration,
                                                onValueChange = { str ->
                                                    wells = wells.map { if (it.id == well.id) it.copy(concentration = str) else it }
                                                },
                                                placeholder = { Text("Doz (ör: 32 µg/mL)", fontSize = 11.sp) },
                                                modifier = Modifier.weight(1f),
                                                singleLine = true
                                            )

                                            OutlinedTextField(
                                                value = well.volumeUl?.let { if (it == it.toLong().toDouble()) it.toLong().toString() else it.toString() } ?: "",
                                                onValueChange = { str ->
                                                    val sayi = str.trim().replace(',', '.').toDoubleOrNull()
                                                    wells = wells.map { if (it.id == well.id) it.copy(volumeUl = sayi) else it }
                                                },
                                                placeholder = { Text("Hacim µL", fontSize = 11.sp) },
                                                modifier = Modifier.width(85.dp),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Alt Aksiyonlar: Sadece Kaydet veya Deney Defterine Kaydet
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val guncel = petri.copy(
                                antibioticDiscs = java.util.concurrent.CopyOnWriteArrayList(discs),
                                agarWells = java.util.concurrent.CopyOnWriteArrayList(wells)
                            )
                            viewModel.updatePetriDishInSetup(projectId, experimentId, setupFileId, guncel)
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Sadece Kaydet", fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            val guncel = petri.copy(
                                antibioticDiscs = java.util.concurrent.CopyOnWriteArrayList(discs),
                                agarWells = java.util.concurrent.CopyOnWriteArrayList(wells)
                            )
                            viewModel.recordPetriZonesToNotebook(projectId, experimentId, setupFileId, guncel)
                            onDismiss()
                        },
                        modifier = Modifier.weight(1.3f)
                    ) {
                        Icon(Icons.Rounded.AutoStories, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Deftere Kaydet", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// PASAJLAMA DİYALOĞU
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun PasajDialog(
    kaynakPetri: PetriDish,
    mevcutDuzen: ProjectFile,
    project: Project,
    experiment: Experiment,
    viewModel: LabMateViewModel,
    onDismiss: () -> Unit
) {
    var secenekAyniDuzen by remember { mutableStateOf(true) }
    var yeniEkimTipi by remember { mutableStateOf(PetriInoculationType.STREAK) }
    var yeniBesiyeri by remember { mutableStateOf(kaynakPetri.mediaName) }
    var yeniSicaklik by remember { mutableStateOf(kaynakPetri.incubationTempC?.toString() ?: "37") }
    var yeniKosul by remember { mutableStateOf(kaynakPetri.incubationCondition) }
    var yeniHedefSaat by remember { mutableStateOf(kaynakPetri.targetDurationHours.toString()) }
    var yeniEtiket by remember { mutableStateOf(kaynakPetri.label) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(10.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "🧬 ${kaynakPetri.code} Petrisinden Pasaj Al",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Text(
                    "Kaynak Pasaj: #${kaynakPetri.passageNumber} -> Yeni Pasaj: #${kaynakPetri.passageNumber + 1}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )

                // Hedef Düzenek Seçimi
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = secenekAyniDuzen,
                        onClick = { secenekAyniDuzen = true },
                        label = { Text("Bu Düzeneğe Ekle", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = !secenekAyniDuzen,
                        onClick = { secenekAyniDuzen = false },
                        label = { Text("Yeni Düzenek Aç", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Ekim Yöntemi Seçimi
                Text("Ekim Yöntemi:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PetriInoculationType.tumTipler().forEach { tip ->
                        FilterChip(
                            selected = yeniEkimTipi == tip,
                            onClick = { yeniEkimTipi = tip },
                            label = { Text(PetriInoculationType.baslik(tip), fontSize = 11.sp) }
                        )
                    }
                }

                Text("Besiyeri:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HAZIR_PETRI_BESIYERLERI.forEach { besiyeri ->
                        FilterChip(
                            selected = yeniBesiyeri.equals(besiyeri, ignoreCase = true),
                            onClick = { yeniBesiyeri = besiyeri },
                            label = { Text(besiyeri, fontSize = 10.5.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = yeniBesiyeri,
                    onValueChange = { yeniBesiyeri = it },
                    label = { Text("Besiyeri") },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = yeniSicaklik,
                        onValueChange = { yeniSicaklik = it },
                        label = { Text("Sıcaklık (°C)") },
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = yeniHedefSaat,
                        onValueChange = { yeniHedefSaat = it },
                        label = { Text("Hedef (Saat)") },
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }

                OutlinedTextField(
                    value = yeniKosul,
                    onValueChange = { yeniKosul = it },
                    label = { Text("İnkübasyon Koşulu") },
                    modifier = Modifier.fillMaxWidth()
                )

                // Butonlar
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Vazgeç") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val temp = yeniSicaklik.trim().replace(',', '.').toDoubleOrNull()
                            val saat = yeniHedefSaat.trim().toIntOrNull() ?: 24
                            val hedefSetupId = if (secenekAyniDuzen) mevcutDuzen.id else null
                            val yeniSetupAd = if (!secenekAyniDuzen) "${kaynakPetri.code}_Pasaj_Duzen" else null

                            viewModel.passageFromPetri(
                                projectId = project.id,
                                sourceExperimentId = experiment.id,
                                sourceSetupFileId = mevcutDuzen.id,
                                sourcePetriId = kaynakPetri.id,
                                targetExperimentId = experiment.id,
                                targetSetupFileId = hedefSetupId,
                                newSetupName = yeniSetupAd,
                                newInoculationType = yeniEkimTipi,
                                newMediaName = yeniBesiyeri,
                                newTempC = temp,
                                newCondition = yeniKosul,
                                newTargetHours = saat,
                                newLabel = yeniEtiket
                            )
                            onDismiss()
                        }
                    ) {
                        Text("Pasajı Tamamla")
                    }
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// CRYO STOK DİYALOĞU
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun CryoStokDialog(
    kaynakPetri: PetriDish,
    setupFile: ProjectFile,
    project: Project,
    experiment: Experiment,
    viewModel: LabMateViewModel,
    onDismiss: () -> Unit
) {
    var sampleCode by remember { mutableStateOf("CRYO-${kaynakPetri.code}-${OrnekKodUretici.uret(emptySet())}") }
    var description by remember { mutableStateOf(kaynakPetri.sampleName.ifBlank { kaynakPetri.label.ifBlank { "Bakteri Suşu" } }) }
    var cryoprotectant by remember { mutableStateOf("%20 Gliserol") }
    var vialCount by remember { mutableStateOf("3") }
    var storageEnvironment by remember { mutableStateOf("-80°C Derin Dondurucu") }
    var location by remember { mutableStateOf("Dolap-1 / Kutu-A1") }
    var notes by remember { mutableStateOf("") }

    val hazirKriyolar = listOf("%20 Gliserol", "%15 Gliserol", "%10 DMSO", "Skim Milk")

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(10.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "❄️ ${kaynakPetri.code} Kültüründen Cryo Stok Al",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Text(
                    "Numune Havuzuna (SampleMaster) Pasaj #${kaynakPetri.passageNumber} bağlı stok olarak kaydedilecek.",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = sampleCode,
                    onValueChange = { sampleCode = it },
                    label = { Text("Stok / Barkod Kodu") },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Açıklama / Suş Adı") },
                    modifier = Modifier.fillMaxWidth()
                )

                // Kriyoprotektan
                Text("Kriyoprotektan:", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    hazirKriyolar.forEach { kriyo ->
                        FilterChip(
                            selected = cryoprotectant == kriyo,
                            onClick = { cryoprotectant = kriyo },
                            label = { Text(kriyo, fontSize = 11.sp) }
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = vialCount,
                        onValueChange = { vialCount = it },
                        label = { Text("Vial/Tüp Sayısı") },
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = storageEnvironment,
                        onValueChange = { storageEnvironment = it },
                        label = { Text("Saklama Ortamı") },
                        modifier = Modifier.weight(1.4f)
                    )
                }

                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("Dolap / Kutu Konumu") },
                    modifier = Modifier.fillMaxWidth()
                )

                // Butonlar
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Vazgeç") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val vials = vialCount.trim().toIntOrNull() ?: 1
                            viewModel.createCryoStockFromPetri(
                                projectId = project.id,
                                experimentId = experiment.id,
                                setupFileId = setupFile.id,
                                petriId = kaynakPetri.id,
                                sampleCode = sampleCode,
                                description = description,
                                cryoprotectant = cryoprotectant,
                                vialCount = vials,
                                storageEnvironment = storageEnvironment,
                                location = location,
                                notes = notes
                            )
                            onDismiss()
                        }
                    ) {
                        Text("Stok Oluştur")
                    }
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// PETRİ DÜZENLE / YENİ PETRİ DİYALOĞU
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun PetriDuzenleDialog(
    petri: PetriDish?,
    mevcutKodlar: List<String>,
    project: Project,
    onKaydet: (PetriDish) -> Unit,
    onDismiss: () -> Unit
) {
    val isYeni = petri == null
    var code by remember { mutableStateOf(petri?.code ?: sonrakiPetriKodu(mevcutKodlar.map { PetriDish(code = it) })) }
    var label by remember { mutableStateOf(petri?.label ?: "") }
    var inoculationType by remember { mutableStateOf(petri?.inoculationType ?: PetriInoculationType.STREAK) }
    var stabCount by remember(petri) { mutableStateOf(petri?.stabCount?.coerceIn(1, 5) ?: 1) }
    var mediaName by remember { mutableStateOf(petri?.mediaName ?: "Mueller-Hinton Agar") }
    var tempC by remember { mutableStateOf(petri?.incubationTempC?.toString() ?: "37") }
    var condition by remember { mutableStateOf(petri?.incubationCondition ?: "Aerobik") }
    var targetHours by remember { mutableStateOf(petri?.targetDurationHours?.toString() ?: "24") }
    var seciliOrnekId by remember { mutableStateOf(petri?.sampleId) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(10.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (isYeni) "Yeni Petri Ekle" else "${petri?.code} Düzenle",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )

                // Canlı Küçük Önizleme (Ekim tipi veya besiyeri değiştikçe anında güncellenir)
                Box(
                    modifier = Modifier.fillMaxWidth().height(100.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val onizleme = remember(code, inoculationType, mediaName, stabCount) {
                        PetriDish(
                            code = code,
                            inoculationType = inoculationType,
                            mediaName = mediaName,
                            stabCount = stabCount
                        )
                    }
                    Box(modifier = Modifier.size(95.dp)) {
                        PetriDishCanvas(petri = onizleme, buyumeSeviyesiOverride = 0.85f)
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        label = { Text("Petri Kodu") },
                        modifier = Modifier.width(90.dp)
                    )
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Açıklama / Etiket") },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Ekim Yöntemi
                Text("Ekim Yöntemi:", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PetriInoculationType.tumTipler().forEach { tip ->
                        FilterChip(
                            selected = inoculationType == tip,
                            onClick = { inoculationType = tip },
                            label = { Text(PetriInoculationType.baslik(tip), fontSize = 11.sp) }
                        )
                    }
                }

                // STAB (Delme Ekim) Delik Sayısı Seçici (Maks. 5)
                if (inoculationType == PetriInoculationType.STAB) {
                    Text("Delik Sayısı (Maks. 5):", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        (1..5).forEach { count ->
                            FilterChip(
                                selected = stabCount == count,
                                onClick = { stabCount = count },
                                label = { Text("$count Delik", fontSize = 11.sp) }
                            )
                        }
                    }
                }

                // Besiyeri
                Text("Besiyeri:", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HAZIR_PETRI_BESIYERLERI.forEach { b ->
                        FilterChip(
                            selected = mediaName.equals(b, ignoreCase = true),
                            onClick = { mediaName = b },
                            label = { Text(b, fontSize = 10.5.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = mediaName,
                    onValueChange = { mediaName = it },
                    label = { Text("Özel Besiyeri Adı") },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = tempC,
                        onValueChange = { tempC = it },
                        label = { Text("Sıcaklık (°C)") },
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = targetHours,
                        onValueChange = { targetHours = it },
                        label = { Text("Hedef Saat") },
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }

                OutlinedTextField(
                    value = condition,
                    onValueChange = { condition = it },
                    label = { Text("İnkübasyon Koşulu") },
                    modifier = Modifier.fillMaxWidth()
                )

                // Numune Havuzundan Örnek Seçimi
                val samples = project.samples.toList()
                if (samples.isNotEmpty()) {
                    Text("Biyolojik Örnek (Numune Havuzu):", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        samples.forEach { s ->
                            FilterChip(
                                selected = seciliOrnekId == s.id,
                                onClick = { seciliOrnekId = if (seciliOrnekId == s.id) null else s.id },
                                label = { Text("${s.description} (${s.sampleCode})", fontSize = 11.sp) }
                            )
                        }
                    }
                }

                // Butonlar
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Vazgeç") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val temp = tempC.trim().replace(',', '.').toDoubleOrNull()
                            val saat = targetHours.trim().toIntOrNull() ?: 24
                            val ornek = samples.find { it.id == seciliOrnekId }
                            val temel = petri ?: PetriDish(id = UUID.randomUUID().toString())
                            val guncel = temel.copy(
                                code = code.trim().ifBlank { "P1" },
                                label = label.trim(),
                                inoculationType = inoculationType,
                                stabCount = stabCount,
                                mediaName = mediaName.trim(),
                                incubationTempC = temp,
                                incubationCondition = condition.trim(),
                                targetDurationHours = saat,
                                sampleId = ornek?.id ?: temel.sampleId,
                                sampleName = ornek?.description ?: temel.sampleName
                            )
                            onKaydet(guncel)
                        }
                    ) {
                        Text(if (isYeni) "Petriyi Ekle" else "Kaydet")
                    }
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// SOY AĞACI BİLGİ DİYALOĞU
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun SoyAgaciDialog(
    petri: PetriDish,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.AccountTree, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("${petri.code} — Pasaj & Soy Ağacı") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pasaj Numarası: Pasaj #${petri.passageNumber}", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)

                petri.parentRef?.let { p ->
                    Spacer(Modifier.height(4.dp))
                    Text("Kaynak Petri:", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Text("• Petri: ${p.petriCode} (Pasaj #${p.passageNumber})", fontSize = 11.5.sp)
                    if (p.setupName.isNotBlank()) Text("• Düzenek: ${p.setupName}", fontSize = 11.5.sp)
                    if (p.experimentTitle.isNotBlank()) Text("• Deney: ${p.experimentTitle}", fontSize = 11.5.sp)
                } ?: run {
                    Text("Bu petri ana/birincil kültürdür (kaynak bağlantısı yok).", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                if (petri.childRefs.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("Bu Petriden Alınan Alt Pasajlar (${petri.childRefs.size}):", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    petri.childRefs.forEach { c ->
                        Text("• ${c.petriCode} (Pasaj #${c.passageNumber}) → ${c.setupName.ifBlank { c.experimentTitle }}", fontSize = 11.5.sp)
                    }
                }

                if (petri.cryoSampleIds.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("Üretilen Cryo Stokları: ${petri.cryoSampleIds.size} adet", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = Color(0xFF1565C0))
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Kapat") }
        }
    )
}

// ═══════════════════════════════════════════════════════════════════════════
// YARDIMCI BİLEŞENLER & RENKLER
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun IstatistikRozeti(
    etiket: String,
    deger: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    renk: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = renk.copy(alpha = 0.12f)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = renk)
                Text(deger, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = renk)
            }
            Text(
                etiket,
                fontSize = 10.sp,
                color = renk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

private fun durumRengi(status: String): Color = when (status) {
    PetriIncubationStatus.INCUBATING -> Color(0xFF1D9E75)
    PetriIncubationStatus.COMPLETED -> Color(0xFF1976D2)
    PetriIncubationStatus.PAUSED -> Color(0xFFF57C00)
    PetriIncubationStatus.SUBCULTURED -> Color(0xFF7B1FA2)
    PetriIncubationStatus.CRYO_ARCHIVED -> Color(0xFF0288D1)
    PetriIncubationStatus.CONTAMINATED -> Color(0xFFD32F2F)
    else -> Color(0xFF616161)
}
