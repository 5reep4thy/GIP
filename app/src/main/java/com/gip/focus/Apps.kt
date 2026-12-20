package com.gip.focus

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.provider.AlarmClock
import android.telecom.TelecomManager

data class AppEntry(val pkg: String, val label: String, val icon: Drawable) {
    override fun toString() = label
}

object Apps {
    /** Never blocked, but their pop-ups alone do not mean that the app on screen changed. */
    val systemSurfaces = setOf("android", "com.android.systemui")

    private val alwaysCritical = systemSurfaces + setOf(
        // Calls and emergency calling
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.incallui",
        "com.samsung.android.incallui",
        "com.android.emergency",
        "com.google.android.apps.safetyhub",
        // Government emergency alerts
        "com.android.cellbroadcastreceiver",
        "com.android.cellbroadcastreceiver.module",
        "com.google.android.cellbroadcastreceiver",
        // Permission prompts raised by allowed apps
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
    )

    /** System functions that stay reachable in every session, including the dialer and alarms. */
    fun critical(context: Context): Set<String> {
        val dialer = context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        val clock = resolve(context, Intent(AlarmClock.ACTION_SHOW_ALARMS))
        return alwaysCritical + setOfNotNull(dialer, clock)
    }

    fun launcher(context: Context): String? =
        resolve(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))

    /** Every app with a launcher icon, or only [pkg]. Loads icons, so call it off the main thread. */
    fun launchable(context: Context, pkg: String? = null): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
        return pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != context.packageName }
            .map { AppEntry(it.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm)) }
            .sortedBy { it.label.lowercase() }
    }

    private fun resolve(context: Context, intent: Intent): String? =
        context.packageManager
            .resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
            ?.takeIf { it != "android" } // "android" is the chooser: no default is set
}
