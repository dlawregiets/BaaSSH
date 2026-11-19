package com.dlawregiets.baassh

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test

class ShortcutEditorTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun defaultsAppearInTheEditor() {
        if (composeRule.onAllNodesWithText("Not now").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText("Not now").performClick()
        }
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Shortcut bar").performClick()
        composeRule.onNodeWithText("Live preview").assertIsDisplayed()
        composeRule.onNodeWithText("Add custom key").performScrollTo().assertIsDisplayed()
    }
}
