package com.labmate.app.ui.components

import com.labmate.app.data.Experiment
import com.labmate.app.data.Project
import com.labmate.app.data.SampleMaster
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class GlobalScannerHubTest {

    private val kan = SampleMaster(id = "s-1", description = "Kan Örneği", sampleCode = "A3F9")
    private val su = SampleMaster(id = "s-2", description = "Su Örneği", sampleCode = "B7K2")
    private val samples = listOf(kan, su)

    @Test
    fun `gecerli kod ile ornek bulunur`() {
        assertEquals(kan, ornekBul(samples, "A3F9"))
        assertEquals(su, ornekBul(samples, " b7k2 "))
    }

    @Test
    fun `id ile ornek bulunur`() {
        assertEquals(su, ornekBul(samples, "s-2"))
        assertEquals(kan, ornekBul(samples, "S-1"))
    }

    @Test
    fun `gecersiz kod ile ornek acilmaz`() {
        assertNull(ornekBul(samples, "ZZ99"))
        assertNull(ornekBul(samples, kan.id + "x"))
        assertNull(ornekBul(emptyList(), "A3F9"))
    }

    @Test
    fun `bos girdi ile ornek acilmaz`() {
        assertNull(ornekBul(samples, ""))
        assertNull(ornekBul(samples, "    "))
    }

    @Test
    fun `arama hatasi mesaji girdiye gore uretilir`() {
        assertEquals("Önce numune kodunu girin.", ornekAramaHatasi("  "))
        assertEquals("Numune bulunamadı: ZZ99", ornekAramaHatasi("  ZZ99 "))
    }

    private fun projectWith(vararg experiments: Experiment): Project =
        Project(ad = "Proje").also { it.experiments = CopyOnWriteArrayList(experiments.toList()) }

    @Test
    fun `bagli deney yoksa liste bos doner`() {
        val project = projectWith(Experiment(ad = "PCR", planlananBitis = "01.01.2026"))
        assertTrue(bagliDeneyKodlari(project, kan).isEmpty())
    }

    @Test
    fun `bagli deney global kod ile listelenir`() {
        val deney = Experiment(
            ad = "PCR",
            planlananBitis = "01.01.2026",
            sampleIds = CopyOnWriteArrayList(listOf(kan.id))
        )
        val project = projectWith(deney)

        assertEquals(listOf("PCR" to "A3F9"), bagliDeneyKodlari(project, kan))
    }

    @Test
    fun `deneye ozel kod global kodu ezer`() {
        val deney = Experiment(
            ad = "PCR",
            planlananBitis = "01.01.2026",
            sampleIds = CopyOnWriteArrayList(listOf(kan.id, su.id)),
            ornekKodlari = mutableMapOf(kan.id to "D7K2")
        )
        val project = projectWith(deney)

        assertEquals(
            listOf("PCR" to "D7K2", "PCR" to "B7K2"),
            bagliDeneyKodlari(project, kan) + bagliDeneyKodlari(project, su)
        )
    }

    @Test
    fun `diger ornege bagli deney listelenmez`() {
        val deney = Experiment(
            ad = "PCR",
            planlananBitis = "01.01.2026",
            sampleIds = CopyOnWriteArrayList(listOf(su.id))
        )
        val project = projectWith(deney)

        assertTrue(bagliDeneyKodlari(project, kan).isEmpty())
        assertEquals(listOf("PCR" to "B7K2"), bagliDeneyKodlari(project, su))
    }
}
