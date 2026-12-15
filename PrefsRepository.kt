package com.mike.cargaturbo

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ChargeSessionSummary(
    val gainedPercent: Int,
    val durationMinutes: Int,
    val optimizedCount: Int,
    val freedRamMb: Int,
    val timestamp: Long
)

data class LiveTelemetry(
    val isCharging: Boolean = false,
    val batteryLevel: Int = 0,
    val temperatureCelsius: Float = 0f,
    val currentMa: Int = 0,
    val availableRamMb: Int = 0,
    val freedRamMb: Int = 0,
    val optimizedNow: List<AppItemInfo> = emptyList(),
    val lastSummary: ChargeSessionSummary? = null
)

object TelemetryBus {
    private val _state = MutableStateFlow(LiveTelemetry())
    val state: StateFlow<LiveTelemetry> = _state.asStateFlow()

    fun update(transform: (LiveTelemetry) -> LiveTelemetry) {
        _state.value = transform(_state.value)
    }
}

class PrefsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("cargaturbo_native_prefs", Context.MODE_PRIVATE)

    var autoHibernateEnabled: Boolean
        get() = prefs.getBoolean("auto_hibernate", true)
        set(value) = prefs.edit().putBoolean("auto_hibernate", value).apply()

    fun getOverrides(): Map<String, Boolean> {
        val map = mutableMapOf<String, Boolean>()
        prefs.all.forEach { (key, value) ->
            if (key.startsWith("override_") && value is Boolean) {
                map[key.removePrefix("override_")] = value
            }
        }
        return map
    }

    fun setAppProtected(packageName: String, protected: Boolean) {
        prefs.edit().putBoolean("override_$packageName", protected).apply()
    }

    fun saveSessionStart(level: Int, timeMs: Long) {
        prefs.edit()
            .putInt("session_start_level", level)
            .putLong("session_start_time", timeMs)
            .apply()
    }

    fun getSessionStartLevel(defaultLevel: Int): Int =
        prefs.getInt("session_start_level", defaultLevel)

    fun getSessionStartTime(defaultTime: Long): Long =
        prefs.getLong("session_start_time", defaultTime)
}
