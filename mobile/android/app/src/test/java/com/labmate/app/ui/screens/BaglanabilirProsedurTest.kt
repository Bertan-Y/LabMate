package com.labmate.app.ui.screens

import com.labmate.app.data.Procedure
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Madde 12 — Bağlama listesi: evrensel + deneğe özel prosedürler gelir,
 * deneye zaten bağlı olanlar hariç tutulur.
 */
class BaglanabilirProsedurTest {

    private fun proc(id: String, experimentId: String?, ad: String = "P-$id") =
        Procedure(id = id, ad = ad, experimentId = experimentId)

    @Test
    fun `evrensel ve denege ozel prosedurler baglamaya gelir baglilar haric`() {
        val prosedurler = listOf(
            proc("evrensel", null),
            proc("bu-deney", "d1"),
            proc("diger-deney", "d2"),
            proc("bagli", "d1")
        )

        val sonuc = baglanabilirProsedurler(prosedurler, "d1", listOf("bagli"))

        assertEquals(listOf("evrensel", "bu-deney"), sonuc.map { it.id })
    }

    @Test
    fun `hepsi baska deneye bagliysa veya bagliysa liste bos kalir`() {
        val prosedurler = listOf(proc("baska-deney", "d2"), proc("bagli", "d1"))

        assertEquals(0, baglanabilirProsedurler(prosedurler, "d1", listOf("bagli")).size)
        assertEquals(0, baglanabilirProsedurler(emptyList(), "d1", emptyList()).size)
    }

    @Test
    fun `bagli id birden fazlaysa hepsi dislanir`() {
        // p1 deneğe zaten bağlı, p3 ise evrensel olup bu deneye çoktan bağlanmış
        val prosedurler = listOf(proc("p1", "d1"), proc("p2", null), proc("p3", null))

        val sonuc = baglanabilirProsedurler(prosedurler, "d1", listOf("p1", "p3"))

        assertEquals(listOf("p2"), sonuc.map { it.id })
    }
}
