package com.labmate.app.editor.writer.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.labmate.app.editor.writer.logic.UndoRedoManager
import com.labmate.app.editor.writer.model.*

class WriterViewModel(application: Application) : AndroidViewModel(application) {

    private val _document = MutableLiveData<WriterDocument>().apply { value = WriterDocument() }
    val document: LiveData<WriterDocument> = _document

    private val undoRedoManager = UndoRedoManager()

    fun insertText(text: String) {
        val current = _document.value ?: return
        undoRedoManager.saveState(current)
        
        // Find last paragraph in content
        val lastParaBlock = current.content.lastOrNull { it is DocBlock.Para } as? DocBlock.Para
        val lastPara = lastParaBlock?.paragraph ?: Paragraph().also { 
            current.content.add(DocBlock.Para(it)) 
        }
        
        if (lastPara.runs.isEmpty()) lastPara.runs.add(TextRun())
        lastPara.runs.last().text += text
        _document.value = current
    }

    fun toggleBold() {
        val current = _document.value ?: return
        undoRedoManager.saveState(current)
        
        val lastParaBlock = current.content.lastOrNull { it is DocBlock.Para } as? DocBlock.Para
        val lastRun = lastParaBlock?.paragraph?.runs?.lastOrNull() ?: return
        lastRun.isBold = !lastRun.isBold
        _document.value = current
    }

    fun undo() {
        val current = _document.value ?: return
        val previous = undoRedoManager.undo(current)
        if (previous != null) {
            _document.value = previous
        }
    }

    fun redo() {
        val current = _document.value ?: return
        val next = undoRedoManager.redo(current)
        if (next != null) {
            _document.value = next
        }
    }

    fun insertTable(cols: Int, rows: Int, hasHeader: Boolean) {
        val current = _document.value ?: return
        undoRedoManager.saveState(current)

        val table = Table(hasHeaderRow = hasHeader)
        for (r in 0 until rows) {
            val row = TableRow(isHeader = hasHeader && r == 0)
            for (c in 0 until cols) {
                row.cells.add(TableCell())
            }
            table.rows.add(row)
        }
        
        current.content.add(DocBlock.Tab(table))
        _document.value = current
    }

    // Find & Replace
    private val _searchResults = MutableLiveData<List<SearchResult>>()
    val searchResults: LiveData<List<SearchResult>> = _searchResults

    data class SearchResult(val paraIndex: Int, val charOffset: Int, val length: Int)

    fun findText(query: String, caseSensitive: Boolean, useRegex: Boolean) {
        val doc = _document.value ?: return
        val results = mutableListOf<SearchResult>()
        
        doc.content.forEachIndexed { index, block ->
            if (block is DocBlock.Para) {
                val fullText = block.paragraph.runs.joinToString("") { it.text }
                val regex = if (useRegex) {
                    try {
                        Regex(query, if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE))
                    } catch (e: Exception) { null }
                } else {
                    Regex(Regex.escape(query), if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE))
                }
                
                regex?.findAll(fullText)?.forEach { match ->
                    results.add(SearchResult(index, match.range.first, match.value.length))
                }
            }
        }
        _searchResults.value = results
    }

    fun replaceAll(query: String, replacement: String, caseSensitive: Boolean, useRegex: Boolean) {
        val doc = _document.value ?: return
        undoRedoManager.saveState(doc)
        
        doc.content.forEach { block ->
            if (block is DocBlock.Para) {
                block.paragraph.runs.forEach { run ->
                    val regex = if (useRegex) {
                        Regex(query, if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE))
                    } else {
                        Regex(Regex.escape(query), if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE))
                    }
                    run.text = run.text.replace(regex, replacement)
                }
            }
        }
        _document.value = doc
    }

    fun insertImage(uri: String?) {
        val current = _document.value ?: return
        undoRedoManager.saveState(current)
        val img = VisualObject.Image(uri = uri, x = 50f, y = 50f)
        current.floatingObjects.add(img)
        _document.value = current
    }

    fun insertShape(type: ShapeType) {
        val current = _document.value ?: return
        undoRedoManager.saveState(current)
        val shape = VisualObject.Shape(type = type, x = 60f, y = 60f)
        current.floatingObjects.add(shape)
        _document.value = current
    }

    fun insertChart(type: ChartType) {
        val current = _document.value ?: return
        undoRedoManager.saveState(current)
        val chart = VisualObject.Chart(type = type, x = 70f, y = 70f)
        current.floatingObjects.add(chart)
        _document.value = current
    }
}
