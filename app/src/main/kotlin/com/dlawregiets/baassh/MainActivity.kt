package com.dlawregiets.baassh

import android.os.Build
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
        // Screenshots are allowed, but the recents preview must not show terminal
        // contents. Below API 33 the two cannot be separated, so keep the window secure.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(false)
        } else {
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
