package io.github.deskezz_exe.reanyphone.linux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream

/** The Debian system inside app storage: unpacks it, removes it and runs commands in it. */
class LinuxEnvironment(private val paths: LinuxPaths) {
    private val runner = ProcessRunner(paths.userHome)
    private val command = ProotCommand(paths)
    private val changes = Mutex()

    /** Starts a new system in the side folder, leaving the installed one as it is. */
    suspend fun beginReplacement() = changes.withLock {
        withContext(Dispatchers.IO) { RootfsExtractor.delete(paths.rootfsPartial) }
    }

    /** Unpacks [archive] (tar.gz) over what is already in the side folder. */
    suspend fun unpackIntoReplacement(archive: File, onEntry: (Int) -> Unit) = unpack(archive, paths.rootfsPartial, onEntry)

    /** Unpacks [archive], a part with its own folders such as another agent, into the installed system. */
    suspend fun unpackIntoInstalled(archive: File, onEntry: (Int) -> Unit) = unpack(archive, paths.rootfs, onEntry)

    private suspend fun unpack(archive: File, target: File, onEntry: (Int) -> Unit) = changes.withLock {
        withContext(Dispatchers.IO) {
            archive.inputStream().use { file ->
                GZIPInputStream(file, 64 * 1024).use { tar ->
                    RootfsExtractor.extract(tar, target) { done ->
                        ensureActive()
                        onEntry(done)
                    }
                }
            }
        }
    }

    /** Puts the system from the side folder in place of the installed one. */
    suspend fun finishReplacement() = changes.withLock {
        withContext(Dispatchers.IO) {
            configure(paths.rootfsPartial)
            RootfsExtractor.delete(paths.rootfs)
            if (!paths.rootfsPartial.renameTo(paths.rootfs)) {
                throw IOException("Could not move the unpacked system into place")
            }
        }
    }

    suspend fun remove() = changes.withLock {
        withContext(Dispatchers.IO) {
            RootfsExtractor.delete(paths.rootfsPartial)
            RootfsExtractor.delete(paths.rootfs)
        }
    }

    /** Runs [script] with bash inside Debian and returns its exit code. See [ProotCommand.shell]. */
    suspend fun run(
        script: String,
        extraEnvironment: Map<String, String> = emptyMap(),
        extraBindings: List<String> = emptyList(),
        onLine: (String) -> Unit,
    ): Int = start(command.shell(script, extraEnvironment, extraBindings = extraBindings), onLine)

    private suspend fun start(spec: CommandSpec, onLine: (String) -> Unit): Int {
        withContext(Dispatchers.IO) {
            paths.prootTmp.mkdirs()
            paths.userHome.mkdirs()
        }
        return runner.run(spec, onLine)
    }

    /** Android has no /etc/resolv.conf to share, so the guest gets its own network settings. */
    private fun configure(rootfs: File) {
        File(rootfs, "etc/resolv.conf").writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        File(rootfs, "etc/hosts").writeText("127.0.0.1 localhost\n::1 localhost ip6-localhost ip6-loopback\n")
        File(rootfs, "etc/hostname").writeText("localhost\n")
    }
}
