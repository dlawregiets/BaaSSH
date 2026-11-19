package com.dlawregiets.baassh

import android.os.Bundle
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import com.dlawregiets.baassh.core.designsystem.BaasshBackground
import com.dlawregiets.baassh.core.designsystem.BaasshTheme

class MainActivity : FragmentActivity() {
    private val container by lazy { (application as BaasshApplication).container }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (application as BaasshApplication).biometricGate.activity = this
        enableEdgeToEdge()
        if (!BuildConfig.DEBUG) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContent {
            BaasshTheme {
                BaasshBackground {
                    BaasshApp(container)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        container.appLock.onForeground()
    }

    override fun onStop() {
        if (!isChangingConfigurations) container.appLock.lock()
        super.onStop()
    }

    override fun onDestroy() {
        val gate = (application as BaasshApplication).biometricGate
        if (gate.activity === this) gate.activity = null
        super.onDestroy()
    }
}
