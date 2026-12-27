package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectProgressTest {

    @Test
    fun `0 gorevde yuzde ve ilerleme gizlenir`() {
        val p = ProjectProgress.of(total = 0, done = 0)
        assertFalse(p.hasTasks)
        assertEquals(0, p.percent)
        assertEquals(0f, p.fraction)
        assertEquals(0, p.pending)
    }

    @Test
    fun `besi yedi tamamlandiginda yuzde 71 olur`() {
        val p = ProjectProgress.of(total = 7, done = 5)
        assertTrue(p.hasTasks)
        assertEquals(71, p.percent)
        assertEquals(2, p.pending)
        assertEquals(5f / 7f, p.fraction, 0.0001f)
    }

    @Test
    fun `masaustu yuvarlamasi korunur`() {
        // Math.round(66.66) = 67, Math.round(16.66) = 17, Math.round(33.33) = 33
        assertEquals(67, ProjectProgress.of(3, 2).percent)
        assertEquals(17, ProjectProgress.of(6, 1).percent)
        assertEquals(33, ProjectProgress.of(3, 1).percent)
        assertEquals(50, ProjectProgress.of(2, 1).percent)
    }

    @Test
    fun `tamamlanan tum gorevlerde yuzde 100 ve bekleyen 0`() {
        val p = ProjectProgress.of(total = 4, done = 4)
        assertEquals(100, p.percent)
        assertEquals(1f, p.fraction)
        assertEquals(0, p.pending)
        assertTrue(p.hasTasks)
    }

    @Test
    fun `gorev var ama hicbiri tamamlanmamis`() {
        val p = ProjectProgress.of(total = 5, done = 0)
        assertTrue(p.hasTasks)
        assertEquals(0, p.percent)
        assertEquals(5, p.pending)
    }

    @Test
    fun `giris disi degerler guvenli sinirlara cekilir`() {
        val negative = ProjectProgress.of(total = -3, done = -5)
        assertFalse(negative.hasTasks)
        assertEquals(0, negative.percent)

        val overflowing = ProjectProgress.of(total = 2, done = 9)
        assertEquals(2, overflowing.done)
        assertEquals(100, overflowing.percent)
        assertEquals(0, overflowing.pending)
    }

    @Test
    fun `can rozeti bekleen gorev oldugunda gosterilir`() {
        // ui/screens/HomeScreen:349 → `if (progress.pending > 0)` (core.js:318-326).
        assertTrue(ProjectProgress.of(total = 7, done = 5).pending > 0)
        assertTrue(ProjectProgress.of(total = 5, done = 0).pending > 0)

        // Hepsi tamamlandıysa bekleyen 0 → çan rozeti gizlenir.
        assertEquals(0, ProjectProgress.of(total = 4, done = 4).pending)

        // Görev yoksa çan da yok (kutu ve rozet birlikte gizlenir).
        assertEquals(0, ProjectProgress.of(total = 0, done = 0).pending)
    }

    @Test
    fun `can ve yuzde matrisi masaustu karti ile ayni`() {
        // Proje kartı satırı: "X/Y tamamlandı · %Z" + çan (yapilacaklar.js:44-57).
        val durumlar = listOf(
            Triple(0, 0, false) to 0,
            Triple(7, 5, true) to 71,
            Triple(4, 4, false) to 100,
            Triple(5, 0, true) to 0
        )
        for ((girdi, beklenenYuzde) in durumlar) {
            val (total, done, canBeklenir) = girdi
            val p = ProjectProgress.of(total, done)
            assertEquals(beklenenYuzde, p.percent)
            assertEquals(canBeklenir, p.pending > 0)
            assertEquals(total > 0, p.hasTasks)
            if (p.pending > 0) assertTrue(p.hasTasks)
        }
    }
}
