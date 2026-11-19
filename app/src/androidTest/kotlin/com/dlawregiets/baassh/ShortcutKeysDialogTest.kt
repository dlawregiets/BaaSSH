package com.dlawregiets.baassh

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.dlawregiets.baassh.core.data.Shortcut
import com.dlawregiets.baassh.core.data.ShortcutRepository
import com.dlawregiets.baassh.feature.terminal.ShortcutEditorScreen
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ShortcutKeysDialogTest {
    @get:Rule
    val composeRule = createComposeRule()

    private class FakeShortcuts : ShortcutRepository {
        private val flow = MutableStateFlow<List<Shortcut>>(emptyList())
        override fun observeAll(): Flow<List<Shortcut>> = flow.asStateFlow()
        override suspend fun ensureDefaults() = Unit
        override suspend fun delete(id: String) {
            flow.value = flow.value.filterNot { it.id == id }
        }
        override suspend fun move(id: String, delta: Int) = Unit
        override suspend fun upsert(shortcut: Shortcut) {
            flow.value = flow.value.filterNot { it.id == shortcut.id } + shortcut
        }
        fun payloadOf(label: String): String? =
            flow.value.firstOrNull { it.label == label }?.payload
    }

    @Test
    fun keystrokeComboBecomesAShortcut() {
        val repository = FakeShortcuts()
        composeRule.setContent { ShortcutEditorScreen(repository, onClose = {}) }

        composeRule.onNodeWithText("Add custom key").performScrollTo().performClick()
        val fields = composeRule.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("DETACH")
        fields[2].performTextInput("ctrl-a d")
        composeRule.onNodeWithText("Sends: Ctrl-A d").assertExists()
        composeRule.onNodeWithText("Add").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Ctrl-A d").assertExists()
        assertEquals("\u0001d", repository.payloadOf("DETACH"))
    }
}
