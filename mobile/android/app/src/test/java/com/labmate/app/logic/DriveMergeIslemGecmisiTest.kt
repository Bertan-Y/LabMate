package com.labmate.app.logic

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FD-1b (Faz 19) — `DriveMerge` `islem_gecmisi` union testleri.
 *
 * Masaüstü `merge_project_data` (`core/drive.py:206-209`) alanı skaler/LWW
 * sayar; Android union portu iki tarafın kayıtlarını da korur.
 */
class DriveMergeIslemGecmisiTest {

    private val gson = Gson()

    private fun obj(json: String): JsonObject = gson.fromJson(json, JsonObject::class.java)

    private fun kayit(tarih: String, action: String, hash: String, detay: String = "D"): JsonObject =
        obj(
            """{"tarih":"$tarih","kim":"K","action":"$action","target":"T","detay":"$detay",""" +
                """"cihaz":"Bilgisayar","previousHash":"0000000000000000","currentHash":"$hash","isEmergency":false}"""
        )

    private fun arr(vararg kayitlar: JsonObject): JsonArray =
        JsonArray().apply { kayitlar.forEach { add(it) } }

    private fun JsonArray.hashler(): List<String> =
        map { it.asJsonObject.get("currentHash").asString }

    @Test
    fun islemGecmisiEntryKey_currentHashOncecelikli() {
        assertEquals("h1", DriveMerge.islemGecmisiEntryKey(kayit("01.01.2026 10:00:00", "A", "h1")))
    }

    @Test
    fun islemGecmisiEntryKey_currentHashYoksaIcerikHashi() {
        val ham = obj("""{"tarih":"01.01.2026 10:00:00","action":"A","detay":"D"}""")
        val beklenen = java.security.MessageDigest.getInstance("SHA-256")
            .digest("01.01.2026 10:00:00AD".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals(beklenen, DriveMerge.islemGecmisiEntryKey(ham))
    }

    @Test
    fun islemGecmisiEntryKey_gecersizGirdiNull() {
        assertNull(DriveMerge.islemGecmisiEntryKey(null))
        assertNull(DriveMerge.islemGecmisiEntryKey(obj("{}")))
    }

    @Test
    fun mergeIslemGecmisi_ayniHash_tekGirdi() {
        val ortak = kayit("01.01.2026 10:00:00", "A", "h-ortak")
        val base = arr(ortak)
        val other = arr(ortak.deepCopy())

        val birlesik = DriveMerge.mergeIslemGecmisi(base, other)
        assertEquals(1, birlesik.size())
        assertEquals(listOf("h-ortak"), birlesik.hashler())
    }

    @Test
    fun mergeIslemGecmisi_farkliHashler_korunur_siraBaseOnce() {
        val b1 = kayit("01.01.2026 10:00:00", "A", "h-b1")
        val b2 = kayit("01.01.2026 10:00:01", "B", "h-b2")
        val o1 = kayit("01.01.2026 11:00:00", "C", "h-o1")

        val birlesik = DriveMerge.mergeIslemGecmisi(arr(b1, b2), arr(o1))
        assertEquals(listOf("h-b1", "h-b2", "h-o1"), birlesik.hashler())
    }

    @Test
    fun mergeIslemGecmisi_kismiOverlap_tekrarEtsiz() {
        val ortak = kayit("01.01.2026 10:00:00", "A", "h-ortak")
        val base = arr(ortak, kayit("01.01.2026 10:00:01", "B", "h-b"))
        val other = arr(ortak.deepCopy(), kayit("01.01.2026 12:00:00", "C", "h-o"))

        val birlesik = DriveMerge.mergeIslemGecmisi(base, other)
        assertEquals(listOf("h-ortak", "h-b", "h-o"), birlesik.hashler())
    }

    @Test
    fun mergeProjectData_islemGecmisiUnion() {
        val base = obj(
            """{"ad":"Proje","islem_gecmisi":[
              |{"tarih":"01.01.2026 10:00:00","action":"A","detay":"D","currentHash":"h-a","previousHash":"0000000000000000"},
              |{"tarih":"01.01.2026 10:00:01","action":"B","detay":"D","currentHash":"h-b","previousHash":"h-a"}
              |]}""".trimMargin()
        )
        val other = obj(
            """{"ad":"Proje","islem_gecmisi":[
              |{"tarih":"01.01.2026 10:00:01","action":"B","detay":"D","currentHash":"h-b","previousHash":"h-a"},
              |{"tarih":"01.01.2026 11:00:00","action":"C","detay":"D","currentHash":"h-c","previousHash":"h-b"}
              |]}""".trimMargin()
        )

        val birlesik = DriveMerge.mergeProjectData(base, other)
        val dizi = birlesik.get("islem_gecmisi").asJsonArray
        assertEquals(listOf("h-a", "h-b", "h-c"), dizi.map { it.asJsonObject.get("currentHash").asString })
    }

    @Test
    fun mergeProjectData_islemGecmisiYoksaAlanEklenmez() {
        val birlesik = DriveMerge.mergeProjectData(obj("""{"ad":"P"}"""), obj("""{"ad":"P"}"""))
        assertFalse(birlesik.has("islem_gecmisi"))
    }

    @Test
    fun mergeProjectData_sadeceTaraflardaVarsaUnion() {
        val base = obj(
            """{"ad":"P","islem_gecmisi":[
              |{"tarih":"01.01.2026 10:00:00","action":"A","detay":"D","currentHash":"h-a"}
              |]}""".trimMargin()
        )
        val birlesik = DriveMerge.mergeProjectData(base, obj("""{"ad":"P"}"""))
        assertEquals(1, birlesik.get("islem_gecmisi").asJsonArray.size())

        val ters = DriveMerge.mergeProjectData(obj("""{"ad":"P"}"""), base)
        assertEquals(1, ters.get("islem_gecmisi").asJsonArray.size())
        assertTrue(ters.get("ad").asString == "P")
    }
}
