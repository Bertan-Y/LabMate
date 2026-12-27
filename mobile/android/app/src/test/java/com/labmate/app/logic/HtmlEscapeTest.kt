package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `ui/js/core.js::esc` portu + `evaluateJavascript` kaçış zinciri. */
class HtmlEscapeTest {

    @Test
    fun escTemelKarakterler() {
        assertEquals("&amp;", esc("&"))
        assertEquals("&lt;", esc("<"))
        assertEquals("&gt;", esc(">"))
        assertEquals("&quot;", esc("\""))
        assertEquals("&#39;", esc("'"))
    }

    @Test
    fun escAmpersandOnceKodlanir() {
        // "&" en sonda değiştirilmezse "&amp;" tekrar "&amp;amp;" olurdu.
        assertEquals("&amp;lt;", esc("&lt;"))
        assertEquals("a &amp; b &amp; c", esc("a & b & c"))
    }

    @Test
    fun escNullBosDoner() {
        assertEquals("", esc(null))
        assertEquals("", esc(""))
    }

    @Test
    fun escSayiVeBooleanStringlesir() {
        assertEquals("5", esc(5))
        assertEquals("2.5", esc(2.5))
        assertEquals("true", esc(true))
        assertEquals("&lt;b&gt;x&lt;/b&gt;", esc("<b>x</b>"))
    }

    @Test
    fun escGorselVeriGecer() {
        val tehlikeli = "<img src=x onerror=\"alert('a')\">"
        val k = esc(tehlikeli)
        assertFalse(k.contains("<"))
        assertFalse(k.contains(">"))
        assertFalse(k.contains("\""))
        assertFalse(k.contains("'"))
        assertEquals(
            "&lt;img src=x onerror=&quot;alert(&#39;a&#39;)&quot;&gt;",
            k
        )
    }

    @Test
    fun escAttrAyniKumesiKullanir() {
        assertEquals(esc("a\"b'c"), escAttr("a\"b'c"))
        assertEquals("&quot;&amp;&#39;", escAttr("\"&'"))
    }

    @Test
    fun jsLiteralTirnakVeBackslash() {
        assertEquals("\"he\\\"llo\"", jsLiteral("he\"llo"))
        assertEquals("\"a\\\\b\"", jsLiteral("a\\b"))
    }

    @Test
    fun jsLiteralSatirSonlariKodlanir() {
        assertEquals("\"a\\nb\"", jsLiteral("a\nb"))
        assertEquals("\"a\\rb\"", jsLiteral("a\rb"))
        assertEquals("\"a\\tb\"", jsLiteral("a\tb"))
        // ham satır sonu JS string literalini kırardı
        assertFalse(jsLiteral("a\nb").contains("\n"))
    }

    @Test
    fun jsLiteralUnicodeSatirAyiricilar() {
        assertEquals("\"a\\u2028b\"", jsLiteral("a\u2028b"))
        assertEquals("\"a\\u2029b\"", jsLiteral("a\u2029b"))
    }

    @Test
    fun jsLiteralKontrolKarakterleri() {
        assertEquals("\"\\u0007\"", jsLiteral("\u0007"))
        assertEquals("\"\\u001f\"", jsLiteral("\u001f"))
        assertEquals("\"\\u007f\"", jsLiteral("\u007f"))
    }

    @Test
    fun jsLiteralTirnakliIcerikGuvenli() {
        val veri = "</script>\", alert('x'), '"
        val l = jsLiteral(veri)
        assertTrue(l.startsWith("\""))
        assertTrue(l.endsWith("\""))
        assertFalse(l.contains("\n"))
        assertFalse(l.contains("\u2028"))
        // Gövdede kaçışlanmamış çift tırnak kalmamalı (aksi halde literal kapanır).
        val govde = l.substring(1, l.length - 1)
        var i = 0
        while (i < govde.length) {
            val c = govde[i]
            if (c == '"') throw AssertionError("kaçışlanmamış çift tırnak: $l")
            if (c == '\\') i++ // kaçışlanan karakteri atla
            i++
        }
        assertEquals("\"</script>\\\", alert('x'), '\"", l)
    }

    @Test
    fun jsLiteralNullVeBos() {
        assertEquals("\"\"", jsLiteral(null))
        assertEquals("\"\"", jsLiteral(""))
    }

    @Test
    fun jsLiteralTurkceKarakterlerKorunur() {
        assertEquals("\"ğüşiöçĞÜŞİÖÇ\"", jsLiteral("ğüşiöçĞÜŞİÖÇ"))
        assertEquals("ğüşiöç", esc("ğüşiöç"))
    }
}
