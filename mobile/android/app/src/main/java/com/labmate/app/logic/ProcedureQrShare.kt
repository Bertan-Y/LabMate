package com.labmate.app.logic

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.labmate.app.data.Ingredient
import com.labmate.app.data.Procedure
import com.labmate.app.data.ProcedureStep
import com.labmate.app.data.TimerStep
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Faz 27 — Alan Adsız, Çevrimdışı ve Yerel Kamera Uyumlu QR Prosedür Paylaşım Motoru.
 *
 * Biçim:
 *   `labmate://procedure-import?v=1&d=<Base64Url(GZIP(JsonPayload))>`
 *
 * Güvenlik ve Dayanıklılık:
 *  - Maksimum sıkıştırılmış girdi boyutu ve açılmış JSON boyutu sınırlandırılmıştır (Zip-bomb koruması).
 *  - Yalnızca prosedür verileri (ad, malzemeler, süreler, adımlar, derişim birimleri) taşınır;
 *    kaynak projenin özel ID veya dosya yolları taşınmaz.
 *  - Hem yerel kamera deep-link'inden (`Intent.ACTION_VIEW`), hem de uygulama içi QR tarayıcıdan
 *    doğrudan çözümlenebilir.
 */
object ProcedureQrShare {

    const val SCHEME = "labmate"
    const val HOST = "procedure-import"
    const val MAX_ENCODED_LEN = 8192
    const val MAX_DECOMPRESSED_BYTES = 64 * 1024 // 64 KB üst sınır

    private val gson = Gson()

    /**
     * Verilen [Procedure] nesnesini taranabilir `labmate://procedure-import?v=1&d=...` URI dizgesine dönüştürür.
     */
    fun encodeProcedureUri(procedure: Procedure, sourceProjectName: String? = null): String {
        // Temiz bir kopya oluştur (yalnızca paylaşılacak alanlar)
        val cleanCopy = Procedure(
            id = UUID.randomUUID().toString(),
            ad = procedure.ad.trim().ifEmpty { "Paylaşılan Prosedür" },
            malzemeler = CopyOnWriteArrayList(procedure.malzemeler.filterNotNull().map { it.copy(inventoryId = null) }),
            beklemeler = CopyOnWriteArrayList(procedure.beklemeler.filterNotNull().map { it.copy() }),
            adimlar = procedure.adimlar,
            protocolSteps = CopyOnWriteArrayList(procedure.protocolSteps.filterNotNull().map { it.copy() }),
            experimentId = null,
            sourceExperimentName = sourceProjectName?.trim()?.takeIf { it.isNotEmpty() }?.let {
                if (it.startsWith("QR (")) it else "QR ($it)"
            } ?: procedure.sourceExperimentName
        )

        val jsonBytes = gson.toJson(cleanCopy).toByteArray(StandardCharsets.UTF_8)
        val compressed = gzipCompress(jsonBytes)
        val base64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(compressed)
        return "$SCHEME://$HOST?v=1&d=$base64Url"
    }

    /**
     * Taranan bir QR metnini veya gelen Deep Link URI'sini çözümleyip [Procedure] döndürür.
     * Geçersiz veya yabancı bir QR ise `null` döner.
     */
    fun decodeProcedureUri(rawUriOrText: String?): Procedure? {
        if (rawUriOrText.isNullOrBlank()) return null
        val trimmed = rawUriOrText.trim()
        if (trimmed.length > MAX_ENCODED_LEN) return null

        val dataParam = extractDataParam(trimmed) ?: return null
        if (dataParam.isEmpty() || dataParam.length > MAX_ENCODED_LEN) return null

        return try {
            val compressed = Base64.getUrlDecoder().decode(dataParam)
            val jsonBytes = gzipDecompressBounded(compressed, MAX_DECOMPRESSED_BYTES) ?: return null
            val jsonStr = String(jsonBytes, StandardCharsets.UTF_8)

            // Güvenli ayrıştırma ve normalize etme
            val parsed = gson.fromJson(jsonStr, Procedure::class.java) ?: return null
            sanitizeProcedure(parsed)
        } catch (_: Exception) {
            null
        }
    }

    /** Metin bir LabMate prosedür QR kodu mu? */
    fun isProcedureQr(rawUriOrText: String?): Boolean {
        if (rawUriOrText.isNullOrBlank()) return false
        val t = rawUriOrText.trim()
        return t.startsWith("$SCHEME://$HOST", ignoreCase = true)
    }

    private fun extractDataParam(uriStr: String): String? {
        if (!isProcedureQr(uriStr)) return null
        return try {
            val uri = URI(uriStr)
            val query = uri.rawQuery ?: return null
            query.split("&")
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) null
                    else part.substring(0, idx) to URLDecoder.decode(part.substring(idx + 1), "UTF-8")
                }
                .firstOrNull { it.first == "d" }
                ?.second
        } catch (_: Exception) {
            // Fallback basit ayıklama
            val marker = "d="
            val start = uriStr.indexOf(marker)
            if (start == -1) null
            else uriStr.substring(start + marker.length).substringBefore('&')
        }
    }

    private fun sanitizeProcedure(raw: Procedure): Procedure {
        val safeMalz = CopyOnWriteArrayList<Ingredient>()
        raw.malzemeler?.filterNotNull()?.forEach { ing ->
            safeMalz.add(
                Ingredient(
                    isim = (ing.isim ?: "").take(200),
                    miktar = (ing.miktar ?: "").take(64),
                    birim = (ing.birim ?: "").take(32),
                    inventoryId = null,
                    aciklama = (ing.aciklama ?: "").take(500),
                    derisimBirimi = ing.derisimBirimi?.take(32),
                    hazirlamaHacmiMl = ing.hazirlamaHacmiMl,
                    molAgirligi = ing.molAgirligi
                )
            )
        }
        val safeTimers = CopyOnWriteArrayList<TimerStep>()
        raw.beklemeler?.filterNotNull()?.forEach { t ->
            safeTimers.add(
                TimerStep(
                    id = UUID.randomUUID().toString(),
                    label = (t.label ?: "").take(200),
                    durationSeconds = t.durationSeconds.coerceIn(0, 86400 * 30)
                )
            )
        }
        val safeSteps = CopyOnWriteArrayList<ProcedureStep>()
        raw.protocolSteps?.filterNotNull()?.forEach { s ->
            safeSteps.add(s.copy(completedAt = null))
        }

        return Procedure(
            id = UUID.randomUUID().toString(),
            ad = (raw.ad ?: "Paylaşılan Prosedür").trim().ifEmpty { "Paylaşılan Prosedür" }.take(200),
            malzemeler = safeMalz,
            beklemeler = safeTimers,
            adimlar = (raw.adimlar ?: "").take(20000),
            protocolSteps = safeSteps,
            experimentId = null,
            sourceExperimentName = raw.sourceExperimentName?.take(200)
        )
    }

    private fun gzipCompress(input: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { gzip ->
            gzip.write(input)
        }
        return bos.toByteArray()
    }

    private fun gzipDecompressBounded(compressed: ByteArray, maxBytes: Int): ByteArray? {
        val bos = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gis ->
            val buf = ByteArray(1024)
            var total = 0
            while (true) {
                val read = gis.read(buf)
                if (read == -1) break
                total += read
                if (total > maxBytes) return null
                bos.write(buf, 0, read)
            }
        }
        return bos.toByteArray()
    }
}
