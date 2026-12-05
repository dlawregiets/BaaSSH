package com.dlawregiets.baassh.core.update

import android.content.Context
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface UpdateState {
    data object Idle : UpdateState

    data object Checking : UpdateState

    data object UpToDate : UpdateState

    data class Available(val versionName: String) : UpdateState

    data object NeedsPermission : UpdateState

    data class Downloading(val percent: Int) : UpdateState

    data object Installing : UpdateState

    data class Failed(val message: String) : UpdateState
}

class UpdateController(
    context: Context,
    private val currentVersionCode: Int,
) {
    private val checker = UpdateChecker()
    private val installer = ApkInstaller(context.applicationContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var latest: Update? = null

    fun check() {
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        _state.value = UpdateState.Checking
        scope.launch {
            _state.value = try {
                val update = checker.checkForUpdate(currentVersionCode)
                latest = update
                if (update == null) UpdateState.UpToDate else UpdateState.Available(update.versionName)
            } catch (e: IOException) {
                UpdateState.Failed(e.message ?: "Could not check for updates")
            }
        }
    }

    fun install() {
        val update = latest ?: return
        val current = _state.value
        if (current is UpdateState.Checking || current is UpdateState.Downloading) return
        if (!installer.canInstallPackages()) {
            _state.value = UpdateState.NeedsPermission
            // One tap: explain why, then open the grant screen. Granting returns to this row.
            installer.openInstallPermissionSettings()
            return
        }
        _state.value = UpdateState.Downloading(0)
        scope.launch {
            // Subscribe before the commit, or a fast status can arrive with no listener.
            val status = CompletableDeferred<InstallResult>()
            val subscription = launch(start = CoroutineStart.UNDISPATCHED) {
                status.complete(InstallResults.results.first())
            }
            try {
                installer.install(update) { percent ->
                    _state.value = if (percent >= 100) UpdateState.Installing else UpdateState.Downloading(percent)
                }
            } catch (e: Exception) {
                subscription.cancel()
                _state.value = UpdateState.Failed(e.message ?: "The update could not be installed")
                return@launch
            }
            _state.value = when (val result = status.await()) {
                InstallResult.Success -> UpdateState.Idle
                is InstallResult.Failure -> UpdateState.Failed(result.message)
            }
        }
    }
}
