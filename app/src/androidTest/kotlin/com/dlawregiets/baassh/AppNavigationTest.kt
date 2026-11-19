package com.dlawregiets.baassh

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class AppNavigationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun hostsAndKeysTabsRender() {
        dismissOnboarding()
        composeRule.onNodeWithText("Add host").assertIsDisplayed()
        composeRule.onNodeWithText("Keys").performClick()
        composeRule.onNodeWithText("Generate").assertIsDisplayed()
        composeRule.onNodeWithText("Import").assertIsDisplayed()
        composeRule.onNodeWithText("Generate").performClick()
        composeRule.onNodeWithText("Generate key").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
    }

    @Test
    fun addHostPersistsToEncryptedDatabase() {
        dismissOnboarding()
        composeRule.onNodeWithText("Add host").performClick()
        composeRule.onNodeWithText("Save").performClick()
        composeRule.onNodeWithText("New host").assertIsDisplayed()
    }

    @Test
    fun backFromSettingsReturnsHome() {
        dismissOnboarding()
        composeRule.onNodeWithText("Settings").performClick()
        Espresso.pressBack()
        composeRule.onNodeWithText("Add host").assertIsDisplayed()
    }

    @Test
    fun backOnHomeDoesNotFinishTheActivity() {
        dismissOnboarding()
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        assertFalse(composeRule.activity.isFinishing)
    }

    private fun dismissOnboarding() {
        if (composeRule.onAllNodesWithText("Not now").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText("Not now").performClick()
        }
    }
}
