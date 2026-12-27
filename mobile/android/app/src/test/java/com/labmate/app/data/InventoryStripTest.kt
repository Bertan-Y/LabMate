package com.labmate.app.data

import com.google.gson.Gson
import com.google.gson.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 4b — proje JSON'undaki eski `inventory[]` alaninin yazim sirasinda
 * kaldirilmasi (masaustu `ensure_migrated` / `envanter_store.py:629-630`).
 */
class InventoryStripTest {

    private val gson = Gson()

    private fun ham(p: Project) = gson.toJsonTree(p).asJsonObject

    @Test
    fun `envanterMigrated true iken inventory anahtari yazilmaz`() {
        val p = Project(ad = "A", envanterMigrated = true)
        p.inventory.add(InventoryItem(name = "Etanol", currentAmount = 100.0, unit = "mL"))

        val out = stripMigratedInventory(p, ham(p))

        assertFalse(out.has("inventory"))
        assertTrue(out.get("envanter_migrated").asBoolean)
        // Bellek ici liste dokunulmaz (salt-okunur audit tuketicileri).
        assertEquals(1, p.inventory.size)
    }

    @Test
    fun `envanterMigrated false iken inventory anahtari korunur`() {
        val p = Project(ad = "B", envanterMigrated = false)
        p.inventory.add(InventoryItem(name = "Metanol", currentAmount = 50.0, unit = "mL"))

        val out = stripMigratedInventory(p, ham(p))

        assertTrue(out.has("inventory"))
        assertEquals(1, out.getAsJsonArray("inventory").size())
        assertFalse(out.get("envanter_migrated").asBoolean)
    }

    @Test
    fun `migrated ve bos liste ayni anda silinir`() {
        val p = Project(ad = "C", envanterMigrated = true)

        val out = stripMigratedInventory(p, ham(p))

        assertFalse(out.has("inventory"))
        assertTrue(p.inventory.isEmpty())
    }

    @Test
    fun `strip sonrasi bilinen alanlar ve bilinmeyen extras korunur`() {
        val p = Project(ad = "D", envanterMigrated = true)
        p.setExtra("masaustu_alani", JsonPrimitive("deger"))
        p.inventory.add(InventoryItem(name = "Aseton", currentAmount = 10.0, unit = "L"))

        val out = stripMigratedInventory(p, mergeUnknownFields(p, ham(p)))

        assertFalse(out.has("inventory"))
        assertEquals("D", out.get("ad").asString)
        assertTrue(out.get("envanter_migrated").asBoolean)
        assertTrue(out.has("masaustu_alani"))
        assertEquals("deger", out.get("masaustu_alani").asString)
    }

    @Test
    fun `farkli proje id si icin extras cakismasi olmaz`() {
        val a = Project(ad = "A", envanterMigrated = true)
        a.setExtra("yalniz_a", JsonPrimitive(1))
        val b = Project(ad = "B", envanterMigrated = true)
        b.setExtra("yalniz_b", JsonPrimitive(2))
        assertNotEquals(a.id, b.id)

        val outA = stripMigratedInventory(a, mergeUnknownFields(a, ham(a)))
        val outB = stripMigratedInventory(b, mergeUnknownFields(b, ham(b)))

        assertTrue(outA.has("yalniz_a"))
        assertFalse(outA.has("yalniz_b"))
        assertTrue(outB.has("yalniz_b"))
        assertFalse(outB.has("yalniz_a"))
    }

    @Test
    fun `sadece kendi projesinin inventory si strip edilir`() {
        val a = Project(ad = "A", envanterMigrated = true)
        val b = Project(ad = "B", envanterMigrated = false)
        b.inventory.add(InventoryItem(name = "Sodyum Klorur", currentAmount = 250.0, unit = "g"))

        val outA = stripMigratedInventory(a, ham(a))
        val outB = stripMigratedInventory(b, ham(b))

        assertFalse(outA.has("inventory"))
        assertTrue(outB.has("inventory"))
        assertEquals(1, outB.getAsJsonArray("inventory").size())
    }
}
