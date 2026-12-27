package com.labmate.app.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AdimRenkleriTest {

    private val eylemArkaplan = Color(0xFFE7E0EC)
    private val eylemVurgu = Color(0xFF6750A4)

    @Test
    fun `ayni bekleme suresi her cagrilisinda ayni rengi doner`() {
        assertEquals(beklemeRengi(120), beklemeRengi(120))
        assertEquals(beklemeRengi(0), beklemeRengi(0))
        assertEquals(beklemeRengi(86400), beklemeRengi(86400))
    }

    @Test
    fun `kova icindeki farkli sureler ayni rengi paylasir`() {
        assertEquals(beklemeRengi(60), beklemeRengi(299))
        assertEquals(beklemeRengi(300), beklemeRengi(899))
        assertEquals(beklemeRengi(900), beklemeRengi(3599))
        assertEquals(beklemeRengi(3600), beklemeRengi(21599))
    }

    @Test
    fun `kova sinirlarindaki sureler birbirinden farkli renk doner`() {
        val sinirCiftleri = listOf(
            59 to 60,
            299 to 300,
            899 to 900,
            3599 to 3600,
            21599 to 21600
        )
        sinirCiftleri.forEach { (alt, ust) ->
            assertNotEquals(
                "Süre $alt ile $ust farklı kovada olmalı",
                beklemeRengi(alt),
                beklemeRengi(ust)
            )
        }
    }

    @Test
    fun `alt kova toplami farkli pastel tonlara duser`() {
        val temsilciler = listOf(30, 120, 600, 1800, 7200, 30000)
        val tonlar = temsilciler.map { beklemeRengi(it) }.toSet()
        assertEquals(6, tonlar.size)
    }

    @Test
    fun `negatif sure guvenli sekilde ilk kovaya duser`() {
        assertEquals(beklemeRengi(0), beklemeRengi(-30))
    }

    @Test
    fun `olcum adimi her zaman sabit mor arkaplan alir`() {
        assertEquals(olcumArkaplani, adimArkaplanRenkBaz("MEASUREMENT", 0, eylemArkaplan))
        assertEquals(olcumArkaplani, adimArkaplanRenkBaz("MEASUREMENT", 7200, eylemArkaplan))
        assertEquals(Color(0xFFEDE7F6), olcumArkaplani)
    }

    @Test
    fun `eylem adimi cagiricinin birincil konteyner rengini alir`() {
        assertEquals(eylemArkaplan, adimArkaplanRenkBaz("ACTION", 0, eylemArkaplan))
        assertEquals(eylemArkaplan, adimArkaplanRenkBaz("ADD_SUBSTANCE", 300, eylemArkaplan))
    }

    @Test
    fun `bekleme adimi sure kovasina gore renklenir`() {
        assertEquals(beklemeRengi(30), adimArkaplanRenkBaz("WAIT", 30, eylemArkaplan))
        assertEquals(beklemeRengi(7200), adimArkaplanRenkBaz("WAIT", 7200, eylemArkaplan))
        assertNotEquals(
            adimArkaplanRenkBaz("WAIT", 30, eylemArkaplan),
            adimArkaplanRenkBaz("WAIT", 7200, eylemArkaplan)
        )
    }

    @Test
    fun `olcum ve bekleme arkaplanlari birbirinden farklidir`() {
        assertNotEquals(
            adimArkaplanRenkBaz("MEASUREMENT", 0, eylemArkaplan),
            adimArkaplanRenkBaz("WAIT", 0, eylemArkaplan)
        )
        assertNotEquals(
            adimArkaplanRenkBaz("MEASUREMENT", 86400, eylemArkaplan),
            adimArkaplanRenkBaz("WAIT", 86400, eylemArkaplan)
        )
    }

    @Test
    fun `vurgu renkleri arkaplanlardan koyudur ve kendi kovasiyla uyumludur`() {
        assertNotEquals(beklemeRengi(60), beklemeVurguRengi(60))
        assertNotEquals(beklemeRengi(21600), beklemeVurguRengi(21600))
        assertNotEquals(olcumArkaplani, olcumVurguRengi)
        assertEquals(olcumVurguRengi, adimVurguRenkBaz("MEASUREMENT", 0, eylemVurgu))
        assertEquals(eylemVurgu, adimVurguRenkBaz("ACTION", 0, eylemVurgu))
    }
}
