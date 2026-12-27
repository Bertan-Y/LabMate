package com.labmate.app.logic

import java.io.File

/**
 * Lightweight BibTeX parser for LabMate citations.
 */
object BibParser {

    data class BibEntry(
        val key: String,
        val type: String,
        val author: String = "Bilinmeyen Yazar",
        val year: String = "Bilinmeyen Yıl",
        val title: String = "Başlıksız",
        val journal: String? = null,
        val booktitle: String? = null
    )

    /**
     * Parses a .bib file content and returns a list of BibEntry.
     */
    fun parse(content: String): List<BibEntry> {
        val entries = mutableListOf<BibEntry>()
        var i = 0
        val len = content.length

        while (i < len) {
            val atIdx = content.indexOf('@', i)
            if (atIdx == -1) break
            i = atIdx + 1

            val typeStart = i
            while (i < len && content[i].isLetterOrDigit()) {
                i++
            }
            val type = content.substring(typeStart, i)
            if (type.isEmpty()) continue

            val braceStart = content.indexOf('{', i)
            if (braceStart == -1) break
            i = braceStart + 1

            val keyStart = i
            while (i < len && content[i] != ',' && content[i] != '}') {
                i++
            }
            val key = content.substring(keyStart, i).trim()
            if (i < len && content[i] == '}') {
                entries.add(BibEntry(key = key, type = type))
                i++
                continue
            }
            if (i < len && content[i] == ',') {
                i++
            }

            val fields = mutableMapOf<String, String>()
            var braceDepth = 1
            
            while (i < len && braceDepth > 0) {
                while (i < len && content[i].isWhitespace()) {
                    i++
                }
                if (i >= len) break

                if (content[i] == '}') {
                    braceDepth--
                    i++
                    continue
                }
                if (content[i] == '{') {
                    braceDepth++
                    i++
                    continue
                }

                if (content[i].isLetterOrDigit()) {
                    val fieldNameStart = i
                    while (i < len && (content[i].isLetterOrDigit() || content[i] == '_' || content[i] == '-')) {
                        i++
                    }
                    val fieldName = content.substring(fieldNameStart, i).lowercase()

                    while (i < len && content[i] != '=' && content[i] != '}') {
                        i++
                    }
                    if (i < len && content[i] == '}') {
                        braceDepth--
                        i++
                        break
                    }
                    if (i < len && content[i] == '=') {
                        i++
                    }

                    while (i < len && content[i].isWhitespace()) {
                        i++
                    }

                    var fieldValue = ""
                    if (i < len && content[i] == '{') {
                        i++
                        val valStart = i
                        var valBraceDepth = 1
                        while (i < len && valBraceDepth > 0) {
                            if (content[i] == '{') valBraceDepth++
                            else if (content[i] == '}') valBraceDepth--
                            if (valBraceDepth > 0) i++
                        }
                        fieldValue = content.substring(valStart, i)
                        if (i < len && content[i] == '}') i++
                    } else if (i < len && content[i] == '"') {
                        i++
                        val valStart = i
                        while (i < len && content[i] != '"') {
                            if (content[i] == '\\' && i + 1 < len) {
                                i += 2
                            } else {
                                i++
                            }
                        }
                        fieldValue = content.substring(valStart, i)
                        if (i < len && content[i] == '"') i++
                    } else {
                        val valStart = i
                        while (i < len && content[i] != ',' && content[i] != '}') {
                            i++
                        }
                        fieldValue = content.substring(valStart, i).trim()
                    }

                    fields[fieldName] = fieldValue.trim()

                    while (i < len && content[i] != ',' && content[i] != '}') {
                        i++
                    }
                    if (i < len && content[i] == ',') {
                        i++
                    }
                } else {
                    i++
                }
            }

            entries.add(
                BibEntry(
                    key = key,
                    type = type,
                    author = fields["author"] ?: "Bilinmeyen Yazar",
                    year = fields["year"] ?: "Bilinmeyen Yıl",
                    title = fields["title"] ?: "Başlıksız",
                    journal = fields["journal"],
                    booktitle = fields["booktitle"]
                )
            )
        }
        return entries
    }

    /**
     * Helper to read and parse a file.
     */
    fun parseFile(file: File): List<BibEntry> {
        if (!file.exists() || file.extension.lowercase() != "bib") return emptyList()
        return try {
            parse(file.readText())
        } catch (e: Exception) {
            emptyList()
        }
    }
}
