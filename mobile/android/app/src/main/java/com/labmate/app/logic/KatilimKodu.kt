package com.labmate.app.logic

import java.util.Base64

object KatilimKodu {

    fun parse(code: String?): Pair<String, String>? {
        val temiz = (code ?: "").trim()
        if (temiz.isEmpty()) return null

        var sonuc = fromParts(temiz.split("::"))
        if (sonuc == null) {
            sonuc = try {
                val pad = "=".repeat((4 - temiz.length % 4) % 4)
                val decoded = String(Base64.getDecoder().decode(temiz + pad), Charsets.UTF_8)
                fromParts(decoded.split("::"))
            } catch (e: Exception) {
                null
            }
        }
        return sonuc
    }

    private fun fromParts(parcalar: List<String>): Pair<String, String>? {
        val filtreli = parcalar.map { it.trim() }.filter { it.isNotEmpty() }
        return when {
            filtreli.size >= 3 -> filtreli[filtreli.size - 2] to filtreli[filtreli.size - 1]
            filtreli.size == 2 -> filtreli[0] to filtreli[1]
            else -> null
        }
    }
}
