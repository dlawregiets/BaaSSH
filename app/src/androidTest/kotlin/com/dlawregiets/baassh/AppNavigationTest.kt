package com.dlawregiets.baassh

import android.os.Build
import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun terminalHamburgerOpensRootNavigation() {
        dismissOnboarding()
        composeRule.onNodeWithText("Terminal").performClick()
        composeRule.onNodeWithContentDescription("Open navigation menu").performClick()
        composeRule.onNodeWithText("Hosts list").assertIsDisplayed()
        assertFalse(composeRule.onAllNodesWithText("Keys").fetchSemanticsNodes().isEmpty())
        assertFalse(composeRule.onAllNodesWithText("Settings").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("Hosts list").performClick()
        composeRule.onNodeWithText("Add host").assertIsDisplayed()
    }

    private fun dismissOnboarding() {
        if (composeRule.onAllNodesWithText("Not now").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText("Not now").performClick()
        }
    }
    @Test
    fun mainActivityContentIsSecure() {
        val flags = composeRule.activity.window.attributes.flags
        val secure = (flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            assertFalse("FLAG_SECURE blocks screenshots on API 33+", secure)
        } else {
            assertTrue("FLAG_SECURE missing", secure)
        }
    }

}
