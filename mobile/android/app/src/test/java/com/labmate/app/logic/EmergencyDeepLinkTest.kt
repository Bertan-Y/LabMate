package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmergencyDeepLinkTest {

    @Test
    fun `gecerli tam path parse edilir`() {
        val link = EmergencyDeepLink.parse("labmate://project/abc-123/note/4")

        assertEquals(EmergencyDeepLink("abc-123", 4), link)
    }

    @Test
    fun `ureticinin urettigi uuid pid ve buyuk indeks parse edilir`() {
        val pid = "550e8400-e29b-41d4-a716-446655440000"

        assertEquals(EmergencyDeepLink(pid, 12), EmergencyDeepLink.parse("labmate://project/$pid/note/12"))
        assertEquals(EmergencyDeepLink("proj.v2_a-b", 0), EmergencyDeepLink.parse("labmate://project/proj.v2_a-b/note/0"))
    }

    @Test
    fun `sifir gecerli bir not indeksi`() {
        val link = EmergencyDeepLink.parse("labmate://project/p1/note/0")

        assertEquals(0, link?.noteIndex)
    }

    @Test
    fun `gecersiz scheme reddedilir`() {
        assertNull(EmergencyDeepLink.parse("https://project/p1/note/1"))
        assertNull(EmergencyDeepLink.parse("labmate:/project/p1/note/1"))
        assertNull(EmergencyDeepLink.parse("LABMATE://project/p1/note/1"))
        assertNull(EmergencyDeepLink.parse("project/p1/note/1"))
    }

    @Test
    fun `gecersiz host reddedilir`() {
        assertNull(EmergencyDeepLink.parse("labmate://oauth/p1/note/1"))
        assertNull(EmergencyDeepLink.parse("labmate://project.evil/p1/note/1"))
        assertNull(EmergencyDeepLink.parse("labmate://evil/project/p1/note/1"))
        assertNull(EmergencyDeepLink.parse("labmate:///project/p1/note/1"))
    }

    @Test
    fun `note etiketi olmayan yanlis segment sirasi reddedilir`() {
        assertNull(EmergencyDeepLink.parse("labmate://project/p1/edit/1"))
        assertNull(EmergencyDeepLink.parse("labmate://project/p1/note/1/extra"))
        assertNull(EmergencyDeepLink.parse("labmate://project/note/p1/1"))
        assertNull(EmergencyDeepLink.parse("labmate://project/p1"))
    }

    @Test
    fun `pid bosluk icerirse reddedilir`() {
        assertNull(EmergencyDeepLink.parse("labmate://project/my pid/note/1"))
        assertNull(EmergencyDeepLink.parse("labmate://project/ pid/note/1"))
    }

    @Test
    fun `pid dizin gezinme sembolu icerirse reddedilir`() {
        assertNull(EmergencyDeepLink.parse("labmate://project/../note/1"))
        assertNull(EmergencyDeepLink.parse("labmate://project/a..b/note/1"))
        assertNull(EmergencyDeepLink.parse("labmate://project/./note/1"))
    }

    @Test
    fun `pid yasak karakter icerirse reddedilir`() {
        assertNull(EmergencyDeepLink.parse("labmate://project/p?i/note/1"))
        assertNull(EmergencyDeepLink.parse("labmate://project/p#i/note/1"))
        assertNull(EmergencyDeepLink.parse("labmate://project/p%2Fi/note/1"))
        assertNull(EmergencyDeepLink.parse("labmate://project/a/b/note/1"))
        assertNull(EmergencyDeepLink.parse("labmate://project/p\\i/note/1"))
    }

    @Test
    fun `negatif ve isaretli not indeksi reddedilir`() {
        assertNull(EmergencyDeepLink.parse("labmate://project/p1/note/-1"))
        assertNull(EmergencyDeepLink.parse("labmate://project/p1/note/-0"))
        assertNull(EmergencyDeepLink.parse("labmate://project/p1/note/+2"))
        assertNull(EmergencyDeepLink.parse("labmate://project/p1/note/1x"))
        assertNull(EmergencyDeepLink.parse("labmate://project/p1/note/x"))
    }

    @Test
    fun `tasan not indeksi reddedilir`() {
        assertNull(EmergencyDeepLink.parse("labmate://project/p1/note/2147483648"))
        assertNull(EmergencyDeepLink.parse("labmate://project/p1/note/9223372036854775807"))
        assertNull(EmergencyDeepLink.parse("labmate://project/p1/note/99999999999999999999"))
        assertNull(EmergencyDeepLink.parse("labmate://project/p1/note/" + "9".repeat(64)))
        assertEquals(2147483647, EmergencyDeepLink.parse("labmate://project/p1/note/2147483647")?.noteIndex)
    }

    @Test
    fun `query ve fragment gecerli pathi bozmaz`() {
        val link = EmergencyDeepLink.parse("labmate://project/p1/note/3?src=notification#ozet")

        assertEquals(EmergencyDeepLink("p1", 3), link)
        assertEquals(EmergencyDeepLink("p1", 3), EmergencyDeepLink.parse("labmate://project/p1/note/3#frag"))
        assertEquals(EmergencyDeepLink("p1", 3), EmergencyDeepLink.parse("labmate://project/p1/note/3?x=1"))
    }

    @Test
    fun `bos ve null uri reddedilir`() {
        assertNull(EmergencyDeepLink.parse(""))
        assertNull(EmergencyDeepLink.parse(null))
        assertNull(EmergencyDeepLink.parse("   "))
    }

    @Test
    fun `pid yoksa reddedilir`() {
        assertNull(EmergencyDeepLink.parse("labmate://project/"))
        assertNull(EmergencyDeepLink.parse("labmate://project"))
        assertNull(EmergencyDeepLink.parse("labmate://project//note/1"))
        assertNull(EmergencyDeepLink.parse("labmate://project/p1/note/"))
    }

    @Test
    fun `pid uzunluk siniri tutarli uygulanir`() {
        val tamSinir = "a".repeat(EmergencyDeepLink.MAX_PROJECT_ID_LENGTH)
        val asim = "a".repeat(EmergencyDeepLink.MAX_PROJECT_ID_LENGTH + 1)

        assertEquals(tamSinir, EmergencyDeepLink.parse("labmate://project/$tamSinir/note/1")?.projectId)
        assertNull(EmergencyDeepLink.parse("labmate://project/$asim/note/1"))
    }
}
