package com.dlawregiets.baassh

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class OnboardingManager(context: Context) {
    private val prefs = context.getSharedPreferences("baassh.onboarding", Context.MODE_PRIVATE)
    private val _completed = MutableStateFlow(prefs.getBoolean(KEY_DONE, false))
    val completed: StateFlow<Boolean> = _completed.asStateFlow()

    fun complete() {
        prefs.edit().putBoolean(KEY_DONE, true).apply()
        _completed.value = true
    }

    private companion object {
        const val KEY_DONE = "done"
    }
}
