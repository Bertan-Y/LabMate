package com.labmate.app.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.ProjectFile
import com.labmate.app.logic.DarwinAi
import com.labmate.app.logic.DarwinAiClient
import com.labmate.app.logic.DarwinAiException
import com.labmate.app.logic.DiffLineKind
import com.labmate.app.logic.DriveAuthManager
import com.labmate.app.logic.DriveRevision
import com.labmate.app.logic.DriveRevisionClient
import com.labmate.app.logic.GitHistoryRunner
import com.labmate.app.logic.GitLogParser
import com.labmate.app.logic.MATRIX_TYPES
import com.labmate.app.logic.PathUtil
import com.labmate.app.logic.RevisionDiff
import com.labmate.app.logic.ZoteroCite
import com.labmate.app.logic.ZoteroClient
import com.labmate.app.logic.ZoteroCollection
import com.labmate.app.logic.ZoteroItem
import com.labmate.app.logic.MATRIX_TYPE_LABELS
import com.labmate.app.logic.TABLE_ALIGN_LABELS
import com.labmate.app.logic.detectDelimiter
import com.labmate.app.logic.figureSnippet
import com.labmate.app.logic.gridTableLatex
import com.labmate.app.logic.matrixLatex
import com.labmate.app.logic.parseDelimited
import com.labmate.app.logic.tableAlignPattern
import com.labmate.app.logic.tableLatex
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* ------------------------------------------------------------------ */
/* Matris sihirbazı — `latex_editor.py:47-113 MatrixWizardDialog`      */
/* ------------------------------------------------------------------ */

@Composable
fun MatrixWizardDialog(
    accentColor: Color,
    onInsert: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var rows by remember { mutableIntStateOf(3) }
    var cols by remember { mutableIntStateOf(3) }
    var typeIndex by remember { mutableIntStateOf(0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Matris Ekle", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StepperRow("Satır", rows, 1..10) { rows = it }
                StepperRow("Sütun", cols, 1..10) { cols = it }
                Text("Matris Tipi", style = MaterialTheme.typography.labelMedium)
                MATRIX_TYPE_LABELS.forEachIndexed { index, label ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { typeIndex = index }
                            .semantics { contentDescription = "Matris tipi: $label" }
                    ) {
                        RadioButton(selected = typeIndex == index, onClick = { typeIndex = index })
                        Text(label, fontSize = 13.sp)
                    }
                }
                Text(
                    "Önizleme",
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color.Black.copy(alpha = 0.25f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        matrixLatex(rows, cols, MATRIX_TYPES[typeIndex]),
                        modifier = Modifier.padding(10.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onInsert(matrixLatex(rows, cols, MATRIX_TYPES[typeIndex]))
                onDismiss()
            }) { Text("Ekle", color = accentColor, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("İptal") } }
    )
}

@Composable
private fun StepperRow(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, fontSize = 13.sp, modifier = Modifier.semantics { contentDescription = label })
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onChange((value - 1).coerceIn(range)) }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Remove, contentDescription = "$label azalt")
            }
            Text(
                value.toString(),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                modifier = Modifier
                    .width(32.dp)
                    .semantics { contentDescription = "$label değeri: $value" }
            )
            IconButton(onClick = { onChange((value + 1).coerceIn(range)) }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Add, contentDescription = "$label artır")
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/* Tablo içe aktarıcı — `table_importer.py:24-213`                     */
/* ------------------------------------------------------------------ */

@Composable
fun LatexTableImporterDialog(
    accentColor: Color,
    onInsert: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var raw by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf<List<List<String>>>(emptyList()) }
    var caption by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var alignIndex by remember { mutableIntStateOf(1) }
    var booktabs by remember { mutableStateOf(true) }
    var centering by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.bufferedReader(Charsets.UTF_8).readText() }
            }.onSuccess { text ->
                if (text != null) {
                    raw = text
                    rows = parseDelimited(text, detectDelimiter(text))
                    error = null
                }
            }.onFailure { error = "Dosya okunamadı" }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tablo İçe Aktar", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.heightIn(max = 440.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { clipboard.getText()?.text?.let { raw = it; rows = parseDelimited(it, detectDelimiter(it)); error = null } },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentPaste, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Panodan Yapıştır", fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = { csvLauncher.launch(arrayOf("text/csv", "text/tab-separated-values", "text/plain", "*/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.FileOpen, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("CSV/TSV Yükle", fontSize = 11.sp)
                    }
                }

                OutlinedTextField(
                    value = raw,
                    onValueChange = { raw = it; rows = parseDelimited(it, detectDelimiter(it)); error = null },
                    label = { Text("Veri (CSV / TSV / pano)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(88.dp),
                    maxLines = 4
                )

                if (error != null) {
                    Text(error ?: "", color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                }

                if (rows.isNotEmpty()) {
                    Text(
                        "Önizleme — ${rows.size} satır",
                        style = MaterialTheme.typography.labelMedium,
                        color = accentColor
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 140.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                    ) {
                        itemsIndexed(rows.take(20)) { _, row ->
                            Row(modifier = Modifier.fillMaxWidth()) {
                                row.take(6).forEach { cell ->
                                    Text(
                                        cell,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(value = caption, onValueChange = { caption = it }, label = { Text("Caption") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Label (örn. tab:sonuclar)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                Text("Hizalama", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(TABLE_ALIGN_LABELS) { option ->
                        FilterChip(
                            selected = alignIndex == TABLE_ALIGN_LABELS.indexOf(option),
                            onClick = { alignIndex = TABLE_ALIGN_LABELS.indexOf(option) },
                            label = { Text(option, fontSize = 10.sp) }
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(checked = booktabs, onCheckedChange = { booktabs = it })
                    Text("booktabs (toprule/midrule)", fontSize = 12.sp)
                    Spacer(Modifier.width(12.dp))
                    Checkbox(checked = centering, onCheckedChange = { centering = it })
                    Text("\\centering", fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = rows.isNotEmpty(),
                onClick = {
                    if (rows.isEmpty()) {
                        error = "Tablo boş"
                    } else {
                        onInsert(
                            tableLatex(
                                rows = rows,
                                caption = caption,
                                label = label,
                                booktabs = booktabs,
                                centering = centering,
                                alignPattern = tableAlignPattern(TABLE_ALIGN_LABELS[alignIndex])
                            )
                        )
                        onDismiss()
                    }
                }
            ) { Text("Ekle", color = accentColor, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("İptal") } }
    )
}

/* ------------------------------------------------------------------ */
/* Görsel seçici — `latex/editor.html:3520-3673 image picker`          */
/* ------------------------------------------------------------------ */

@Composable
fun LatexImagePickerDialog(
    accentColor: Color,
    imageNames: List<String>,
    onInsertFigure: (String) -> Unit,
    onBrowseDevice: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Görsel Ekle", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Projedeki görseller",
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor
                )
                if (imageNames.isEmpty()) {
                    Text(
                        "Bu projede henüz resim dosyası bulunamadı. Cihazdan seçebilirsiniz.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(imageNames) { name ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(84.dp)
                                    .clickable {
                                        onInsertFigure(figureSnippet(name))
                                        onDismiss()
                                    }
                                    .semantics { contentDescription = "Görseli ekle: $name" }
                            ) {
                                Surface(
                                    modifier = Modifier.size(72.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color.Black.copy(alpha = 0.25f)
                                ) {
                                    Icon(
                                        Icons.Rounded.Image,
                                        contentDescription = null,
                                        tint = accentColor,
                                        modifier = Modifier.padding(22.dp)
                                    )
                                }
                                Text(
                                    name,
                                    fontSize = 9.sp,
                                    maxLines = 2,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                }
                OutlinedButton(onClick = onBrowseDevice, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.FileOpen, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Cihazdan Görsel Seç…")
                }
                Text(
                    "Seçilen görsel projeye kopyalanır ve `\\begin{figure}` bloğu eklenir.",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Kapat") } }
    )
}

/* ------------------------------------------------------------------ */
/* Yardımcı: ızgara tablo (eski "Tablo Ekle" diyalogunun yerini alır)  */
/* ------------------------------------------------------------------ */

@Composable
fun LatexGridTableDialog(
    accentColor: Color,
    onInsert: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var rowsText by remember { mutableStateOf("3") }
    var colsText by remember { mutableStateOf("3") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tablo Ekle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = rowsText, onValueChange = { rowsText = it }, label = { Text("Satır") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = colsText, onValueChange = { colsText = it }, label = { Text("Sütun") }, modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onInsert(
                    gridTableLatex(
                        rows = rowsText.toIntOrNull() ?: 3,
                        cols = colsText.toIntOrNull() ?: 3
                    )
                )
                onDismiss()
            }) { Text("Ekle", color = accentColor) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("İptal") } }
    )
}

/* ------------------------------------------------------------------ */
/* Zotero atıf — `latex_editor.py:419 open_zotero_dialog` +            */
/* `zotero_connector.py ZoteroCitationDialog`                          */
/* ------------------------------------------------------------------ */

@Composable
fun ZoteroCitationDialog(
    accentColor: Color,
    bibFilePath: String?,
    onInsert: (String) -> Unit,
    onSyncBib: (List<ZoteroItem>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var configured by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var apiKeyInput by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var heading by remember { mutableStateOf("Derlemeler (Collections)") }
    var showCollections by remember { mutableStateOf(true) }
    var collections by remember { mutableStateOf<List<ZoteroCollection>>(emptyList()) }
    var items by remember { mutableStateOf<List<ZoteroItem>>(emptyList()) }
    var selected by remember { mutableStateOf<Map<String, ZoteroItem>>(emptyMap()) }
    var syncBib by remember { mutableStateOf(bibFilePath != null) }

    val loadCollections: () -> Unit = {
        loading = true
        error = null
        scope.launch {
            try {
                collections = ZoteroClient.collections()
                items = emptyList()
                showCollections = true
                heading = "Derlemeler (Collections)"
                selected = emptyMap()
            } catch (e: CancellationException) {
                loading = false
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Derlemeler alınamadı."
            }
            loading = false
        }
    }

    val search: (String) -> Unit = { raw ->
        val q = raw.trim()
        if (q.length < 2) {
            loadCollections()
        } else {
            loading = true
            error = null
            scope.launch {
                try {
                    items = ZoteroClient.search(q)
                    showCollections = false
                    heading = "Arama Sonuçları"
                    selected = emptyMap()
                } catch (e: CancellationException) {
                    loading = false
                    throw e
                } catch (e: Exception) {
                    error = e.message ?: "Arama başarısız oldu."
                }
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        val ready = withContext(Dispatchers.IO) {
            ZoteroClient.attach(context)
            ZoteroClient.isConfigured()
        }
        configured = ready
        if (ready) loadCollections()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Zotero Kütüphanesinden Atıf Ekle", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 470.dp)
            ) {
                if (!configured) {
                    Text(
                        "Zotero API anahtarı girilmemiş.",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        "Zotero'da: Ayarlar → Gizlilik → API Anahtarları → Yeni Anahtar oluşturun, " +
                            "\"Tüm erişimler\" veya kütüphane yazma yetkisi verin ve anahtarı aşağıya yapıştırın. " +
                            "Anahtar cihazda şifreli (EncryptedSharedPreferences) olarak saklanır; kaynak koda gömülmez.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("Zotero API Anahtarı") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = onDismiss) { Text("Kapat") }
                        TextButton(
                            enabled = !loading && apiKeyInput.isNotBlank(),
                            onClick = {
                                val raw = apiKeyInput
                                error = null
                                loading = true
                                scope.launch {
                                    val ok = try {
                                        withContext(Dispatchers.IO) { ZoteroClient.validateAndStore(raw) }
                                    } catch (e: Exception) {
                                        false
                                    }
                                    loading = false
                                    if (ok) {
                                        configured = true
                                        apiKeyInput = ""
                                        loadCollections()
                                    } else {
                                        error = "Anahtar doğrulanamadı. Anahtarın kütüphane erişim yetkisini ve internet bağlantınızı kontrol edin."
                                    }
                                }
                            }
                        ) { Text("Anahtarı Kaydet ve Doğrula", color = accentColor, fontWeight = FontWeight.Bold) }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!showCollections) {
                            IconButton(onClick = { loadCollections() }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Derlemelere dön", tint = accentColor)
                            }
                        }
                        Text(heading, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accentColor, modifier = Modifier.weight(1f))
                        if (loading) CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = accentColor)
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Örn: quantum, einstein, 2024", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { search(query) }, enabled = !loading) {
                            Icon(Icons.Rounded.Search, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Ara", fontSize = 12.sp)
                        }
                    }

                    error?.let { message ->
                        Text(message, color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                    }

                    if (!loading && showCollections && collections.isEmpty() && error == null) {
                        Text(
                            "Derleme bulunamadı. Yukarıdaki arama kutusundan arama yapabilirsiniz.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (!loading && !showCollections && items.isEmpty() && error == null) {
                        Text("Sonuç bulunamadı.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                    ) {
                        if (showCollections) {
                            items(collections) { col ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            loading = true
                                            error = null
                                            scope.launch {
                                                try {
                                                    items = ZoteroClient.collectionItems(col.key)
                                                    showCollections = false
                                                    heading = col.name
                                                    selected = emptyMap()
                                                } catch (e: CancellationException) {
                                                    loading = false
                                                    throw e
                                                } catch (e: Exception) {
                                                    error = e.message ?: "Derleme içeriği alınamadı."
                                                }
                                                loading = false
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 9.dp)
                                        .semantics { contentDescription = "Derleme: ${col.name}" }
                                ) {
                                    Text("📁", fontSize = 14.sp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(col.name, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                }
                            }
                        } else {
                            items(items, key = { it.citekey }) { item ->
                                val isSelected = selected.containsKey(item.citekey)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (isSelected) accentColor.copy(alpha = 0.12f)
                                            else Color.Transparent
                                        )
                                        .clickable {
                                            selected = if (isSelected) selected - item.citekey
                                            else selected + (item.citekey to item)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 7.dp)
                                        .semantics { contentDescription = "Atıf: ${item.title}" }
                                ) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { checked ->
                                            selected = if (checked) selected + (item.citekey to item)
                                            else selected - item.citekey
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "${item.author} (${item.year})",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = accentColor
                                        )
                                        Text(item.title, fontSize = 11.sp, maxLines = 2)
                                        Text(item.citekey, fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }

                    if (bibFilePath != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = syncBib, onCheckedChange = { syncBib = it })
                            Text("Seçilen atıfları references.bib dosyasına ekle", fontSize = 11.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (configured) {
                TextButton(
                    enabled = selected.isNotEmpty() && !loading,
                    onClick = {
                        val chosen = selected.values.toList()
                        val command = ZoteroCite.citeCommand(chosen.map { it.citekey })
                        if (command.isNotEmpty()) {
                            onInsert(command)
                            if (syncBib && bibFilePath != null) onSyncBib(chosen)
                            onDismiss()
                        }
                    }
                ) { Text("Atıf Ekle (\\cite)", color = accentColor, fontWeight = FontWeight.Bold) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Kapat") } }
    )
}

/* ------------------------------------------------------------------ */
/* Sürüm geçmişi — `latex_editor.py:456 open_git_history_dialog` +     */
/* `git_manager.py GitHistoryDialog`                                   */
/* ------------------------------------------------------------------ */

private enum class HistorySource { GIT, DRIVE }

private data class HistoryEntry(
    val id: String,
    val date: String,
    val author: String,
    val message: String
)

/**
 * Sürüm geçmişi gövdesi — tek implementasyon, iki giriş noktası.
 *
 * Kaynak önceliği: yerel Git deposu (masaüstü `git_manager.py` paritesi: `.git`
 * yukarı doğru aranır, yoksa `ensureRepo` ile oluşturulur) → commit yoksa Google
 * Drive revizyonları → hiçbiri yoksa Türkçe yönlendirme + Drive yükleme butonu.
 *
 * Yan paneldeki "Geçmiş" sekmesi bu composable'ı doğrudan gövde olarak kullanır.
 */
@Composable
fun LatexHistoryContent(
    file: ProjectFile?,
    currentContent: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onUploadToDrive: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var source by remember { mutableStateOf<HistorySource?>(null) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var driveRequired by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }
    var selected by remember { mutableStateOf<HistoryEntry?>(null) }

    var gitRepo by remember { mutableStateOf<File?>(null) }
    var gitRelative by remember { mutableStateOf<String?>(null) }
    var driveId by remember { mutableStateOf<String?>(null) }

    var diffLines by remember { mutableStateOf<List<com.labmate.app.logic.DiffLine>>(emptyList()) }
    var numbered by remember { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var sideRows by remember { mutableStateOf<List<RevisionDiff.Row>>(emptyList()) }
    var detailLoading by remember { mutableStateOf(false) }
    var detailNote by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(file?.id) {
        loading = true
        message = null
        driveRequired = false
        entries = emptyList()
        selected = null
        source = null

        val target = file
        if (target == null || target.path.isBlank()) {
            message = "Dosya henüz kaydedilmedi. Sürüm geçmişi için önce dosyayı kaydedin."
            loading = false
            return@LaunchedEffect
        }

        val local = if (PathUtil.isUsableLocalPath(target.path)) File(target.path) else null
        var gitHistoryEmpty = false

        // Masaüstü `git_manager.py` paritesi: `.git` komşuluğu dosyanın dizininden
        // başlayıp yukarı aranır; yoksa depo `ensureRepo` ile oluşturulur.
        if (local != null) {
            val gitInstalled = withContext(Dispatchers.IO) { GitHistoryRunner.isGitInstalled() }
            if (gitInstalled) {
                val repo = withContext(Dispatchers.IO) {
                    GitHistoryRunner.repoDirFor(local) ?: GitHistoryRunner.ensureRepo(local)
                }
                val rel = repo?.let { r -> withContext(Dispatchers.IO) { GitHistoryRunner.relativePath(r, local) } }
                if (repo != null && rel != null) {
                    val commits = withContext(Dispatchers.IO) { GitHistoryRunner.history(repo, rel) }
                    if (commits.isNotEmpty()) {
                        gitRepo = repo
                        gitRelative = rel
                        driveId = null
                        source = HistorySource.GIT
                        entries = commits.map { HistoryEntry(it.hash, it.date, it.author, it.message) }
                        loading = false
                        return@LaunchedEffect
                    }
                    gitHistoryEmpty = true
                }
            }
        }

        // Git commit'i yoksa Drive revizyonlarına düş (önceki davranışın tersine
        // Git'te commit yokken kullanıcı Drive geçmişinden mahrum kalmaz).
        val remoteId = target.driveId
        if (!remoteId.isNullOrBlank()) {
            try {
                DriveAuthManager.attach(context)
                val revisions = DriveRevisionClient.listRevisions(remoteId)
                driveId = remoteId
                gitRepo = null
                gitRelative = null
                source = HistorySource.DRIVE
                entries = revisions.map { HistoryEntry(it.id, it.modifiedTime, it.author, driveMessage(it)) }
                loading = false
                if (revisions.isEmpty()) message = "Google Drive üzerinde bu dosya için revizyon bulunamadı."
                return@LaunchedEffect
            } catch (e: CancellationException) {
                loading = false
                throw e
            } catch (e: Exception) {
                loading = false
                message = if (gitHistoryEmpty) {
                    "Bu dosya için henüz bir Git commit geçmişi bulunamadı."
                } else {
                    e.message ?: "Sürüm geçmişi alınamadı."
                }
                return@LaunchedEffect
            }
        }

        loading = false
        if (gitHistoryEmpty) {
            message = "Bu dosya için henüz bir Git commit geçmişi bulunamadı."
        } else {
            driveRequired = true
            message = "Sürüm geçmişi için dosya Google Drive'da kayıtlı olmalı.\n" +
                "Dosyayı Drive'a yükleyin."
        }
    }

    val openEntry: (HistoryEntry) -> Unit = { entry ->
        selected = entry
        diffLines = emptyList()
        numbered = emptyList()
        sideRows = emptyList()
        detailNote = null
        detailLoading = true
        scope.launch {
            try {
                when (source) {
                    HistorySource.GIT -> {
                        val repo = gitRepo
                        val rel = gitRelative
                        if (repo == null || rel == null) {
                            detailNote = "Git deposu bilgisi bulunamadı."
                        } else {
                            val unified = withContext(Dispatchers.IO) { GitHistoryRunner.diff(repo, rel, entry.id) }
                            if (!unified.isNullOrBlank()) {
                                diffLines = GitLogParser.diffLines(unified)
                            } else {
                                val full = withContext(Dispatchers.IO) { GitHistoryRunner.contentAt(repo, rel, entry.id) }
                                if (!full.isNullOrBlank()) numbered = GitLogParser.numberedLines(full)
                                else detailNote = "Bu sürüm için fark alınamadı."
                            }
                        }
                    }
                    HistorySource.DRIVE -> {
                        val id = driveId
                        if (id.isNullOrBlank()) {
                            detailNote = "Drive dosya kimliği bulunamadı."
                        } else {
                            val revisionText = withContext(Dispatchers.IO) {
                                DriveRevisionClient.revisionContent(id, entry.id)
                            }
                            sideRows = RevisionDiff.sideBySide(revisionText, currentContent)
                            if (sideRows.isEmpty()) detailNote = "İki sürüm arasında karşılaştırılabilir metin yok."
                        }
                    }
                    null -> detailNote = "Kaynak bulunamadı."
                }
            } catch (e: CancellationException) {
                detailLoading = false
                throw e
            } catch (e: Exception) {
                detailNote = e.message ?: "Sürüm içeriği alınamadı."
            }
            detailLoading = false
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (selected == null) {
            Text(
                "Sürüm Geçmişi",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    when (source) {
                        HistorySource.GIT -> "Yerel Git deposu"
                        HistorySource.DRIVE -> "Google Drive revizyonları"
                        null -> "Kaynak belirleniyor"
                    },
                    fontSize = 11.sp,
                    color = accentColor,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = accentColor)
                }
            }
            Spacer(Modifier.height(6.dp))

            if (loading) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("Geçmiş yükleniyor...", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (entries.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            message ?: "Bu dosya için henüz bir sürüm geçmişi bulunamadı.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        if (driveRequired && onUploadToDrive != null) {
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(onClick = onUploadToDrive) {
                                Icon(
                                    Icons.Rounded.CloudUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = accentColor
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Drive'a Yükle", fontSize = 12.sp, color = accentColor)
                            }
                        }
                    }
                }
            } else {
                message?.let {
                    Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                ) {
                    items(entries, key = { it.id }) { entry ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { openEntry(entry) }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .semantics { contentDescription = "Sürüm: ${entry.id}" }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    entry.id.take(12),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = accentColor,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(entry.date, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(entry.author, fontSize = 12.sp)
                            Text(
                                entry.message,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                    }
                }
            }
        } else {
            val entry = selected
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { selected = null; diffLines = emptyList(); numbered = emptyList(); sideRows = emptyList() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Listeye Dön", fontSize = 12.sp)
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color.Black.copy(alpha = 0.25f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(entry?.id ?: "", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = accentColor)
                    Text(entry?.date ?: "", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(entry?.author ?: "", fontSize = 12.sp)
                    Text(entry?.message ?: "", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(6.dp))

            if (detailLoading) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("Fark hesaplanıyor...", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                detailNote?.let {
                    Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                }
                if (source == HistorySource.DRIVE) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            entry?.date ?: "Seçili sürüm",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = accentColor,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "Şu anki dosya",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = accentColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                ) {
                    if (sideRows.isNotEmpty()) {
                        items(sideRows.indices.toList(), key = { it }) { index ->
                            DiffRowView(sideRows[index])
                        }
                    } else if (numbered.isNotEmpty()) {
                        items(numbered) { (lineNo, text) ->
                            Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 1.dp)) {
                                Text(
                                    lineNo.toString().padStart(4),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(text, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                            }
                        }
                    } else if (diffLines.isNotEmpty()) {
                        items(diffLines) { line ->
                            val color = when (line.kind) {
                                DiffLineKind.ADDED -> Color(0xFF3FB950)
                                DiffLineKind.REMOVED -> Color(0xFFF85149)
                                DiffLineKind.HUNK -> Color(0xFFBC8CFF)
                                DiffLineKind.FILE -> Color(0xFFF0883E)
                                DiffLineKind.CONTEXT -> Color.Unspecified
                            }
                            Text(
                                text = line.text,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = color.takeIf { it != Color.Unspecified }
                                    ?: MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun driveMessage(revision: DriveRevision): String {
    val sizeKb = revision.size.toLongOrNull()?.let { it / 1024 }
    return if (sizeKb != null) "Sürüm indirildi (${sizeKb} KB)" else "Sürüm kaydı"
}

@Composable
private fun DiffRowView(row: RevisionDiff.Row) {
    val removedColor = Color(0xFFF85149)
    val addedColor = Color(0xFF3FB950)
    val changedColor = Color(0xFFF0883E)
    val leftColor = when (row.type) {
        RevisionDiff.RowType.REMOVED -> removedColor
        RevisionDiff.RowType.CHANGED -> changedColor
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val rightColor = when (row.type) {
        RevisionDiff.RowType.ADDED -> addedColor
        RevisionDiff.RowType.CHANGED -> changedColor
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val background = when (row.type) {
        RevisionDiff.RowType.REMOVED -> removedColor.copy(alpha = 0.12f)
        RevisionDiff.RowType.ADDED -> addedColor.copy(alpha = 0.12f)
        RevisionDiff.RowType.CHANGED -> changedColor.copy(alpha = 0.10f)
        RevisionDiff.RowType.SAME -> Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = row.left ?: "",
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            color = leftColor,
            modifier = Modifier.weight(1f)
        )
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.height(14.dp))
        Text(
            text = row.right ?: "",
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            color = rightColor,
            modifier = Modifier.weight(1f)
        )
    }
}

/* ------------------------------------------------------------------ */
/* Darwin AI — `latex_editor.py:432/441/447`                           */
/* ------------------------------------------------------------------ */

@Composable
fun DarwinAiDialog(
    kind: DarwinAi.Kind,
    accentColor: Color,
    onInsert: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var configured by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var baseUrlInput by remember { mutableStateOf(DarwinAi.DEFAULT_BASE_URL) }
    var apiKeyInput by remember { mutableStateOf("") }
    var modelInput by remember { mutableStateOf(DarwinAi.DEFAULT_MODEL) }

    var input by remember { mutableStateOf("") }
    var imageLabel by remember { mutableStateOf<String?>(null) }
    var imageBytes by remember { mutableStateOf<ByteArray?>(null) }
    var output by remember { mutableStateOf("") }

    val imageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            error = null
            val read = runCatching {
                val stream = context.contentResolver.openInputStream(uri)
                    ?: throw java.io.IOException("Görsel akışı açılamadı")
                stream.use { input2 ->
                    val buffer = ByteArray(8192)
                    val out = java.io.ByteArrayOutputStream()
                    var total = 0
                    while (true) {
                        val n = input2.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > DarwinAi.MAX_IMAGE_BYTES) {
                            throw DarwinAiException("Görsel çok büyük (en fazla 8 MB).")
                        }
                        out.write(buffer, 0, n)
                    }
                    out.toByteArray()
                }
            }
            read.onSuccess { bytes ->
                imageBytes = bytes
                imageLabel = uri.lastPathSegment?.substringAfterLast('/') ?: "gorsel"
            }.onFailure { e ->
                imageBytes = null
                imageLabel = null
                error = e.message ?: "Görsel okunamadı."
            }
        }
    }

    LaunchedEffect(Unit) {
        val state = withContext(Dispatchers.IO) {
            DarwinAiClient.attach(context)
            DarwinAiClient.isConfigured()
        }
        configured = state
        if (state) {
            baseUrlInput = withContext(Dispatchers.IO) { DarwinAiClient.baseUrl() }
            modelInput = withContext(Dispatchers.IO) { DarwinAiClient.model() }
        }
    }

    val generate: () -> Unit = {
        error = null
        loading = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (kind == DarwinAi.Kind.OCR) {
                        val bytes = imageBytes ?: throw DarwinAiException("Önce bir görsel seçin.")
                        DarwinAiClient.generateFromImage(bytes)
                    } else {
                        DarwinAiClient.generate(kind, input)
                    }
                }
                output = result
            } catch (e: CancellationException) {
                loading = false
                throw e
            } catch (e: DarwinAiException) {
                error = e.userMessage
            } catch (e: Exception) {
                error = e.message ?: "Yapay zekâ isteği başarısız oldu."
            }
            loading = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(kind.title, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 470.dp)
            ) {
                if (!configured) {
                    Text("Yapay zekâ yapılandırılmamış.", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        "Darwin AI özellikleri, OpenAI uyumlu bir uç nokta ve kendi API anahtarınızla çalışır. " +
                            "Anahtar cihazda şifreli (EncryptedSharedPreferences) olarak saklanır; kaynak koda gömülmez. " +
                            "Anahtar girilene kadar bu özellik devre dışıdır.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = baseUrlInput,
                        onValueChange = { baseUrlInput = it },
                        label = { Text("Uç Nokta (https://...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("API Anahtarı") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        label = { Text("Model") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        enabled = apiKeyInput.isNotBlank() && !loading,
                        onClick = {
                            error = null
                            loading = true
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    DarwinAiClient.save(baseUrlInput, apiKeyInput, modelInput)
                                }
                                loading = false
                                if (ok) {
                                    configured = true
                                    apiKeyInput = ""
                                } else {
                                    error = "Anahtar kaydedilemedi. Boşluk içermeyen bir anahtar girin."
                                }
                            }
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) { Text("Kaydet", color = accentColor, fontWeight = FontWeight.Bold) }
                } else {
                    when (kind) {
                        DarwinAi.Kind.OCR -> {
                            OutlinedButton(onClick = { imageLauncher.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.Image, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(imageLabel ?: "Formül İçeren Görsel Seç...", fontSize = 12.sp)
                            }
                            Text(
                                "PNG, JPEG veya WebP; en fazla 8 MB. Görsel yalnızca bu işlem için okunur.",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        else -> {
                            OutlinedTextField(
                                value = input,
                                onValueChange = { input = it },
                                label = {
                                    Text(
                                        if (kind == DarwinAi.Kind.POLISH)
                                            "Yeniden yazılacak cümle veya metin"
                                        else
                                            "İstediğiniz denklem (örn: Schrödinger dalga denklemi)"
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 96.dp),
                                maxLines = 5
                            )
                        }
                    }

                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                    }

                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = onDismiss) { Text("İptal") }
                        TextButton(
                            enabled = !loading && (kind != DarwinAi.Kind.OCR || imageBytes != null),
                            onClick = generate
                        ) {
                            if (loading) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text("Üret", color = accentColor, fontWeight = FontWeight.Bold)
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Text("Sonuç (düzenlenebilir)", fontSize = 11.sp, color = accentColor, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = output,
                        onValueChange = { output = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    )
                }
            }
        },
        confirmButton = {
            if (configured) {
                TextButton(
                    enabled = output.isNotBlank() && !loading,
                    onClick = {
                        onInsert(output)
                        onDismiss()
                    }
                ) { Text("Editöre Ekle", color = accentColor, fontWeight = FontWeight.Bold) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Kapat") } }
    )
}
