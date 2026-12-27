package com.labmate.app.widget

import com.labmate.app.data.Project
import com.labmate.app.data.TodoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class WidgetCacheTest {

    private fun gorev(
        id: String = "g1",
        task: String = "Gorev",
        done: Boolean = false,
        date: String = "01.10.2026",
        dueDate: String? = null,
        assignee: String = "Araştırmacı",
        assignedTo: List<String> = emptyList()
    ) = TodoItem(
        id = id,
        task = task,
        done = done,
        date = date,
        dueDate = dueDate,
        assignee = assignee,
        assignedTo = CopyOnWriteArrayList(assignedTo)
    )

    private fun proje(
        id: String = "p1",
        ad: String = "Proje",
        gorevler: List<TodoItem> = emptyList()
    ) = Project(
        id = id,
        ad = ad,
        todoList = CopyOnWriteArrayList(gorevler)
    ).apply { loadError = null }

    private fun okunamayanProje(id: String = "pX", ad: String = "Kilitli") =
        Project(id = id, ad = ad).apply { loadError = "okunamadi" }

    @Test
    fun serilestirCozRoundTripAlanlariKorur() {
        val veri = WidgetCacheData(
            gorevler = listOf(
                WidgetGorev("g1", "Deneyi baslat", "Proje A", "p1", "20.10.2026", false, "Ali")
            ),
            projeler = listOf(WidgetProje("p1", "Proje A")),
            sonGuncelleme = "2026-10-16T10:00:00Z"
        )
        val geri = WidgetCache.coz(WidgetCache.serilestir(veri))
        assertNotNull(geri)
        assertEquals(veri, geri)
    }

    @Test
    fun cozGecersizJsonNullDoner() {
        assertNull(WidgetCache.coz("{bozuk"))
        assertNull(WidgetCache.coz(""))
        assertNull(WidgetCache.coz(null))
    }

    @Test
    fun buildOkunmayanProjeyiAtlar() {
        val veri = WidgetCache.build(
            listOf(okunamayanProje(), proje(id = "p1", ad = "Iyi", gorevler = listOf(gorev()))),
            "a@x.com"
        )
        assertEquals(listOf("p1"), veri.projeler.map { it.id })
        assertEquals(1, veri.gorevler.size)
    }

    @Test
    fun buildTamamlananGorevleriSaklarAncakWidgetGorevleriElemer() {
        val veri = WidgetCache.build(
            listOf(
                proje(
                    gorevler = listOf(
                        gorev(id = "acik", done = false),
                        gorev(id = "bitmis", done = true)
                    )
                )
            ),
            null
        )
        assertEquals(2, veri.gorevler.size)
        val gorunen = WidgetCache.widgetGorevleri(veri)
        assertEquals(listOf("acik"), gorunen.map { it.gorevId })
    }

    @Test
    fun buildVarsayilanAssigneeHerkeseAcikGorevleriDahilEder() {
        val veri = WidgetCache.build(
            listOf(proje(gorevler = listOf(gorev(assignee = "Araştırmacı", assignedTo = emptyList())))),
            "a@x.com"
        )
        assertEquals(1, veri.gorevler.size)
    }

    @Test
    fun buildAtanmamisAssigneeBosGorevleriDahilEder() {
        val veri = WidgetCache.build(
            listOf(proje(gorevler = listOf(gorev(assignee = "", assignedTo = emptyList())))),
            "a@x.com"
        )
        assertEquals(1, veri.gorevler.size)
    }

    @Test
    fun buildAssignedToDaKullaniciEpostasiGecenGorevleriDahilEder() {
        val veri = WidgetCache.build(
            listOf(
                proje(
                    gorevler = listOf(
                        gorev(assignee = "Ali", assignedTo = listOf("a@x.com", "b@y.com"))
                    )
                )
            ),
            "a@x.com"
        )
        assertEquals(1, veri.gorevler.size)
    }

    @Test
    fun buildBaskaKisiyeAtanmisGorevleriElemer() {
        val veri = WidgetCache.build(
            listOf(
                proje(
                    gorevler = listOf(
                        gorev(assignee = "Ali Veli", assignedTo = listOf("veli@y.com"))
                    )
                )
            ),
            "a@x.com"
        )
        assertEquals(0, veri.gorevler.size)
    }

    @Test
    fun widgetGorevleriBitisTarihineGoreSiralarTarihsizEnSona() {
        val veri = WidgetCacheData(
            gorevler = listOf(
                WidgetGorev("g-gec", "Gec", "P", "p", "20.10.2026", false, ""),
                WidgetGorev("g-yok", "Tarihsiz", "P", "p", null, false, ""),
                WidgetGorev("g-erken", "Erken", "P", "p", "01.10.2026", false, ""),
                WidgetGorev("g-orta", "Orta", "P", "p", "15.10.2026", false, ""),
                WidgetGorev("g-bitmis", "Bitmis", "P", "p", "05.10.2026", true, "")
            ),
            projeler = emptyList(),
            sonGuncelleme = ""
        )
        val sirali = WidgetCache.widgetGorevleri(veri)
        assertEquals(
            listOf("g-erken", "g-orta", "g-gec", "g-yok"),
            sirali.map { it.gorevId }
        )
    }

    @Test
    fun widgetGorevleriDortSatirSiniriEnErkenDortuGosterir() {
        val gorevler = (1..7).map { i ->
            WidgetGorev("g$i", "Gorev$i", "P", "p", "0$i.10.2026", false, "")
        }
        val veri = WidgetCacheData(gorevler, emptyList(), "")
        val ilkDort = WidgetCache.widgetGorevleri(veri).take(WidgetCache.VARSAYILAN_SATIR)
        assertEquals(WidgetCache.VARSAYILAN_SATIR, ilkDort.size)
        assertEquals(listOf("g1", "g2", "g3", "g4"), ilkDort.map { it.gorevId })
    }

    @Test
    fun widgetProjeleriOkunabilirListeyiOlduguGibiDonderir() {
        val veri = WidgetCacheData(
            gorevler = emptyList(),
            projeler = listOf(WidgetProje("p1", "A"), WidgetProje("p2", "B")),
            sonGuncelleme = ""
        )
        assertEquals(listOf("p1", "p2"), WidgetCache.widgetProjeleri(veri).map { it.id })
    }

    @Test
    fun yazIcerikOkuIcerikDosyaSistemiYokkenSessizceAtlar() {
        val context = io.mockk.mockk<android.content.Context>(relaxed = true)
        WidgetCache.yazIcerik(context, WidgetCacheData())
        assertNull(WidgetCache.okuIcerik(context))
    }

    @Test
    fun banaAitMiEpostaIleEslesir() {
        val g = gorev(assignee = "a@x.com", assignedTo = listOf("a@x.com"))
        assertTrue(WidgetCache.banaAitMi(g, "Ali", "a@x.com"))
    }

    @Test
    fun banaAitMiKendiAdimIleEslesir() {
        val g = gorev(assignee = "Ali", assignedTo = listOf("Ali"))
        assertTrue(WidgetCache.banaAitMi(g, "Ali", "a@x.com"))
    }

    @Test
    fun banaAitMiAtanmamisGoreviKabulEder() {
        val g = gorev(assignee = "Araştırmacı", assignedTo = emptyList())
        assertTrue(WidgetCache.banaAitMi(g, "Ali", "a@x.com"))
    }

    @Test
    fun banaAitMiBaskaKisiyiReddeder() {
        val g = gorev(assignee = "Veli Yilmaz", assignedTo = listOf("Veli Yilmaz"))
        assertFalse(WidgetCache.banaAitMi(g, "Ali", "a@x.com"))
    }

    @Test
    fun hizliHesapWidgetDeepLinkProjeyeSokmadanDogrudanHesapSihirbaziniAcar() {
        val link = WidgetDeepLink.fromExtras(projeId = null, gorevId = null, scan = false, calc = true)
        assertNotNull(link)
        assertTrue(link!!.calc)
        val rota = WidgetRoute.resolve(
            link,
            listOf(okunamayanProje("pX", "Kilitli"), proje(id = "p1", ad = "Açık Proje"))
        )
        assertNull(rota)
    }

    @Test
    fun hizliZamanlayiciOlusturDeepLinkProjedenBagimsizCalisir() {
        val link = WidgetDeepLink.fromExtras(
            projeId = null,
            gorevId = null,
            scan = false,
            calc = false,
            timerCreate = true
        )
        assertNotNull(link)
        assertTrue(link!!.timerCreate)
        val rota = WidgetRoute.resolve(
            link,
            listOf(proje(id = "p1", ad = "Açık Proje"))
        )
        assertNull(rota)
    }

    @Test
    fun bugunWidgetYalnizcaKullaniciyaAtanmisDeneyProgramlariniDondururNormalGorevleriGizler() {
        val veri = WidgetCacheData(
            gorevler = listOf(
                WidgetGorev(
                    gorevId = "normal-todo",
                    gorevAdi = "Laboratuvar temizligi",
                    projeAdi = "Proje A",
                    projeId = "p1",
                    bitisTarihi = "28.10.2026",
                    tamamlandi = false,
                    atanan = "Ali",
                    experimentId = null
                ),
                WidgetGorev(
                    gorevId = "exp-plan-1",
                    gorevAdi = "Hücre pasajlama",
                    projeAdi = "Proje A",
                    projeId = "p1",
                    bitisTarihi = "28.10.2026",
                    tamamlandi = false,
                    atanan = "Ali",
                    experimentId = "exp_1",
                    deneyAdi = "HeLa Deneyi"
                ),
                WidgetGorev(
                    gorevId = "exp-plan-bitmis",
                    gorevAdi = "Besiyeri hazırlığı",
                    projeAdi = "Proje A",
                    projeId = "p1",
                    bitisTarihi = "28.10.2026",
                    tamamlandi = true,
                    atanan = "Ali",
                    experimentId = "exp_1",
                    deneyAdi = "HeLa Deneyi"
                )
            ),
            projeler = listOf(WidgetProje("p1", "Proje A")),
            sonGuncelleme = ""
        )

        val bugunDeneyProgramlari = WidgetCache.widgetDeneyProgramlari(
            veri,
            java.time.LocalDate.of(2026, 10, 28)
        )
        assertEquals(listOf("exp-plan-1"), bugunDeneyProgramlari.map { it.gorevId })
    }
}
