package io.github.deskezz_exe.reanyphone.linux

import android.content.Context
import java.io.File

/** Where the Linux environment and the binaries that run it live. */
class LinuxPaths(val nativeLibraryDir: File, val home: File, val userHome: File) {
    val proot = File(nativeLibraryDir, "libproot.so")
    val loader = File(nativeLibraryDir, "libproot-loader.so")

    /** Root of the Debian file system. It exists only once unpacking has finished. */
    val rootfs = File(home, "rootfs")
    val rootfsPartial = File(home, "rootfs.part")

    /** Scratch space of proot itself, outside the guest. */
    val prootTmp = File(home, "tmp")

    /** Not the cache directory: Android may empty that one halfway through a long download. */
    val downloads = File(home, "downloads")

    /** See [ProcFiles]. */
    val proc = File(home, "proc")

    /** What the app writes into the guest's /etc/reanyphone. */
    val config get() = File(rootfs, GUEST_CONFIG.removePrefix("/"))

    /** Speech recognition models; inside the user's home, so that they outlive an update of Linux. */
    val whisperModels = File(userHome, GUEST_WHISPER_MODELS.removePrefix("$GUEST_HOME/"))

    companion object {
        /**
         * The home folder of the guest's user, with the agent's settings, chats and work. It lives outside
         * [rootfs], which is replaced as a whole when the environment is updated.
         */
        const val GUEST_HOME = "/root"
        const val GUEST_WORKSPACE = "$GUEST_HOME/workspace"
        const val GUEST_CONFIG = "/etc/reanyphone"
        /** Where the phone's shared storage shows inside, when the user lets the agent see it. */
        @Suppress("SdCardPath") // A path inside the guest, where Linux programs expect it.
        const val GUEST_PHONE = "/sdcard"
        const val GUEST_WHISPER_MODELS = "$GUEST_HOME/.local/share/whisper"

        fun of(context: Context) = LinuxPaths(
            nativeLibraryDir = File(context.applicationInfo.nativeLibraryDir),
            home = File(context.filesDir, "linux"),
            userHome = File(context.filesDir, "home"),
        )
    }
}
