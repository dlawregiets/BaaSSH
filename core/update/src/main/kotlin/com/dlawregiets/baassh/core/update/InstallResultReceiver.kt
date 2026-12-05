package com.dlawregiets.baassh.core.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import kotlinx.coroutines.flow.MutableSharedFlow

sealed interface InstallResult {
    data object Success : InstallResult

    data class Failure(val message: String) : InstallResult
}

object InstallResults {
    /**
     * `replay = 0` on purpose: a result from an earlier install must never be replayed
     * to a collector waiting on a new one. The controller subscribes before committing,
     * which is what keeps the one buffered slot from dropping.
     */
    val results: MutableSharedFlow<InstallResult> = MutableSharedFlow(extraBufferCapacity = 1)
}

/** Receives the installer session's status, and opens the confirmation dialog the system hands back. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> InstallResults.results.tryEmit(InstallResult.Success)

            PackageInstaller.STATUS_PENDING_USER_ACTION -> openConfirmation(context, intent)

            else -> InstallResults.results.tryEmit(
                InstallResult.Failure(
                    intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Install failed",
                ),
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun openConfirmation(context: Context, intent: Intent) {
        val confirmation = intent.getParcelableExtra(Intent.EXTRA_INTENT) as? Intent
        if (confirmation == null) {
            InstallResults.results.tryEmit(InstallResult.Failure("The installer returned no confirmation"))
            return
        }
        val opened = runCatching {
            context.startActivity(confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (!opened) InstallResults.results.tryEmit(InstallResult.Failure("Could not open the installer"))
    }

    companion object {
        const val PRIVATE_ACTION = "com.dlawregiets.baassh.core.update.INSTALL_STATUS"
    }
}
