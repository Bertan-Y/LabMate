package com.labmate.app.logic

import com.labmate.app.logic.preferences.SettingsManager
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CommandParserTest {

    private lateinit var parser: CommandParser
    private lateinit var settingsManager: SettingsManager

    @Before
    fun setup() {
        parser = CommandParser()
        settingsManager = mockk(relaxed = true)
    }

    @Test
    fun `default parsing - GoToNewNote intent should match correctly`() {
        val result1 = parser.parse("yeni not")
        val result2 = parser.parse("bana yeni bir deney notu açar mısın")
        
        assertTrue(result1 is CommandParser.GlobalVoiceIntent.GoToNewNote)
        assertTrue(result2 is CommandParser.GlobalVoiceIntent.GoToNewNote)
    }

    @Test
    fun `default parsing - SaveDocument intent should match correctly`() {
        val result1 = parser.parse("kaydet")
        val result2 = parser.parse("notu kaydet")
        
        assertTrue(result1 is CommandParser.LocalVoiceIntent.SaveDocument)
        assertTrue(result2 is CommandParser.LocalVoiceIntent.SaveDocument)
    }

    @Test
    fun `default parsing - SetDuration with time expressions should parse successfully`() {
        val result = parser.parse("5 dakika 30 saniye")
        assertTrue(result is CommandParser.LocalVoiceIntent.SetDuration)
        assertEquals(330, (result as CommandParser.LocalVoiceIntent.SetDuration).totalSeconds)
    }

    @Test
    fun `custom personalized calibration parsing - custom commands should take priority`() {
        // Setup mock return values representing custom learned voice phrases
        every { settingsManager.customNewNoteCmd } returns "not al dostum"
        every { settingsManager.customSaveCmd } returns "notu sakla"
        every { settingsManager.customNextStepCmd } returns "ilerle"
        every { settingsManager.customPrevStepCmd } returns "geri bas"
        every { settingsManager.customLabNotebookCmd } returns "defterimi aç"

        // Test custom wake and navigate command
        val customNewNoteResult = parser.parse("lütfen hemen bir not al dostum", settingsManager)
        assertTrue(customNewNoteResult is CommandParser.GlobalVoiceIntent.GoToNewNote)

        // Test custom save command
        val customSaveResult = parser.parse("her şeyi notu sakla lütfen", settingsManager)
        assertTrue(customSaveResult is CommandParser.LocalVoiceIntent.SaveDocument)

        // Test custom next step command
        val customNextResult = parser.parse("prosedürde ilerle", settingsManager)
        assertTrue(customNextResult is CommandParser.LocalVoiceIntent.NextStep)

        // Test custom prev step command
        val customPrevResult = parser.parse("bir adım geri bas", settingsManager)
        assertTrue(customPrevResult is CommandParser.LocalVoiceIntent.PreviousStep)
    }

    @Test
    fun `dilution voice command should parse and calculate stock volume`() {
        val result = parser.parse("stok 10 molar hedef 2 molar 500 mililitre")
        assertTrue(result is CommandParser.LocalVoiceIntent.DilutionCalculation)
        val dilution = result as CommandParser.LocalVoiceIntent.DilutionCalculation
        assertEquals(10.0, dilution.c1, 0.001)
        assertEquals(2.0, dilution.c2, 0.001)
        assertEquals(500.0, dilution.v2, 0.001)
        assertEquals(100.0, dilution.resultV1, 0.001)
    }

    @Test
    fun `tamam during procedure should advance step not stop alarm when parsed locally`() {
        val result = parser.parse("tamam")
        assertTrue(result is CommandParser.LocalVoiceIntent.NextStep)
    }

    @Test
    fun `parseTimeToSeconds should accurately convert various time formats`() {
        assertEquals(5, parser.parseTimeToSeconds("5 saniye"))
        assertEquals(300, parser.parseTimeToSeconds("5 dk"))
        assertEquals(300, parser.parseTimeToSeconds("5 dakika"))
        assertEquals(3600, parser.parseTimeToSeconds("1 saat"))
        assertEquals(3930, parser.parseTimeToSeconds("1 saat 5 dakika 30 saniye"))
    }
}
