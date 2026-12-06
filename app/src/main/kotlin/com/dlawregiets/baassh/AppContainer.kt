package com.dlawregiets.baassh

import android.content.Context
import com.dlawregiets.baassh.core.data.DatabaseFactory
import com.dlawregiets.baassh.core.data.HostRepository
import com.dlawregiets.baassh.core.data.KeyRepository
import com.dlawregiets.baassh.core.data.RoomHostRepository
import com.dlawregiets.baassh.core.data.RoomKnownHostRepository
import com.dlawregiets.baassh.core.data.RoomKeyRepository
import com.dlawregiets.baassh.core.data.RoomShortcutRepository
import com.dlawregiets.baassh.core.data.ShortcutRepository
import com.dlawregiets.baassh.core.security.KeystoreEcKeys
import com.dlawregiets.baassh.core.security.KeystoreSecretStore
import com.dlawregiets.baassh.core.security.SecretStore
import com.dlawregiets.baassh.core.update.UpdateController
import com.dlawregiets.baassh.feature.terminal.TerminalController

class AppContainer(
    context: Context,
    private val biometricGate: com.dlawregiets.baassh.core.security.BiometricGate,
) {
    init {
        SessionService.onDisconnectAll = { terminalController.disconnectAll() }
    }

    val appLock = AppLockManager(context.applicationContext, biometricGate)
    val onboarding = OnboardingManager(context.applicationContext)
    val secretStore: SecretStore = KeystoreSecretStore(context.applicationContext, biometricGate)
    private val database by lazy { DatabaseFactory.create(context.applicationContext, secretStore) }
    val hostRepository: HostRepository by lazy { RoomHostRepository(database.hostDao()) }
    val keyRepository: KeyRepository by lazy {
        RoomKeyRepository(
            database.keyDao(),
            secretStore,
            hardwareKeys = KeystoreEcKeys(biometricGate),
        )
    }
    val knownHostRepository: com.dlawregiets.baassh.core.data.KnownHostRepository by lazy {
        RoomKnownHostRepository(database.knownHostDao())
    }
    val shortcutRepository: ShortcutRepository by lazy { RoomShortcutRepository(database.shortcutDao()) }
    val appearanceRepository: com.dlawregiets.baassh.core.terminal.AppearanceRepository by lazy {
        PrefsAppearanceRepository(context.applicationContext)
    }
    val sessionPreferences: com.dlawregiets.baassh.core.terminal.SessionPreferences by lazy {
        PrefsSessionPreferences(context.applicationContext)
    }
    val updateController: UpdateController by lazy {
        UpdateController(context.applicationContext, BuildConfig.VERSION_CODE)
    }
    val terminalController: TerminalController by lazy {
        TerminalController(
            context.applicationContext,
            keyRepository,
            knownHostRepository,
            PrefsTerminalTabStore(context.applicationContext),
            BuildConfig.DEBUG,
        )
    }
}
