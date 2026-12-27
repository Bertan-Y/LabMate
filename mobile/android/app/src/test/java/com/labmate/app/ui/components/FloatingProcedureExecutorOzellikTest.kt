package com.labmate.app.ui.components

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Madde 4-5 — yürütücü etkileşimi Compose olduğu için kaynak denetimiyle
 * davranışın varlığı doğrulanır (ProcedureScreenOzellikTest'teki desen).
 */
class FloatingProcedureExecutorOzellikTest {

    private fun modulKoku(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "app/build.gradle.kts").exists() &&
            !File(dir, "app/build.gradle").exists()
        ) {
            dir = dir.parentFile
        }
        checkNotNull(dir) { "modül kökü bulunamadı" }
        return dir
    }

    private fun kaynak(yol: String): String = File(modulKoku(), yol).readText()

    @Test
    fun `madde 4a surukleme korunur`() {
        val kaynak = kaynak("app/src/main/java/com/labmate/app/ui/components/FloatingProcedureExecutor.kt")

        assertTrue(kaynak.contains("detectDragGestures"))
        assertTrue(kaynak.contains("onOffsetChange"))
    }

    @Test
    fun `madde 4b coklu hedef secici secimi gorsel ve onay butonu var`() {
        val kaynak = kaynak("app/src/main/java/com/labmate/app/ui/components/FloatingProcedureExecutor.kt")

        assertTrue(kaynak.contains("private fun CokluHedefSecici("))
        assertTrue("seçim görsel ayrılmalı", kaynak.contains("MaterialTheme.colorScheme.primaryContainer"))
        assertTrue(kaynak.contains("Icons.Rounded.CheckCircle"))
        assertTrue("onay butonu olmalı", kaynak.contains("Hedefe Ekle"))
        assertTrue("ekleme çoklu hedefe yazmalı", kaynak.contains("fun eklemeTamamla()"))
        assertTrue(kaynak.contains("onEntryYaz(secim"))
    }

    @Test
    fun `madde 5b olcum akisi kisayol ve serbest giris var`() {
        val kaynak = kaynak("app/src/main/java/com/labmate/app/ui/components/FloatingProcedureExecutor.kt")

        assertTrue(kaynak.contains("SetupIcerikMantik.OLCUM_KISAYOLLARI"))
        assertTrue(kaynak.contains("fun olcumKaydet("))
        assertTrue(kaynak.contains("onOlcumYaz(kayit)"))
        assertTrue("serbest giriş dialogu olmalı", kaynak.contains("Serbest Ölçüm"))
        assertTrue("tüm hedefler işlenince adım tamamlanmalı", kaynak.contains("it in islenenOlcumHedefleri"))
        assertTrue(kaynak.contains("olcumGirisAsamasi = true"))
    }

    @Test
    fun `madde 5c ekran olcum yazimini viewmodel olcumEkleye baglar`() {
        val kaynak = kaynak("app/src/main/java/com/labmate/app/ui/screens/ExperimentDetailScreen.kt")

        assertTrue(kaynak.contains("viewModel.olcumEkle("))
        assertTrue(kaynak.contains("hedefler = yurutucuHedefler"))
        assertTrue(kaynak.contains("onOlcumYaz"))
        assertTrue("popup ölçüm bölümü bağlı olmalı", kaynak.contains("OlcumBolumu("))
        assertTrue("düzenek özeti ölçümleri çizmeli", kaynak.contains("OlcumOzetiKarti("))
    }
}
