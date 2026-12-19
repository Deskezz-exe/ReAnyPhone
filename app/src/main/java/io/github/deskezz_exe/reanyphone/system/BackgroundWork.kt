package io.github.deskezz_exe.reanyphone.system

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.net.toUri
import java.io.IOException

/**
 * What lets the agent keep working while the user is in other apps, and the system pages that change it.
 * The app keeps the agent in a foreground service; these are the limits Android and phone makers add on top.
 */
class BackgroundWork(private val context: Context) {
    private val packageName = context.packageName

    /** Whether Android leaves the app out of battery saving, which otherwise pauses its work. */
    val batteryUnrestricted: Boolean
        get() = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    /** On Xiaomi this opens the app's own battery page, where "No restrictions" is the choice. */
    @SuppressLint("BatteryLife") // Running the user's agent in the background is what the app is for.
    fun batteryIntents(): List<Intent> = listOf(
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:$packageName".toUri()),
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        appDetails(),
    ).map { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    /** Xiaomi, Redmi and POCO phones close apps that are not allowed to start on their own. */
    val hasAutostartSetting: Boolean = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true) ||
        XIAOMI_BRANDS.any { Build.BRAND.equals(it, ignoreCase = true) }

    /**
     * Whether the user turned autostart on. Xiaomi keeps the switch as an app operation of its own, which
     * Android has no public call for; null where the app cannot read it.
     */
    val autostartAllowed: Boolean?
        @SuppressLint("DiscouragedPrivateApi") // The only way to read the switch; any failure means "cannot tell".
        get() {
            if (!hasAutostartSetting) return null
            return try {
                val check = AppOpsManager::class.java.getMethod(
                    "checkOpNoThrow",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    String::class.java,
                )
                val ops = context.getSystemService(AppOpsManager::class.java)
                when (check.invoke(ops, XIAOMI_AUTOSTART_OP, Process.myUid(), packageName) as? Int) {
                    AppOpsManager.MODE_ALLOWED -> true
                    AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED -> false
                    else -> null
                }
            } catch (_: ReflectiveOperationException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }

    fun autostartIntents(): List<Intent> = listOf(
        Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
        appDetails(),
    ).map { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    /**
     * Android 12 and later end an app's child processes, which is everything running in Linux, when
     * there are many of them or they keep the processor busy in the background.
     */
    val hasChildProcessLimit: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /** From Android 14 a switch in the developer options turns the limit off; before, only a computer can. */
    val childProcessSwitchInSettings: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    /** True when the user has turned the limit off; false also when the app cannot tell. */
    val childProcessLimitOff: Boolean
        get() = settingSaysOff() || propertySaysOff()

    val developerOptionsOn: Boolean
        get() = Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1

    fun developerOptionsIntents(): List<Intent> = listOf(
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    ).map { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    fun aboutPhoneIntents(): List<Intent> = listOf(
        Intent(Settings.ACTION_DEVICE_INFO_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    ).map { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    /** The commands that turn the limit off from a computer, for Android 12 and 13. */
    val childProcessAdbCommand: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
            "adb shell settings put global $PHANTOM_SETTING false"
        } else {
            "adb shell \"/system/bin/device_config set_sync_disabled_for_tests persistent; " +
                "/system/bin/device_config put activity_manager max_phantom_processes 2147483647\""
        }

    private fun appDetails() =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())

    private fun settingSaysOff(): Boolean = try {
        Settings.Global.getString(context.contentResolver, PHANTOM_SETTING) == "false"
    } catch (_: SecurityException) {
        false
    }

    // The developer options keep the switch in a system property.
    private fun propertySaysOff(): Boolean = try {
        val process = ProcessBuilder("getprop", "persist.sys.fflag.override.$PHANTOM_SETTING").start()
        process.inputStream.bufferedReader().use { it.readText() }.trim() == "false"
    } catch (_: IOException) {
        false
    }

    private companion object {
        const val PHANTOM_SETTING = "settings_enable_monitor_phantom_procs"
        val XIAOMI_BRANDS = listOf("Redmi", "POCO")
        const val XIAOMI_AUTOSTART_OP = 10008
    }
}
