package com.labmate.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.Project
import com.labmate.app.data.SampleMaster
import com.labmate.app.logic.barcode.BarcodeGeneratorService
import com.labmate.app.logic.barcode.PrintHelper
import com.labmate.app.logic.DataTransferService
import com.labmate.app.logic.OrnekKodUretici

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SampleMasterTab(
    project: Project,
    onUpdate: (Project) -> Unit,
    onSampleClick: (SampleMaster) -> Unit = {}
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var showSheet by remember { mutableStateOf(false) }
    var sampleToEdit by remember { mutableStateOf<SampleMaster?>(null) }
    var sampleToDelete by remember { mutableStateOf<SampleMaster?>(null) }
    
    var selectedSampleForCode by remember { mutableStateOf<SampleMaster?>(null) }
    var codePreviewType by remember { mutableStateOf("BARCODE") }

    val samples by remember(project.samples, searchQuery) {
        derivedStateOf {
            project.samples.filter {
                com.labmate.app.logic.AramaEslestirici.eslesiyorMuCoklu(
                    listOf(it.description, it.processNote, it.sampleCode, it.id, it.name),
                    searchQuery
                )
            }.sortedByDescending { it.date }
        }
    }

    val dynamicKeys = remember(samples) {
        samples.flatMap { it.measurements.keys }.distinct().sorted()
    }

    // Import Flow States
    var showImportPreview by remember { mutableStateOf(false) }
    var importRawData by remember { mutableStateOf<List<List<String>>>(emptyList()) }
    
    val filePickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            importRawData = DataTransferService.parseFileForPreview(context, it)
            showImportPreview = true
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showSheet = true },
                containerColor = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Numune Ekle", tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp)) {
            // Header Action Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Numune ara...", color = MaterialTheme.colorScheme.tertiary) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.primary) },
                    shape = RoundedCornerShape(15.dp),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedBorderColor = Color.Transparent,
                        focusedBorderColor = MaterialTheme.colorScheme.primary
                    )
                )
                
                IconButton(
                    onClick = { filePickerLauncher.launch("*/*") }, 
                    colors = IconButtonDefaults.filledTonalIconButtonColors()
                ) {
                    Icon(Icons.Rounded.FileDownload, "İçeri Aktar")
                }
                IconButton(
                    onClick = { 
                        val success = DataTransferService.exportToExcel(context, project.samples, project.ad)
                        if (success) {
                            android.widget.Toast.makeText(context, "Excel dışarı aktarıldı (Downloads)", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }, 
                    colors = IconButtonDefaults.filledTonalIconButtonColors()
                ) {
                    Icon(Icons.Rounded.FileUpload, "Dışarı Aktar")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Spreadsheet Grid
            SampleSpreadsheetGrid(
                samples = samples,
                dynamicKeys = dynamicKeys,
                onSampleClick = onSampleClick,
                onEditClick = { sample ->
                    sampleToEdit = sample
                    showSheet = true
                },
                onPrintClick = { sample ->
                    val barcode = BarcodeGeneratorService.generateBarcode(sample.sampleCode)
                    val qr = BarcodeGeneratorService.generateQRCode(sample.sampleCode)
                    PrintHelper.printSampleLabel(context, sample, barcode, qr)
                },
                onDelete = { sample ->
                    sampleToDelete = sample
                },
                onPreviewCode = { sample, type ->
                    selectedSampleForCode = sample
                    codePreviewType = type
                }
            )
        }
    }

    if (showSheet) {
        AddSampleSheet(
            initialSample = sampleToEdit,
            onDismiss = {
                showSheet = false
                sampleToEdit = null
            },
            mevcutKodlar = { project.samples.map { it.sampleCode }.toSet() },
            onSave = { savedSample ->
                val newList = java.util.concurrent.CopyOnWriteArrayList(project.samples)
                val existingIndex = newList.indexOfFirst { it.id == savedSample.id }
                if (existingIndex >= 0) {
                    newList[existingIndex] = savedSample
                } else {
                    newList.add(0, savedSample)
                }
                onUpdate(project.copy(samples = newList))
                showSheet = false
                sampleToEdit = null
            }
        )
    }

    sampleToDelete?.let { sample ->
        AlertDialog(
            onDismissRequest = { sampleToDelete = null },
            title = { Text("Örneği Sil") },
            text = { Text("\"${sample.description}\" (${sample.sampleCode}) örneğini silmek istediğinize emin misiniz?") },
            confirmButton = {
                Button(
                    onClick = {
                        val newList = java.util.concurrent.CopyOnWriteArrayList(project.samples.filter { it.id != sample.id })
                        onUpdate(project.copy(samples = newList))
                        sampleToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Evet, Sil", color = MaterialTheme.colorScheme.onError)
                }
            },
            dismissButton = {
                TextButton(onClick = { sampleToDelete = null }) {
                    Text("İptal")
                }
            }
        )
    }

    if (showImportPreview) {
        ImportPreviewDialog(
            rawData = importRawData,
            onDismiss = { showImportPreview = false },
            onConfirm = { headerIdx, idColIdx ->
                val newSamples = DataTransferService.mapToSamples(importRawData, headerIdx, idColIdx)
                val newList = java.util.concurrent.CopyOnWriteArrayList(project.samples)
                newList.addAll(0, newSamples)
                onUpdate(project.copy(samples = newList))
                showImportPreview = false
                android.widget.Toast.makeText(context, "${newSamples.size} numune içeri aktarıldı.", android.widget.Toast.LENGTH_SHORT).show()
            }
        )
    }

    selectedSampleForCode?.let { sample ->
        AlertDialog(
            onDismissRequest = { selectedSampleForCode = null },
            title = { Text(if (codePreviewType == "BARCODE") "Barkod Önizleme" else "QR Kod Önizleme") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text("Kod: ${sample.sampleCode}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(16.dp))
                    val bitmap = remember(sample.sampleCode, codePreviewType) {
                        if (codePreviewType == "BARCODE") BarcodeGeneratorService.generateBarcode(sample.sampleCode)
                        else BarcodeGeneratorService.generateQRCode(sample.sampleCode)
                    }
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = null,
                            modifier = if (codePreviewType == "BARCODE") Modifier.fillMaxWidth().height(120.dp) else Modifier.size(200.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val barcode = BarcodeGeneratorService.generateBarcode(sample.sampleCode)
                    val qr = BarcodeGeneratorService.generateQRCode(sample.sampleCode)
                    PrintHelper.printSampleLabel(context, sample, barcode, qr)
                    selectedSampleForCode = null
                }) {
                    Icon(Icons.Rounded.Print, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Yazdır")
                }
            },
            dismissButton = { TextButton(onClick = { selectedSampleForCode = null }) { Text("Kapat") } }
        )
    }
}

@Composable
fun ImportPreviewDialog(
    rawData: List<List<String>>,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit
) {
    var selectedHeaderRow by remember { mutableStateOf(0) }
    var selectedIdColumn by remember { mutableStateOf(0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Akıllı Veri Aktarımı", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Lütfen parametre isimlerinin bulunduğu SATIRI ve Numune adlarının bulunduğu SÜTUNU seçin",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(8.dp)) {
                        Text("Header Row: ${selectedHeaderRow + 1}", modifier = Modifier.padding(8.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                        Text("ID Column: ${('A'.code + selectedIdColumn).toChar()}", modifier = Modifier.padding(8.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Box(modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))) {
                    val horizontalScroll = rememberScrollState()
                    Column(modifier = Modifier.horizontalScroll(horizontalScroll)) {
                        LazyColumn {
                            items(rawData.size) { rowIndex ->
                                val row = rawData[rowIndex]
                                Row(
                                    modifier = Modifier
                                        .background(if (selectedHeaderRow == rowIndex) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else Color.Transparent)
                                        .clickable { selectedHeaderRow = rowIndex }
                                ) {
                                    // Row index indicator
                                    Box(modifier = Modifier.width(32.dp).height(40.dp).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                                        Text("${rowIndex + 1}", fontSize = 10.sp, color = MaterialTheme.colorScheme.tertiary)
                                    }
                                    
                                    row.forEachIndexed { colIndex, cell ->
                                        Box(
                                            modifier = Modifier
                                                .width(120.dp)
                                                .height(40.dp)
                                                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                                                .background(if (selectedIdColumn == colIndex) MaterialTheme.colorScheme.secondary.copy(alpha = 0.1f) else Color.Transparent)
                                                .clickable { selectedIdColumn = colIndex }
                                                .padding(8.dp),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            Text(cell, fontSize = 11.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selectedHeaderRow, selectedIdColumn) }) {
                Text("İçe Aktarımı Tamamla")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("İptal") }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SampleSpreadsheetGrid(
    samples: List<SampleMaster>,
    dynamicKeys: List<String>,
    onSampleClick: (SampleMaster) -> Unit,
    onEditClick: (SampleMaster) -> Unit = {},
    onPrintClick: (SampleMaster) -> Unit,
    onDelete: (SampleMaster) -> Unit,
    onPreviewCode: (SampleMaster, String) -> Unit
) {
    val horizontalScrollState = rememberScrollState()
    // Cryo / soy bilgisi tıklanınca açılan detay (kaynak petri, düzenek, deney).
    var soyBilgisiSample by remember { mutableStateOf<SampleMaster?>(null) }

    Box(modifier = Modifier.fillMaxSize().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.horizontalScroll(horizontalScrollState)) {
            // Sticky Header Row
            Surface(
                modifier = Modifier.fillMaxWidth(),
                tonalElevation = 4.dp,
                shadowElevation = 2.dp,
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Row {
                    GridHeaderCell("Kod", 120.dp)
                    GridHeaderCell("Soy / Cryo", 190.dp)
                    GridHeaderCell("Örnek Adı", 180.dp)
                    GridHeaderCell("Açıklama", 200.dp)
                    GridHeaderCell("Tip", 110.dp)
                    GridHeaderCell("Miktar", 110.dp)
                    GridHeaderCell("Saklama Koşulu", 140.dp)
                    GridHeaderCell("Lokasyon", 150.dp)
                    GridHeaderCell("Tarih", 150.dp)
                    GridHeaderCell("Toplayan", 150.dp)
                    dynamicKeys.forEach { key ->
                        GridHeaderCell(key, 140.dp)
                    }
                    GridHeaderCell("İşlemler", 140.dp)
                }
            }

            // Grid Content
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                if (samples.isEmpty()) {
                    item {
                        Box(modifier = Modifier.width(1190.dp).padding(40.dp), contentAlignment = Alignment.Center) {
                            Text("Numune bulunamadı.", color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                } else {
                    items(samples) { sample ->
                        Row(
                            modifier = Modifier.clickable { onSampleClick(sample) }.background(MaterialTheme.colorScheme.surface),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GridDataCell(sample.sampleCode, 120.dp, color = MaterialTheme.colorScheme.primary, weight = FontWeight.Bold)
                            CryoSoyHucresi(
                                sample = sample,
                                width = 190.dp,
                                onClick = { soyBilgisiSample = sample }
                            )
                            GridDataCell(sample.description, 180.dp, weight = FontWeight.SemiBold)
                            GridDataCell(sample.processNote?.ifBlank { "-" } ?: "-", 200.dp, color = MaterialTheme.colorScheme.tertiary)
                            GridDataCell(sample.type?.ifBlank { "-" } ?: "-", 110.dp)
                            GridDataCell("${sample.amount} ${sample.unit}", 110.dp)
                            GridDataCell(sample.storageEnvironment?.ifBlank { "-" } ?: "-", 140.dp)
                            GridDataCell(sample.location.ifBlank { "-" }, 150.dp)
                            GridDataCell(sample.date, 150.dp, fontSize = 12.sp)
                            GridDataCell(sample.collector, 150.dp)
                            dynamicKeys.forEach { key ->
                                GridDataCell(sample.measurements[key] ?: "-", 140.dp)
                            }
                            
                            // Actions
                            Row(modifier = Modifier.width(140.dp).padding(4.dp), horizontalArrangement = Arrangement.Center) {
                                IconButton(onClick = { onEditClick(sample) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.Edit, "Düzenle", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onPrintClick(sample) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.Print, "Yazdır", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onDelete(sample) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, "Sil", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        Divider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
                    }
                }
            }
        }
    }

    soyBilgisiSample?.let { sample ->
        CryoSoyBilgisiDialog(sample = sample, onDismiss = { soyBilgisiSample = null })
    }
}

/**
 * Cryo / kaynak-petri rozeti hücresi.
 *
 * `sample.isCryo` ya da `sample.sourcePetriRef` varsa `❄️ Cryo (Pasaj #n)` rozeti
 * ve altında kaynak petri kodu gösterilir; tıklandığında soy bilgisi dialogu açılır.
 */
@Composable
private fun CryoSoyHucresi(
    sample: SampleMaster,
    width: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    val cryoMu = sample.isCryo || sample.sourcePetriRef != null
    Box(
        modifier = Modifier
            .width(width)
            .height(56.dp)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (cryoMu) {
            val ref = sample.sourcePetriRef
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onClick() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .background(Color(0xFFE0F7FA)),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    "❄️ Cryo (Pasaj #${sample.passageNumber ?: 1})",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF00838F),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                if (ref != null && ref.petriCode.isNotBlank()) {
                    Text(
                        "Kaynak: ${ref.petriCode}",
                        fontSize = 9.sp,
                        color = Color(0xFF006064),
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Text("—", fontSize = 13.sp, color = MaterialTheme.colorScheme.tertiary)
        }
    }
}

/** Cryo numunesinin kaynak petri / düzenek / deney bilgisi. */
@Composable
private fun CryoSoyBilgisiDialog(
    sample: SampleMaster,
    onDismiss: () -> Unit
) {
    val ref = sample.sourcePetriRef
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("❄️ Cryo Soy Bilgisi", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SoySatir("Örnek", "${sample.description} (${sample.sampleCode})")
                SoySatir("Pasaj", "#${sample.passageNumber ?: 1}")
                sample.cryoprotectant?.takeIf { it.isNotBlank() }?.let { SoySatir("Krioprotektan", it) }
                sample.vialCount?.let { SoySatir("Vial Adedi", "$it") }
                sample.storageEnvironment?.takeIf { it.isNotBlank() }?.let { SoySatir("Saklama Ortamı", it) }

                Divider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    "KAYNAK PETRİ",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                if (ref == null) {
                    Text(
                        "Bu numune bir petriye bağlı değil (elle oluşturulmuş cryo kaydı olabilir).",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                } else {
                    SoySatir("🔗 Kaynak Petri", ref.petriCode.ifBlank { ref.petriId.take(8) })
                    SoySatir("Düzenek", ref.setupName.ifBlank { "—" })
                    SoySatir("Deney", ref.experimentTitle.ifBlank { "—" })
                    SoySatir("Kaynak Pasaj", "#${ref.passageNumber}")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Kapat") } }
    )
}

@Composable
private fun SoySatir(etiket: String, deger: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            etiket,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(110.dp)
        )
        Text(deger, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}

@Composable
fun GridHeaderCell(text: String, width: androidx.compose.ui.unit.Dp) {
    Box(
        modifier = Modifier.width(width).height(48.dp).border(0.5.dp, MaterialTheme.colorScheme.outlineVariant).padding(12.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun GridDataCell(text: String, width: androidx.compose.ui.unit.Dp, color: Color = Color.Unspecified, weight: FontWeight = FontWeight.Normal, fontSize: androidx.compose.ui.unit.TextUnit = 13.sp) {
    Box(
        modifier = Modifier.width(width).height(56.dp).border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)).padding(12.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(text, fontSize = fontSize, fontWeight = weight, color = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurface else color, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSampleSheet(
    initialSample: SampleMaster? = null,
    onDismiss: () -> Unit,
    mevcutKodlar: () -> Set<String> = { emptySet() },
    onSave: (SampleMaster) -> Unit
) {
    val isEditMode = initialSample != null
    var description by remember(initialSample) { mutableStateOf(initialSample?.description ?: "") }
    var processNote by remember(initialSample) { mutableStateOf(initialSample?.processNote ?: "") }
    var sampleCode by remember(initialSample) {
        mutableStateOf(initialSample?.sampleCode ?: OrnekKodUretici.uret(mevcutKodlar()))
    }
    var type by remember(initialSample) { mutableStateOf(initialSample?.type ?: "") }
    var storageEnvironment by remember(initialSample) { mutableStateOf(initialSample?.storageEnvironment ?: "") }
    var location by remember(initialSample) { mutableStateOf(initialSample?.location ?: "") }
    var amount by remember(initialSample) {
        mutableStateOf(
            if (initialSample != null) {
                val amt = if (initialSample.currentAmount > 0.0 && initialSample.amount == 0.0) initialSample.currentAmount else initialSample.amount
                amt.toString()
            } else ""
        )
    }
    var initialAmountText by remember(initialSample) {
        mutableStateOf(
            if (initialSample != null) {
                val initAmt = if (initialSample.initialAmount > 0.0) initialSample.initialAmount else initialSample.amount
                initAmt.toString()
            } else ""
        )
    }
    var unit by remember(initialSample) { mutableStateOf(initialSample?.unit ?: "unit") }
    var collector by remember(initialSample) { mutableStateOf(initialSample?.collector ?: "Araştırmacı") }
    var dateText by remember(initialSample) {
        mutableStateOf(
            initialSample?.date ?: java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
        )
    }
    
    var dynamicMeasurements by remember(initialSample) {
        mutableStateOf(initialSample?.measurements?.toMutableMap() ?: mutableMapOf<String, String>())
    }
    var showQuickAddMenu by remember { mutableStateOf(false) }
    var showCustomAddDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                if (isEditMode) "Numune Kaydını Düzenle" else "Yeni Numune Kaydı",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            
            // Basic Info Section
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("TEMEL BİLGİLER", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary)
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Örnek Adı*") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = processNote,
                        onValueChange = { processNote = it },
                        label = { Text("Açıklama / Notlar (İsteğe Bağlı)") },
                        placeholder = { Text("Örnek hakkında ek açıklama veya not...") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = sampleCode,
                            onValueChange = { sampleCode = it },
                            label = { Text("Numune Kodu") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        OutlinedTextField(
                            value = type,
                            onValueChange = { type = it },
                            label = { Text("Numune Tipi") },
                            placeholder = { Text("Sıvı, Katı, Doku...") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = amount,
                            onValueChange = { amount = it },
                            label = { Text(if (isEditMode) "Güncel Miktar" else "Miktar") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                        )
                        if (isEditMode) {
                            OutlinedTextField(
                                value = initialAmountText,
                                onValueChange = { initialAmountText = it },
                                label = { Text("Başlangıç Miktarı") },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                            )
                        }
                        OutlinedTextField(
                            value = unit,
                            onValueChange = { unit = it },
                            label = { Text("Birim") },
                            modifier = Modifier.weight(0.75f),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                    OutlinedTextField(
                        value = storageEnvironment,
                        onValueChange = { storageEnvironment = it },
                        label = { Text("Saklama Koşulu (Örn: Oda Sıcaklığı, +4°C, -20°C)") },
                        leadingIcon = { Icon(Icons.Rounded.Thermostat, null) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = location,
                        onValueChange = { location = it },
                        label = { Text("Lokasyon / Dolap") },
                        leadingIcon = { Icon(Icons.Rounded.LocationOn, null) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = collector,
                            onValueChange = { collector = it },
                            label = { Text("Toplayan") },
                            leadingIcon = { Icon(Icons.Rounded.Person, null) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        OutlinedTextField(
                            value = dateText,
                            onValueChange = { dateText = it },
                            label = { Text("Tarih") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                }
            }

            // Dynamic Measurements Section
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("DİNAMİK ÖLÇÜMLER", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary)
                    
                    dynamicMeasurements.forEach { (key, value) ->
                        OutlinedTextField(
                            value = value,
                            onValueChange = { 
                                val newMap = dynamicMeasurements.toMutableMap()
                                newMap[key] = it
                                dynamicMeasurements = newMap
                            },
                            label = { Text(key) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            trailingIcon = {
                                IconButton(onClick = {
                                    val newMap = dynamicMeasurements.toMutableMap()
                                    newMap.remove(key)
                                    dynamicMeasurements = newMap
                                }) { Icon(Icons.Rounded.RemoveCircleOutline, null, tint = MaterialTheme.colorScheme.error) }
                            }
                        )
                    }

                    Button(
                        onClick = { showQuickAddMenu = true },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.primary),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Add, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Parametre Ekle")
                    }
                    
                    DropdownMenu(expanded = showQuickAddMenu, onDismissRequest = { showQuickAddMenu = false }) {
                        listOf("pH", "Tuzluluk", "Sıcaklık", "% Doymuş Oksijen").forEach { key ->
                            DropdownMenuItem(text = { Text(key) }, onClick = {
                                val newMap = dynamicMeasurements.toMutableMap()
                                newMap[key] = ""
                                dynamicMeasurements = newMap
                                showQuickAddMenu = false
                            })
                        }
                        DropdownMenuItem(text = { Text("Özel...", fontWeight = FontWeight.Bold) }, onClick = { showCustomAddDialog = true; showQuickAddMenu = false })
                    }
                }
            }

            Button(
                onClick = {
                    if (description.isNotBlank()) {
                        val parsedAmount = amount.replace(",", ".").toDoubleOrNull() ?: 0.0
                        val parsedInitial = if (isEditMode) {
                            initialAmountText.replace(",", ".").toDoubleOrNull() ?: parsedAmount
                        } else {
                            parsedAmount
                        }
                        val finalCode = sampleCode.trim().ifEmpty { OrnekKodUretici.uret(mevcutKodlar()) }
                        onSave(
                            SampleMaster(
                                id = initialSample?.id ?: java.util.UUID.randomUUID().toString(),
                                description = description.trim(),
                                sampleCode = finalCode,
                                location = location.trim(),
                                date = dateText.trim().ifEmpty {
                                    java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
                                },
                                collector = collector.trim().ifEmpty { "Araştırmacı" },
                                amount = parsedAmount,
                                initialAmount = parsedInitial,
                                currentAmount = parsedAmount,
                                unit = unit.trim().ifEmpty { "unit" },
                                storageEnvironment = storageEnvironment.trim().takeIf { it.isNotEmpty() },
                                type = type.trim().takeIf { it.isNotEmpty() },
                                needsProcessing = initialSample?.needsProcessing,
                                processNote = processNote.trim().takeIf { it.isNotEmpty() },
                                measurements = java.util.concurrent.ConcurrentHashMap(dynamicMeasurements)
                            )
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(if (isEditMode) "GÜNCELLE VE KAYDET" else "KAYDET", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            }
        }
    }

    if (showCustomAddDialog) {
        var customKey by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCustomAddDialog = false },
            title = { Text("Özel Parametre") },
            text = { OutlinedTextField(value = customKey, onValueChange = { customKey = it }, label = { Text("Parametre Adı") }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                Button(onClick = {
                    if (customKey.isNotBlank()) {
                        val newMap = dynamicMeasurements.toMutableMap()
                        newMap[customKey] = ""
                        dynamicMeasurements = newMap
                        showCustomAddDialog = false
                    }
                }) { Text("Ekle") }
            },
            dismissButton = { TextButton(onClick = { showCustomAddDialog = false }) { Text("İptal") } }
        )
    }
}
