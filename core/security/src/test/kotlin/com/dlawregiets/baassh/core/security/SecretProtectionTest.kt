package com.dlawregiets.baassh.core.security

import org.junit.Assert.assertEquals
import org.junit.Test

class SecretProtectionTest {
    @Test
    fun prefersStrongBiometrics() {
        assertEquals(
            SecretProtection.BIOMETRIC,
            selectSecretProtection(biometricStrong = true, deviceSecure = true, deviceCredential = true),
        )
    }

    @Test
    fun fallsBackToDeviceCredential() {
        assertEquals(
            SecretProtection.DEVICE_CREDENTIAL,
            selectSecretProtection(biometricStrong = false, deviceSecure = true, deviceCredential = true),
        )
    }

    @Test
    fun requiresSecureDeviceLock() {
        assertEquals(
            SecretProtection.NONE,
            selectSecretProtection(biometricStrong = false, deviceSecure = false, deviceCredential = true),
        )
        assertEquals(
            SecretProtection.NONE,
            selectSecretProtection(biometricStrong = false, deviceSecure = true, deviceCredential = false),
        )
    }
}
