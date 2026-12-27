package com.labmate.app.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.CellData
import com.labmate.app.logic.FormulaEngine
import android.media.AudioManager
import android.media.ToneGenerator
import com.labmate.app.logic.CommandParser

interface VoiceCommandReceiver {
    fun onCellCountReceived(alive: Int, dead: Int)
}

class SpreadsheetEditorState : VoiceCommandReceiver {
    var selectedCell = mutableStateOf<Pair<Int, Int>?>(null)
    var data = mutableStateOf<List<List<CellData>>>(emptyList())

    private val toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100)

    override fun onCellCountReceived(alive: Int, dead: Int) {
        handleVoiceCommand(alive, dead)
    }

    fun updateCell(row: Int, col: Int, updater: (CellData) -> CellData) {
        val newData = data.value.mapIndexed { r, rowData ->
            if (r == row) {
                rowData.mapIndexed { c, cell ->
                    if (c == col) {
                        val updated = updater(cell)
                        val formula = updated.formula
                        if (formula != null) {
                            updated.copy(value = FormulaEngine.evaluate(formula, data.value))
                        } else updated
                    } else cell
                }
            } else rowData
        }
        data.value = newData
    }

    fun handleVoiceCommand(alive: Int, dead: Int) {
        val (currentRow, currentCol) = selectedCell.value ?: (0 to 0)
        val targetRow = currentRow + 1
        
        // Add row if needed
        if (targetRow >= data.value.size) {
            addRow()
        }

        updateCell(targetRow, currentCol) { it.copy(value = "$alive") }
        
        // Optionally write dead count to the next column
        if (currentCol + 1 < (data.value.firstOrNull()?.size ?: 0)) {
            updateCell(targetRow, currentCol + 1) { it.copy(value = "$dead") }
        }

        selectedCell.value = targetRow to currentCol
        playBeep()
    }

    private fun playBeep() {
        toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
    }

    fun addRow() {
        val current = data.value.toMutableList()
        val colCount = current.firstOrNull()?.size ?: 10
        current.add(List(colCount) { CellData(value = "") })
        data.value = current
    }

    fun addColumn() {
        val current = data.value.map { it.toMutableList() }
        current.forEach { it.add(CellData(value = "")) }
        data.value = current
    }

    fun deleteRow() {
        selectedCell.value?.let { (r, _) ->
            val current = data.value.toMutableList()
            if (current.size > 1) {
                current.removeAt(r)
                data.value = current
                selectedCell.value = null
            }
        }
    }

    fun deleteColumn() {
        selectedCell.value?.let { (_, c) ->
            val current = data.value.map { it.toMutableList() }
            if (current.firstOrNull()?.size ?: 0 > 1) {
                current.forEach { it.removeAt(c) }
                data.value = current
                selectedCell.value = null
            }
        }
    }
}

@Composable
fun rememberSpreadsheetEditorState(): SpreadsheetEditorState {
    return remember { SpreadsheetEditorState() }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SpreadsheetEditor(
    state: SpreadsheetEditorState,
    accentColor: Color,
    surfaceColor: Color,
    textColor: Color,
    borderColor: Color,
    zoomLevel: Float = 100f
) {
    var formulaText by remember { mutableStateOf("") }
    val data by state.data
    val selectedCell by state.selectedCell
    var showFunctionWizard by remember { mutableStateOf(false) }
    
    val baseWidth = 120.dp
    val baseHeight = 48.dp
    val cellWidth = baseWidth * (zoomLevel / 100f)
    val cellHeight = baseHeight * (zoomLevel / 100f)
    val fontSize = 13.sp * (zoomLevel / 100f)
    
    LaunchedEffect(selectedCell) {
        selectedCell?.let { (r, c) ->
            val cell = data.getOrNull(r)?.getOrNull(c)
            formulaText = cell?.formula ?: cell?.value ?: ""
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            color = surfaceColor,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, borderColor)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { showFunctionWizard = true }, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Rounded.Functions, null, tint = accentColor, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = formulaText,
                    onValueChange = { newVal ->
                        formulaText = newVal
                        selectedCell?.let { (r, c) -> 
                            state.updateCell(r, c) { 
                                if (newVal.startsWith("=")) it.copy(formula = newVal) else it.copy(value = newVal, formula = null)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = LocalTextStyle.current.copy(color = textColor, fontSize = 14.sp),
                    cursorBrush = SolidColor(accentColor)
                )
            }
        }

        if (selectedCell != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val (r, c) = selectedCell!!
                val cell = data.getOrNull(r)?.getOrNull(c)
                IconButton(onClick = { state.updateCell(r, c) { it.copy(isBold = !it.isBold) } }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.FormatBold, null, tint = if (cell?.isBold == true) accentColor else textColor, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { state.updateCell(r, c) { it.copy(isItalic = !it.isItalic) } }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.FormatItalic, null, tint = if (cell?.isItalic == true) accentColor else textColor, modifier = Modifier.size(18.dp))
                }
                VerticalDivider(borderColor)
                IconButton(onClick = { state.addRow() }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Add, null, tint = accentColor, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { state.addColumn() }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.PlaylistAdd, null, tint = accentColor, modifier = Modifier.size(18.dp))
                }
            }
        }

        Box(modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            val maxCols = data.maxOfOrNull { it.size } ?: 0
            Column {
                Row {
                    Spacer(Modifier.width(40.dp))
                    for (i in 0 until maxCols) {
                        Box(modifier = Modifier.width(cellWidth).background(borderColor.copy(alpha = 0.2f)).border(0.5.dp, borderColor).padding(4.dp), contentAlignment = Alignment.Center) {
                            Text(text = ('A'.code + i).toChar().toString(), fontWeight = FontWeight.Bold, fontSize = (12.sp * (zoomLevel / 100f)), color = accentColor)
                        }
                    }
                }
                LazyColumn {
                    itemsIndexed(data) { rowIndex, row ->
                        Row {
                            Box(modifier = Modifier.width(40.dp * (zoomLevel / 100f)).height(cellHeight).background(borderColor.copy(alpha = 0.2f)).border(0.5.dp, borderColor), contentAlignment = Alignment.Center) {
                                Text(text = (rowIndex + 1).toString(), fontWeight = FontWeight.Bold, fontSize = (12.sp * (zoomLevel / 100f)), color = accentColor)
                            }
                            row.forEachIndexed { colIndex, cell ->
                                val isSelected = selectedCell?.first == rowIndex && selectedCell?.second == colIndex
                                val bg = cell.backgroundColor?.let { try { Color(android.graphics.Color.parseColor(it)) } catch(_:Exception) { Color.Transparent } } ?: Color.Transparent
                                val tc = cell.textColor?.let { try { Color(android.graphics.Color.parseColor(it)) } catch(_:Exception) { textColor } } ?: textColor
                                Box(modifier = Modifier.width(cellWidth).height(cellHeight).background(if (isSelected) accentColor.copy(alpha = 0.15f) else bg).border(if (isSelected) 2.dp else 0.5.dp, if (isSelected) accentColor else borderColor.copy(alpha = 0.3f)).combinedClickable(onClick = { state.selectedCell.value = rowIndex to colIndex }, onLongClick = { }).padding(8.dp), contentAlignment = Alignment.CenterStart) {
                                    Text(text = cell.value, fontSize = fontSize, color = tc, fontWeight = if (cell.isBold) FontWeight.Bold else FontWeight.Normal, fontStyle = if (cell.isItalic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFunctionWizard) {
        FunctionWizardDialog(onDismiss = { showFunctionWizard = false }, onSelect = { name -> formulaText = "=$name("; showFunctionWizard = false })
    }
}

@Composable
private fun VerticalDivider(color: Color) {
    Box(modifier = Modifier.height(24.dp).width(1.dp).background(color.copy(alpha = 0.3f)))
}

@Composable
fun FunctionWizardDialog(onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Fonksiyon Sihirbazı") },
        text = {
            val functions = listOf(
                "SUM" to "Toplamı hesaplar. Örn: =SUM(A1:B5)",
                "AVERAGE" to "Ortalamayı hesaplar. Örn: =AVERAGE(A1:A10)",
                "MIN" to "En küçük değeri bulur.",
                "MAX" to "En büyük değeri bulur."
            )
            LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                items(functions.size) { index ->
                    val (name, desc) = functions[index]
                    ListItem(headlineContent = { Text(name, fontWeight = FontWeight.Bold) }, supportingContent = { Text(desc, fontSize = 12.sp) }, modifier = Modifier.clickable { onSelect(name) })
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Kapat") } }
    )
}
