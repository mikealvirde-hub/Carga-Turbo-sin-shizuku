package com.mike.cargaturbo

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Telephony

enum class AppCategory(val label: String) {
    BANK("Banco / Seguridad"),
    ALLOWED_SOCIAL("Red Social Permitida"),
    SYSTEM_CORE("Sistema Esencial"),
    USER_APP("App Optimizable")
}

data class AppItemInfo(
    val packageName: String,
    val appName: String,
    val category: AppCategory,
    val isProtected: Boolean,
    val isLockedSystemOrBank: Boolean
)

object AppClassifier {

    // Únicas redes sociales protegidas por defecto: WhatsApp y Facebook
    private val ALLOWED_SOCIAL_PACKAGES = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.facebook.katana",
        "com.facebook.lite",
        "com.facebook.mlite"
    )

    // Redes sociales que sí se optimizan/hibernan durante la carga
    private val HIBERNATE_SOCIAL_PACKAGES = setOf(
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.instagram.android",
        "com.instagram.lite",
        "com.twitter.android",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "com.snapchat.android",
        "com.facebook.orca",
        "com.discord",
        "com.reddit.frontpage",
        "com.pinterest",
        "com.linkedin.android"
    )

    // Bancos y billeteras digitales: blindados para no tocarlos ni generar alertas
    private val BANK_KEYWORDS = listOf(
        "bank", "banco", "banca", "bbva", "banamex", "citibanamex",
        "santander", "banorte", "hsbc", "scotiabank", "inbursa",
        "banregio", "afirme", "banbajio", "bajio", "azteca",
        "bancoppel", "coppel", "nu.production", "nubank", "mercadopago",
        "spinbyoxxo", "oxxo.spin", "stori", "klar", "uala", "ualá",
        "hey.banco", "heybanco", "albo", "fondeadora", "cuenca",
        "konfio", "clip", "paypal", "wallet", "finanzas", "credito",
        "billetera", "citi", "chase", "wellsfargo", "bankofamerica",
        "capitalone", "revolut", "wise", "binance", "bitso", "gbm",
        "actinver", "bursanet", "kuspit", "cetesdirecto", "invex",
        "mifel", "multiva", "vepormas", "bxplus", "sabadell", "intercam",
        "monex", "ci.banco", "cibanco", "fonacot", "infonavit", "afore",
        "profuturo", "sura", "xxi", "principal", "token", "netkey", "softtoken"
    )

    // Sistema indispensable, Wi-Fi, datos móviles, llamadas y SMS
    private val CRITICAL_PACKAGES = setOf(
        "com.mike.cargaturbo",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.providers.telephony",
        "com.android.mms",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.android.stk",
        "com.android.wifi.resources",
        "com.google.android.wifi.resources",
        "com.android.networkstack",
        "com.google.android.networkstack",
        "com.android.connectivity.resources",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending",
        "com.android.inputmethod.latin",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.miui.home",
        "com.sec.android.app.launcher",
        "com.google.android.apps.nexuslauncher",
        "com.android.launcher3"
    )

    fun isBankPackage(packageName: String, appLabel: String = ""): Boolean {
        val pkgLower = packageName.lowercase()
        val labelLower = appLabel.lowercase()
        if (HIBERNATE_SOCIAL_PACKAGES.contains(pkgLower)) return false
        return BANK_KEYWORDS.any { keyword ->
            pkgLower.contains(keyword) || labelLower.contains(keyword)
        }
    }

    fun getDefaultSmsAndDialerPackages(context: Context): Set<String> {
        val essentials = mutableSetOf<String>()
        try {
            Telephony.Sms.getDefaultSmsPackage(context)?.let { essentials.add(it) }
        } catch (_: Exception) {}

        try {
            val dialIntent = Intent(Intent.ACTION_DIAL)
            context.packageManager.queryIntentActivities(dialIntent, 0).forEach {
                it.activityInfo?.packageName?.let { pkg -> essentials.add(pkg) }
            }
        } catch (_: Exception) {}

        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            context.packageManager.queryIntentActivities(homeIntent, 0).forEach {
                it.activityInfo?.packageName?.let { pkg -> essentials.add(pkg) }
            }
        } catch (_: Exception) {}

        return essentials
    }

    fun isSystemEssential(appInfo: ApplicationInfo, dynamicEssentials: Set<String>): Boolean {
        val pkg = appInfo.packageName
        if (CRITICAL_PACKAGES.contains(pkg) || dynamicEssentials.contains(pkg)) return true
        if (pkg.startsWith("com.android.") ||
            pkg.startsWith("android") ||
            pkg.startsWith("com.qualcomm.") ||
            pkg.startsWith("com.mediatek.") ||
            pkg.startsWith("com.samsung.android.incallui") ||
            pkg.startsWith("com.samsung.android.telecom") ||
            pkg.startsWith("com.miui.securitycenter")
        ) {
            return true
        }
        val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val isUpdatedSystem = (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        val isPersistent = (appInfo.flags and ApplicationInfo.FLAG_PERSISTENT) != 0
        return isSystem || isUpdatedSystem || isPersistent
    }

    fun scanInstalledApps(context: Context, userOverrides: Map<String, Boolean>): List<AppItemInfo> {
        val pm = context.packageManager
        val dynamicEssentials = getDefaultSmsAndDialerPackages(context)
        val installed = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        val result = mutableListOf<AppItemInfo>()

        for (appInfo in installed) {
            val pkg = appInfo.packageName
            if (pkg == context.packageName) continue

            val label = try {
                pm.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                pkg
            }

            if (isSystemEssential(appInfo, dynamicEssentials)) {
                continue
            }

            val isBank = isBankPackage(pkg, label)
            if (isBank) {
                result.add(
                    AppItemInfo(
                        packageName = pkg,
                        appName = label,
                        category = AppCategory.BANK,
                        isProtected = true,
                        isLockedSystemOrBank = true
                    )
                )
                continue
            }

            val isAllowedSocial = ALLOWED_SOCIAL_PACKAGES.contains(pkg.lowercase())
            if (isAllowedSocial) {
                val protectedState = userOverrides[pkg] ?: true
                result.add(
                    AppItemInfo(
                        packageName = pkg,
                        appName = label,
                        category = AppCategory.ALLOWED_SOCIAL,
                        isProtected = protectedState,
                        isLockedSystemOrBank = false
                    )
                )
                continue
            }

            val protectedState = userOverrides[pkg] ?: false
            result.add(
                AppItemInfo(
                    packageName = pkg,
                    appName = label,
                    category = AppCategory.USER_APP,
                    isProtected = protectedState,
                    isLockedSystemOrBank = false
                )
            )
        }

        return result.sortedWith(
            compareByDescending<AppItemInfo> { it.isProtected }
                .thenBy { it.appName.lowercase() }
        )
    }
}
