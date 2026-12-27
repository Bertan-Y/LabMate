package com.labmate.app.logic

import com.github.difflib.DiffUtils
import com.github.difflib.patch.AbstractDelta
import com.github.difflib.patch.DeltaType
import com.labmate.app.data.ActivityLog
import com.labmate.app.data.ProjectFile
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class DiffManager {

    data class DiffResult(
        val original: List<String>,
        val revised: List<String>,
        val deltas: List<AbstractDelta<String>>,
        val summary: String
    )

    fun calculateDiff(oldContent: String, newContent: String): DiffResult {
        val oldLines = oldContent.lines()
        val newLines = newContent.lines()
        val patch = DiffUtils.diff(oldLines, newLines)
        val deltas = patch.deltas

        val inserted = deltas.count { it.type == DeltaType.INSERT }
        val deleted = deltas.count { it.type == DeltaType.DELETE }
        val changed = deltas.count { it.type == DeltaType.CHANGE }

        val summary = buildString {
            if (inserted > 0) append("$inserted satır eklendi. ")
            if (deleted > 0) append("$deleted satır silindi. ")
            if (changed > 0) append("$changed satır değiştirildi.")
        }.trim()

        return DiffResult(oldLines, newLines, deltas, if (summary.isEmpty()) "Değişiklik yok" else summary)
    }

    fun logActivity(projectFile: ProjectFile, action: String, details: String) {
        val log = ActivityLog(
            action = action,
            details = details
        )
        projectFile.activities.add(0, log) // Add to top
    }
}
