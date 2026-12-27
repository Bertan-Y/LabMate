package com.labmate.app.data

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * `assigned_to` tip köprüsü: masaüstü `List<String>` + eski `unvanlı virgül-string`.
 * İki biçim de okunmalı; yazım her zaman dizi olmalı.
 */
class AssignedToListAdapterTest {

    private val gson = Gson()

    private fun oku(json: String): CopyOnWriteArrayList<String> {
        val item = gson.fromJson(json, TodoItem::class.java)
        return item.assignedTo
    }

    @Test
    fun diziOlarakOkunur() {
        val sonuc = oku("""{"task":"g","assigned_to":["Veli Kaya","Cem"]}""")
        assertEquals(listOf("Veli Kaya", "Cem"), sonuc.toList())
    }

    @Test
    fun virgulluStringOlarakOkunur() {
        val sonuc = oku("""{"task":"g","assigned_to":"Dr. Veli Kaya, Cem"}""")
        assertEquals(listOf("Dr. Veli Kaya", "Cem"), sonuc.toList())
    }

    @Test
    fun virgulluStringBosParcalarAtlanir() {
        val sonuc = oku("""{"task":"g","assigned_to":" A , , B "}""")
        assertEquals(listOf("A", "B"), sonuc.toList())
    }

    @Test
    fun yoksaVEyaNullsaBosListe() {
        // Alan yoksa Gson Unsafe ile null bırakır; üretimde ProjectFileLoader normalize() onarır.
        val p1 = gson.fromJson(
            """{"id":"p1","ad":"x","todo_list":[{"task":"g"}]}""", Project::class.java
        ).normalize()
        assertEquals(emptyList<String>(), p1.todoList[0].assignedTo.toList())

        val p2 = gson.fromJson(
            """{"id":"p2","ad":"x","todo_list":[{"task":"g","assigned_to":null}]}""", Project::class.java
        ).normalize()
        assertEquals(emptyList<String>(), p2.todoList[0].assignedTo.toList())
    }

    @Test
    fun alakasizTipBosListe() {
        assertEquals(emptyList<String>(), oku("""{"task":"g","assigned_to":7}""").toList())
    }

    @Test
    fun yazimHerZamanDizi() {
        val item = TodoItem(task = "g", assignee = "A, B", assignedTo = CopyOnWriteArrayList(listOf("A", "B")))
        val kok = com.google.gson.JsonParser.parseString(gson.toJson(item)).asJsonObject
        val alan = kok.get("assigned_to")
        assertTrue(alan.isJsonArray)
        assertEquals(listOf("A", "B"), alan.asJsonArray.map { it.asString })
    }

    @Test
    fun projeYuklemeCokKişiliListedeKopmaz() {
        val ham = """
            {
              "id": "p-1",
              "ad": "Deneme",
              "todo_list": [
                {"id":"t1","task":"Görev","assignee":"Dr. Veli Kaya, Cem",
                 "assigned_to":"Dr. Veli Kaya, Cem","completed_by":"Öğrenci Ayşe"}
              ]
            }
        """.trimIndent()
        val p = gson.fromJson(ham, Project::class.java)
        val t = p.todoList[0]
        assertEquals(listOf("Dr. Veli Kaya", "Cem"), t.assignedTo.toList())
        assertEquals("Öğrenci Ayşe", t.completedBy)
    }
}
