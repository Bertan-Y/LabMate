package com.labmate.app.ui.screens

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ProcedureScreen ekranı Compose olduğu için kaynak denetimiyle davranışın
 * varlığı doğrulanır (ProcedureShareTest'teki desen ile).
 */
class ProcedureScreenOzellikTest {

    private fun ekranKaynagi(): String {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "app/build.gradle.kts").exists() &&
            !File(dir, "app/build.gradle").exists()
        ) {
            dir = dir.parentFile
        }
        checkNotNull(dir) { "modül kökü bulunamadı" }
        return File(dir, "app/src/main/java/com/labmate/app/ui/screens/ProcedureScreen.kt").readText()
    }

    @Test
    fun `yurutme bitisinde stok dusum onayi sorulur`() {
        val kaynak = ekranKaynagi()

        assertTrue(kaynak.contains("Kullanılan malzemeler stoktan düşülsün mü?"))
        assertTrue(kaynak.contains("fun protokolBitti()"))
        assertTrue(kaynak.contains("stokDusOnayiBekle = true"))
        assertTrue(kaynak.contains("fun stokDus("))
        assertTrue(kaynak.contains("stokDus()"))
    }

    @Test
    fun `malzeme satirinda duzenleme aciklama ve ornek gosterimi var`() {
        val kaynak = ekranKaynagi()

        assertTrue(kaynak.contains("duzenlenecekMalzemeIndex = index"))
        assertTrue(kaynak.contains("malzemeListesiniGuncelle("))
        assertTrue(kaynak.contains("FontStyle.Italic"))
        assertTrue(kaynak.contains("Biyolojik Örnekler"))
        assertTrue(kaynak.contains("Malzemeyi Düzenle"))
    }
}
