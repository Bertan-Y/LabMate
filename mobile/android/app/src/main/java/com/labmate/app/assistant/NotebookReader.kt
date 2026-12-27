package com.labmate.app.assistant

import com.labmate.app.data.LabDefteriTarih
import com.labmate.app.data.LabMateRepository
import com.labmate.app.data.NotebookEntry

class NotebookReader(private val repository: LabMateRepository) {

    suspend fun readLastNote(projectId: String): String {
        val project = repository.getProjectById(projectId)
            ?: return "Proje bulunamadı."
            
        val note = project.labNotebook
            .maxByOrNull { LabDefteriTarih.epochMillis(it.timestamp) ?: Long.MIN_VALUE }
            ?: return "Bu projede henüz not bulunmuyor."
            
        return buildNoteText(note)
    }

    suspend fun searchNotes(
        projectId: String, keyword: String
    ): String {
        val project = repository.getProjectById(projectId)
            ?: return "Proje bulunamadı."
            
        val matches = project.labNotebook.filter {
            it.note.contains(keyword, ignoreCase = true)
        }
        
        return when {
            matches.isEmpty() ->
                "'$keyword' içeren not bulunamadı."
            matches.size == 1 ->
                "Bir eşleşme bulundu: ${buildNoteText(matches.first())}"
            else -> {
                val summary = matches.takeLast(3).joinToString(". Sonraki: ") {
                    buildNoteText(it)
                }
                "${matches.size} not bulundu. Son üçü: $summary"
            }
        }
    }

    suspend fun listRecentNotes(projectId: String, count: Int = 3): String {
        val project = repository.getProjectById(projectId)
            ?: return "Proje bulunamadı."
            
        val recent = project.labNotebook
            .sortedByDescending { LabDefteriTarih.epochMillis(it.timestamp) ?: Long.MIN_VALUE }
            .take(count)
            
        if (recent.isEmpty()) return "Kayıtlı not bulunmuyor."
        
        return "Son $count not: " + recent.mapIndexed { i, note ->
            "${i+1}. ${buildNoteText(note)}"
        }.joinToString(". ")
    }

    private fun buildNoteText(entry: NotebookEntry): String {
        return buildString {
            append("${entry.timestamp} tarihli not: ")
            append(entry.note)
            if (entry.yapanlar.isNotEmpty()) {
                append(". Araştırmacılar: ${entry.yapanlar.joinToString(", ")}")
            }
        }
    }
}
