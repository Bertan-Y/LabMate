package com.labmate.app.logic

import com.github.difflib.DiffUtils
import com.github.difflib.patch.DeltaType

/**
 * İki metin sürümünü yan yana (iki sütun) satır tablosuna çevirir.
 *
 * Google Drive revizyon geçmişinin `git diff` karşılığı olarak kullanılır;
 * `io.github.java-diff-utils` zaten proje bağımlılığıdır ([com.labmate.app.logic.DiffManager]).
 */
object RevisionDiff {

    const val MAX_LINES = 10_000
    const val MAX_ROWS = 20_000

    enum class RowType { SAME, REMOVED, ADDED, CHANGED }

    data class Row(
        val left: String?,
        val right: String?,
        val type: RowType
    )

    fun sideBySide(oldText: String, newText: String): List<Row> {
        if (oldText == newText) {
            return oldText.lines().take(MAX_LINES).map { Row(it, it, RowType.SAME) }
        }
        val oldLines = oldText.lines().let { if (it.size > MAX_LINES) it.take(MAX_LINES) else it }
        val newLines = newText.lines().let { if (it.size > MAX_LINES) it.take(MAX_LINES) else it }

        val deltas = try {
            DiffUtils.diff(oldLines, newLines).deltas.sortedBy { it.source.position }
        } catch (e: Exception) {
            return emptyList()
        }

        val rows = ArrayList<Row>(minOf(oldLines.size + newLines.size, MAX_ROWS))
        var oi = 0
        var ni = 0

        for (delta in deltas) {
            val srcPos = delta.source.position
            while (oi < srcPos && oi < oldLines.size && rows.size < MAX_ROWS) {
                rows.add(Row(oldLines[oi], newLines.getOrNull(ni), RowType.SAME))
                oi++
                ni++
            }
            when (delta.type) {
                DeltaType.INSERT -> {
                    for (line in delta.target.lines) {
                        if (rows.size >= MAX_ROWS) break
                        rows.add(Row(null, line, RowType.ADDED))
                        ni++
                    }
                }
                DeltaType.DELETE -> {
                    for (line in delta.source.lines) {
                        if (rows.size >= MAX_ROWS) break
                        rows.add(Row(line, null, RowType.REMOVED))
                        oi++
                    }
                }
                DeltaType.CHANGE -> {
                    val sourceLines = delta.source.lines
                    val targetLines = delta.target.lines
                    val count = maxOf(sourceLines.size, targetLines.size)
                    for (i in 0 until count) {
                        if (rows.size >= MAX_ROWS) break
                        rows.add(Row(sourceLines.getOrNull(i), targetLines.getOrNull(i), RowType.CHANGED))
                    }
                    oi += sourceLines.size
                    ni += targetLines.size
                }
                else -> Unit
            }
        }

        while (oi < oldLines.size && rows.size < MAX_ROWS) {
            rows.add(Row(oldLines[oi], newLines.getOrNull(ni), RowType.SAME))
            oi++
            ni++
        }
        return rows
    }
}
