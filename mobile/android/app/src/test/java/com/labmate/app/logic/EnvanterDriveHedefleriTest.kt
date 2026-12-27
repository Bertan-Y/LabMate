package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `envanter_paylasim` hedef secimi — Faz 20 (FD-2) davranis kilidi.
 *
 * Kaynak: `core/backend_web.py:592-620` (`_env_paylasim_refleri` /
 * `_env_paylasim_hedefleri`) + `:762-770` (push plani `gorulen` dedup).
 */
class EnvanterDriveHedefleriTest {

    private fun paylasimJson(
        lab: String? = "LAB1",
        proje: String? = "PRJ1",
        kok: String? = "KOK1",
    ): String {
        val alanlar = buildList {
            lab?.let { add("\"lab_klasor_id\": \"$it\"") }
            proje?.let { add("\"proje_klasor_id\": \"$it\"") }
            kok?.let { add("\"envanter_kok_id\": \"$it\"") }
        }
        return """{"id":"p1","ad":"Deneme","envanter_paylasim":{${alanlar.joinToString(",")}}}"""
    }

    // ── refOku ───────────────────────────────────────────────────────────────

    @Test
    fun `refOku paylasim alanini proje json kokunden okur`() {
        val ref = EnvanterDriveHedefleri.refOku(paylasimJson(), "p1")
        assertEquals(EnvanterPaylasimRef("p1", "LAB1", "PRJ1", "KOK1"), ref)
    }

    @Test
    fun `refOku alan yok bozuk json veya bos pid de null dondurur`() {
        assertNull(EnvanterDriveHedefleri.refOku("""{"id":"p1","ad":"Deneme"}""", "p1"))
        assertNull(EnvanterDriveHedefleri.refOku("{bozuk json", "p1"))
        assertNull(EnvanterDriveHedefleri.refOku("", "p1"))
        assertNull(EnvanterDriveHedefleri.refOku(paylasimJson(), "   "))
        assertNull(EnvanterDriveHedefleri.refOku("""{"envanter_paylasim":{}}""", "p1"))
        assertNull(EnvanterDriveHedefleri.refOku("""{"envanter_paylasim":"metin"}""", "p1"))
        assertNull(EnvanterDriveHedefleri.refOku("""{"envanter_paylasim":null}""", "p1"))
    }

    @Test
    fun `refOku yalniz kok id varsa hedef uretmez ama kok adayini verir`() {
        val ref = EnvanterDriveHedefleri.refOku(paylasimJson(lab = null, proje = null), "p1")
        assertEquals(listOf("KOK1"), EnvanterDriveHedefleri.kokIdleri(listOf(ref!!)))
        assertTrue(EnvanterDriveHedefleri.paylasimHedefleri(listOf(ref)).isEmpty())
    }

    @Test
    fun `refOku bos id degerlerini bos stringe indirir`() {
        val ref = EnvanterDriveHedefleri.refOku(
            """{"envanter_paylasim":{"lab_klasor_id":"","proje_klasor_id":"","envanter_kok_id":""}}""",
            "p1",
        )
        assertNull(ref)
    }

    // ── paylasimHedefleri — kapsam eslesmesi ─────────────────────────────────

    @Test
    fun `paylasim hedefleri lab klasorune lab proje klasorune pid baglar`() {
        val hedefler = EnvanterDriveHedefleri.paylasimHedefleri(
            listOf(EnvanterPaylasimRef("p1", "LAB1", "PRJ1", "KOK1"))
        )
        assertEquals(
            listOf(EnvanterDriveHedef("LAB1", "lab"), EnvanterDriveHedef("PRJ1", "p1")),
            hedefler,
        )
    }

    @Test
    fun `paylasim hedefleri bos id leri atlar`() {
        val hedefler = EnvanterDriveHedefleri.paylasimHedefleri(
            listOf(
                EnvanterPaylasimRef("p1", labKlasorId = "", projeKlasorId = "PRJ1"),
                EnvanterPaylasimRef("p2", labKlasorId = "LAB2", projeKlasorId = ""),
            )
        )
        assertEquals(
            listOf(EnvanterDriveHedef("PRJ1", "p1"), EnvanterDriveHedef("LAB2", "lab")),
            hedefler,
        )
    }

    @Test
    fun `ayni klasor id ikinci projede tekrar eklenmez`() {
        val hedefler = EnvanterDriveHedefleri.paylasimHedefleri(
            listOf(
                EnvanterPaylasimRef("p1", "LAB1", "PRJ1", "KOK1"),
                EnvanterPaylasimRef("p2", "LAB1", "PRJ2", "KOK1"),
            )
        )
        assertEquals(
            listOf(
                EnvanterDriveHedef("LAB1", "lab"),
                EnvanterDriveHedef("PRJ1", "p1"),
                EnvanterDriveHedef("PRJ2", "p2"),
            ),
            hedefler,
        )
    }

    // ── kokIdleri / pushPlani ────────────────────────────────────────────────

    @Test
    fun `kokIdleri tekil ve ilk gecen aday once doner`() {
        val koklar = EnvanterDriveHedefleri.kokIdleri(
            listOf(
                EnvanterPaylasimRef("p1", envanterKokId = "K1"),
                EnvanterPaylasimRef("p2", envanterKokId = "K2"),
                EnvanterPaylasimRef("p3", envanterKokId = "K1"),
                EnvanterPaylasimRef("p4", envanterKokId = ""),
            )
        )
        assertEquals(listOf("K1", "K2"), koklar)
    }

    @Test
    fun `pushPlani kendi hedefleri once alir ayni parentta ilk kazanir`() {
        val plan = EnvanterDriveHedefleri.pushPlani(
            kendi = listOf(
                EnvanterDriveHedef("OWN_LAB", "lab"),
                EnvanterDriveHedef("OWN_P1", "p1"),
            ),
            paylasim = listOf(
                // kendi hedeflerle ayni klasor → ilk (kendi) kazanir (masadaki `gorulen`)
                EnvanterDriveHedef("OWN_LAB", "lab"),
                EnvanterDriveHedef("LABX", "lab"),
                EnvanterDriveHedef("PRJX", "p1"),
            ),
        )
        assertEquals(
            linkedMapOf(
                "OWN_LAB" to "lab",
                "OWN_P1" to "p1",
                "LABX" to "lab",
                "PRJX" to "p1",
            ),
            plan,
        )
    }

    @Test
    fun `pushPlani paylasimsiz yalniz kendi planini dondurur`() {
        val plan = EnvanterDriveHedefleri.pushPlani(
            kendi = listOf(EnvanterDriveHedef("OWN_LAB", "lab")),
            paylasim = emptyList(),
        )
        assertEquals(linkedMapOf("OWN_LAB" to "lab"), plan)
    }
}
