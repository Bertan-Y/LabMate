package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeySyncManagerParseTest {

    @Test
    fun `keys json uret ve coz round-trip yapar`() {
        val kaynak = linkedMapOf(
            "pid-1" to "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90",
            "proje-x" to "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff"
        )
        val json = KeySyncManager.keysJsonUret(kaynak)
        val sonuc = KeySyncManager.keysJsonCoz(json)
        assertEquals(kaynak, sonuc)
    }

    @Test
    fun `bos haritadan json bos harita dondurur`() {
        val json = KeySyncManager.keysJsonUret(emptyMap())
        assertEquals(emptyMap<String, String>(), KeySyncManager.keysJsonCoz(json))
    }

    @Test
    fun `bozuk json bos harita dondurur`() {
        assertTrue(KeySyncManager.keysJsonCoz("bozuk-json").isEmpty())
        assertTrue(KeySyncManager.keysJsonCoz("").isEmpty())
    }
}
