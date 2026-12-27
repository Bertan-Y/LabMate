package com.labmate.app.logic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Zotero'dan seçilen atıfların proje `references.bib` dosyasına eklenmesi.
 *
 * Masaüstü `zotero_connector.py:sync_bib_file` karşılığı. Dosya yolu
 * [PathUtil.isUsableLocalPath] ile doğrulanır; yalnızca proje içindeki gerçek
 * yerel dosyalara yazılır (dizin geçişi yok).
 */
object ZoteroBibSync {

    suspend fun sync(path: String?, chosen: List<ZoteroItem>): Boolean {
        if (path.isNullOrBlank() || chosen.isEmpty()) return false
        if (!PathUtil.isUsableLocalPath(path)) return false

        return withContext(Dispatchers.IO) {
            try {
                val file = File(path)
                val existing = if (file.exists()) file.readText(Charsets.UTF_8) else ""
                val existingKeys = ZoteroCite.existingBibKeys(existing)
                val missing = chosen.filter { !existingKeys.contains(it.citekey) }
                if (missing.isEmpty()) return@withContext false

                val exported = try {
                    ZoteroClient.fetchBibtex(missing.map { it.key })
                } catch (e: Exception) {
                    null
                }

                val updated = ZoteroCite.buildBibUpdate(existing, missing, exported)
                if (updated == existing) return@withContext false
                file.writeText(updated, Charsets.UTF_8)
                true
            } catch (e: Exception) {
                false
            }
        }
    }
}
