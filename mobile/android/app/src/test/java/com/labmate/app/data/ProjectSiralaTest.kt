package com.labmate.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectSiralaTest {

    private fun proje(id: String, baslangic: String, okunabilir: Boolean = true): Project =
        Project(id = id, ad = id, baslangic = baslangic).also {
            if (!okunabilir) it.loadError = "Veri Bozulması Hatası"
        }

    private fun ids(liste: List<Project>): List<String> = liste.map { it.id }

    @Test
    fun `iso baslangic epocha cevrilir`() {
        val birGunOnce = ProjeSirala.baslangicCoz("2024-03-15")
        val sonrasiGun = ProjeSirala.baslangicCoz("2024-03-16")

        assertNotNull(birGunOnce)
        assertNotNull(sonrasiGun)
        assertTrue(sonrasiGun!! > birGunOnce!!)
    }

    @Test
    fun `iso baslangic saat dakika ve saniye destekler`() {
        val erken = ProjeSirala.baslangicCoz("2024-03-15 09:30")
        val orta = ProjeSirala.baslangicCoz("2024-03-15T09:30:30")
        val gec = ProjeSirala.baslangicCoz("2024-03-15 09:30:59")

        assertNotNull(erken)
        assertNotNull(orta)
        assertNotNull(gec)
        assertTrue(orta!! > erken!!)
        assertTrue(gec!! > orta)
    }

    @Test
    fun `ddMMyyyy baslangic epocha cevrilir`() {
        val gecenYil = ProjeSirala.baslangicCoz("31.12.2023")
        val sabah = ProjeSirala.baslangicCoz("15.03.2024")
        val ogledenOnce = ProjeSirala.baslangicCoz("15.03.2024 09:30")
        val ogledenSonra = ProjeSirala.baslangicCoz("15.03.2024 14:30")

        assertNotNull(gecenYil)
        assertNotNull(sabah)
        assertNotNull(ogledenOnce)
        assertNotNull(ogledenSonra)
        assertTrue(sabah!! > gecenYil!!)
        assertTrue(ogledenOnce!! > sabah)
        assertTrue(ogledenSonra!! > ogledenOnce)
    }

    @Test
    fun `ayni gunun iki bicimi esit sayilir mtime belirler`() {
        assertEquals(
            ProjeSirala.baslangicCoz("2024-05-10"),
            ProjeSirala.baslangicCoz("10.05.2024")
        )

        val iso = proje("iso", "2024-05-10")
        val tr = proje("tr", "10.05.2024")
        val sonuc = ProjeSirala.sirala(
            listOf(ProjeSirala.Kayit(iso, 10L), ProjeSirala.Kayit(tr, 20L))
        )

        assertEquals(listOf("tr", "iso"), ids(sonuc))
    }

    @Test
    fun `karisik bicimler kronolojik azalan siralanir`() {
        val sonuc = ProjeSirala.projeSirala(
            listOf(
                proje("yilbasi", "31.12.2023 23:59"),
                proje("subat", "01.02.2024 10:00"),
                proje("ocak", "2024-01-05"),
                proje("mart", "2024-03-15")
            )
        )

        assertEquals(listOf("mart", "subat", "ocak", "yilbasi"), ids(sonuc))
    }

    @Test
    fun `gecersiz veya bos baslangic null doner`() {
        assertNull(ProjeSirala.baslangicCoz(null))
        assertNull(ProjeSirala.baslangicCoz(""))
        assertNull(ProjeSirala.baslangicCoz("   "))
        assertNull(ProjeSirala.baslangicCoz("baslangic yok"))
        assertNull(ProjeSirala.baslangicCoz("31.02.2024"))
        assertNull(ProjeSirala.baslangicCoz("2024-13-01"))
        assertNull(ProjeSirala.baslangicCoz("15.03.24"))
        assertNotNull(ProjeSirala.baslangicCoz("2024-03-15"))
    }

    @Test
    fun `gecersiz baslangic dosya mtime duser`() {
        val gecerli = proje("gecerli", "2024-01-01")
        val bozukGenc = proje("bozukGenc", "bozuk baslangic")
        val bosEski = proje("bosEski", "")

        val sonuc = ProjeSirala.sirala(
            listOf(
                ProjeSirala.Kayit(bosEski, 100L),
                ProjeSirala.Kayit(gecerli, 50L),
                ProjeSirala.Kayit(bozukGenc, 300L)
            )
        )

        assertEquals(listOf("gecerli", "bozukGenc", "bosEski"), ids(sonuc))
    }

    @Test
    fun `esit baslangicta dosya mtime azalan siralar`() {
        val eskiDosya = proje("eskiDosya", "10.05.2024 12:00")
        val yeniDosya = proje("yeniDosya", "10.05.2024 12:00")

        val sonuc = ProjeSirala.sirala(
            listOf(
                ProjeSirala.Kayit(eskiDosya, 100L),
                ProjeSirala.Kayit(yeniDosya, 500L)
            )
        )

        assertEquals(listOf("yeniDosya", "eskiDosya"), ids(sonuc))
    }

    @Test
    fun `okunamayan en yeni baslangic ve mtime ile bile en altta kalir`() {
        val kilitli = proje("kilitli", "31.12.2099 23:59", okunabilir = false)
        val yeni = proje("yeni", "01.01.2025")
        val eski = proje("eski", "01.01.2020")

        val sonuc = ProjeSirala.sirala(
            listOf(
                ProjeSirala.Kayit(kilitli, 9_999_999L),
                ProjeSirala.Kayit(eski, 0L),
                ProjeSirala.Kayit(yeni, 5L)
            )
        )

        assertEquals(listOf("yeni", "eski", "kilitli"), ids(sonuc))
    }

    @Test
    fun `okunamayanlar arasinda sira dosya mtime ile kurulur`() {
        val kilitMasaustu = proje("kilitMasaustu", "", okunabilir = false)
        val kirikJson = proje("kirikJson", "", okunabilir = false)

        val sonuc = ProjeSirala.sirala(
            listOf(
                ProjeSirala.Kayit(kirikJson, 10L),
                ProjeSirala.Kayit(kilitMasaustu, 90L)
            )
        )

        assertEquals(listOf("kilitMasaustu", "kirikJson"), ids(sonuc))
    }

    @Test
    fun `projeSirala esitlikte giris sirasini korur`() {
        val ilk = proje("ilk", "01.01.2024 08:00")
        val ikinci = proje("ikinci", "01.01.2024 08:00")

        val sonuc = ProjeSirala.projeSirala(listOf(ilk, ikinci))

        assertEquals(listOf("ilk", "ikinci"), ids(sonuc))
    }

    @Test
    fun `projeSirala okunamayanlari en alta indirir`() {
        val okunamayan = proje("okunamayan", "2025-06-01", okunabilir = false)
        val okunabilir = proje("okunabilir", "2019-06-01")

        val sonuc = ProjeSirala.projeSirala(listOf(okunamayan, okunabilir))

        assertEquals(listOf("okunabilir", "okunamayan"), ids(sonuc))
    }

    @Test
    fun `masaustu sirasi ornegi yeniden uretilir`() {
        val a = proje("a", "2024-08-20")
        val b = proje("b", "15.09.2024 10:00")
        val c = proje("c", "2023-11-05")
        val d = proje("d", "bozuk", okunabilir = false)

        val sonuc = ProjeSirala.sirala(
            listOf(
                ProjeSirala.Kayit(c, 1_000L),
                ProjeSirala.Kayit(d, 5_000L),
                ProjeSirala.Kayit(a, 3_000L),
                ProjeSirala.Kayit(b, 2_000L)
            )
        )

        assertEquals(listOf("b", "a", "c", "d"), ids(sonuc))
    }
}
