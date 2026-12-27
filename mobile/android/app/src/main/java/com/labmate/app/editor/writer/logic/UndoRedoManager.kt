package com.labmate.app.editor.writer.logic

import com.labmate.app.editor.writer.model.WriterDocument
import com.labmate.app.editor.writer.model.DocBlock
import com.labmate.app.editor.writer.model.VisualObject
import java.util.Stack

class UndoRedoManager {
    private val undoStack = Stack<WriterDocument>()
    private val redoStack = Stack<WriterDocument>()
    private val maxStackSize = 200

    fun saveState(document: WriterDocument) {
        // Simple deep copy for prototype - in production use more efficient diffs
        if (undoStack.size >= maxStackSize) {
            undoStack.removeAt(0)
        }
        undoStack.push(deepCopy(document))
        redoStack.clear()
    }

    fun undo(currentDocument: WriterDocument): WriterDocument? {
        if (undoStack.isEmpty()) return null
        redoStack.push(deepCopy(currentDocument))
        return undoStack.pop()
    }

    fun redo(currentDocument: WriterDocument): WriterDocument? {
        if (redoStack.isEmpty()) return null
        undoStack.push(deepCopy(currentDocument))
        return redoStack.pop()
    }

    private fun deepCopy(document: WriterDocument): WriterDocument {
        // Manual deep copy of the document structure
        return document.copy(
            content = document.content.map { block ->
                when (block) {
                    is DocBlock.Para -> DocBlock.Para(
                        block.paragraph.copy(
                            runs = block.paragraph.runs.map { it.copy() }.toMutableList()
                        )
                    )
                    is DocBlock.Tab -> DocBlock.Tab(
                        block.table.copy(
                            rows = block.table.rows.map { row ->
                                row.copy(
                                    cells = row.cells.map { cell ->
                                        cell.copy(
                                            paragraphs = cell.paragraphs.map { p ->
                                                p.copy(
                                                    runs = p.runs.map { it.copy() }.toMutableList()
                                                )
                                            }.toMutableList()
                                        )
                                    }.toMutableList()
                                )
                            }.toMutableList()
                        )
                    )
                }
            }.toMutableList(),
            floatingObjects = document.floatingObjects.map { obj ->
                when (obj) {
                    is VisualObject.Image -> obj.copy()
                    is VisualObject.Shape -> obj.copy()
                    is VisualObject.Chart -> obj.copy()
                }
            }.toMutableList()
        )
    }

    fun canUndo() = undoStack.isNotEmpty()
    fun canRedo() = redoStack.isNotEmpty()
}
