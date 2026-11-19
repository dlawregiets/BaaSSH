package com.dlawregiets.baassh

import android.app.Application

/** Holds the process-wide container so an Activity restart cannot drop live sessions. */
class BaasshApplication : Application() {
    val biometricGate by lazy { AndroidBiometricGate() }
    val container by lazy { AppContainer(this, biometricGate) }
}
