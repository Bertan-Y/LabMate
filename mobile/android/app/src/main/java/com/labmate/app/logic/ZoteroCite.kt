package com.labmate.app.logic

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Year

data class ZoteroItem(
    val citekey: String,
    val title: String,
    val author: String,
    val year: String,
    val key: String = ""
)

data class ZoteroCollection(
    val key: String,
    val name: String
)

/**
 * Zotero tarafında HTTP'den bağımsız, saf iş mantığı.
 *
 * Masaüstü `zotero_connector.py` içindeki biçimlendirme kurallarının
 * (citekey üretimi, yazar kısaltması, .bib senkronizasyonu) birebir karşılığı;
 * ağ çağrıları [com.labmate.app.logic.ZoteroClient] içindedir.
 */
object ZoteroCite {

    const val MAX_QUERY_CHARS = 200
    const val MAX_ITEMS = 25
    const val MAX_COLLECTIONS = 100

    /** Göz ardı edilen Zotero kayıt tipleri (ek/lamina/not arama sonuçlarını bozar). */
    private val IGNORED_TYPES = setOf("attachment", "note", "annotation")

    private val SAFE_CITEKEY = Regex("^[A-Za-z0-9_.:\\-]{1,80}$")
    private val SAFE_ITEM_KEY = Regex("^[A-Za-z0-9]{1,40}$")
    private val FOUR_DIGITS = Regex("\\d{4}")

    fun normalizeQuery(raw: String): String =
        raw.replace('\r', ' ').replace('\n', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_QUERY_CHARS)

    fun isSafeCitekey(key: String): Boolean = SAFE_CITEKEY.matches(key)

    fun isSafeItemKey(key: String): Boolean = SAFE_ITEM_KEY.matches(key)

    /** `\cite{a, b}` — masaüstü `ZoteroCitationDialog.get_citation_latex` + `editor.html:selectCitation`. */
    fun citeCommand(keys: List<String>): String {
        val cleaned = keys.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && isSafeCitekey(it) }
            .distinct()
            .toList()
        if (cleaned.isEmpty()) return ""
        return "\\cite{${cleaned.joinToString(", ")}} "
    }

    /**
     * Yazar listesini gösterim metnine çevirir — masaüstü mantığı:
     * en fazla 2 soyadı, 2'den fazlaysa sonuna " vd.".
     */
    fun formatAuthors(lastNames: List<String>): String {
        val names = lastNames.map { it.trim() }.filter { it.isNotEmpty() }
        if (names.isEmpty()) return "Bilinmeyen Yazar"
        val head = names.take(2).joinToString(", ")
        return if (names.size > 2) "$head vd." else head
    }

    /** Tarih alanından ilk 4 haneli yılı çıkarır (`YYYY-MM-DD`, `May 2024`, `2024`). */
    fun extractYear(date: String?): String = date?.let { FOUR_DIGITS.find(it)?.value } ?: ""

    /**
     * Masaüstü `zotero_connector.py:_search_sqlite_fallback` ile aynı kural:
     * `re.sub(r'[^a-zA-Z0-9]', '', lastName.lower()) + yıl`.
     */
    fun citekeyFor(lastName: String?, date: String?, itemKey: String, taken: MutableSet<String>): String {
        val surname = asciiSlug(lastName ?: "")
        val year = extractYear(date)
        var base = when {
            surname.isNotEmpty() && year.isNotEmpty() -> surname + year
            surname.isNotEmpty() -> surname + "nd"
            else -> "zotero" + asciiSlug(itemKey)
        }
        if (base.isEmpty()) base = "zotero" + asciiSlug(itemKey).ifEmpty { "kayit" }
        if (taken.add(base)) return base

        val suffix = asciiSlug(itemKey).take(4).ifEmpty { "x" }
        var candidate = base + suffix
        var counter = 2
        while (!taken.add(candidate)) {
            candidate = "$base$suffix$counter"
            counter++
        }
        return candidate
    }

    /** Zotero Web API `format=json` öğe dizisini ayrıştırır. */
    fun parseItems(json: String): List<ZoteroItem> {
        val root = try {
            JsonParser.parseString(json)
        } catch (e: Exception) {
            return emptyList()
        }
        if (!root.isJsonArray) return emptyList()
        val taken = mutableSetOf<String>()
        return root.asJsonArray.mapNotNull { element ->
            if (!element.isJsonObject) return@mapNotNull null
            val wrapper = element.asJsonObject
            val data = wrapper.objectOrNull("data") ?: return@mapNotNull null
            val itemType = data.stringOrNull("itemType") ?: ""
            if (itemType in IGNORED_TYPES) return@mapNotNull null

            val itemKey = wrapper.stringOrNull("key") ?: ""
            val title = data.stringOrNull("title")?.trim().orEmpty().ifEmpty { "Başlıksız" }
            val date = data.stringOrNull("date")
            val creators = data.arrayOrNull("creators") ?: JsonArray()
            val lastNames = creators.mapNotNull { c ->
                val co = c as? JsonObject ?: return@mapNotNull null
                co.stringOrNull("lastName") ?: co.stringOrNull("name")
            }
            ZoteroItem(
                citekey = citekeyFor(lastNames.firstOrNull(), date, itemKey, taken),
                title = title,
                author = formatAuthors(lastNames),
                year = extractYear(date).ifEmpty { "Tarihsiz" },
                key = itemKey
            )
        }.take(MAX_ITEMS)
    }

    /** Zotero Web API derleme (collection) listesini alfabetik sırayla döndürür. */
    fun parseCollections(json: String): List<ZoteroCollection> {
        val root = try {
            JsonParser.parseString(json)
        } catch (e: Exception) {
            return emptyList()
        }
        if (!root.isJsonArray) return emptyList()
        return root.asJsonArray.mapNotNull { element ->
            val wrapper = element as? JsonObject ?: return@mapNotNull null
            val data = wrapper.objectOrNull("data") ?: return@mapNotNull null
            val key = wrapper.stringOrNull("key") ?: return@mapNotNull null
            if (!isSafeItemKey(key)) return@mapNotNull null
            val name = data.stringOrNull("name")?.trim().orEmpty().ifEmpty { return@mapNotNull null }
            ZoteroCollection(key = key, name = name)
        }.sortedBy { it.name.lowercase() }.take(MAX_COLLECTIONS)
    }

    /** `.bib` dosyasındaki mevcut kayıt anahtarları — masaüstü `sync_bib_file`. */
    fun existingBibKeys(content: String): Set<String> {
        val out = mutableSetOf<String>()
        for (line in content.lineSequence()) {
            val t = line.trim()
            if (!t.startsWith("@") || !t.contains('{')) continue
            val key = t.substringAfter('{').substringBefore(',').substringBefore('}').trim()
            if (key.isNotEmpty()) out.add(key)
        }
        return out
    }

    fun missingBibKeys(selected: List<String>, existing: Set<String>): List<String> =
        selected.map { it.trim() }.filter { it.isNotEmpty() && !existing.contains(it) }.distinct()

    /** Better BibTeX dışa aktarımı alınamazsa kullanılan yerel kayıt şablonu. */
    fun fallbackBibEntry(key: String): String = buildString {
        append("@article{").append(key).append(",\n")
        append("  title = {BibTeX Kaydı (").append(key).append(")},\n")
        append("  author = {LabMate Zotero},\n")
        append("  year = {").append(Year.now().value).append("}\n")
        append("}\n")
    }

    /** Eksik kayıtları mevcut `.bib` içeriğinin sonuna ekler (masaüstü `sync_bib_file`). */
    fun mergeBib(existing: String, newEntries: List<String>): String {
        val block = newEntries.joinToString("")
        if (block.isEmpty()) return existing
        if (existing.isBlank()) return block
        return existing + "\n\n" + block
    }

    /**
     * `references.bib` güncellemesini üretir.
     *
     * @param exportedBibtex Web API'den alınan, yalnızca **eksik** öğelere ait bibtex
     *   bloğu. Alınamazsa yerel şablon kayıtlar kullanılır.
     * @return dosyaya yazılacak yeni içerik; değişiklik yoksa `existing` döner.
     */
    fun buildBibUpdate(existing: String, chosen: List<ZoteroItem>, exportedBibtex: String?): String {
        val existingKeys = existingBibKeys(existing)
        val missing = missingBibKeys(chosen.map { it.citekey }, existingKeys)
        if (missing.isEmpty()) return existing
        val block = if (!exportedBibtex.isNullOrBlank()) {
            exportedBibtex
        } else {
            missing.joinToString("") { fallbackBibEntry(it) }
        }
        return mergeBib(existing, listOf(block))
    }

    private fun asciiSlug(value: String): String =
        value.lowercase().filter { (it in 'a'..'z') || (it in '0'..'9') }

    private fun JsonObject.stringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (el.isJsonNull) return null
        return try {
            el.asString
        } catch (e: Exception) {
            null
        }
    }

    private fun JsonObject.objectOrNull(key: String): JsonObject? {
        val el = get(key) ?: return null
        return if (el.isJsonObject) el.asJsonObject else null
    }

    private fun JsonObject.arrayOrNull(key: String): JsonArray? {
        val el = get(key) ?: return null
        return if (el.isJsonArray) el.asJsonArray else null
    }
}
