package com.labmate.app.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.*
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.toArgb
import com.labmate.app.ui.viewmodel.LabState
import com.labmate.app.ui.viewmodel.TubeColor
import com.labmate.app.data.Project
import com.labmate.app.data.Experiment
import com.labmate.app.data.SubstanceType
import kotlinx.coroutines.delay

data class TubeColorPalette(
    val main: Color,
    val dark: Color,
    val liquid: Color
)

val TUBE_COLORS = listOf(
    TubeColorPalette(Color(0xFF5DCAA5), Color(0xFF0F6E56), Color(0xFF9FE1CB)),
    TubeColorPalette(Color(0xFF85B7EB), Color(0xFF185FA5), Color(0xFFB5D4F4)),
    TubeColorPalette(Color(0xFFF09595), Color(0xFFA32D2D), Color(0xFFF7C1C1)),
    TubeColorPalette(Color(0xFFFAC775), Color(0xFF854F0B), Color(0xFFFAE3B0)),
    TubeColorPalette(Color(0xFFAFA9EC), Color(0xFF3C3489), Color(0xFFCECBF6)),
    TubeColorPalette(Color(0xFFF4C0D1), Color(0xFF721F3F), Color(0xFFFBEAF0))
)

enum class TubeStatus {
    NORMAL, SELECTED, MARKED, EMPTY_TUBE
}

data class TubeData(
    val id: Int,
    val colorIndex: Int = 0,
    val status: TubeStatus = TubeStatus.NORMAL,
    val label: String = "",
    val isEmpty: Boolean = false,
    val substances: List<com.labmate.app.data.Substance> = emptyList(),
    // Tüp çiziminin ALTINA yazılan kalıcı tüp adı (LabState.tubeNames).
    val tubeName: String = ""
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TubeRackViewer(
    state: LabState,
    isEditMode: Boolean = false,
    project: Project? = null,
    experiment: Experiment? = null,
    onTubeSelected: (Int) -> Unit,
    onTubeColorChanged: (Int, TubeColor) -> Unit,
    onTubeCountChanged: (Int) -> Unit,
    // Faz 24 — kalıcı yazım: ad, tür ve yapılandırılmış miktar/birim birlikte iletilir.
    onApplySubstance: (ad: String, tur: SubstanceType, miktar: Double, birim: String) -> Unit = { _, _, _, _ -> },
    // Faz 23 — kalıcı yazım yolları (ViewModel → repository, saveProject + audit):
    onTubeRenamed: (tubeId: Int, yeniAd: String) -> Unit = { _, _ -> },
    onEntryDeleted: (tubeId: Int, entryId: String) -> Unit = { _, _ -> },
    onEntryUpdated: (tubeId: Int, entryId: String, ad: String, miktar: Double, birim: String) -> Unit = { _, _, _, _, _ -> },
    onLinkSample: ((com.labmate.app.data.SampleMaster) -> Unit)? = null
) {
    var tubeCountText by remember(state.tubeCount) { mutableStateOf(state.tubeCount.toString()) }
    var showColorPicker by remember { mutableStateOf<Int?>(null) }
    var popupTubeId by remember { mutableStateOf<Int?>(null) }
    // Faz 23 — uzun bas menüsü (Adlandır / Renk) ve içerik düzenleme durumları:
    var longPressTubeId by remember { mutableStateOf<Int?>(null) }
    var renameTubeId by remember { mutableStateOf<Int?>(null) }
    var deleteEntryTarget by remember { mutableStateOf<Pair<Int, com.labmate.app.data.WellEntry>?>(null) }
    var editEntryTarget by remember { mutableStateOf<Pair<Int, com.labmate.app.data.WellEntry>?>(null) }

    // For SubstanceEditCard
    var amount by remember { mutableStateOf("") }
    var substanceName by remember { mutableStateOf("") }
    var selectedUnit by remember { mutableStateOf("µL") }
    var selectedAgentType by remember { mutableStateOf(SubstanceType.LIQUID) }
    var formHatasi by remember { mutableStateOf<String?>(null) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompact = maxWidth < 360.dp
        val minCellSize = if (isCompact) 52.dp else 64.dp

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = minCellSize),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    if (isEditMode) {
                        // 2.1 Adet Girişi (Count Input Row)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = tubeCountText,
                                onValueChange = { 
                                    if (it.length <= 2) {
                                        tubeCountText = it
                                        it.toIntOrNull()?.let { count -> 
                                            if (count in 1..48) onTubeCountChanged(count)
                                        }
                                    }
                                },
                                label = { Text("Tüp sayısı") },
                                placeholder = { Text("1–48") },
                                modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                shape = RoundedCornerShape(10.dp)
                            )

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                StepperButton(icon = Icons.Rounded.Remove) {
                                    if (state.tubeCount > 1) onTubeCountChanged(state.tubeCount - 1)
                                }
                                StepperButton(icon = Icons.Rounded.Add) {
                                    if (state.tubeCount < 48) onTubeCountChanged(state.tubeCount + 1)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        if (project != null && experiment != null) {
                            SubstanceEditCard(
                                isEditMode = isEditMode,
                                project = project,
                                experiment = experiment,
                                amount = amount,
                                onAmountChange = { amount = it; formHatasi = null },
                                substanceName = substanceName,
                                onSubstanceNameChange = { substanceName = it; formHatasi = null },
                                selectedUnit = selectedUnit,
                                onSelectedUnitChange = { selectedUnit = it },
                                selectedAgentType = selectedAgentType,
                                onSelectedAgentTypeChange = { selectedAgentType = it },
                                onApply = {
                                    val isim = substanceName.trim()
                                    val tutar = amount.trim()
                                    val hata = miktarDogrulamaHatasi(tutar, zorunlu = true)
                                    when {
                                        hata != null -> formHatasi = hata
                                        state.selectedTubes.isEmpty() -> formHatasi = "Miktarı uygulamak için önce en az bir tüp seçin."
                                        else -> {
                                            val finalName = if (isim.isNotBlank()) "$isim - $tutar $selectedUnit"
                                                            else "$tutar $selectedUnit"
                                            val miktarSayi = parseMiktarMetni(tutar) ?: 0.0
                                            onApplySubstance(finalName, selectedAgentType, miktarSayi, selectedUnit)
                                            amount = ""
                                            substanceName = ""
                                            formHatasi = null
                                        }
                                    }
                                },
                                applyLabel = "Tüplere Uygula",
                                applyHint = formHatasi,
                                onLinkSample = onLinkSample
                            )
                            if (state.tubeCount <= 0) {
                                Text(
                                    "Tüp eklemek için yukarıdaki tüp sayısı alanını kullanın.",
                                    fontSize = 12.sp,
                                    color = Color(0xFF888780)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                            Spacer(modifier = Modifier.height(24.dp))
                        }
                    }
                }
            }

            items(state.tubeCount) { index ->
                        val tubeId = index + 1
                        val isSelected = state.selectedTubes.contains(tubeId)
                        val tubeColor = state.tubeColors[tubeId] ?: TubeColor(
                            main = "#5DCAA5", 
                            dark = "#0F6E56", 
                            liquid = "#9FE1CB"
                        ) // Default color

                        // Faz 23 — rozet, doluluk ve içerik hepsi AYNI kaynaktan okunur:
                        // container.tubes → LabState.tubeEntries (grid kimliği eşlemesine gerek yok).
                        val girisler = state.tubeEntries[tubeId] ?: emptyList()
                        val substanceName = girisler.lastOrNull()?.substanceName ?: ""
                        // Faz 23 — kullanıcı özgün tüp adı; varsayılan ("Tüp N") ise eski etiket davranışı korunur.
                        val customTubeName = state.tubeNames[tubeId]
                            ?.takeIf { it.isNotBlank() && !it.equals("Tüp $tubeId", ignoreCase = true) }

                        TubeItem(
                            tube = TubeData(
                                id = tubeId,
                                status = if (isSelected) TubeStatus.SELECTED else TubeStatus.NORMAL,
                                colorIndex = index % 6,
                                label = customTubeName ?: substanceName,
                                isEmpty = girisler.isEmpty(),
                                substances = girisler.map {
                                    com.labmate.app.logic.SetupIcerikMantik.wellEntryToSubstance(it)
                                },
                                tubeName = state.tubeNames[tubeId] ?: "Tüp $tubeId"
                            ),
                            onClick = { 
                                if (isEditMode) {
                                    onTubeSelected(tubeId) 
                                } else {
                                    popupTubeId = tubeId
                                }
                            },
                            onLongClick = { longPressTubeId = tubeId }
                        )
                    }
        }
    }

    // Faz 23 — Uzun bas menüsü: Adlandır / Rengi Değiştir / İçerik
    if (longPressTubeId != null) {
        val tubeId = longPressTubeId!!
        val mevcutAd = state.tubeNames[tubeId] ?: "Tüp $tubeId"
        ModalBottomSheet(
            onDismissRequest = { longPressTubeId = null },
            sheetState = rememberModalBottomSheetState()
        ) {
            Column(modifier = Modifier.padding(16.dp).padding(bottom = 32.dp)) {
                Text("Tüp $tubeId — $mevcutAd", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(modifier = Modifier.height(8.dp))
                DropdownMenuItem(
                    text = { Text("Adlandır", fontWeight = FontWeight.Medium, color = Color(0xFF1D9E75)) },
                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null, tint = Color(0xFF1D9E75)) },
                    onClick = { renameTubeId = tubeId; longPressTubeId = null }
                )
                DropdownMenuItem(
                    text = { Text("Rengi Değiştir", fontWeight = FontWeight.Medium, color = Color(0xFF378ADD)) },
                    leadingIcon = { Icon(Icons.Rounded.Palette, contentDescription = null, tint = Color(0xFF378ADD)) },
                    onClick = { showColorPicker = tubeId; longPressTubeId = null }
                )
                DropdownMenuItem(
                    text = { Text("İçeriği Görüntüle", fontWeight = FontWeight.Medium, color = Color(0xFF7F77DD)) },
                    leadingIcon = { Icon(Icons.Rounded.Science, contentDescription = null, tint = Color(0xFF7F77DD)) },
                    onClick = { popupTubeId = tubeId; longPressTubeId = null }
                )
            }
        }
    }

    // Faz 23 — Tüp yeniden adlandırma dialogu
    if (renameTubeId != null) {
        val tubeId = renameTubeId!!
        TubeRenameDialog(
            tubeId = tubeId,
            mevcutAd = state.tubeNames[tubeId] ?: "Tüp $tubeId",
            mevcutAdlar = state.tubeNames.values.toList(),
            onConfirm = { yeniAd ->
                onTubeRenamed(tubeId, yeniAd)
                renameTubeId = null
            },
            onDismiss = { renameTubeId = null }
        )
    }

    // Faz 23 — Giriş silme onayı
    deleteEntryTarget?.let { (tubeId, entry) ->
        AlertDialog(
            onDismissRequest = { deleteEntryTarget = null },
            title = { Text("Girişi Sil", fontWeight = FontWeight.Bold) },
            text = { Text("'${entry.substanceName}' girişi (Tüp $tubeId) kalıcı olarak silinsin mi? Bu işlem deney kaydından da izlenir.") },
            confirmButton = {
                TextButton(onClick = {
                    onEntryDeleted(tubeId, entry.id)
                    deleteEntryTarget = null
                }) { Text("Sil", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteEntryTarget = null }) { Text("Vazgeç") } }
        )
    }

    // Faz 23 — Giriş düzenleme dialogu
    editEntryTarget?.let { (tubeId, entry) ->
        var adText by remember(entry.id) { mutableStateOf(entry.substanceName) }
        var miktarText by remember(entry.id) { mutableStateOf(if (entry.amount == 0.0 && entry.type == com.labmate.app.data.WellEntryType.OBSERVATION) "" else entry.amount.toString()) }
        var birimText by remember(entry.id) { mutableStateOf(entry.unit.ifBlank { "µL" }) }
        var hata by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editEntryTarget = null },
            title = { Text("Girişi Düzenle", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = adText, onValueChange = { adText = it; hata = null },
                        label = { Text("Madde Adı") }, singleLine = true,
                        shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = miktarText, onValueChange = { miktarText = it; hata = null },
                        label = { Text("Miktar") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = birimText, onValueChange = { birimText = it },
                        label = { Text("Birim") }, singleLine = true,
                        shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                    )
                    hata?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ad = adText.trim()
                    val miktar = miktarText.trim().replace(',', '.').toDoubleOrNull()
                    when {
                        ad.isBlank() -> hata = "Madde adı boş olamaz."
                        miktar == null -> hata = "Miktar geçerli bir sayı olmalıdır."
                        else -> {
                            onEntryUpdated(tubeId, entry.id, ad, miktar, birimText.trim().ifBlank { "µL" })
                            editEntryTarget = null
                        }
                    }
                }) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { editEntryTarget = null }) { Text("Vazgeç") } }
        )
    }

    // Color Picker Bottom Sheet
    if (showColorPicker != null) {
        ModalBottomSheet(
            onDismissRequest = { showColorPicker = null },
            sheetState = rememberModalBottomSheetState()
        ) {
            Column(modifier = Modifier.padding(16.dp).padding(bottom = 32.dp)) {
                Text("Tüp Rengi Seçin", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(modifier = Modifier.height(16.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TUBE_COLORS.forEachIndexed { index, palette ->
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(palette.main)
                                .clickable {
                                    val newColor = TubeColor(
                                        main = "#${palette.main.toArgb().toUInt().toString(16).substring(2)}",
                                        dark = "#${palette.dark.toArgb().toUInt().toString(16).substring(2)}",
                                        liquid = "#${palette.liquid.toArgb().toUInt().toString(16).substring(2)}"
                                    )
                                    onTubeColorChanged(showColorPicker!!, newColor)
                                    showColorPicker = null
                                }
                                .border(
                                    width = 2.dp,
                                    color = if (state.tubeColors[showColorPicker]?.main == "#${palette.main.toArgb().toUInt().toString(16).substring(2)}") Color.Black else Color.Transparent,
                                    shape = CircleShape
                                )
                        )
                    }
                }
            }
        }
    }

    if (popupTubeId != null) {
        val tubeId = popupTubeId!!
        // Faz 23 — kalıcı giriş listesi container.tubes'tan türetilir (LabState.tubeEntries).
        val entries = state.tubeEntries[tubeId] ?: emptyList()
        val tubeAdi = state.tubeNames[tubeId] ?: "Tüp $tubeId"

        AlertDialog(
            onDismissRequest = { popupTubeId = null },
            title = { Text(tubeAdi, fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (entries.isEmpty()) {
                        Text("Bu tüpte henüz hiçbir madde bulunmuyor.", color = MaterialTheme.colorScheme.tertiary)
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp)
                        ) {
                            items(entries) { entry ->
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                entry.substanceName,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.weight(1f)
                                            )
                                            // Düzenleme modunda düzenle/sil; salt görünümde okunur liste.
                                            if (isEditMode) {
                                                Row {
                                                    IconButton(
                                                        onClick = { editEntryTarget = tubeId to entry },
                                                        modifier = Modifier.size(32.dp)
                                                    ) {
                                                        Icon(Icons.Rounded.Edit, contentDescription = "Düzenle",
                                                            tint = Color(0xFF378ADD), modifier = Modifier.size(16.dp))
                                                    }
                                                    IconButton(
                                                        onClick = { deleteEntryTarget = tubeId to entry },
                                                        modifier = Modifier.size(32.dp)
                                                    ) {
                                                        Icon(Icons.Rounded.Delete, contentDescription = "Sil",
                                                            tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                                    }
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            com.labmate.app.logic.SetupIcerikMantik.miktarBirimMetni(entry) +
                                                if (entry.type == com.labmate.app.data.WellEntryType.OBSERVATION) " · Gözlem" else "",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text("Ekleyen: ${entry.addedBy}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                                        Text("Zaman: ${entry.timestamp}", fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary)
                                    }
                                }
                            }
                        }
                    }
                    // Madde 5d — Tüp popup'ında ölçüm bölgesi (en güncel + tarihli geçmiş).
                    Divider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 8.dp))
                    OlcumBolumu(olcumler = state.olcumler[tubeAdi] ?: emptyList())
                }
            },
            confirmButton = {
                TextButton(onClick = { popupTubeId = null }) { Text("Kapat") }
            }
        )
    }
}

@Composable
fun StepperButton(icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(32.dp),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(0.5.dp, Color(0xFFB4B2A9)),
        color = Color.Transparent
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color(0xFF5F5E5A))
        }
    }
}

@Composable
fun TubeItem(
    tube: TubeData,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val isSelected = tube.status == TubeStatus.SELECTED
    
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 1.12f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "TubeScale"
    )
    
    val elevation by animateDpAsState(
        targetValue = if (isSelected) 4.dp else 0.dp,
        label = "TubeElevation"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { 
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onClick() 
                    },
                    onLongPress = { 
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick() 
                    }
                )
            }
            .padding(4.dp)
    ) {
        TubeCanvas(tube = tube, isSelected = isSelected)
        Spacer(modifier = Modifier.height(4.dp))
        // Tüp adı etiketi — çizimin hemen altında, ortalı ve okunaklı.
        Text(
            text = tube.tubeName.ifBlank { if (tube.label.isNotBlank()) tube.label else "Tüp ${tube.id}" },
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 76.dp)
        )
    }
}

@OptIn(ExperimentalTextApi::class)
@Composable
fun TubeCanvas(tube: TubeData, isSelected: Boolean) {
    val palette = TUBE_COLORS[tube.colorIndex]
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    // Katmanlar arası kontrast sınırı: koyu temada beyaz, açık temada siyah.
    val sinirRenk = Color(
        com.labmate.app.logic.SetupIcerikMantik.ayiriciRenkArkaplandan(
            MaterialTheme.colorScheme.background.toArgb()
        )
    )
    
    val capOffset by animateFloatAsState(
        targetValue = if (isSelected) -6f else 0f,
        animationSpec = tween(200, easing = { OvershootInterpolator(1.2f).getInterpolation(it) }),
        label = "CapAnimation"
    )

    // [Sıvı] - 60%
    val animatedLiquidPercent by animateFloatAsState(
        targetValue = if (!tube.isEmpty) 0.6f else 0f,
        animationSpec = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
        label = "LiquidFill"
    )

    // Pre-calculate path for performance
    val bodyPath = remember { Path() }

    Canvas(
        modifier = Modifier
            .size(width = 48.dp, height = 248.dp)
            .graphicsLayer {
                // Hardware layer for animations
                clip = true
            }
    ) {
        val tubeWidth = 36.dp.toPx()
        val tubeHeight = 208.dp.toPx()
        val capWidth = 40.dp.toPx()
        val capHeight = 8.dp.toPx()
        val bottomRadius = 12.dp.toPx()
        
        val centerX = size.width / 2
        val startY = 20.dp.toPx()
        
        val tubeLeft = centerX - tubeWidth / 2
        val tubeRight = centerX + tubeWidth / 2
        val tubeTop = startY
        val tubeBottom = startY + tubeHeight

        // Update Path only if needed (or once)
        bodyPath.reset()
        bodyPath.moveTo(tubeLeft, tubeTop)
        bodyPath.lineTo(tubeLeft, tubeBottom - bottomRadius * 3)
        bodyPath.lineTo(centerX, tubeBottom) // conical point
        bodyPath.lineTo(tubeRight, tubeBottom - bottomRadius * 3)
        bodyPath.lineTo(tubeRight, tubeTop)
        bodyPath.close()

        // Draw Body Background
        if (tube.status == TubeStatus.EMPTY_TUBE) {
            drawPath(
                path = bodyPath,
                color = Color.LightGray,
                style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 5f)))
            )
        } else {
            drawPath(path = bodyPath, color = Color.White.copy(alpha = 0.3f))
            drawPath(path = bodyPath, color = Color.LightGray.copy(alpha = 0.4f), style = Stroke(width = 1.dp.toPx()))

            if (animatedLiquidPercent > 0f) {
                if (tube.substances.isNotEmpty()) {
                    // Extract amounts
                    val substanceData = tube.substances.map { sub ->
                        val regex = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:µL|mL|L|mg|g)?", RegexOption.IGNORE_CASE)
                        val match = regex.find(sub.name)
                        val amt = match?.groupValues?.get(1)?.toDoubleOrNull() ?: 1.0
                        Pair(sub, amt)
                    }
                    val totalAmt = substanceData.sumOf { it.second }.coerceAtLeast(1.0)
                    
                    var currentY = tubeBottom
                    val liquidTotalHeight = tubeHeight * animatedLiquidPercent
                    
                    clipPath(bodyPath) {
                        substanceData.forEach { (sub, amt) ->
                            val ratio = (amt / totalAmt).toFloat()
                            val h = liquidTotalHeight * ratio
                            val topY = currentY - h
                            
                            val subColor = when(sub.type) {
                                SubstanceType.LIQUID -> Color(0xFF378ADD)
                                SubstanceType.BIOLOGICAL -> Color(0xFF1D9E75)
                                SubstanceType.SOLID -> Color(0xFFD85A30)
                            }
                            
                            drawRect(
                                color = subColor.copy(alpha = 0.86f),
                                topLeft = Offset(tubeLeft, topY),
                                size = Size(tubeWidth, h)
                            )

                            // Katmanlar arası kontrast sınır çizgisi (alt segmentle sınır).
                            if (currentY < tubeBottom) {
                                drawLine(
                                    color = sinirRenk,
                                    start = Offset(tubeLeft, currentY),
                                    end = Offset(tubeRight, currentY),
                                    strokeWidth = 1.5.dp.toPx()
                                )
                            }

                            // 3 harf rozeti: okunabilir (≥20dp) segmentte, kontrast zeminli.
                            val rozet = com.labmate.app.logic.SetupIcerikMantik.uckHarfRozet(sub.name)
                            if (rozet.isNotEmpty() &&
                                com.labmate.app.logic.SetupIcerikMantik.rozetCizilirMi(h.toDp().value)
                            ) {
                                val renkler = com.labmate.app.logic.SetupIcerikMantik.rozetRenkleri(subColor.toArgb())
                                val rozetLayout = textMeasurer.measure(
                                    rozet,
                                    style = TextStyle(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(renkler.metinArgb)
                                    )
                                )
                                val chipW = rozetLayout.size.width + 6.dp.toPx()
                                val chipH = rozetLayout.size.height + 2.dp.toPx()
                                val chipCenter = Offset(centerX, topY + h / 2)
                                drawRoundRect(
                                    color = Color(renkler.zeminArgb),
                                    topLeft = Offset(chipCenter.x - chipW / 2, chipCenter.y - chipH / 2),
                                    size = Size(chipW, chipH),
                                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                                )
                                drawText(
                                    textLayoutResult = rozetLayout,
                                    topLeft = Offset(
                                        chipCenter.x - rozetLayout.size.width / 2,
                                        chipCenter.y - rozetLayout.size.height / 2
                                    )
                                )
                            }

                            currentY = topY
                        }
                    }
                } else {
                    val liquidHeight = tubeHeight * animatedLiquidPercent
                    val liquidTop = tubeBottom - liquidHeight
                    val liquidColor = if (tube.status == TubeStatus.MARKED) Color(0xFFE24B4A) else palette.liquid
                    
                    clipPath(bodyPath) {
                        drawRect(
                            color = liquidColor.copy(alpha = 0.86f),
                            topLeft = Offset(tubeLeft, liquidTop),
                            size = Size(tubeWidth, liquidHeight)
                        )
                    }
                }
            }
        }

        // [Parlama]
        if (tube.status != TubeStatus.EMPTY_TUBE) {
            clipPath(bodyPath) {
                drawRect(
                    color = Color.White.copy(alpha = 0.15f),
                    topLeft = Offset(tubeLeft, tubeTop),
                    size = Size(tubeWidth * 0.2f, tubeHeight)
                )
            }
        }

        // [Rack Pozisyonu] — tüp adı çizimin altında; içeride yalnız sıra numarası.
        val labelText = tube.id.toString()
        val textLayout = textMeasurer.measure(
            labelText,
            style = TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Bold, color = palette.dark)
        )
        drawText(
            textLayoutResult = textLayout,
            topLeft = Offset(centerX - textLayout.size.width / 2, tubeTop + tubeHeight * 0.35f)
        )

        // [Boyun]
        drawRect(
            color = palette.dark.copy(alpha = 0.9f),
            topLeft = Offset(tubeLeft, tubeTop),
            size = Size(tubeWidth, 2.dp.toPx())
        )

        // [Kapak]
        withTransform({
            translate(top = capOffset * density.density)
        }) {
            drawRoundRect(
                color = palette.dark,
                topLeft = Offset(centerX - capWidth / 2, tubeTop - capHeight),
                size = Size(capWidth, capHeight),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            )
        }

        // Marked Icon
        if (tube.status == TubeStatus.MARKED) {
            val warningText = textMeasurer.measure(
                "!",
                style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            )
            drawCircle(
                color = Color.Black.copy(alpha = 0.5f),
                radius = 8.dp.toPx(),
                center = Offset(centerX, tubeTop + tubeHeight * 0.6f)
            )
            drawText(
                textLayoutResult = warningText,
                topLeft = Offset(centerX - warningText.size.width / 2, tubeTop + tubeHeight * 0.6f - warningText.size.height / 2)
            )
        }
    }
}

// Helper for Overshoot Interpolator since Android's is for Views
class OvershootInterpolator(private val tension: Float) {
    fun getInterpolation(t: Float): Float {
        var time = t
        time -= 1.0f
        return time * time * ((tension + 1) * time + tension) + 1.0f
    }
}

/**
 * Faz 23 — Tüp yeniden adlandırma dialogu.
 * Doğrulama saf [com.labmate.app.logic.SetupIcerikMantik.adDogrulamaHatasi] üzerinden:
 * boş ad reddi + aynı listede (case-insensitive) çakışma engeli.
 */
@Composable
fun TubeRenameDialog(
    tubeId: Int,
    mevcutAd: String,
    mevcutAdlar: List<String>,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var adText by remember(mevcutAd) { mutableStateOf(mevcutAd) }
    var hata by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tüp $tubeId Adlandır", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = adText,
                    onValueChange = { adText = it; hata = null },
                    label = { Text("Tüp Adı") },
                    placeholder = { Text("Örn: Kontrol-1") },
                    singleLine = true,
                    isError = hata != null,
                    supportingText = { hata?.let { msg -> Text(msg, fontSize = 11.sp) } },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val hataSonuc = com.labmate.app.logic.SetupIcerikMantik.adDogrulamaHatasi(
                    yeniAd = adText,
                    mevcutAdlar = mevcutAdlar,
                    kendiAdi = mevcutAd
                )
                if (hataSonuc != null) {
                    hata = hataSonuc
                } else {
                    onConfirm(adText.trim())
                }
            }) { Text("Kaydet") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } }
    )
}
