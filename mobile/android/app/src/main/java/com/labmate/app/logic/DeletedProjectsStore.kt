package com.labmate.app.logic

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File

/**
 * Silinen projelerin kalıcı kaydı (tombstone). Yerel dosya silindikten sonra
 * senkronizasyonun Drive'daki kopyayı "yeni proje" sanıp geri indirmesini engeller.
 *
 * Dosya: `<projectsDir>/deleted_projects.json` → `{"<pid>": <silinme_ms>, ...}`.
 * Proje adı kalıbına (`LM_Project_*`) uymadığı için senkron taramasına girmez.
 */
class DeletedProjectsStore(private val projectsDir: File) {
    private val dosya get() = File(projectsDir, DOSYA_ADI)

    @Synchronized
    fun all(): Map<String, Long> = try {
        if (!dosya.exists()) emptyMap() else {
            val obj = JsonParser.parseString(dosya.readText()).asJsonObject
            obj.entrySet().associate { it.key to (it.value.asLongOrNull() ?: 0L) }
        }
    } catch (e: Exception) {
        emptyMap()
    }

    fun contains(pid: String): Boolean = pid in all()

    @Synchronized
    fun add(pid: String, zamanMs: Long = System.currentTimeMillis()) {
        val mevcut = all().toMutableMap()
        mevcut[pid] = zamanMs
        yaz(mevcut)
    }

    @Synchronized
    fun remove(pid: String) {
        val mevcut = all().toMutableMap()
        if (mevcut.remove(pid) != null) yaz(mevcut)
    }

    private fun yaz(veri: Map<String, Long>) {
        val obj = JsonObject()
        veri.forEach { (k, v) -> obj.addProperty(k, v) }
        projectsDir.mkdirs()
        val gecici = File(projectsDir, "$DOSYA_ADI.tmp")
        gecici.writeText(obj.toString())
        if (!gecici.renameTo(dosya)) {
            dosya.writeText(obj.toString())
            gecici.delete()
        }
    }

    private fun com.google.gson.JsonElement.asLongOrNull(): Long? = try { asLong } catch (e: Exception) { null }

    companion object {
        const val DOSYA_ADI = "deleted_projects.json"
    }
}
