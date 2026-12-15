package io.github.deskezz_exe.reanyphone.install

enum class StepStatus { Pending, Running, Done, Failed }

data class StepView(val label: StepLabel, val status: StepStatus)

enum class InstallFailure { NoSpace, Corrupt, Unavailable, ToolsDoNotStart, Unknown }

/** How far the installation got. Downloads take most of the time, so they weigh most. */
data class InstallProgress(
    val steps: List<StepView>,
    val downloaded: Long,
    val toDownload: Long,
    val unpacked: Int,
    val toUnpack: Int,
    val checked: Boolean,
    val bytesPerSecond: Long? = null,
    val waitingForNetwork: Boolean = false,
) {
    val fraction: Float
        get() {
            val download = if (toDownload > 0) downloaded.toFloat() / toDownload else 1f
            val unpack = if (toUnpack > 0) unpacked.toFloat() / toUnpack else 1f
            val check = if (checked) 1f else 0f
            return (DOWNLOAD_WEIGHT * download + UNPACK_WEIGHT * unpack + CHECK_WEIGHT * check).coerceIn(0f, 1f)
        }

    /** Seconds until the downloads are done; unpacking afterwards takes a few minutes more. */
    val secondsLeft: Long?
        get() = bytesPerSecond?.takeIf { it > 0 && downloaded < toDownload }?.let { (toDownload - downloaded) / it }

    private companion object {
        const val DOWNLOAD_WEIGHT = 0.75f
        const val UNPACK_WEIGHT = 0.22f
        const val CHECK_WEIGHT = 0.03f
    }
}

sealed interface InstallState {
    data object Idle : InstallState
    data class Running(val progress: InstallProgress) : InstallState
    data class Failed(val progress: InstallProgress, val reason: InstallFailure, val details: String) : InstallState
    data object Installed : InstallState
}
