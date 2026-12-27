package com.labmate.app.logic

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

class DriveMergeEdgeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val gson = Gson()

    private fun obj(json: String): JsonObject = gson.fromJson(json, JsonObject::class.java)

    private fun arr(json: String): JsonArray = gson.fromJson(json, JsonArray::class.java)

    private val referans: Long = Instant.parse("2026-01-02T10:00:00Z").toEpochMilli()


    @Test
    fun `mergeProjectData null girdilerle bos proje uretir`() {
        val merged = DriveMerge.mergeProjectData(null, null)

        assertEquals(3, merged.size())
        assertTrue(merged.get("dosyalar").isJsonArray)
        assertEquals(0, merged.get("dosyalar").asJsonArray.size())
        assertTrue(merged.get("todo_list").isJsonArray)
        assertEquals(0, merged.get("todo_list").asJsonArray.size())
        assertTrue(merged.get("deleted_todo_ids").isJsonArray)
        assertEquals(0, merged.get("deleted_todo_ids").asJsonArray.size())
        assertFalse(merged.has("ad"))
    }

    @Test
    fun `mergeProjectData tek taraf null digeri veri tutar`() {
        val remote = obj("""{"id":"p1","ad":"Uzak","dosyalar":[{"id":"f1","name":"a.txt"}]}""")

        val pull = DriveMerge.mergeProjectData(remote, null)
        val push = DriveMerge.mergeProjectData(null, remote)

        assertEquals("Uzak", pull.get("ad").asString)
        assertEquals(1, pull.get("dosyalar").asJsonArray.size())
        assertEquals("Uzak", push.get("ad").asString)
        assertEquals(1, push.get("dosyalar").asJsonArray.size())
        assertEquals(0, pull.get("todo_list").asJsonArray.size())
        assertEquals(0, push.get("deleted_todo_ids").asJsonArray.size())
    }


    @Test
    fun `ozel alanlar her zaman diziye donusur asla metin olarak sizmaz`() {
        val base = obj(
            """{"id":"p1","ad":"A","dosyalar":"bozuk","todo_list":"bozuk",""" +
                """"deleted_todo_ids":"bozuk"}""",
        )
        val other = obj(
            """{"id":"p1","ad":"B","dosyalar":[{"id":"f1","name":"x.txt"}],""" +
                """"todo_list":[{"id":"t1","task":"g"}],"deleted_todo_ids":["t1"]}""",
        )

        val merged = DriveMerge.mergeProjectData(base, other)

        assertFalse(merged.get("dosyalar").isJsonPrimitive)
        assertFalse(merged.get("todo_list").isJsonPrimitive)
        assertFalse(merged.get("deleted_todo_ids").isJsonPrimitive)

        assertEquals(1, merged.get("dosyalar").asJsonArray.size())
        assertEquals(
            "f1",
            merged.get("dosyalar").asJsonArray[0].asJsonObject.get("id").asString,
        )
        assertEquals(0, merged.get("todo_list").asJsonArray.size())
        assertEquals(
            listOf("t1"),
            merged.get("deleted_todo_ids").asJsonArray.map { it.asString },
        )
        assertEquals("A", merged.get("ad").asString)
    }


    @Test
    fun `todoEntryKey nesne ve dizi idler metin karsiligini verir`() {
        assertEquals("""{"k":"v"}""", DriveMerge.todoEntryKey(obj("""{"id":{"k":"v"}}""")))
        assertEquals("""["a"]""", DriveMerge.todoEntryKey(obj("""{"id":["a"]}""")))
        assertEquals("12.5", DriveMerge.todoEntryKey(obj("""{"id":12.5}""")))
        assertEquals("true", DriveMerge.todoEntryKey(obj("""{"id":true}""")))
    }

    @Test
    fun `todoUpdatedAt boolean degerleri normalize eder`() {
        assertEquals(1.0, DriveMerge.todoUpdatedAt(obj("""{"updated_at":true}""")), 0.0)
        assertEquals(0.0, DriveMerge.todoUpdatedAt(obj("""{"updated_at":false}""")), 0.0)
        assertEquals(0.0, DriveMerge.todoUpdatedAt(obj("""{"updated_at":"evet"}""")), 0.0)
        assertEquals(0.0, DriveMerge.todoUpdatedAt(obj("""{"updated_at":{"k":"v"}}""")), 0.0)
    }


    @Test
    fun `collectDeletedIds dizi disi alanlari yok sayar`() {
        assertEquals(
            emptyList<String>(),
            DriveMerge.collectDeletedIds(obj("""{"_deleted_file_ids":"a","deleted_file_ids":5}""")),
        )
        assertEquals(
            listOf("k"),
            DriveMerge.collectDeletedIds(obj("""{"deleted_file_ids":["k"]}""")) ,
        )
        assertEquals(emptyList<String>(), DriveMerge.collectDeletedIds(null))
    }

    @Test
    fun `collectDeletedTodoIds dizi olmayan alani ve null girdiyi atlar`() {
        assertEquals(
            emptyList<String>(),
            DriveMerge.collectDeletedTodoIds(obj("""{"deleted_todo_ids":"t1"}""")),
        )
        assertEquals(
            listOf("t1", "2"),
            DriveMerge.collectDeletedTodoIds(
                null,
                obj("""{"deleted_todo_ids":["t1",2,"t1",2]}"""),
            ),
        )
        assertEquals(emptyList<String>(), DriveMerge.collectDeletedTodoIds(null))
    }

    @Test
    fun `mergeTodoLists ve mergeFileEntries null girdiyle guvenli doner`() {
        assertEquals(0, DriveMerge.mergeTodoLists(null, null).size())
        assertEquals(0, DriveMerge.mergeTodoLists(null, null, null).size())
        assertEquals(0, DriveMerge.mergeFileEntries(null, null).size())
        assertEquals(0, DriveMerge.mergeFileEntries(null, null, emptyList()).size())
    }


    @Test
    fun `parseDriveTime kesirli saniye sinirlarini isler`() {
        assertEquals(referans + 500, DriveMerge.parseDriveTime("2026-01-02T10:00:00.5Z")!!)
        assertEquals(referans + 123, DriveMerge.parseDriveTime("2026-01-02T10:00:00.123456Z")!!)
        assertEquals(referans, DriveMerge.parseDriveTime("2026-01-02T10:00:00.000001Z")!!)
        assertEquals(referans, DriveMerge.parseDriveTime("2026-01-02T10:00:00.000000Z")!!)
        // Faz 15c: 7-9 haneli fraksiyon artık çözülür (eski sürümde null → sessiz kayıp)
        assertEquals(referans + 123, DriveMerge.parseDriveTime("2026-01-02T10:00:00.1234567Z"))
        assertEquals(referans + 123, DriveMerge.parseDriveTime("2026-01-02T10:00:00.123456789Z"))
        assertNull(DriveMerge.parseDriveTime("2026-01-02T10:00:00.Z"))
    }


    @Test
    fun `wantsLocalCopy sayisal veya bos politika bayraklari ezmez`() {
        assertFalse(DriveMerge.wantsLocalCopy(obj("""{"storage_policy":5}""")))
        assertFalse(DriveMerge.wantsLocalCopy(obj("""{"storage_policy":0}""")))
        assertFalse(DriveMerge.wantsLocalCopy(obj("""{"storage_policy":[]}""")))
        assertTrue(DriveMerge.wantsLocalCopy(obj("""{"storage_policy":5,"indir":true}""")))
        assertFalse(
            DriveMerge.wantsLocalCopy(obj("""{"storage_policy":"   ","indir":"degil"}""")),
        )
    }


    @Test
    fun `sanitizeForeignFilePaths bos veya tek elemanli listelerde tutarli kalir`() {
        val uploads = tempFolder.newFolder("uploads")

        val bos = arr("[]")
        assertEquals(bos, DriveMerge.sanitizeForeignFilePaths(bos, uploads.absolutePath))

        val keysiz = arr("""[{"type":"file","name":"rapor.pdf"}]""")
        DriveMerge.sanitizeForeignFilePaths(keysiz, uploads.absolutePath)
        assertEquals(File(uploads, "rapor.pdf").path, keysiz[0].asJsonObject.get("path").asString)

        val bosAd = arr("""[{"type":"file","name":"","path":"C:\\temiz\\yok.pdf"}]""")
        DriveMerge.sanitizeForeignFilePaths(bosAd, uploads.absolutePath)
        assertEquals(
            File(uploads, "yok.pdf").path,
            bosAd[0].asJsonObject.get("path").asString,
        )
    }
}
