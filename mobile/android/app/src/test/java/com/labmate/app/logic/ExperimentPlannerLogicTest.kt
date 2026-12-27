package com.labmate.app.logic

import com.labmate.app.data.Experiment
import com.labmate.app.data.TodoItem
import com.labmate.app.data.normalize
import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList

class ExperimentPlannerLogicTest {

    @Test
    fun `haftaBasiPazartesi her zaman Pazartesi doner ve 7 gun uretilir`() {
        val carsamba = LocalDate.of(2026, 10, 28)
        val pazartesi = ExperimentPlannerLogic.haftaBasiPazartesi(carsamba)
        assertEquals(DayOfWeek.MONDAY, pazartesi.dayOfWeek)
        assertEquals(LocalDate.of(2026, 10, 26), pazartesi)

        val gunler = ExperimentPlannerLogic.haftaninGunleri(pazartesi)
        assertEquals(7, gunler.size)
        assertEquals(DayOfWeek.MONDAY, gunler.first().dayOfWeek)
        assertEquals(DayOfWeek.SUNDAY, gunler.last().dayOfWeek)
    }

    @Test
    fun `sadece atanan arastirmaci gorevi tamamlayabilir veya iptal edebilir`() {
        val gorev = TodoItem(
            id = "t1",
            task = "PCR Hazırlığı",
            experimentId = "exp1",
            planDate = "28.10.2026",
            dueDate = "28.10.2026",
            createdBy = "Prof. Dr. Ayşe Yılmaz",
            assignee = "Dr. Bertan",
            assignedTo = CopyOnWriteArrayList(listOf("Dr. Bertan"))
        )

        // Atanmayan kişi (oluşturan olsa bile) tamamlayamaz veya iptal edemez
        assertFalse(ExperimentPlannerLogic.atananArastirmaciMi(gorev, "Ayşe Yılmaz", "ayse@lab.edu"))
        assertNull(ExperimentPlannerLogic.goreviTamamla(gorev, "Ayşe Yılmaz", "ayse@lab.edu"))
        assertNull(ExperimentPlannerLogic.goreviIptalEt(gorev, "Ayşe Yılmaz", "ayse@lab.edu"))

        // Atanan araştırmacı (ünvan fark etmeksizin) tamamlayabilir ve iptal edebilir
        assertTrue(ExperimentPlannerLogic.atananArastirmaciMi(gorev, "Bertan", "bertan@lab.edu"))
        val tamamlanan = ExperimentPlannerLogic.goreviTamamla(gorev, "Bertan", "bertan@lab.edu")
        assertNotNull(tamamlanan)
        assertTrue(tamamlanan!!.done)
        assertEquals(ExperimentPlannerLogic.STATUS_DONE, tamamlanan.taskStatus)

        val iptalEdilen = ExperimentPlannerLogic.goreviIptalEt(gorev, "Bertan", "bertan@lab.edu")
        assertNotNull(iptalEdilen)
        assertFalse(iptalEdilen!!.done)
        assertEquals(ExperimentPlannerLogic.STATUS_CANCELLED, iptalEdilen.taskStatus)
    }

    @Test
    fun `erteleme onaycisi deney sorumlusu varsa o yoksa olusturan kisidir`() {
        val gorev = TodoItem(
            id = "t2",
            task = "Jel Elektroforezi",
            experimentId = "exp1",
            planDate = "28.10.2026",
            dueDate = "28.10.2026",
            createdBy = "Zeynep Kaya",
            assignedTo = CopyOnWriteArrayList(listOf("Bertan"))
        )

        val deneySorumluVar = Experiment(
            id = "exp1",
            ad = "Deney 1",
            planlananBitis = "01.11.2026",
            sorumlu = "Dr. Ahmet Demir"
        )
        val deneySorumluYok = Experiment(
            id = "exp1",
            ad = "Deney 1",
            planlananBitis = "01.11.2026",
            sorumlu = null
        )

        assertEquals(
            "Dr. Ahmet Demir",
            ExperimentPlannerLogic.ertelemeOnaycisiBelirle(deneySorumluVar, gorev)
        )
        assertEquals(
            "Zeynep Kaya",
            ExperimentPlannerLogic.ertelemeOnaycisiBelirle(deneySorumluYok, gorev)
        )
    }

    @Test
    fun `erteleme talebi onaylaninca yeni tarihe tasinir reddedilince eski tarihte kalir`() {
        val gorev = TodoItem(
            id = "t3",
            task = "Spektrofotometre Ölçümü",
            experimentId = "exp1",
            planDate = "28.10.2026",
            dueDate = "28.10.2026",
            createdBy = "Zeynep Kaya",
            assignedTo = CopyOnWriteArrayList(listOf("Bertan"))
        )
        val deney = Experiment(id = "exp1", ad = "Deney 1", planlananBitis = "01.11.2026", sorumlu = "Ahmet Demir")

        // 1. Atanan araştırmacı erteleme talebi oluşturur
        val talepEdilmis = ExperimentPlannerLogic.ertelemeTalebiOlustur(
            todo = gorev,
            experiment = deney,
            yeniTarih = "30.10.2026",
            neden = "Cihaz kalibrasyonda",
            talepEdenAd = "Bertan"
        )
        assertNotNull(talepEdilmis)
        assertEquals(ExperimentPlannerLogic.STATUS_POSTPONE_PENDING, talepEdilmis!!.taskStatus)
        assertEquals("Ahmet Demir", talepEdilmis.postponeRequest?.approver)
        assertEquals("28.10.2026", talepEdilmis.planDate) // Henüz onaylanmadı, eski tarihte

        // 2. Yetkisiz kişi onaylayamaz
        assertNull(
            ExperimentPlannerLogic.ertelemeKarariVer(
                todo = talepEdilmis,
                experiment = deney,
                onaylandi = true,
                kararVerenAd = "Bertan"
            )
        )

        // 3. Reddedildiğinde eski tarihte (28.10.2026) kalır ve durum PLANNED olur
        val reddedilmis = ExperimentPlannerLogic.ertelemeKarariVer(
            todo = talepEdilmis,
            experiment = deney,
            onaylandi = false,
            kararVerenAd = "Dr. Ahmet Demir"
        )
        assertNotNull(reddedilmis)
        assertEquals(ExperimentPlannerLogic.STATUS_PLANNED, reddedilmis!!.taskStatus)
        assertEquals("28.10.2026", reddedilmis.planDate)
        assertEquals("28.10.2026", reddedilmis.dueDate)
        assertEquals(ExperimentPlannerLogic.POSTPONE_REJECTED, reddedilmis.postponeRequest?.status)

        // 4. Onaylandığında yeni tarihe (30.10.2026) taşınır
        val onaylanmis = ExperimentPlannerLogic.ertelemeKarariVer(
            todo = talepEdilmis,
            experiment = deney,
            onaylandi = true,
            kararVerenAd = "Ahmet Demir"
        )
        assertNotNull(onaylanmis)
        assertEquals(ExperimentPlannerLogic.STATUS_PLANNED, onaylanmis!!.taskStatus)
        assertEquals("30.10.2026", onaylanmis.planDate)
        assertEquals("30.10.2026", onaylanmis.dueDate)
        assertEquals(ExperimentPlannerLogic.POSTPONE_APPROVED, onaylanmis.postponeRequest?.status)
    }

    @Test
    fun `masaustu JSON uzerinden okunan eksik alanli deney normalize sonrasinda null icermez`() {
        val rawJson = """
            {
              "id": "p1",
              "ad": "Masaüstü Projesi",
              "deneyler": [
                {
                  "id": "8e3c4d5f6a7b",
                  "ad": "Astar Taraması",
                  "planlananBitis": "20.10.2026",
                  "arastirmacilar": ["Elif Demir", "Kerem Aydın"]
                }
              ]
            }
        """.trimIndent()

        val tree = com.google.gson.JsonParser.parseString(rawJson).asJsonObject
        com.labmate.app.data.DesktopBridge.preParseNormalize(tree)
        val project = com.google.gson.Gson().fromJson(tree, com.labmate.app.data.Project::class.java).normalize()

        assertEquals(1, project.experiments.size)
        val exp = project.experiments.first()
        assertNotNull(exp.id)
        assertNotNull(exp.ad)
        assertNotNull(exp.baslangicZamani)
        assertNotNull(exp.planlananBitis)
        assertNotNull(exp.durum)
        assertNotNull(exp.arastirmacilar)
        assertNotNull(exp.sampleIds)
        assertNotNull(exp.procedureIds)
        assertNotNull(exp.setupIds)
        assertNotNull(exp.sapmalar)
    }
}
