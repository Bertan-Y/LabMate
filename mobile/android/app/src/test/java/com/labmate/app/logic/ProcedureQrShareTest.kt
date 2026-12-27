package com.labmate.app.logic

import com.labmate.app.data.Ingredient
import com.labmate.app.data.Procedure
import com.labmate.app.data.ProcedureStep
import com.labmate.app.data.TimerStep
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class ProcedureQrShareTest {

    @Test
    fun `encodeProcedureUri ve decodeProcedureUri alan adsiz tam roundtrip yapar`() {
        val kaynak = Procedure(
            id = "proc-original-id",
            ad = "Tampon Hazırlama ve PCR",
            malzemeler = CopyOnWriteArrayList(
                listOf(
                    Ingredient(
                        isim = "Tris-HCl",
                        miktar = "50",
                        birim = "mM",
                        inventoryId = "env-local-123",
                        aciklama = "pH 8.0",
                        derisimBirimi = "mM",
                        hazirlamaHacmiMl = 250.0,
                        molAgirligi = 157.6
                    )
                )
            ),
            beklemeler = CopyOnWriteArrayList(
                listOf(TimerStep(label = "Denatürasyon", durationSeconds = 300))
            ),
            adimlar = "Adım 1\nAdım 2",
            protocolSteps = CopyOnWriteArrayList(
                listOf(
                    ProcedureStep(type = "ACTION", action = "Karışımı vorteksle", completedAt = "12:00:00"),
                    ProcedureStep(type = "WAIT", durationSeconds = 300, description = "İnkübasyon")
                )
            ),
            experimentId = "exp-local-999"
        )

        val uri = ProcedureQrShare.encodeProcedureUri(kaynak, "Genetik Projesi")
        assertTrue(uri.startsWith("labmate://procedure-import?v=1&d="))
        assertTrue(ProcedureQrShare.isProcedureQr(uri))

        val cozulmus = ProcedureQrShare.decodeProcedureUri(uri)
        assertNotNull(cozulmus)
        assertEquals("Tampon Hazırlama ve PCR", cozulmus!!.ad)
        assertNotEquals("proc-original-id", cozulmus.id)
        assertNull(cozulmus.experimentId)
        assertEquals("QR (Genetik Projesi)", cozulmus.sourceExperimentName)

        // Malzeme ve çözelti alanları korunmalı, yerel inventoryId temizlenmeli
        assertEquals(1, cozulmus.malzemeler.size)
        val malz = cozulmus.malzemeler.first()
        assertEquals("Tris-HCl", malz.isim)
        assertEquals("mM", malz.derisimBirimi)
        assertEquals(250.0, malz.hazirlamaHacmiMl ?: 0.0, 0.001)
        assertEquals(157.6, malz.molAgirligi ?: 0.0, 0.001)
        assertTrue(malz.inventoryId.isNullOrEmpty())

        // Adımlar korunmalı, completedAt sıfırlanmalı
        assertEquals(2, cozulmus.protocolSteps.size)
        assertNull(cozulmus.protocolSteps.first().completedAt)
    }

    @Test
    fun `gecersiz veya farkli uri null doner`() {
        assertFalse(ProcedureQrShare.isProcedureQr("labmate://project/123"))
        assertNull(ProcedureQrShare.decodeProcedureUri("labmate://project/123"))
        assertNull(ProcedureQrShare.decodeProcedureUri("labmate://procedure-import?v=1&d=bozuk_veri"))
    }
}
