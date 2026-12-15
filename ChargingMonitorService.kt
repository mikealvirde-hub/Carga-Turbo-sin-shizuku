package com.mike.cargaturbo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

class ChargingMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var monitorJob: Job? = null
    private lateinit var prefs: PrefsRepository
    private var isCurrentlyPluggedSession = false
    private var lastOptimizationTimestamp = 0L

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            readBatteryMetrics(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsRepository(this)
        createNotificationChannel()
        startForeground(101, buildNotification("Monitoreo silencioso de carga activo"))

        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        startTelemetryLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            Intent.ACTION_POWER_CONNECTED -> handlePowerConnected()
            Intent.ACTION_POWER_DISCONNECTED -> handlePowerDisconnected()
            ACTION_HIBERNATE_NOW -> triggerSilentOptimization(resetList = true)
        }
        return START_STICKY
    }

    private fun handlePowerConnected() {
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        prefs.saveSessionStart(level, System.currentTimeMillis())

        isCurrentlyPluggedSession = true
        TelemetryBus.update {
            it.copy(isCharging = true, optimizedNow = emptyList(), freedRamMb = 0)
        }

        if (prefs.autoHibernateEnabled) {
            triggerSilentOptimization(resetList = true)
        }
    }

    private fun handlePowerDisconnected() {
        val currentState = TelemetryBus.state.value
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val currentLevel = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val startLevel = prefs.getSessionStartLevel(currentLevel)
        val startTime = prefs.getSessionStartTime(System.currentTimeMillis())

        val gained = (currentLevel - startLevel).coerceAtLeast(0)
        val minutes = (((System.currentTimeMillis() - startTime) / 60000L).toInt()).coerceAtLeast(1)
        val count = currentState.optimizedNow.size

        val summary = if (count > 0 || gained > 0) {
            ChargeSessionSummary(
                gainedPercent = gained,
                durationMinutes = minutes,
                optimizedCount = count,
                freedRamMb = currentState.freedRamMb,
                timestamp = System.currentTimeMillis()
            )
        } else {
            currentState.lastSummary
        }

        isCurrentlyPluggedSession = false
        TelemetryBus.update {
            it.copy(
                isCharging = false,
                currentMa = 0,
                lastSummary = summary
            )
        }
        updateNotification("En espera · Listo para priorizar carga")
    }

    private fun triggerSilentOptimization(resetList: Boolean) {
        lastOptimizationTimestamp = System.currentTimeMillis()
        scope.launch {
            val list = if (resetList) mutableListOf() else TelemetryBus.state.value.optimizedNow.toMutableList()
            val result = NativeRamOptimizer.runSilentOptimization(
                context = this@ChargingMonitorService,
                userOverrides = prefs.getOverrides()
            ) { app ->
                if (list.none { it.packageName == app.packageName }) {
                    list.add(app)
                }
                TelemetryBus.update {
                    it.copy(optimizedNow = list.toList())
                }
            }
            TelemetryBus.update {
                it.copy(
                    freedRamMb = (it.freedRamMb + result.freedRamMb).coerceAtLeast(result.freedRamMb),
                    availableRamMb = NativeRamOptimizer.getAvailableRamMb(this@ChargingMonitorService)
                )
            }
            updateNotification("Carga Priorizada · ${list.size} apps limpiadas en silencio")
        }
    }

    private fun startTelemetryLoop() {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            while (isActive) {
                val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                if (intent != null) {
                    readBatteryMetrics(intent)
                }
                // Si el cable sigue conectado y modo automático está activo, mantiene limpia la RAM cada 90s
                if (isCurrentlyPluggedSession && prefs.autoHibernateEnabled) {
                    val elapsed = System.currentTimeMillis() - lastOptimizationTimestamp
                    if (elapsed > 90_000L) {
                        triggerSilentOptimization(resetList = false)
                    }
                }
                delay(2000L)
            }
        }
    }

    private fun readBatteryMetrics(intent: Intent) {
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL ||
                plugged != 0

        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val pct = if (scale > 0) (level * 100) / scale else level

        val tempRaw = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300)
        val tempC = tempRaw / 10f

        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val rawCurrent = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val ma = when {
            abs(rawCurrent) > 10000 -> abs(rawCurrent) / 1000
            rawCurrent != Int.MIN_VALUE -> abs(rawCurrent)
            else -> 0
        }

        if (isCharging && !isCurrentlyPluggedSession && prefs.autoHibernateEnabled) {
            isCurrentlyPluggedSession = true
            prefs.saveSessionStart(pct, System.currentTimeMillis())
            triggerSilentOptimization(resetList = true)
        } else if (!isCharging && isCurrentlyPluggedSession) {
            handlePowerDisconnected()
        }

        val availRam = NativeRamOptimizer.getAvailableRamMb(this)

        TelemetryBus.update {
            it.copy(
                isCharging = isCharging,
                batteryLevel = pct,
                temperatureCelsius = tempC,
                currentMa = if (isCharging) ma else 0,
                availableRamMb = availRam
            )
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Prioridad de Carga",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Optimiza RAM y prioriza carga silenciosamente sin afectar apps bancarias"
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("CargaTurbo · creador: Mike 🐻")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(101, buildNotification(text))
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(batteryReceiver)
        } catch (_: Exception) {}
        scope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "cargaturbo_native_channel"
        const val ACTION_HIBERNATE_NOW = "com.mike.cargaturbo.ACTION_HIBERNATE_NOW"
    }
}
