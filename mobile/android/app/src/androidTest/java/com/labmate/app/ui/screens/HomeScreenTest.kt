package com.labmate.app.ui.screens

import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.labmate.app.ui.theme.LabMateTheme
import com.labmate.app.ui.viewmodel.LabMateViewModel
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test

class HomeScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val viewModel: LabMateViewModel = mockk(relaxed = true)

    @Test
    fun homeScreen_displaysTitleAndFab() {
        every { viewModel.projects } returns MutableStateFlow(emptyList())

        composeTestRule.setContent {
            LabMateTheme {
                HomeScreen(
                    viewModel = viewModel,
                    windowSize = WindowWidthSizeClass.Compact,
                    onProjectClick = {},
                    onSettingsClick = {},
                    onLogsClick = {}
                )
            }
        }

        // Check if title exists (using string or resource if possible, here using a subset for simplicity)
        composeTestRule.onNodeWithText("LABMATE", substring = true).assertIsDisplayed()
        
        // Check FAB
        composeTestRule.onNodeWithContentDescription("Create", substring = true).assertIsDisplayed()
    }

    @Test
    fun clickingFab_opensCreateProjectDialog() {
        every { viewModel.projects } returns MutableStateFlow(emptyList())

        composeTestRule.setContent {
            LabMateTheme {
                HomeScreen(
                    viewModel = viewModel,
                    windowSize = WindowWidthSizeClass.Compact,
                    onProjectClick = {},
                    onSettingsClick = {},
                    onLogsClick = {}
                )
            }
        }

        // Click FAB
        composeTestRule.onNodeWithContentDescription("Create", substring = true).performClick()

        // Check if dialog title is displayed
        composeTestRule.onNodeWithText("Create", substring = true).assertIsDisplayed()
    }
}
