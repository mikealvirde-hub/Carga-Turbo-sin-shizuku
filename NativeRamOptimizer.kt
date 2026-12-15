package com.mike.cargaturbo

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class OptimizationResult(
    val cleanedApps: List<AppItemInfo>,
    val freedRamMb: Int,
    val skippedCount: Int
)

object NativeRamOptimizer {

    fun hasUsageStatsPermission(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Throwable) {
            false
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(context.packageName)
        } catch (_: Throwable) {
            true
        }
    }

    fun openUsageAccessSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Throwable) {}
    }

    fun requestIgnoreBatteryOptimizations(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Throwable) {}
    }

    fun getAvailableRamMb(context: Context): Int {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            (memInfo.availMem / (1024L * 1024L)).toInt()
        } catch (_: Throwable) {
            0
        }
    }

    private fun getRecentlyUsedPackages(context: Context): Set<String> {
        if (!hasUsageStatsPermission(context)) return emptySet()
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val end = System.currentTimeMillis()
            val start = end - (1000L * 60L * 60L * 6L) // Últimas 6 horas
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)
            stats?.filter { it.totalTimeInForeground > 0 }
                ?.sortedByDescending { it.lastTimeUsed }
                ?.map { it.packageName }
                ?.toSet() ?: emptySet()
        } catch (_: Throwable) {
            emptySet()
        }
    }

    suspend fun runSilentOptimization(
        context: Context,
        userOverrides: Map<String, Boolean>,
        onAppOptimized: (AppItemInfo) -> Unit
    ): OptimizationResult = withContext(Dispatchers.IO) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val ramBefore = getAvailableRamMb(context)

        val recentPackages = getRecentlyUsedPackages(context)
        val allUserApps = AppClassifier.scanInstalledApps(context, userOverrides)

        // Priorizar aplicaciones usadas recientemente para limpiarlas primero
        val sortedApps = allUserApps.sortedByDescending { recentPackages.contains(it.packageName) }

        val cleaned = mutableListOf<AppItemInfo>()
        var skipped = 0

        for (app in sortedApps) {
            // Nunca tocar bancos, sistema esencial, WhatsApp ni Facebook
            if (app.isLockedSystemOrBank || app.isProtected || app.category == AppCategory.BANK) {
                skipped++
                continue
            }

            try {
                am.killBackgroundProcesses(app.packageName)
                cleaned.add(app)
                withContext(Dispatchers.Main) {
                    onAppOptimized(app)
                }
            } catch (_: Throwable) {}
        }

        // Sugerir al recolector de memoria liberar bloques inactivos
        try {
            System.gc()
        } catch (_: Throwable) {}

        val ramAfter = getAvailableRamMb(context)
        val freed = (ramAfter - ramBefore).coerceAtLeast(0)

        OptimizationResult(
            cleanedApps = cleaned,
            freedRamMb = freed,
            skippedCount = skipped
        )
    }
}
