package com.labmate.app.logic

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

class DriveMergeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val gson = Gson()

    private fun obj(json: String): JsonObject = gson.fromJson(json, JsonObject::class.java)

    private fun arr(json: String): JsonArray = gson.fromJson(json, JsonArray::class.java)

    private fun JsonArray.idler(): List<String> =
        map { it.asJsonObject.get("id").asString }

    private fun JsonArray.metinler(): List<String> = map { it.asString }


    @Test
    fun fileEntryKeySirasiIdDriveIdParentName() {
        assertEquals("a", DriveMerge.fileEntryKey(obj("""{"id":"a","drive_id":"b"}""")))
        assertEquals("b", DriveMerge.fileEntryKey(obj("""{"drive_id":"b","name":"n"}""")))
        assertEquals(
            "root\u0000n",
            DriveMerge.fileEntryKey(obj("""{"parent":"root","name":"n"}""")),
        )
        assertEquals("\u0000n", DriveMerge.fileEntryKey(obj("""{"name":"n"}""")))
        assertEquals(
            "x",
            DriveMerge.fileEntryKey(obj("""{"id":"","drive_id":"x","name":"n"}""")),
        )
        assertNull(DriveMerge.fileEntryKey(obj("{}")))
    }

    @Test
    fun fileEntryKeyGecersizGirdiNullDoner() {
        assertNull(DriveMerge.fileEntryKey(null))
        assertNull(DriveMerge.fileEntryKey(JsonPrimitive("not-a-dict")))
        assertNull(DriveMerge.fileEntryKey(arr("""[{"id":"f1"}]""")))
    }


    @Test
    fun mergeFileEntriesUnionLocalveRemote() {
        val local = arr("""[{"id":"f_local","type":"file","name":"l.txt","path":"/tmp/l.txt"}]""")
        val remote = arr("""[{"id":"f_remote","type":"file","name":"r.txt"}]""")

        val merged = DriveMerge.mergeFileEntries(local, remote)

        assertEquals(2, merged.size())
        assertEquals(setOf("f_local", "f_remote"), merged.idler().toSet())
        assertEquals(listOf("f_local", "f_remote"), merged.idler())
    }

    @Test
    fun mergeFileEntriesLocalAlanKazanirRemoteBosluklariDoldurur() {
        val local = arr("""[{"id":"f1","type":"file","name":"a.txt","path":"/new/path.txt"}]""")
        val remote = arr(
            """[{"id":"f1","type":"file","name":"a.txt","path":"/old/path.txt",""" +
                """"drive_id":"drv_1","last_opened_at":"2026-01-01"}]""",
        )

        val merged = DriveMerge.mergeFileEntries(local, remote)

        assertEquals(1, merged.size())
        val entry = merged[0].asJsonObject
        assertEquals("/new/path.txt", entry.get("path").asString)
        assertEquals("a.txt", entry.get("name").asString)
        assertEquals("drv_1", entry.get("drive_id").asString)
        assertEquals("2026-01-01", entry.get("last_opened_at").asString)
    }

    @Test
    fun mergeFileEntriesAyniKeydeLocalNameKazanir() {
        val local = arr("""[{"id":"f1","name":"yerel.txt"}]""")
        val remote = arr("""[{"id":"f1","name":"uzak.txt","drive_id":"drv_1"}]""")

        val merged = DriveMerge.mergeFileEntries(local, remote)

        val entry = merged[0].asJsonObject
        assertEquals("yerel.txt", entry.get("name").asString)
        assertEquals("drv_1", entry.get("drive_id").asString)
    }

    @Test
    fun mergeFileEntriesLocalBosAlanRemoteIleDoldurulur() {
        val local = arr("""[{"id":"f1","name":"a.txt","path":""}]""")
        val remote = arr("""[{"id":"f1","name":"a.txt","path":"/uzak/path.txt"}]""")

        val merged = DriveMerge.mergeFileEntries(local, remote)

        assertEquals("/uzak/path.txt", merged[0].asJsonObject.get("path").asString)
    }

    @Test
    fun mergeFileEntriesSilmeIsaretiLocalGirdiyiDusurur() {
        val local = arr(
            """[{"id":"keep","type":"file","name":"k.txt"},""" +
                """{"id":"gone","type":"file","name":"g.txt"},""" +
                """{"id":"flagged","type":"file","name":"f.txt","deleted":true}]""",
        )

        val merged = DriveMerge.mergeFileEntries(local, arr("[]"), listOf("gone"))

        assertEquals(listOf("keep"), merged.idler())
    }

    @Test
    fun mergeFileEntriesRemoteDeletedBayragiLocaliDusurur() {
        val local = arr("""[{"id":"f1","name":"a.txt"},{"id":"f2","name":"b.txt"}]""")
        val remote = arr("""[{"id":"f1","name":"a.txt","deleted":true}]""")

        val merged = DriveMerge.mergeFileEntries(local, remote)

        assertEquals(listOf("f2"), merged.idler())
    }

    @Test
    fun mergeFileEntriesIsDeletedBayrakiTekBasinaDusurur() {
        val local = arr("""[{"id":"f1","name":"a"},{"id":"f2","name":"b","is_deleted":true}]""")

        assertEquals(listOf("f1"), DriveMerge.mergeFileEntries(local, arr("[]")).idler())

        val local2 = arr("""[{"id":"f1","name":"a"}]""")
        val remote2 = arr("""[{"id":"f1","name":"a","is_deleted":true}]""")

        assertEquals(0, DriveMerge.mergeFileEntries(local2, remote2).size())
    }

    @Test
    fun mergeFileEntriesDeletedIdsHemLocalHemRemoteiDusurur() {
        val local = arr("""[{"id":"a","name":"a.txt"},{"id":"b","name":"b.txt"}]""")
        val remote = arr("""[{"id":"b","name":"b.txt"},{"id":"c","name":"c.txt"}]""")

        val merged = DriveMerge.mergeFileEntries(local, remote, listOf("a", "c"))

        assertEquals(listOf("b"), merged.idler())
    }

    @Test
    fun mergeFileEntriesAnasizGirdilerDusur() {
        val local = arr("""[{"path":"/yalniz/path"},{"id":"f1","name":"a.txt"}]""")
        val remote = arr("""[{"id":"f2","name":"b.txt"}]""")

        val merged = DriveMerge.mergeFileEntries(local, remote)

        assertEquals(listOf("f1", "f2"), merged.idler())

        val driveOnly = arr("""[{"drive_id":"drv_9","name":"d.txt"}]""")
        val merged2 = DriveMerge.mergeFileEntries(driveOnly, arr("[]"))

        assertEquals("drv_9", DriveMerge.fileEntryKey(merged2[0].asJsonObject))

        val nameOnly = arr("""[{"name":"sadece.txt"}]""")
        val merged3 = DriveMerge.mergeFileEntries(nameOnly, arr("[]"))

        assertEquals(1, merged3.size())
        assertNull(DriveMerge.fileEntryKey(arr("""[{"type":"file"}]""")[0]))
    }

    @Test
    fun collectDeletedIdsUnionVeSiraKorunur() {
        val p1 = obj("""{"_deleted_file_ids":["a","b"],"deleted_file_ids":["c"]}""")
        val p2 = obj("""{"deleted_file_ids":["b","d"]}""")

        assertEquals(listOf("a", "b", "c", "b", "d"), DriveMerge.collectDeletedIds(p1, p2))
        assertEquals(listOf("x"), DriveMerge.collectDeletedIds(obj("""{"_deleted_file_ids":["x"]}""")))
        assertEquals(emptyList<String>(), DriveMerge.collectDeletedIds())
    }


    @Test
    fun todoEntryKeyBosVeGecersizId() {
        assertEquals("t1", DriveMerge.todoEntryKey(obj("""{"id":"t1"}""")))
        assertEquals("0", DriveMerge.todoEntryKey(obj("""{"id":0}""")))
        assertNull(DriveMerge.todoEntryKey(obj("""{"id":""}""")))
        assertNull(DriveMerge.todoEntryKey(obj("""{"id":null}""")))
        assertNull(DriveMerge.todoEntryKey(obj("{}")))
        assertNull(DriveMerge.todoEntryKey(JsonPrimitive("x")))
        assertNull(DriveMerge.todoEntryKey(null))
    }

    @Test
    fun todoUpdatedAtEksikBozukVeGecerli() {
        assertEquals(0.0, DriveMerge.todoUpdatedAt(obj("{}")), 0.0)
        assertEquals(0.0, DriveMerge.todoUpdatedAt(obj("""{"updated_at":null}""")), 0.0)
        assertEquals(0.0, DriveMerge.todoUpdatedAt(obj("""{"updated_at":"bozuk"}""")), 0.0)
        assertEquals(0.0, DriveMerge.todoUpdatedAt(null), 0.0)
        assertEquals(12.5, DriveMerge.todoUpdatedAt(obj("""{"updated_at":"12.5"}""")), 0.0)
        assertEquals(100.0, DriveMerge.todoUpdatedAt(obj("""{"updated_at":100}""")), 0.0)
        assertEquals(500.0, DriveMerge.todoUpdatedAt(obj("""{"updated_at":500.0}""")), 0.0)
    }


    @Test
    fun mergeTodoListsUnionVeUpdatedAtLww() {
        val base = arr(
            """[{"id":"t1","task":"eski","updated_at":100.0},""" +
                """{"id":"t2","task":"yalniz base"}]""",
        )
        val other = arr(
            """[{"id":"t1","task":"yeni","updated_at":200.0},""" +
                """{"id":"t3","task":"yalniz other"}]""",
        )

        val merged = DriveMerge.mergeTodoLists(base, other)

        assertEquals(listOf("t1", "t2", "t3"), merged.idler())
        assertEquals("yeni", merged[0].asJsonObject.get("task").asString)

        val rev = DriveMerge.mergeTodoLists(other, base)

        assertEquals(listOf("t1", "t3", "t2"), rev.idler())
        assertEquals("yeni", rev[0].asJsonObject.get("task").asString)
    }

    @Test
    fun mergeTodoListsBeraberlikteBaseKazanir() {
        val b1 = arr("""[{"id":"t1","task":"B"}]""")
        val o1 = arr("""[{"id":"t1","task":"A"}]""")
        assertEquals("B", DriveMerge.mergeTodoLists(b1, o1)[0].asJsonObject.get("task").asString)
        assertEquals("A", DriveMerge.mergeTodoLists(o1, b1)[0].asJsonObject.get("task").asString)
    }

    @Test
    fun mergeTodoListsDamgaliKayitDamgasizOlandanKazanir() {
        val eski = arr("""[{"id":"t1","task":"eski"}]""")
        val yeni = arr("""[{"id":"t1","task":"yeni","updated_at":1.0}]""")

        assertEquals(
            "yeni",
            DriveMerge.mergeTodoLists(eski, yeni)[0].asJsonObject.get("task").asString,
        )
        assertEquals(
            "yeni",
            DriveMerge.mergeTodoLists(yeni, eski)[0].asJsonObject.get("task").asString,
        )
    }

    @Test
    fun mergeTodoListsTombstoneIkiYondaDaUygulanir() {
        val base = arr("""[{"id":"t1","task":"silen tarafta"}]""")
        val other = arr(
            """[{"id":"t1","task":"duzenleyen tarafta","updated_at":999.0},""" +
                """{"id":"t2","task":"kalan gorev"}]""",
        )

        assertEquals(listOf("t2"), DriveMerge.mergeTodoLists(base, other, listOf("t1")).idler())
        assertEquals(listOf("t2"), DriveMerge.mergeTodoLists(other, base, listOf("t1")).idler())
    }

    @Test
    fun mergeTodoListsIdsizGirdilerSonaEklenir() {
        val base = arr("""[{"id":"t1","task":"gorev"},{"task":"id'siz base"}]""")
        val other = arr("""[{"task":"id'siz other"},{"id":"t2","task":"ikinci"}]""")

        val merged = DriveMerge.mergeTodoLists(base, other, listOf("yok"))

        assertEquals(
            listOf("gorev", "ikinci", "id'siz base", "id'siz other"),
            merged.map { it.asJsonObject.get("task").asString },
        )
    }

    @Test
    fun collectDeletedTodoIdsUnionSiraVeNormalizasyon() {
        val p1 = obj("""{"deleted_todo_ids":["t1",2,"t1"]}""")
        val p2 = obj("""{"deleted_todo_ids":["t2",2]}""")

        assertEquals(listOf("t1", "2", "t2"), DriveMerge.collectDeletedTodoIds(p1, p2))
        assertEquals(emptyList<String>(), DriveMerge.collectDeletedTodoIds(obj("{}")))
    }


    @Test
    fun mergeProjectDataPushYonuLocalSkalerKazanir() {
        val local = obj(
            """{"id":"p1","ad":"Benim Projem","durum":"Aktif",""" +
                """"dosyalar":[{"id":"f1","name":"l.txt"}]}""",
        )
        val remote = obj(
            """{"id":"p1","ad":"Uzak Proje","durum":"Tamamlandı","drive_id":"drv1",""" +
                """"dosyalar":[{"id":"f2","name":"r.txt"}]}""",
        )

        val merged = DriveMerge.mergeProjectData(local, remote)

        assertEquals("Benim Projem", merged.get("ad").asString)
        assertEquals("Aktif", merged.get("durum").asString)
        assertEquals("drv1", merged.get("drive_id").asString)
        assertEquals(setOf("f1", "f2"), merged.get("dosyalar").asJsonArray.idler().toSet())
        assertTrue(merged.get("todo_list").isJsonArray)
        assertTrue(merged.get("deleted_todo_ids").isJsonArray)
        assertEquals(0, merged.get("deleted_todo_ids").asJsonArray.size())
    }

    @Test
    fun mergeProjectDataPullYonuRemoteSkalerKazanir() {
        val remote = obj(
            """{"id":"p1","ad":"Paylaşılan Ad","durum":"Paylaşıldı",""" +
                """"dosyalar":[{"id":"f_remote","name":"r.txt"}]}""",
        )
        val local = obj(
            """{"id":"p1","ad":"Eski Ad","durum":"Aktif","shared_drive_folder_id":"sf1",""" +
                """"dosyalar":[{"id":"f_local","name":"l.txt"}]}""",
        )

        val merged = DriveMerge.mergeProjectData(remote, local)

        assertEquals("Paylaşılan Ad", merged.get("ad").asString)
        assertEquals("Paylaşıldı", merged.get("durum").asString)
        assertEquals("sf1", merged.get("shared_drive_folder_id").asString)
        assertEquals(
            setOf("f_remote", "f_local"),
            merged.get("dosyalar").asJsonArray.idler().toSet(),
        )
    }

    @Test
    fun mergeProjectDataSkallerBaseKazanirBosAlanlarDolar() {
        val base = obj(
            """{"id":"p1","ad":"A","durum":null,"aciklama":"","etiket":[],"notlar":{},""" +
                """"sayac":0,"tamam":false}""",
        )
        val other = obj(
            """{"id":"p1","ad":"B","durum":"Aktif","aciklama":"metin","etiket":["x"],""" +
                """"notlar":{"k":"v"},"sayac":5,"tamam":true}""",
        )

        val merged = DriveMerge.mergeProjectData(base, other)

        assertEquals("A", merged.get("ad").asString)
        assertEquals("Aktif", merged.get("durum").asString)
        assertEquals("metin", merged.get("aciklama").asString)
        assertEquals(1, merged.get("etiket").asJsonArray.size())
        assertEquals(1, merged.get("notlar").asJsonObject.size())
        assertEquals(0, merged.get("sayac").asInt)
        assertFalse(merged.get("tamam").asBoolean)
    }

    @Test
    fun mergeProjectDataTodoUnionVeDeletedTodoIdsUnion() {
        val local = obj(
            """{"id":"p1","ad":"Yerel","durum":"Aktif",""" +
                """"todo_list":[{"id":"t1","task":"A sildi"}],"deleted_todo_ids":["t1"],""" +
                """"dosyalar":[{"id":"f1","name":"l.txt"}]}""",
        )
        val remote = obj(
            """{"id":"p1","ad":"Uzak","durum":"Tamamlandı",""" +
                """"todo_list":[{"id":"t1","task":"B düzenledi","updated_at":500.0},""" +
                """{"id":"t2","task":"B ekledi","updated_at":500.0}],"deleted_todo_ids":[],""" +
                """"dosyalar":[{"id":"f2","name":"r.txt"}]}""",
        )

        val push = DriveMerge.mergeProjectData(local, remote)
        val pull = DriveMerge.mergeProjectData(remote, local)

        for (merged in listOf(push, pull)) {
            assertEquals(listOf("t2"), merged.get("todo_list").asJsonArray.idler())
            assertEquals(listOf("t1"), merged.get("deleted_todo_ids").asJsonArray.metinler())
        }
        assertEquals("Yerel", push.get("ad").asString)
        assertEquals("Aktif", push.get("durum").asString)
        assertEquals("Uzak", pull.get("ad").asString)
        assertEquals("Tamamlandı", pull.get("durum").asString)
        assertEquals(setOf("f1", "f2"), push.get("dosyalar").asJsonArray.idler().toSet())
        assertEquals(setOf("f1", "f2"), pull.get("dosyalar").asJsonArray.idler().toSet())
    }

    @Test
    fun mergeProjectDataBosEksikTodoAlanlari() {
        val merged = DriveMerge.mergeProjectData(obj("""{"id":"p1","ad":"A"}"""), obj("""{"id":"p1","ad":"B"}"""))

        assertEquals(0, merged.get("todo_list").asJsonArray.size())
        assertEquals(0, merged.get("deleted_todo_ids").asJsonArray.size())
        assertEquals("A", merged.get("ad").asString)

        val merged2 = DriveMerge.mergeProjectData(
            obj("""{"id":"p1"}"""),
            obj("""{"id":"p1","deleted_todo_ids":["x"],"todo_list":[{"id":"x","task":"silinen"}]}"""),
        )

        assertEquals(0, merged2.get("todo_list").asJsonArray.size())
        assertEquals(listOf("x"), merged2.get("deleted_todo_ids").asJsonArray.metinler())
    }

    @Test
    fun mergeProjectDataEszamanliSilmeVeDuzenlemeIkiYondaAyniSonuc() {
        val makineA = obj(
            """{"id":"proj_123","ad":"A Makinesi","baslangic":"2026-01-01","durum":"Aktif",""" +
                """"todo_list":[{"id":"t2","task":"Ortak görev","assigned_to":[],"reminders":[],""" +
                """"notified":[],"completed":false}],"deleted_todo_ids":["t1"],""" +
                """"dosyalar":[{"id":"f_local","type":"file","name":"l.txt"}]}""",
        )
        val makineB = obj(
            """{"id":"proj_123","ad":"B Makinesi","baslangic":"2026-01-01","durum":"Aktif",""" +
                """"todo_list":[{"id":"t1","task":"A sildi","assigned_to":[],"reminders":[],""" +
                """"notified":[],"completed":false},{"id":"t2","task":"B düzenledi",""" +
                """"assigned_to":[],"reminders":[],"notified":[],"completed":false,"updated_at":500.0}],""" +
                """"dosyalar":[{"id":"f_remote","type":"file","name":"r.txt"}]}""",
        )

        val push = DriveMerge.mergeProjectData(makineA, makineB)
        val pull = DriveMerge.mergeProjectData(makineB, makineA)

        for ((yon, merged) in listOf("push" to push, "pull" to pull)) {
            assertEquals(yon, listOf("t2"), merged.get("todo_list").asJsonArray.idler())
            assertEquals(yon, listOf("t1"), merged.get("deleted_todo_ids").asJsonArray.metinler())
            val t2 = merged.get("todo_list").asJsonArray[0].asJsonObject
            assertEquals(yon, "B düzenledi", t2.get("task").asString)
            assertEquals(yon, 500.0, DriveMerge.todoUpdatedAt(t2), 0.0)
        }
        assertEquals("A Makinesi", push.get("ad").asString)
        assertEquals("B Makinesi", pull.get("ad").asString)
        assertEquals(setOf("f_local", "f_remote"), push.get("dosyalar").asJsonArray.idler().toSet())
        assertEquals(setOf("f_local", "f_remote"), pull.get("dosyalar").asJsonArray.idler().toSet())
    }


    @Test
    fun sanitizeForeignFilePathsFolderAtlannirVeYabanciYolYenidenYazilir() {
        val uploads = tempFolder.newFolder("uploads")
        val ents = arr(
            """[{"type":"file","name":"d1b102bf8c03.pdf",""" +
                """"path":"C:\\Users\\Eren\\AppData\\Roaming\\LabMate\\uploads\\d1b102bf8c03.pdf",""" +
                """"drive_id":"abc"},""" +
                """{"type":"folder","name":"keep","path":"C:\\Users\\Eren\\folder"}]""",
        )

        val result = DriveMerge.sanitizeForeignFilePaths(ents, uploads.absolutePath)

        assertEquals(ents, result)
        assertEquals("C:\\Users\\Eren\\folder", ents[1].asJsonObject.get("path").asString)
        assertEquals(
            File(uploads, "d1b102bf8c03.pdf").path,
            ents[0].asJsonObject.get("path").asString,
        )
        assertEquals("abc", ents[0].asJsonObject.get("drive_id").asString)
        assertFalse(ents[0].asJsonObject.get("path").asString.contains("Eren"))
    }

    @Test
    fun sanitizeForeignFilePathsNullUploadsDirDegistirmez() {
        val ents = arr("""[{"type":"file","name":"a.pdf","path":"C:\\Users\\Eren\\a.pdf"}]""")

        val result = DriveMerge.sanitizeForeignFilePaths(ents, null)

        assertEquals(ents, result)
        assertEquals("C:\\Users\\Eren\\a.pdf", ents[0].asJsonObject.get("path").asString)
    }

    @Test
    fun sanitizeForeignFilePathsKullanilabilirYolKorunur() {
        val uploads = tempFolder.newFolder("uploads")
        val file = tempFolder.newFile("yerel.pdf")
        val ents = arr("""[{"type":"file","name":"yerel.pdf","path":"${file.absolutePath}"}]""")

        DriveMerge.sanitizeForeignFilePaths(ents, uploads.absolutePath)

        assertEquals(file.absolutePath, ents[0].asJsonObject.get("path").asString)
    }

    @Test
    fun sanitizeForeignFilePathsBosPathAdIleDusur() {
        val uploads = tempFolder.newFolder("uploads")
        val ents = arr("""[{"type":"file","name":"rapor.pdf","path":""}]""")

        DriveMerge.sanitizeForeignFilePaths(ents, uploads.absolutePath)

        assertEquals(File(uploads, "rapor.pdf").path, ents[0].asJsonObject.get("path").asString)
    }

    @Test
    fun mergeProjectDataYabanciPathleriSanitizeEder() {
        val uploads = tempFolder.newFolder("uploads")
        val remote = obj(
            """{"id":"p1","ad":"Ortak","dosyalar":[{"id":"f1","type":"file","name":"a.pdf",""" +
                """"path":"C:\\Users\\Eren\\AppData\\Roaming\\LabMate\\uploads\\d1b102bf8c03.pdf",""" +
                """"drive_id":"X"}]}""",
        )

        val merged = DriveMerge.mergeProjectData(remote, obj("{}"), uploads.absolutePath)
        val entry = merged.get("dosyalar").asJsonArray[0].asJsonObject

        assertEquals(File(uploads, "d1b102bf8c03.pdf").path, entry.get("path").asString)
        assertEquals("X", entry.get("drive_id").asString)
        assertFalse(entry.get("path").asString.contains("Eren"))

        val degistirilmemis = DriveMerge.mergeProjectData(remote, obj("{}"))
        assertEquals(
            "C:\\Users\\Eren\\AppData\\Roaming\\LabMate\\uploads\\d1b102bf8c03.pdf",
            degistirilmemis.get("dosyalar").asJsonArray[0].asJsonObject.get("path").asString,
        )
    }


    @Test
    fun parseDriveTimeGecerliIsoVeZli() {
        val beklenen = Instant.parse("2026-01-02T10:00:00Z").toEpochMilli()

        val zli = DriveMerge.parseDriveTime("2026-01-02T10:00:00.000Z")
        val zliOlmayan = DriveMerge.parseDriveTime("2026-01-02T10:00:00")
        val milisaniyeli = DriveMerge.parseDriveTime("2026-01-02T10:00:00.500Z")

        assertNotNull(zli)
        assertEquals(beklenen, zli!!)
        assertEquals(beklenen, zliOlmayan)
        assertEquals(beklenen + 500, milisaniyeli)
    }

    @Test
    fun parseDriveTimeGecersizVeNullDoner() {
        assertNull(DriveMerge.parseDriveTime(null))
        assertNull(DriveMerge.parseDriveTime(""))
        assertNull(DriveMerge.parseDriveTime("bozuk"))
        assertNull(DriveMerge.parseDriveTime("2026-01-02"))
        assertNull(DriveMerge.parseDriveTime("2026-01-02T10:00:00."))
        assertNull(DriveMerge.parseDriveTime("2026-13-02T10:00:00"))
        assertNull(DriveMerge.parseDriveTime("2026-02-31T10:00:00"))
    }

    /**
     * Faz 15c: 7+ haneli fraksiyon ve `±HH:MM` ofset artık çözülür (eski sürümde null
     * dönüp `needsPull`'ı false yapıyordu → sessiz kayıp).
     */
    @Test
    fun parseDriveTimeUzunFraksiyonVeOfsetVaryantlariniCozer() {
        val beklenen = Instant.parse("2026-01-02T10:00:00Z").toEpochMilli()

        assertEquals(beklenen + 123, DriveMerge.parseDriveTime("2026-01-02T10:00:00.1234567"))
        assertEquals(beklenen + 123, DriveMerge.parseDriveTime("2026-01-02T10:00:00.1234567Z"))
        assertEquals(beklenen + 123, DriveMerge.parseDriveTime("2026-01-02T10:00:00.123456789Z"))
        // 10:00+02:00 → 08:00Z (UTC'ye çekilir)
        assertEquals(beklenen - 7_200_000, DriveMerge.parseDriveTime("2026-01-02T10:00:00+02:00"))
        assertEquals(
            beklenen - 7_200_000 + 500,
            DriveMerge.parseDriveTime("2026-01-02T10:00:00.5+02:00"),
        )
        // RFC3339 küçük harfli t/z ve ondalık virgül toleransı
        assertEquals(beklenen, DriveMerge.parseDriveTime("2026-01-02t10:00:00z"))
        assertEquals(beklenen + 500, DriveMerge.parseDriveTime("2026-01-02T10:00:00,5Z"))
        assertEquals(beklenen, DriveMerge.parseDriveTime("  2026-01-02T10:00:00Z  "))
    }

    @Test
    fun needsPullToleransVeGuardlar() {
        val iso = "2026-01-02T10:00:00.000Z"
        val cloud = DriveMerge.parseDriveTime(iso)
        assertNotNull(cloud)
        val cloudMs = cloud!!

        assertFalse(DriveMerge.needsPull(cloudMs - 5_000, iso))
        assertFalse(DriveMerge.needsPull(cloudMs - 10_000, iso))
        assertTrue(DriveMerge.needsPull(cloudMs - 30_000, iso))
        assertFalse(DriveMerge.needsPull(cloudMs, iso))
        assertFalse(DriveMerge.needsPull(cloudMs + 100_000, iso))
        assertTrue(DriveMerge.needsPull(null, iso))
        assertFalse(DriveMerge.needsPull(cloudMs, null))
        assertFalse(DriveMerge.needsPull(cloudMs, "bozuk"))
        assertFalse(DriveMerge.needsPull(cloudMs - 30_000, iso, 60.0))
        assertTrue(DriveMerge.needsPull(cloudMs - 30_000, iso, 5.0))
    }


    @Test
    fun wantsLocalCopyVarsayilanFalse() {
        assertFalse(DriveMerge.wantsLocalCopy(obj("""{"storage_policy":"AUTO"}""")))
        assertFalse(DriveMerge.wantsLocalCopy(obj("{}")))
        assertFalse(DriveMerge.wantsLocalCopy(obj("""{"storage_policy":null}""")))
        assertFalse(DriveMerge.wantsLocalCopy(null))
        assertFalse(DriveMerge.wantsLocalCopy(JsonPrimitive("not-a-dict")))
    }

    @Test
    fun wantsLocalCopyIsaretliPolitikaVeBayraklarTrue() {
        assertTrue(DriveMerge.wantsLocalCopy(obj("""{"storage_policy":"FORCE_LOCAL"}""")))
        assertTrue(DriveMerge.wantsLocalCopy(obj("""{"storage_policy":"LOCAL"}""")))
        assertTrue(DriveMerge.wantsLocalCopy(obj("""{"storage_policy":"local"}""")))
        assertTrue(DriveMerge.wantsLocalCopy(obj("""{"indir":true}""")))
        assertTrue(DriveMerge.wantsLocalCopy(obj("""{"download":true}""")))
        assertTrue(DriveMerge.wantsLocalCopy(obj("""{"pin":true}""")))
        assertTrue(DriveMerge.wantsLocalCopy(obj("""{"pinned":"true"}""")))
        assertTrue(DriveMerge.wantsLocalCopy(obj("""{"keep_local":"1"}""")))
        assertTrue(DriveMerge.wantsLocalCopy(obj("""{"yerel":"evet"}""")))
        assertTrue(DriveMerge.wantsLocalCopy(obj("""{"local":true}""")))
        assertTrue(DriveMerge.wantsLocalCopy(obj("""{"is_local":true}""")))
        assertFalse(DriveMerge.wantsLocalCopy(obj("""{"indir":1}""")))
    }

    @Test
    fun wantsLocalCopyForceCloudBayraklariEzer() {
        assertFalse(DriveMerge.wantsLocalCopy(obj("""{"storage_policy":"FORCE_CLOUD"}""")))
        assertFalse(
            DriveMerge.wantsLocalCopy(obj("""{"storage_policy":"FORCE_CLOUD","indir":true}""")),
        )
    }

    @Test
    fun prosedurListesiAdUzerindenBirlestirilirDuplikeOlmaz() {
        // Masaüstü prosedürlerinde id alanı olmaz, ad alanı olur
        val base = obj(
            """{
                "id": "p1",
                "prosedur_listesi": [
                    {"ad": "Sterilizasyon", "icerik": "Masaüstü eski içerik", "updated_at": 100.0}
                ]
            }"""
        )
        // Mobil prosedürlerinde UUID id üretilir ve güncel zaman damgası bulunur
        val other = obj(
            """{
                "id": "p1",
                "prosedur_listesi": [
                    {"id": "uuid-mob-1", "ad": "Sterilizasyon", "icerik": "Mobilde güncellenen içerik", "updated_at": 200.0},
                    {"id": "uuid-mob-2", "ad": "PCR Protokolü", "icerik": "Yeni mobil prosedür", "updated_at": 200.0}
                ]
            }"""
        )
        val merged = DriveMerge.mergeProjectData(base, other, tempFolder.root.absolutePath)
        val list = merged.getAsJsonArray("prosedur_listesi")
        assertEquals(2, list.size())

        val p1 = list.get(0).asJsonObject
        assertEquals("Sterilizasyon", p1.get("ad").asString)
        // LWW ile daha güncel mobil içerik kazanır
        assertEquals("Mobilde güncellenen içerik", p1.get("icerik").asString)

        val p2 = list.get(1).asJsonObject
        assertEquals("PCR Protokolü", p2.get("ad").asString)
        assertEquals("Yeni mobil prosedür", p2.get("icerik").asString)
    }
}
