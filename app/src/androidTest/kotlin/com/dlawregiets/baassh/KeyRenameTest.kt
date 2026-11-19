package com.dlawregiets.baassh

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.dlawregiets.baassh.core.data.KeyRepository
import com.dlawregiets.baassh.core.data.UnlockedKey
import com.dlawregiets.baassh.core.designsystem.BaasshTheme
import com.dlawregiets.baassh.core.model.KeyAlgorithm
import com.dlawregiets.baassh.core.model.SshKeySummary
import com.dlawregiets.baassh.feature.keys.KeysScreen
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class KeyRenameTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun renameUpdatesTheKeyName() {
        val summary = SshKeySummary(
            id = "k1",
            name = "id_ed25519",
            algorithm = KeyAlgorithm.ED25519,
            publicKeyOpenSsh = "ssh-ed25519 AAAA fixture",
            fingerprintSha256 = "SHA256:fixture",
            requiresBiometric = false,
            usedByHostCount = 0,
            createdAt = Instant.EPOCH,
        )
        var renamed: Pair<String, String>? = null
        val repository = object : KeyRepository {
            override fun observeAll(): Flow<List<SshKeySummary>> = flowOf(listOf(summary))
            override suspend fun generate(name: String, algorithm: KeyAlgorithm, passphrase: CharArray?) = summary
            override suspend fun importPem(name: String, pem: ByteArray, passphrase: CharArray?) = summary
            override suspend fun delete(id: String) = Unit
            override suspend fun rename(id: String, name: String) {
                renamed = id to name
            }
            override suspend fun get(id: String): SshKeySummary? = summary
            override suspend fun privateKey(id: String, prompt: String): UnlockedKey? = null
        }
        composeRule.setContent { BaasshTheme { KeysScreen(repository) } }

        composeRule.onNodeWithContentDescription("Rename key").performClick()
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNode(hasSetTextAction()).performTextInput("work key")
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitForIdle()

        assertEquals("k1" to "work key", renamed)
    }
}
