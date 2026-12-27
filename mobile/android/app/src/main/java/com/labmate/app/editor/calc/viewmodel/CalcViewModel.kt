package com.labmate.app.editor.calc.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.labmate.app.editor.calc.model.*

import com.labmate.app.editor.calc.logic.*

class CalcViewModel(application: Application) : AndroidViewModel(application), SpreadsheetDataProvider {

    private val _document = MutableLiveData<CalcDocument>().apply { value = CalcDocument() }
    val document: LiveData<CalcDocument> = _document

    private val _selection = MutableLiveData<CellRange>().apply { value = CellRange(0, 0, 0, 0) }
    val selection: LiveData<CellRange> = _selection

    private val _formulaBarText = MutableLiveData<String>()
    val formulaBarText: LiveData<String> = _formulaBarText

    private val evaluator = FormulaEvaluator(this)

    // SpreadsheetDataProvider implementation
    override fun getCellValue(col: Int, row: Int): CalcValue {
        val address = getCellAddress(col, row)
        val sheet = _document.value?.sheets?.get(_document.value?.activeSheetIndex ?: 0) ?: return CalcValue.Empty
        val cell = sheet.cells[address] ?: return CalcValue.Empty
        
        // If it's a formula, we might need its evaluated value.
        // For now, let's just return the raw value if it's not a formula.
        // Real implementation would have a cache of evaluated values.
        if (cell.formula == null) {
            val num = cell.rawValue.toDoubleOrNull()
            return if (num != null) CalcValue.Number(num) else CalcValue.Str(cell.rawValue)
        } else {
            // Need to avoid infinite recursion here. 
            // In a real app, we evaluate in topological order and store results.
            return try {
                val tokens = FormulaTokenizer(cell.formula!!).tokenize()
                val ast = FormulaParser(tokens).parse()
                if (ast != null) evaluator.evaluate(ast) else CalcValue.Empty
            } catch (e: Exception) {
                CalcValue.Error(ErrorType.VALUE)
            }
        }
    }

    override fun getRangeValues(startCol: Int, startRow: Int, endCol: Int, endRow: Int): List<List<CalcValue>> {
        val result = mutableListOf<List<CalcValue>>()
        for (r in startRow..endRow) {
            val rowList = mutableListOf<CalcValue>()
            for (c in startCol..endCol) {
                rowList.add(getCellValue(c, r))
            }
            result.add(rowList)
        }
        return result
    }

    fun selectCell(col: Int, row: Int) {
        _selection.value = CellRange(col, row, col, row)
        updateFormulaBarFromSelection()
    }

    fun selectRange(startCol: Int, startRow: Int, endCol: Int, endRow: Int) {
        _selection.value = CellRange(startCol, startRow, endCol, endRow)
        updateFormulaBarFromSelection()
    }

    private fun updateFormulaBarFromSelection() {
        val doc = _document.value ?: return
        val sheet = doc.sheets[doc.activeSheetIndex]
        val sel = _selection.value ?: return
        val cellAddress = getCellAddress(sel.startCol, sel.startRow)
        val cell = sheet.cells[cellAddress]
        _formulaBarText.value = cell?.formula ?: cell?.rawValue ?: ""
    }

    fun setCellValue(value: String) {
        val doc = _document.value ?: return
        val sheet = doc.sheets[doc.activeSheetIndex]
        val sel = _selection.value ?: return
        
        for (col in sel.startCol..sel.endCol) {
            for (row in sel.startRow..sel.endRow) {
                val address = getCellAddress(col, row)
                val cell = sheet.cells[address] ?: CalcCell().also { sheet.cells[address] = it }
                
                if (value.startsWith("=")) {
                    cell.formula = value
                } else {
                    cell.formula = null
                    cell.rawValue = value
                }
            }
        }
        recalculateAll()
    }

    private fun recalculateAll() {
        val doc = _document.value ?: return
        val sheet = doc.sheets[doc.activeSheetIndex]
        
        val dependencyGraph = mutableMapOf<String, List<String>>()
        val cellsWithFormulas = mutableListOf<String>()

        sheet.cells.forEach { (address, cell) ->
            if (cell.formula != null) {
                cellsWithFormulas.add(address)
                try {
                    val tokens = FormulaTokenizer(cell.formula!!).tokenize()
                    val ast = FormulaParser(tokens).parse()
                    if (ast != null) {
                        val deps = ast.getDependencies().map { getCellAddress(it.first, it.second) }
                        dependencyGraph[address] = deps
                    }
                } catch (e: Exception) {}
            }
        }

        // Topological Sort
        val sorted = mutableListOf<String>()
        val visited = mutableSetOf<String>()
        val tempVisited = mutableSetOf<String>()
        var circular = false

        fun visit(n: String) {
            if (tempVisited.contains(n)) { circular = true; return }
            if (visited.contains(n)) return
            tempVisited.add(n)
            dependencyGraph[n]?.forEach { visit(it) }
            tempVisited.remove(n)
            visited.add(n)
            sorted.add(n)
        }

        cellsWithFormulas.forEach { if (!visited.contains(it)) visit(it) }

        if (circular) {
            // Circular reference detected
        }

        // Evaluate in order
        sorted.forEach { address ->
            val cell = sheet.cells[address] ?: return@forEach
            try {
                val tokens = FormulaTokenizer(cell.formula!!).tokenize()
                val ast = FormulaParser(tokens).parse()
                if (ast != null) {
                    val result = evaluator.evaluate(ast)
                    cell.formattedValue = result.asString()
                }
            } catch (e: Exception) {
                cell.formattedValue = "#VALUE!"
            }
        }

        // Non-formula cells
        sheet.cells.filter { it.value.formula == null }.forEach { (_, cell) ->
            cell.formattedValue = cell.rawValue
        }

        _document.value = doc
    }

    private fun getCellAddress(col: Int, row: Int): String {
        var c = col
        var colName = ""
        while (c >= 0) {
            colName = ('A'.code + (c % 26)).toChar() + colName
            c = (c / 26) - 1
        }
        return "$colName${row + 1}"
    }

    fun setActiveSheet(index: Int) {
        val doc = _document.value ?: return
        if (index in doc.sheets.indices) {
            doc.activeSheetIndex = index
            _document.value = doc
            updateFormulaBarFromSelection()
        }
    }

    fun toggleBold() {
        val doc = _document.value ?: return
        val sheet = doc.sheets[doc.activeSheetIndex]
        val sel = _selection.value ?: return
        for (col in sel.startCol..sel.endCol) {
            for (row in sel.startRow..sel.endRow) {
                val address = getCellAddress(col, row)
                val cell = sheet.cells[address] ?: CalcCell().also { sheet.cells[address] = it }
                cell.style.isBold = !cell.style.isBold
            }
        }
        _document.value = doc
    }

    fun toggleItalic() {
        val doc = _document.value ?: return
        val sheet = doc.sheets[doc.activeSheetIndex]
        val sel = _selection.value ?: return
        for (col in sel.startCol..sel.endCol) {
            for (row in sel.startRow..sel.endRow) {
                val address = getCellAddress(col, row)
                val cell = sheet.cells[address] ?: CalcCell().also { sheet.cells[address] = it }
                cell.style.isItalic = !cell.style.isItalic
            }
        }
        _document.value = doc
    }

    fun setBackgroundColor(color: Int) {
        val doc = _document.value ?: return
        val sheet = doc.sheets[doc.activeSheetIndex]
        val sel = _selection.value ?: return
        for (col in sel.startCol..sel.endCol) {
            for (row in sel.startRow..sel.endRow) {
                val address = getCellAddress(col, row)
                val cell = sheet.cells[address] ?: CalcCell().also { sheet.cells[address] = it }
                cell.style.backgroundColor = color
            }
        }
        _document.value = doc
    }

    fun updateCellStyle(style: CellStyle) {
        val doc = _document.value ?: return
        val sheet = doc.sheets[doc.activeSheetIndex]
        val sel = _selection.value ?: return
        for (col in sel.startCol..sel.endCol) {
            for (row in sel.startRow..sel.endRow) {
                val address = getCellAddress(col, row)
                val cell = sheet.cells[address] ?: CalcCell().also { sheet.cells[address] = it }
                cell.style = style.copy()
            }
        }
        _document.value = doc
    }

    fun addSheet() {
        val doc = _document.value ?: return
        val newSheet = CalcSheet(name = "Sayfa${doc.sheets.size + 1}")
        doc.sheets.add(newSheet)
        doc.activeSheetIndex = doc.sheets.size - 1
        _document.value = doc
    }
}
