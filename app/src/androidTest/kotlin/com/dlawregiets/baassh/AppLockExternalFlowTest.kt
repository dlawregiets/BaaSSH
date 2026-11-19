package com.dlawregiets.baassh

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dlawregiets.baassh.core.security.BiometricGate
import com.dlawregiets.baassh.core.security.BiometricRequest
import com.dlawregiets.baassh.core.security.BiometricResult
import javax.crypto.Cipher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppLockExternalFlowTest {
    private class AlwaysSuccessGate : BiometricGate {
        override suspend fun authenticate(request: BiometricRequest, cipher: Cipher?): BiometricResult =
            BiometricResult.Success
    }

    @Test
    fun externalPickerFlowDefersLockAndExpires() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appLock = AppLockManager(context, AlwaysSuccessGate())
        try {
            appLock.disable()
            appLock.enable()
            assertFalse(appLock.locked.value)

            appLock.beginExternalFlow(60_000)
            appLock.lock()
            assertFalse("picker flow should defer the lock", appLock.locked.value)

            appLock.endExternalFlow()
            appLock.lock()
            assertTrue("normal backgrounding locks again", appLock.locked.value)

            appLock.unlock()
            appLock.beginExternalFlow(200)
            appLock.lock()
            assertFalse("flow is still inside its grace period", appLock.locked.value)
            Thread.sleep(300)
            appLock.onForeground()
            assertTrue("expired external flow locks on return", appLock.locked.value)
        } finally {
            appLock.disable()
        }
    }
}
