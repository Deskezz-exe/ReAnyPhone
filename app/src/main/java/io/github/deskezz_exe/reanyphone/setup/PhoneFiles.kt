package io.github.deskezz_exe.reanyphone.setup

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the agent sees the phone's shared storage (Download, DCIM, Movies…) at [LinuxPaths.GUEST_PHONE].
 * Off until the user turns it on; it also needs Android's "All files access" for the app.
 */
class PhoneFiles(private val context: Context) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _wanted = MutableStateFlow(preferences.getBoolean(KEY, false))

    /** What the user chose, whether or not Android allows it yet. */
    val wanted: StateFlow<Boolean> = _wanted.asStateFlow()

    fun setWanted(value: Boolean) {
        preferences.edit { putBoolean(KEY, value) }
        _wanted.value = value
    }

    val allowedByAndroid: Boolean
        get() = if (USES_SETTINGS_PAGE) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, LEGACY_PERMISSION) == PackageManager.PERMISSION_GRANTED
        }

    /** On only if both the user and Android allow it. */
    val enabled: Boolean get() = wanted.value && allowedByAndroid

    /** The proot bindings for the agent: the shared storage, or nothing. */
    fun bindings(): List<String> =
        if (enabled) listOf("${Environment.getExternalStorageDirectory().path}:${LinuxPaths.GUEST_PHONE}") else emptyList()

    /** The system page where the user gives the app "All files access". */
    @RequiresApi(Build.VERSION_CODES.R)
    fun permissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, "package:${context.packageName}".toUri())

    /** The general list, for devices without the per-app page. */
    @RequiresApi(Build.VERSION_CODES.R)
    fun permissionListIntent(): Intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)

    companion object {
        private const val KEY = "phone_files"

        /** Android 11 and later give "All files access" on a system page; older ones ask in a dialog. */
        val USES_SETTINGS_PAGE = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

        /** What Android 10 and older ask for instead. */
        const val LEGACY_PERMISSION = Manifest.permission.WRITE_EXTERNAL_STORAGE
    }
}
