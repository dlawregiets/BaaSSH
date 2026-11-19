package com.dlawregiets.baassh

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextInput
import com.dlawregiets.baassh.core.designsystem.PrivateInputDialog
import org.junit.Rule
import org.junit.Test

class PrivateInputAccessibilityTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun maskedInputAnnouncesCharacterCount() {
        composeRule.setContent {
            PrivateInputDialog(
                title = "Password for test",
                subtitle = "Private input",
                onCancel = {},
                onSubmit = {},
            )
        }
        composeRule.onNodeWithContentDescription("Password empty").assertExists()
        composeRule.onNodeWithContentDescription("Password empty").performTextInput("a")
        composeRule.onNodeWithContentDescription("1 character entered").assertExists()
    }
}
