package de.nyxnord.kraftlog.data.preferences

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** App-wide UI preferences. */
class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    private val _weightOnlyMode = MutableStateFlow(prefs.getBoolean(KEY_WEIGHT_ONLY, false))

    /** When true the app only shows body-weight tracking and hides all workout features. */
    val weightOnlyMode: StateFlow<Boolean> = _weightOnlyMode.asStateFlow()

    fun setWeightOnlyMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WEIGHT_ONLY, enabled).apply()
        _weightOnlyMode.value = enabled
    }

    private companion object {
        const val KEY_WEIGHT_ONLY = "weight_only_mode"
    }
}
