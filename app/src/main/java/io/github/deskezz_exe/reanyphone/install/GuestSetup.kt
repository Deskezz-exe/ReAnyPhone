package io.github.deskezz_exe.reanyphone.install

import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.SpeechModel
import java.io.File

/** What is installed in the guest system, as the app wrote it into /etc/reanyphone/installed. */
data class InstalledParts(val version: Int, val parts: Set<String>)

/** Files the app keeps in the guest's /etc/reanyphone. */
object GuestSetup {

    fun installed(paths: LinuxPaths): InstalledParts? = read(File(paths.config, INSTALLED))

    /** Records what was unpacked into [rootfs], before it is put in place. */
    fun writeInstalled(rootfs: File, installed: InstalledParts) {
        val file = File(rootfs, LinuxPaths.GUEST_CONFIG.removePrefix("/") + "/" + INSTALLED)
        file.parentFile?.mkdirs()
        file.writeText("version=${installed.version}\nparts=${installed.parts.sorted().joinToString(",")}\n")
    }

    /**
     * Variables every shell of the guest reads, see environment/reanyphone.sh: where the speech models are,
     * whether they are downloaded yet or not.
     */
    fun writeEnvironment(paths: LinuxPaths) {
        val text = buildString {
            append("export WHISPER_MODEL=${SpeechModel.Whisper.guestPath}\n")
            append("export GIGAAM_MODEL=${SpeechModel.GigaAM.guestPath}\n")
        }
        paths.config.mkdirs()
        File(paths.config, ENVIRONMENT).writeText(text)
    }

    internal fun read(file: File): InstalledParts? {
        if (!file.isFile) return null
        val values = file.readLines().mapNotNull { line ->
            line.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() }
        }.toMap()
        val version = values["version"]?.toIntOrNull() ?: return null
        val parts = values["parts"].orEmpty().split(',').map(String::trim).filter(String::isNotEmpty).toSet()
        return InstalledParts(version, parts)
    }

    private const val INSTALLED = "installed"
    private const val ENVIRONMENT = "env"
}
