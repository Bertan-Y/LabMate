package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveRevisionParserTest {

    @Test
    fun `parse alanlari dogru cikarir ve tarihi normallestirir`() {
        val payload = """
            {"revisions":[
              {"id":"rev-001","modifiedTime":"2026-07-26T19:40:12.000Z","lastModifyingUserName":"Bertan Yurteri","size":"1234"},
              {"id":"rev_002","modifiedTime":"2026-07-26T20:00:00.000Z","lastModifyingUserName":"","size":""}
            ]}
        """.trimIndent()

        val revisions = DriveRevisionParser.parse(payload)
        assertEquals(2, revisions.size)

        val first = revisions[0]
        assertEquals("rev-001", first.id)
        assertEquals("2026-07-26 19:40:12", first.modifiedTime)
        assertEquals("Bertan Yurteri", first.author)
        assertEquals("1234", first.size)

        assertEquals("Bilinmeyen", revisions[1].author)
        assertEquals("rev_002", revisions[1].id)
    }

    @Test
    fun `parse guvensiz kimlik ve eksik alanlari atlar`() {
        val payload = """
            {"revisions":[
              {"id":"rev/../tehlikeli","modifiedTime":"2026-07-26T19:40:12.000Z"},
              {"id":"","modifiedTime":"2026-07-26T19:40:12.000Z"},
              {"modifiedTime":"2026-07-26T19:40:12.000Z"},
              {"id":"gecerli1"}
            ]}
        """.trimIndent()
        val revisions = DriveRevisionParser.parse(payload)
        assertEquals(1, revisions.size)
        assertEquals("gecerli1", revisions[0].id)
        assertEquals("Bilinmeyen", revisions[0].author)
    }

    @Test
    fun `parse gecersiz veya beklenmeyen gobekte bos dondurur`() {
        assertTrue(DriveRevisionParser.parse("{invalid").isEmpty())
        assertTrue(DriveRevisionParser.parse("").isEmpty())
        assertTrue(DriveRevisionParser.parse("[1,2]").isEmpty())
        assertTrue(DriveRevisionParser.parse("""{"revisions":"yok"}""").isEmpty())
        assertTrue(DriveRevisionParser.parse("""{"other":[]}""").isEmpty())
    }
}
