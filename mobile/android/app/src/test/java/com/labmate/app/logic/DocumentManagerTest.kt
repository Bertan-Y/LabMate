package com.labmate.app.logic

import android.content.Context
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DocumentManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var documentManager: DocumentManager
    private val context: Context = mockk()

    @Before
    fun setup() {
        documentManager = DocumentManager(context)
    }

    @Test
    fun `readDocument and saveDocument for txt files should work correctly`() = runTest {
        val testFile = tempFolder.newFile("test.txt")
        val content = "Hello LabMate!"
        
        // Test Saving
        val saveSuccess = documentManager.saveDocument(testFile, content)
        assertEquals(true, saveSuccess)
        
        // Test Reading
        val readContent = documentManager.readDocument(testFile)
        assertEquals(content, readContent)
    }
    
    @Test
    fun `readDocument should return empty string if file does not exist`() = runTest {
        val nonExistentFile = File("non_existent.txt")
        val content = documentManager.readDocument(nonExistentFile)
        assertEquals("", content)
    }
}
