package com.labmate.app.logic

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DarwinAiTest {

    private fun assertThrows(action: () -> Unit): DarwinAiException {
        try {
            action()
        } catch (e: DarwinAiException) {
            return e
        }
        fail("DarwinAiException bekleniyordu")
        throw AssertionError("unreachable")
    }

    @Test
    fun `normalizeInput bosluklari temizler ve sinirlandirir`() {
        assertEquals("metin", DarwinAi.normalizeInput("  metin \n"))
        assertEquals("bir\niki", DarwinAi.normalizeInput("bir\r\niki"))
        assertEquals(DarwinAi.MAX_PROMPT_CHARS, DarwinAi.normalizeInput("x".repeat(9999)).length)
    }

    @Test
    fun `validateInput bos girdide tur bazli mesaj verir`() {
        assertThrows { DarwinAi.validateInput(DarwinAi.Kind.POLISH, "   ") }
            .userMessage.let { assertTrue(it.contains("metni girin")) }
        assertThrows { DarwinAi.validateInput(DarwinAi.Kind.OCR, "") }
            .userMessage.let { assertTrue(it.contains("görsel")) }
        assertThrows { DarwinAi.validateInput(DarwinAi.Kind.EQUATION, "") }
            .userMessage.let { assertTrue(it.contains("denklem")) }
    }

    @Test
    fun `validateInput cok kisa olmayan girdiyi kabul eder`() {
        assertEquals("tek satır", DarwinAi.validateInput(DarwinAi.Kind.POLISH, "  tek satır  "))
        assertThrows { DarwinAi.validateInput(DarwinAi.Kind.EQUATION, "a") }
            .userMessage.let { assertTrue(it.contains("kısa")) }
    }

    @Test
    fun `chatBody gecerli json ve beklenen mesajlari uretir`() {
        val body = DarwinAi.chatBody(DarwinAi.Kind.POLISH, "Bir \"cümle\"\nikinci satır", "gpt-4o-mini")
        val obj = JsonParser.parseString(body).asJsonObject
        assertEquals("gpt-4o-mini", obj.get("model").asString)
        assertEquals(0.3, obj.get("temperature").asDouble, 0.0001)

        val messages = obj.getAsJsonArray("messages")
        assertEquals(2, messages.size())
        assertEquals("system", messages[0].asJsonObject.get("role").asString)
        assertEquals("user", messages[1].asJsonObject.get("role").asString)
        assertTrue(messages[1].asJsonObject.get("content").asString.contains("Bir \"cümle\""))
        assertTrue(messages[0].asJsonObject.get("content").asString.contains("akademik"))
    }

    @Test
    fun `chatBody denklem uretiminde latex istegi verir ve modeli dogrular`() {
        val body = DarwinAi.chatBody(DarwinAi.Kind.EQUATION, "Schrödinger", "")
        val obj = JsonParser.parseString(body).asJsonObject
        assertEquals(DarwinAi.DEFAULT_MODEL, obj.get("model").asString)
        assertEquals(0.0, obj.get("temperature").asDouble, 0.0001)

        val system = obj.getAsJsonArray("messages")[0].asJsonObject.get("content").asString
        assertTrue(system.contains("equation"))
        val user = obj.getAsJsonArray("messages")[1].asJsonObject.get("content").asString
        assertEquals("Schrödinger", user)
    }

    @Test
    fun `visionBody desteklenen bicimle gorsel ekler`() {
        val body = DarwinAi.visionBody("aGVsbG8=", "image/png", "gpt-4o-mini")
        val obj = JsonParser.parseString(body).asJsonObject
        val content = obj.getAsJsonArray("messages")[1].asJsonObject.getAsJsonArray("content")
        assertEquals(2, content.size())
        assertEquals("image_url", content[1].asJsonObject.get("type").asString)
        val url = content[1].asJsonObject.getAsJsonObject("image_url").get("url").asString
        assertEquals("data:image/png;base64,aGVsbG8=", url)
    }

    @Test
    fun `visionBody desteklenmeyen veya bos gorseli reddeder`() {
        assertThrows { DarwinAi.visionBody("aGVsbG8=", "image/gif", "gpt-4o-mini") }
            .userMessage.let { assertTrue(it.contains("Desteklenmeyen")) }
        assertThrows { DarwinAi.visionBody("", "image/png", "gpt-4o-mini") }
            .userMessage.let { assertTrue(it.contains("boş")) }
    }

    @Test
    fun `parseChatResponse duz metni cikarir`() {
        val json = """{"choices":[{"message":{"role":"assistant","content":"x = 1"}}]}"""
        assertEquals("x = 1", DarwinAi.parseChatResponse(json))
    }

    @Test
    fun `parseChatResponse kod bloklarini acar`() {
        val json = """{"choices":[{"message":{"content":"```latex\nx = 1\n```"}}]}"""
        assertEquals("x = 1", DarwinAi.parseChatResponse(json))
    }

    @Test
    fun `parseChatResponse hata ve bos yanitlari firlatir`() {
        assertThrows { DarwinAi.parseChatResponse("""{"error":{"message":"invalid api key"}}""") }
            .userMessage.let {
                assertTrue(it.contains("invalid api key"))
                assertTrue(it.contains("Yapay zekâ hatası"))
            }
        assertThrows { DarwinAi.parseChatResponse("""{"choices":[]}""") }
            .userMessage.let { assertTrue(it.contains("sonuç alınamadı")) }
        assertThrows { DarwinAi.parseChatResponse("""{"choices":[{"message":{"content":"   "}}]}""") }
            .userMessage.let { assertTrue(it.contains("boş yanıt")) }
        assertThrows { DarwinAi.parseChatResponse("{invalid") }
            .userMessage.let { assertTrue(it.contains("geçersiz JSON")) }
        assertThrows { DarwinAi.parseChatResponse("\"duz metin\"") }
            .userMessage.let { assertTrue(it.contains("beklenen biçimde")) }
    }

    @Test
    fun `sanitizeOutput sonuclari sinirlandirir`() {
        assertEquals("x=1", DarwinAi.sanitizeOutput("```latex\nx=1\n```"))
        assertEquals("text", DarwinAi.sanitizeOutput("```plain\ntext\n```"))
        assertEquals("düz metin", DarwinAi.sanitizeOutput("  düz metin  "))
        assertEquals(
            DarwinAi.MAX_RESPONSE_CHARS,
            DarwinAi.sanitizeOutput("x".repeat(DarwinAi.MAX_RESPONSE_CHARS + 500)).length
        )
    }

    @Test
    fun `normalizeBaseUrl yalnizca https kabul eder`() {
        assertEquals("https://api.openai.com/v1", DarwinAi.normalizeBaseUrl("https://api.openai.com/v1"))
        assertEquals("https://api.openai.com/v1", DarwinAi.normalizeBaseUrl("https://api.openai.com/v1/"))
        assertNull(DarwinAi.normalizeBaseUrl("http://api.openai.com/v1"))
        assertNull(DarwinAi.normalizeBaseUrl("ftp://ornek.com"))
        assertNull(DarwinAi.normalizeBaseUrl("https://"))
        assertNull(DarwinAi.normalizeBaseUrl("sadece-metin"))
        assertNull(DarwinAi.normalizeBaseUrl("   "))
        assertNull(DarwinAi.normalizeBaseUrl("https://a b.com"))
    }

    @Test
    fun `chatUrl gecersiz tabanda varsayilana duser`() {
        assertEquals(
            "${DarwinAi.DEFAULT_BASE_URL}/chat/completions",
            DarwinAi.chatUrl("http://yanlis")
        )
        assertEquals(
            "https://ornek.com/v1/chat/completions",
            DarwinAi.chatUrl("https://ornek.com/v1/")
        )
    }

    @Test
    fun `modelId guvensiz girdide varsayilana duser`() {
        assertEquals(DarwinAi.DEFAULT_MODEL, DarwinAi.modelId(""))
        assertEquals(DarwinAi.DEFAULT_MODEL, DarwinAi.modelId("  "))
        assertEquals(DarwinAi.DEFAULT_MODEL, DarwinAi.modelId("boşluklu model"))
        assertEquals(DarwinAi.DEFAULT_MODEL, DarwinAi.modelId("model!"))
        assertEquals(DarwinAi.DEFAULT_MODEL, DarwinAi.modelId("x".repeat(65)))
        assertEquals("gpt-4o-mini", DarwinAi.modelId("gpt-4o-mini"))
        assertEquals("yerel-model:v1.2", DarwinAi.modelId(" yerel-model:v1.2 "))
    }

    @Test
    fun `normalizeApiKey bosluk ve asiri uzun girdiyi reddeder`() {
        assertEquals("sk-test", DarwinAi.normalizeApiKey("  sk-test  "))
        assertNull(DarwinAi.normalizeApiKey("   "))
        assertNull(DarwinAi.normalizeApiKey("sk bozuk"))
        assertNull(DarwinAi.normalizeApiKey("x".repeat(300)))
    }

    @Test
    fun `Kind basliklari masaustu ile ayni`() {
        assertTrue(DarwinAi.Kind.POLISH.title.contains("Akademik"))
        assertTrue(DarwinAi.Kind.OCR.title.contains("Görsel"))
        assertTrue(DarwinAi.Kind.EQUATION.title.contains("Denklem"))
        assertFalse(DarwinAi.Kind.entries.isEmpty())
    }
}
