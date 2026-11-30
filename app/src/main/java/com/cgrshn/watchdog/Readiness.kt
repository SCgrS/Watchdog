package com.cgrshn.watchdog

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager

/**
 * The phone settings the reminders depend on, besides notifications ([Notifier.canReach]). Read by the main screen for
 * its warnings and by the introduction's last page for its steps. Reading them needs no permission.
 */
object Readiness {
    /** The app is restricted in its battery settings: Its checks may not run at all. */
    fun backgroundRestricted(context: Context): Boolean =
        context.getSystemService(ActivityManager::class.java).isBackgroundRestricted

    /**
     * Samsung puts apps to sleep whose battery setting is not "Unrestricted" and that were not opened for a while. Their
     * alarms do not ring.
     */
    fun canSleep(context: Context): Boolean =
        !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /** The battery setting is Unrestricted: The app is neither restricted nor put to sleep. */
    fun batteryUnrestricted(context: Context): Boolean = !backgroundRestricted(context) && !canSleep(context)

    /** Android can pause the app if it is not opened for a long time (Manage app if unused is on). */
    fun canBePaused(context: Context): Boolean = !context.packageManager.isAutoRevokeWhitelisted
}
