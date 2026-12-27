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

class WidgetDeepLinkTest {

    private fun projeConGorev(id: String = "p1", gorevId: String = "g1") = Project(
        id = id,
        ad = "Proje",
        todoList = CopyOnWriteArrayList(listOf(TodoItem(id = gorevId, task = "Gorev")))
    )

    @Test
    fun bosExtraLarNullDoner() {
        assertNull(WidgetDeepLink.fromExtras(null, null, scan = false))
        assertNull(WidgetDeepLink.fromExtras("", "", scan = false))
    }

    @Test
    fun gecerliExtraLarLinkOlusturur() {
        val link = WidgetDeepLink.fromExtras("p1", "g1", scan = false)
        assertNotNull(link)
        assertEquals("p1", link!!.projeId)
        assertEquals("g1", link.gorevId)
        assertFalse(link.scan)
    }

    @Test
    fun scanExtraSiTekBasinaLinkOlusturur() {
        val link = WidgetDeepLink.fromExtras(null, null, scan = true)
        assertNotNull(link)
        assertTrue(link!!.scan)
        assertNull(link.projeId)
    }

    @Test
    fun gecersizKimlikExtraSiYokSayilir() {
        assertNull(WidgetDeepLink.fromExtras("../bozuk", null, scan = false))
        assertNull(WidgetDeepLink.fromExtras(null, "g1/2", scan = false))
        // gecersiz gorevId ayiklanir ama gecerli projeId korunur
        val link = WidgetDeepLink.fromExtras("p1", "g1/2", scan = false)
        assertNotNull(link)
        assertEquals("p1", link!!.projeId)
        assertNull(link.gorevId)
        // gecersiz projeId ayiklanir ama gecerli gorevId korunur
        val link2 = WidgetDeepLink.fromExtras("../bozuk", "g1", scan = false)
        assertNotNull(link2)
        assertNull(link2!!.projeId)
        assertEquals("g1", link2.gorevId)
    }

    @Test
    fun gecerliKimlikDogrulamasi() {
        assertTrue(WidgetDeepLink.gecerliKimlik("abc-123_x.y"))
        assertFalse(WidgetDeepLink.gecerliKimlik(""))
        assertFalse(WidgetDeepLink.gecerliKimlik(".."))
        assertFalse(WidgetDeepLink.gecerliKimlik("a..b"))
        assertFalse(WidgetDeepLink.gecerliKimlik("a/b"))
        assertFalse(WidgetDeepLink.gecerliKimlik("a".repeat(200)))
    }

    @Test
    fun gorevRotaCozumleyiciTodoRotasiDoner() {
        val link = WidgetDeepLink(projeId = "p1", gorevId = "g1")
        val rota = WidgetRoute.resolve(link, listOf(projeConGorev()))
        assertEquals("todo/p1/g1", rota)
    }

    @Test
    fun gorevYoksaProjeRotasiDoner() {
        val link = WidgetDeepLink(projeId = "p1", gorevId = "yok-boyle")
        val rota = WidgetRoute.resolve(link, listOf(projeConGorev()))
        assertEquals("project/p1", rota)
    }

    @Test
    fun sadeceProjeExtraSiProjeRotasiDoner() {
        val link = WidgetDeepLink(projeId = "p1")
        val rota = WidgetRoute.resolve(link, listOf(projeConGorev()))
        assertEquals("project/p1", rota)
    }

    @Test
    fun projeBulunamazsaNull() {
        val link = WidgetDeepLink(projeId = "p-yok")
        assertNull(WidgetRoute.resolve(link, listOf(projeConGorev())))
    }

    @Test
    fun scanIlkOkunabilirProjeyeYonlendirir() {
        val link = WidgetDeepLink(scan = true)
        val okunamayan = Project(id = "p-kilitli", ad = "Kilitli").apply { loadError = "x" }
        val rota = WidgetRoute.resolve(link, listOf(okunamayan, projeConGorev(id = "p-iyi")))
        assertEquals("project/p-iyi", rota)
    }

    @Test
    fun scanOkunabilirProjeYoksaNull() {
        val link = WidgetDeepLink(scan = true)
        val okunamayan = Project(id = "p-kilitli", ad = "Kilitli").apply { loadError = "x" }
        assertNull(WidgetRoute.resolve(link, listOf(okunamayan)))
    }
}
