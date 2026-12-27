package com.labmate.app.logic

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI

class DarwinAiException(val userMessage: String) : Exception(userMessage)

/**
 * Darwin AI için saf prompt üretici ve yanıt ayrıştırıcı.
 *
 * Ağ ve kimlik bilgileri [com.labmate.app.logic.DarwinAiClient] içindedir;
 * buradaki her fonksiyon salt iş mantığı olduğu için unit test edilebilir.
 */
object DarwinAi {

    const val DEFAULT_BASE_URL = "https://api.openai.com/v1"
    const val DEFAULT_MODEL = "gpt-4o-mini"
    const val MAX_PROMPT_CHARS = 4_000
    const val MAX_RESPONSE_CHARS = 65_536
    const val MAX_IMAGE_BYTES = 8 * 1024 * 1024
    const val MAX_INPUT_CHARS = 200_000

    val SUPPORTED_IMAGE_MIME = setOf("image/png", "image/jpeg", "image/webp")

    enum class Kind(val title: String) {
        /** `latex_editor.py:432 darwin_ai_academic_polish` */
        POLISH("Akademik Dille Yeniden Yaz (Darwin AI)"),
        /** `latex_editor.py:441 darwin_ai_math_ocr` */
        OCR("Formül İçeren Görsel Seç"),
        /** `latex_editor.py:447 darwin_ai_equation_generator` */
        EQUATION("Doğal Dilden Denklem Üret (Darwin AI)")
    }

    /** Kullanıcı girdisini satır sonu/boşluklardan arındırır ve uzunluk sınırına tabi tutar. */
    fun normalizeInput(raw: String): String =
        raw.replace("\r\n", "\n").replace('\r', '\n').trim().take(MAX_PROMPT_CHARS)

    fun systemPrompt(kind: Kind): String = when (kind) {
        Kind.POLISH -> """
            Sen deneyimli bir akademik Türkçe editörüsün.
            Verilen metni anlamını bozmadan akademik dille yeniden yaz.
            Yalnızca yeniden yazılmış metni döndür; tırnak, madde imi, başlık veya açıklama ekleme.
        """.trimIndent()
        Kind.OCR -> """
            Sen LaTeX uzmanısın. Görseldeki matematiksel ifadeyi birebir doğru LaTeX koduna dönüştür.
            Yalnızca \begin{equation} ... \end{equation} bloğunu döndür; açıklama yazma.
        """.trimIndent()
        Kind.EQUATION -> """
            Sen matematik asistanısın. İstenen denklemi geçerli ve derlenebilir LaTeX olarak yaz.
            Yalnızca \begin{equation} ... \end{equation} bloğunu döndür; açıklama yazma.
        """.trimIndent()
    }

    fun userPrompt(kind: Kind, input: String): String = when (kind) {
        Kind.POLISH -> normalizeInput(input)
        Kind.OCR -> "Görseldeki formülü LaTeX koduna dönüştür."
        Kind.EQUATION -> normalizeInput(input)
    }

    fun validateInput(kind: Kind, input: String): String {
        val normalized = normalizeInput(input)
        if (normalized.isEmpty()) {
            throw DarwinAiException(
                when (kind) {
                    Kind.POLISH -> "Yeniden yazılacak metni girin."
                    Kind.EQUATION -> "İstediğiniz denklemi yazın (örn. Schrödinger dalga denklemi)."
                    Kind.OCR -> "Önce bir görsel seçin."
                }
            )
        }
        if (kind != Kind.POLISH && normalized.length < 2) {
            throw DarwinAiException("Girdi çok kısa. Daha açıklayıcı bir ifade girin.")
        }
        return normalized
    }

    /** OpenAI uyumlu `/chat/completions` istek gövdesi (metin girdileri). */
    fun chatBody(kind: Kind, input: String, model: String): String {
        val body = JsonObject().apply {
            addProperty("model", modelId(model))
            addProperty("temperature", if (kind == Kind.POLISH) 0.3 else 0.0)
            addProperty("max_tokens", 1024)
            add("messages", JsonArray().apply {
                add(message("system", systemPrompt(kind)))
                add(message("user", userPrompt(kind, input)))
            })
        }
        return body.toString()
    }

    /** OpenAI uyumlu görsel (vision) istek gövdesi — matematik OCR için. */
    fun visionBody(base64Image: String, mimeType: String, model: String): String {
        if (!SUPPORTED_IMAGE_MIME.contains(mimeType)) {
            throw DarwinAiException("Desteklenmeyen görsel biçimi: $mimeType")
        }
        if (base64Image.isEmpty()) throw DarwinAiException("Görsel verisi boş.")
        val content = JsonArray().apply {
            add(JsonObject().apply {
                addProperty("type", "text")
                addProperty("text", userPrompt(Kind.OCR, ""))
            })
            add(JsonObject().apply {
                addProperty("type", "image_url")
                add("image_url", JsonObject().apply {
                    addProperty("url", "data:$mimeType;base64,$base64Image")
                })
            })
        }
        val body = JsonObject().apply {
            addProperty("model", modelId(model))
            addProperty("temperature", 0.0)
            addProperty("max_tokens", 1024)
            add("messages", JsonArray().apply {
                add(message("system", systemPrompt(Kind.OCR)))
                add(JsonObject().apply {
                    addProperty("role", "user")
                    add("content", content)
                })
            })
        }
        return body.toString()
    }

    /**
     * `/chat/completions` yanıtından düz metni çıkarır.
     * Kod bloğu (```` ```latex ````) sarmalayıcıları temizler ve boyut sınırı uygular.
     */
    fun parseChatResponse(json: String): String {
        val root = try {
            JsonParser.parseString(json)
        } catch (e: Exception) {
            throw DarwinAiException("Yapay zekâ yanıtı okunamadı (geçersiz JSON).")
        }
        if (!root.isJsonObject) throw DarwinAiException("Yapay zekâ yanıtı beklenen biçimde değil.")
        val obj = root.asJsonObject

        val error = obj.get("error")?.takeIf { it.isJsonObject }?.asJsonObject
            ?.get("message")?.takeIf { !it.isJsonNull }?.asString
        if (!error.isNullOrBlank()) {
            throw DarwinAiException("Yapay zekâ hatası: ${error.take(300)}")
        }

        val choices = obj.get("choices")?.takeIf { it.isJsonArray }?.asJsonArray
        if (choices == null || choices.size() == 0) {
            throw DarwinAiException("Yapay zekâdan sonuç alınamadı.")
        }
        val message = choices[0].takeIf { it.isJsonObject }?.asJsonObject
            ?.get("message")?.takeIf { it.isJsonObject }?.asJsonObject
        val content = message?.get("content")?.takeIf { !it.isJsonNull }?.asString

        val cleaned = sanitizeOutput(content ?: "")
        if (cleaned.isEmpty()) throw DarwinAiException("Yapay zekâ boş yanıt döndürdü.")
        return cleaned
    }

    /** Yanıtı editöre eklenebilir hale getirir: kod bloklarını açar, sınırlar. */
    fun sanitizeOutput(raw: String): String {
        var text = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (text.startsWith("```")) {
            val firstBreak = text.indexOf('\n')
            text = if (firstBreak < 0) "" else text.substring(firstBreak + 1)
            val closing = text.lastIndexOf("```")
            if (closing >= 0) text = text.substring(0, closing)
            text = text.trim()
        }
        if (text.length > MAX_RESPONSE_CHARS) text = text.substring(0, MAX_RESPONSE_CHARS)
        return text
    }

    /**
     * Yalnızca `https://` taban URL kabul eder; cleartext (http) bilinçli olarak reddedilir.
     * Geçersiz girişte null döner (çağıran taraf varsayılan adrese düşer).
     */
    fun normalizeBaseUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        return try {
            val uri = URI(trimmed)
            if (!"https".equals(uri.scheme, ignoreCase = true)) return null
            if (uri.host.isNullOrBlank()) return null
            if (trimmed.any { it.isWhitespace() }) return null
            trimmed
        } catch (e: Exception) {
            null
        }
    }

    fun chatUrl(baseUrl: String): String =
        "${normalizeBaseUrl(baseUrl) ?: DEFAULT_BASE_URL}/chat/completions"

    /** Model kimliği yalnızca güvenli karakterlerden oluşabilir; aksi halde varsayılana düşer. */
    fun modelId(raw: String): String {
        val value = raw.trim()
        if (value.isEmpty()) return DEFAULT_MODEL
        if (value.length > 64) return DEFAULT_MODEL
        val safe = value.all { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' || it == ':' }
        return if (safe) value else DEFAULT_MODEL
    }

    fun normalizeApiKey(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty() || value.length > 256) return null
        if (value.any { it.isWhitespace() }) return null
        return value
    }

    private fun message(role: String, content: String): JsonObject = JsonObject().apply {
        addProperty("role", role)
        addProperty("content", content)
    }
}
