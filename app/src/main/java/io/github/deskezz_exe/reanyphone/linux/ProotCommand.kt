package io.github.deskezz_exe.reanyphone.linux

import java.io.File

/** A program to start: its arguments and the variables added to the inherited environment. */
data class CommandSpec(val args: List<String>, val environment: Map<String, String>)

/**
 * Builds command lines that run programs inside the Debian root with proot.
 *
 * Android 10+ refuses to execute files from writable app storage, so proot and its loader are started
 * from the native library directory. The loader then maps guest programs into memory itself.
 */
class ProotCommand(
    private val paths: LinuxPaths,
    private val procFiles: ProcFiles = ProcFiles(paths.proc, Runtime.getRuntime().availableProcessors()),
) {

    /**
     * Runs [script] with bash as the (emulated) root user inside Debian, in [rootfs]. [extraBindings] are
     * more `host:guest` folders to show inside, such as the phone's shared storage.
     */
    fun shell(
        script: String,
        extraEnvironment: Map<String, String> = emptyMap(),
        rootfs: File = paths.rootfs,
        extraBindings: List<String> = emptyList(),
    ): CommandSpec {
        val args = buildList {
            add(paths.proot.path)
            // Kills everything the command left behind when it exits.
            add("--kill-on-exit")
            // Hard links are forbidden in app storage; emulate them with symbolic links.
            add("--link2symlink")
            // Android has no System V IPC.
            add("--sysvipc")
            add("--root-id")
            add("--rootfs=${rootfs.path}")
            add("--cwd=${LinuxPaths.GUEST_HOME}")
            BINDINGS.forEach { add("--bind=$it") }
            procFiles.bindings().forEach { add("--bind=$it") }
            add("--bind=${File(rootfs, "tmp").path}:/dev/shm")
            add("--bind=${paths.userHome.path}:${LinuxPaths.GUEST_HOME}")
            extraBindings.forEach { add("--bind=$it") }
            // Start from an empty environment: Android's variables make no sense to the guest.
            add("/usr/bin/env")
            add("-i")
            GUEST_ENVIRONMENT.forEach { (name, value) -> add("$name=$value") }
            extraEnvironment.forEach { (name, value) -> add("$name=$value") }
            add("/bin/bash")
            add("-c")
            add(script)
        }
        return CommandSpec(args, hostEnvironment())
    }

    /** Runs proot itself with [options], without entering the guest. */
    fun proot(vararg options: String): CommandSpec =
        CommandSpec(listOf(paths.proot.path) + options, hostEnvironment())

    private fun hostEnvironment() = mapOf(
        "PROOT_LOADER" to paths.loader.path,
        "PROOT_TMP_DIR" to paths.prootTmp.path,
        "LD_LIBRARY_PATH" to paths.nativeLibraryDir.path,
    )

    private companion object {
        val BINDINGS = listOf(
            "/dev",
            "/dev/urandom:/dev/random",
            "/proc",
            "/proc/self/fd:/dev/fd",
            "/proc/self/fd/0:/dev/stdin",
            "/proc/self/fd/1:/dev/stdout",
            "/proc/self/fd/2:/dev/stderr",
            "/sys",
        )

        val GUEST_ENVIRONMENT = linkedMapOf(
            "HOME" to LinuxPaths.GUEST_HOME,
            "USER" to "root",
            "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "LANG" to "C.UTF-8",
            "TERM" to "xterm-256color",
            "TMPDIR" to "/tmp",
            // Variables every shell of the guest needs; they come with the environment.
            "BASH_ENV" to "/etc/profile.d/reanyphone.sh",
        )
    }
}
