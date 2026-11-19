package com.dlawregiets.baassh

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.dlawregiets.baassh.core.designsystem.PrivateInputDialog
import com.dlawregiets.baassh.core.designsystem.BaasshTheme
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test

class PrivateInputTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun systemPasswordFieldProducesBytes() {
        var submitted: ByteArray? = null
        composeRule.setContent {
            BaasshTheme {
                PrivateInputDialog(
                    title = "Password",
                    subtitle = "Test",
                    onCancel = {},
                    onSubmit = { submitted = it },
                )
            }
        }
        composeRule.onNodeWithContentDescription("Password empty").performTextInput("test")
        composeRule.onNodeWithText("Connect").performClick()
        composeRule.waitForIdle()
        assertNotNull(submitted)
        assertArrayEquals("test".toByteArray(), submitted)
    }
}
