package io.github.deskezz_exe.reanyphone.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import androidx.core.net.toUri
import io.github.deskezz_exe.reanyphone.BuildConfig
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.net.Downloader
import io.github.deskezz_exe.reanyphone.net.Http
import io.github.deskezz_exe.reanyphone.setup.AppSettings
import io.github.deskezz_exe.reanyphone.system.BackgroundJobs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** A version of the app published on GitHub, with its APK. */
@Serializable
data class AppRelease(
    val version: String,
    val code: Int,
    val apkUrl: String,
    val size: Long,
    val sha256: String?,
    val page: String,
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class Downloading(val fraction: Float) : AppUpdateState

    /** Android shows its own screen to confirm the installation. */
    data object Installing : AppUpdateState
    data class Failed(val message: String) : AppUpdateState
}

/**
 * Looks for newer versions of the app among the GitHub releases, once a day or when asked, and installs one
 * when the user wants it. Only a release build can update itself: it is signed with the same key.
 */
class AppUpdates(
    private val context: Context,
    private val settings: AppSettings,
    private val jobs: BackgroundJobs,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _latest = MutableStateFlow(loadSaved())
    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)

    /** The newest release found, newer than this app or not; null before the first look. */
    val latest: StateFlow<AppRelease?> = _latest.asStateFlow()
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    /** A debug build has its own package name, so a release would be installed beside it, not over it. */
    val canInstall: Boolean get() = !BuildConfig.DEBUG

    fun isNewer(release: AppRelease?) = release != null && release.code > BuildConfig.VERSION_CODE

    /** Looks for a newer version if the last look was more than a day ago. */
    suspend fun checkDaily() {
        if (System.currentTimeMillis() - settings.lastUpdateCheck > DAY_MS) check()
    }

    suspend fun check() {
        if (_state.value != AppUpdateState.Idle && _state.value !is AppUpdateState.Failed) return
        _state.value = AppUpdateState.Checking
        try {
            val text = Http.fetchText(RELEASES, mapOf("Accept" to "application/vnd.github+json"))
            val release = json.decodeFromString<List<GithubRelease>>(text).mapNotNull(::toAppRelease).maxByOrNull { it.code }
            _latest.value = release
            settings.lastUpdateCheck = System.currentTimeMillis()
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit {
                putString(LATEST, release?.let { json.encodeToString(AppRelease.serializer(), it) })
            }
            _state.value = AppUpdateState.Idle
        } catch (e: CancellationException) {
            _state.value = AppUpdateState.Idle
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not look for updates", e)
            _state.value = AppUpdateState.Failed(e.message ?: e.toString())
        }
    }

    /** Whether Android lets this app install others; if not, [installPermissionIntent] asks the user. */
    fun mayInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent() =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())

    /** Downloads [release] and hands it to Android, which asks the user to confirm. */
    fun install(release: AppRelease) {
        jobs.launch(JOB, context.getString(R.string.updates_downloading_app, release.version)) { progress ->
            try {
                val apk = File(context.cacheDir, "updates/ReAnyPhone-${release.version}.apk")
                apk.parentFile?.listFiles()?.filter { it.name != apk.name && it.name != apk.name + ".part" }?.forEach(File::delete)
                _state.value = AppUpdateState.Downloading(0f)
                withContext(Dispatchers.IO) {
                    val downloader = Downloader { false }
                    if (release.sha256 != null) {
                        downloader.download(release.apkUrl, apk, release.size, release.sha256) { received, _, _ ->
                            val fraction = received.toFloat() / release.size
                            _state.value = AppUpdateState.Downloading(fraction)
                            progress(fraction)
                        }
                    } else if (apk.length() != release.size) {
                        Http.download(release.apkUrl, apk) { received, _ ->
                            val fraction = received.toFloat() / release.size
                            _state.value = AppUpdateState.Downloading(fraction)
                            progress(fraction)
                        }
                    }
                    if (apk.length() != release.size) throw IOException("The downloaded APK is incomplete")
                    _state.value = AppUpdateState.Installing
                    commit(apk)
                }
            } catch (e: CancellationException) {
                _state.value = AppUpdateState.Idle
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not update the app", e)
                _state.value = AppUpdateState.Failed(e.message ?: e.toString())
            }
        }
    }

    /** Called by [InstallResultReceiver] when Android is done with the installation, or the user said no. */
    fun installFinished(message: String?) {
        _state.value = if (message == null) AppUpdateState.Idle else AppUpdateState.Failed(message)
    }

    private fun commit(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out, 256 * 1024) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val result = PendingIntent.getBroadcast(
                context,
                id,
                Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName),
                flags,
            )
            session.commit(result.intentSender)
        }
    }

    private fun toAppRelease(release: GithubRelease): AppRelease? {
        if (release.draft || !release.tagName.startsWith("v")) return null
        val code = Versions.appCode(release.tagName) ?: return null
        val apk = release.assets.firstOrNull { it.name.endsWith(".apk") } ?: return null
        return AppRelease(
            version = release.tagName.removePrefix("v"),
            code = code,
            apkUrl = apk.url,
            size = apk.size,
            sha256 = apk.digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"),
            page = release.page,
        )
    }

    private fun loadSaved(): AppRelease? = try {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(LATEST, null)
            ?.let { json.decodeFromString(AppRelease.serializer(), it) }
    } catch (_: Exception) {
        null
    }

    @Serializable
    private data class GithubRelease(
        @kotlinx.serialization.SerialName("tag_name") val tagName: String,
        val draft: Boolean = false,
        @kotlinx.serialization.SerialName("html_url") val page: String = "",
        val assets: List<GithubAsset> = emptyList(),
    )

    @Serializable
    private data class GithubAsset(
        val name: String,
        val size: Long,
        @kotlinx.serialization.SerialName("browser_download_url") val url: String,
        val digest: String? = null,
    )

    private companion object {
        const val TAG = "AppUpdates"
        const val JOB = "app-update"
        const val DAY_MS = 24 * 60 * 60 * 1000L
        const val PREFERENCES = "updates"
        const val LATEST = "latest"
        const val RELEASES = "https://api.github.com/repos/Deskezz-exe/ReAnyPhone/releases?per_page=20"
    }
}
