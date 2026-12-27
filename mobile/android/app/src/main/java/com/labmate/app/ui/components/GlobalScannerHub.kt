package com.labmate.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.Project
import com.labmate.app.data.SampleMaster
import com.labmate.app.data.etkinOrnekKodu

/**
 * Girilen kod/ID ile eşleşen örneği bulur. Boş girdi ya da eşleşme yoksa `null`
 * döner — arayüz bu durumda örnek AÇMAZ, hata gösterir (ilk numune asla açılmaz).
 */
fun ornekBul(samples: List<SampleMaster>, girdi: String): SampleMaster? {
    val temiz = girdi.trim()
    if (temiz.isEmpty()) return null
    return samples.find {
        it.sampleCode.equals(temiz, ignoreCase = true) || it.id.equals(temiz, ignoreCase = true)
    }
}

fun ornekAramaHatasi(girdi: String): String {
    val temiz = girdi.trim()
    return if (temiz.isEmpty()) "Önce numune kodunu girin." else "Numune bulunamadı: $temiz"
}

/** Örneğe bağlı deneyler ve o deney için geçerli kod (deneye özel → global). */
fun bagliDeneyKodlari(project: Project, sample: SampleMaster): List<Pair<String, String>> =
    project.experiments
        .filter { it.sampleIds.contains(sample.id) }
        .map { it.ad to it.etkinOrnekKodu(sample) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalScannerHub(
    project: Project,
    showScannerPopup: Boolean,
    onDismissScannerPopup: () -> Unit,
    selectedSampleForHub: SampleMaster?,
    onSampleSelected: (SampleMaster?) -> Unit,
    onNoteClick: (Int) -> Unit,
    onUpdateProject: ((Project) -> Unit)? = null
) {
    var editingSampleFromHub by remember { mutableStateOf<SampleMaster?>(null) }
    if (showScannerPopup) {
        val context = androidx.compose.ui.platform.LocalContext.current
        var codeInput by remember { mutableStateOf("") }
        var errorMessage by remember { mutableStateOf("") }

        fun sorgulaVeyaAc() {
            if (com.labmate.app.logic.ProcedureQrShare.isProcedureQr(codeInput)) {
                val decoded = com.labmate.app.logic.ProcedureQrShare.decodeProcedureUri(codeInput)
                if (decoded != null) {
                    val intent = android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse(codeInput.trim()),
                        context,
                        com.labmate.app.MainActivity::class.java
                    )
                    context.startActivity(intent)
                    onDismissScannerPopup()
                    return
                }
            }
            val found = ornekBul(project.samples, codeInput)
            if (found != null) {
                onSampleSelected(found)
                onDismissScannerPopup()
            } else {
                errorMessage = ornekAramaHatasi(codeInput)
            }
        }

        AlertDialog(
            onDismissRequest = onDismissScannerPopup,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Kodu Girin veya Taratın")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Numune kodunu (Örn: A3F9) veya Prosedür QR bağlantısını (labmate://...) girin ya da kamera ile taratın.", fontSize = 14.sp, color = MaterialTheme.colorScheme.tertiary)
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { 
                            codeInput = it
                            errorMessage = ""
                        },
                        label = { Text("Numune Kodu / QR Bağlantısı") },
                        placeholder = { Text("A3F9 veya labmate://...") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (errorMessage.isNotEmpty()) {
                        Text(errorMessage, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }

                    Button(
                        onClick = { sorgulaVeyaAc() },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Kamerayı Aç / ML Kit ile Tara")
                    }
                }
            },
            confirmButton = {
                Button(onClick = { sorgulaVeyaAc() }) { Text("Sorgula") }
            },
            dismissButton = {
                TextButton(onClick = onDismissScannerPopup) { Text("İptal") }
            }
        )
    }

    selectedSampleForHub?.let { sample ->
                    val linkedNotes = project.labNotebook.mapIndexedNotNull { index, entry ->
            val attached = entry.attachedSamples ?: emptyList()
            if (attached.contains(sample.id) || 
                attached.contains(sample.sampleCode) ||
                entry.note.contains(sample.id, ignoreCase = true) ||
                entry.note.contains(sample.sampleCode, ignoreCase = true)) {
                index to entry
            } else null
        }

        AlertDialog(
            onDismissRequest = { onSampleSelected(null) },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Science, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Örnek Paneli", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.weight(1f))
                    if (onUpdateProject != null) {
                        IconButton(onClick = { editingSampleFromHub = sample }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Örneği Düzenle", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Box {
                        var showPrintMenu by remember { mutableStateOf(false) }
                        IconButton(onClick = { showPrintMenu = true }) {
                            Icon(Icons.Rounded.Print, contentDescription = "Yazdır", tint = MaterialTheme.colorScheme.primary)
                        }
                        DropdownMenu(
                            expanded = showPrintMenu,
                            onDismissRequest = { showPrintMenu = false }
                        ) {
                            val context = androidx.compose.ui.platform.LocalContext.current
                            DropdownMenuItem(
                                text = { Text("Barkod Yazdır") },
                                onClick = {
                                    showPrintMenu = false
                                    val bitmap = com.labmate.app.logic.barcode.BarcodeGeneratorService.generateBarcode(sample.sampleCode)
                                    com.labmate.app.logic.barcode.PrintHelper.printSampleLabel(context, sample, bitmap, null)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("QR Kod Yazdır") },
                                onClick = {
                                    showPrintMenu = false
                                    val bitmap = com.labmate.app.logic.barcode.BarcodeGeneratorService.generateQRCode(sample.sampleCode)
                                    com.labmate.app.logic.barcode.PrintHelper.printSampleLabel(context, sample, null, bitmap)
                                }
                            )
                        }
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(sample.description, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = MaterialTheme.colorScheme.primary)
                            if (!sample.processNote.isNullOrBlank()) {
                                Text("Açıklama: ${sample.processNote}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text("Kod: ${sample.sampleCode}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            if (!sample.type.isNullOrBlank()) {
                                Text("Tip: ${sample.type}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text("Miktar: ${sample.amount} ${sample.unit}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (!sample.storageEnvironment.isNullOrBlank()) {
                                Text("Saklama Koşulu: ${sample.storageEnvironment}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (sample.location.isNotBlank()) {
                                Text("Lokasyon: ${sample.location}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (sample.collector.isNotBlank()) {
                                Text("Toplayan: ${sample.collector}", fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                            }
                            Text("ID: ${sample.id}", fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary)
                            Text("Tarih: ${sample.date}", fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                        }
                    }

                    if (sample.measurements.isNotEmpty()) {
                        Text("Dinamik Ölçümler:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            sample.measurements.forEach { (key, value) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp)).padding(8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(key, fontSize = 13.sp, color = MaterialTheme.colorScheme.tertiary)
                                    Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Divider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(4.dp))

                    val bagliDeneyler = remember(project, sample) { bagliDeneyKodlari(project, sample) }

                    Text("Bağlı Deneyler:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)

                    if (bagliDeneyler.isEmpty()) {
                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                            Text("Bu numuneye bağlı deney bulunamadı.", fontSize = 13.sp, color = MaterialTheme.colorScheme.tertiary)
                        }
                    } else {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .heightIn(max = 180.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            bagliDeneyler.forEach { (deneyAdi, kod) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp)).padding(8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(deneyAdi, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    Text("→ $kod", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Divider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(4.dp))

                    Text("Çift Yönlü Bağlantılar (Backlinks):", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)

                    if (linkedNotes.isEmpty()) {
                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                            Text("Bu numuneye bağlı Lab Defteri notu bulunamadı.", fontSize = 13.sp, color = MaterialTheme.colorScheme.tertiary)
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 240.dp)) {
                            items(linkedNotes.size) { i ->
                                val pair = linkedNotes[i]
                                val noteIndex = pair.first
                                val entry = pair.second
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        onSampleSelected(null)
                                        onNoteClick(noteIndex)
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(entry.timestamp, fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary)
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(entry.note, fontSize = 13.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        }
                                        Icon(Icons.Rounded.ArrowForwardIos, contentDescription = "Git", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { onSampleSelected(null) }) { Text("Kapat") }
            }
        )
    }

    if (editingSampleFromHub != null && onUpdateProject != null) {
        AddSampleSheet(
            initialSample = editingSampleFromHub,
            onDismiss = { editingSampleFromHub = null },
            mevcutKodlar = { project.samples.map { it.sampleCode }.toSet() },
            onSave = { updatedSample ->
                val newList = java.util.concurrent.CopyOnWriteArrayList(project.samples)
                val idx = newList.indexOfFirst { it.id == updatedSample.id }
                if (idx >= 0) {
                    newList[idx] = updatedSample
                } else {
                    newList.add(0, updatedSample)
                }
                onUpdateProject(project.copy(samples = newList))
                onSampleSelected(updatedSample)
                editingSampleFromHub = null
            }
        )
    }
}
