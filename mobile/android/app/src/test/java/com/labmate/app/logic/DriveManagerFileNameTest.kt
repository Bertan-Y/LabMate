package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DriveManagerFileNameTest {

    @Test
    fun `gecerli proje dosyasindan pid cikarir`() {
        assertEquals("42", DriveProjectFileNames.projectIdFromFileName("LM_Project_42.json"))
    }

    @Test
    fun `karmaşık kimlikli proje dosyasindan pid cikarir`() {
        assertEquals(
            "abc-123",
            DriveProjectFileNames.projectIdFromFileName("LM_Project_abc-123.json")
        )
    }

    @Test
    fun `dizin dosyasi proje olarak yorumlanmaz`() {
        assertNull(DriveProjectFileNames.projectIdFromFileName("LabMate_Mine.json"))
        assertNull(DriveProjectFileNames.projectIdFromFileName("LabMate_Members.json"))
    }

    @Test
    fun `pid bos olan dosya null dondurur`() {
        assertNull(DriveProjectFileNames.projectIdFromFileName("LM_Project_.json"))
    }

    @Test
    fun `json disi uzanti null dondurur`() {
        assertNull(DriveProjectFileNames.projectIdFromFileName("LM_Project_42.json.enc"))
        assertNull(DriveProjectFileNames.projectIdFromFileName("LM_Project_42"))
    }

    @Test
    fun `on ek kucuk harf baslarsa null dondurur`() {
        assertNull(DriveProjectFileNames.projectIdFromFileName("LM_project_x.json"))
        assertNull(DriveProjectFileNames.projectIdFromFileName("lm_project_42.json"))
    }

    @Test
    fun `bos ve gecersiz girdiler null dondurur`() {
        assertNull(DriveProjectFileNames.projectIdFromFileName(""))
        assertNull(DriveProjectFileNames.projectIdFromFileName(".json"))
        assertNull(DriveProjectFileNames.projectIdFromFileName("LM_Project_"))
        assertNull(DriveProjectFileNames.projectIdFromFileName("LM_Project_.JSON"))
    }

    @Test
    fun `ic ice olabilecek sinir durumlari guvenli kalir`() {
        assertEquals("x", DriveProjectFileNames.projectIdFromFileName("LM_Project_x.json"))
        assertEquals(
            "0",
            DriveProjectFileNames.projectIdFromFileName("LM_Project_0.json")
        )
        assertEquals(
            "LM_Project_",
            DriveProjectFileNames.projectIdFromFileName("LM_Project_LM_Project_.json")
        )
    }
}
