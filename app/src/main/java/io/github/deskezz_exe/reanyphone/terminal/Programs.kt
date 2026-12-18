package io.github.deskezz_exe.reanyphone.terminal

import android.content.Context
import androidx.core.content.edit
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.Agent
import java.io.File
import java.nio.file.Files

/** A program the user installed in Linux, such as with npm, pip or cargo; [guestPath] is where Linux has it. */
data class Program(val name: String, val guestPath: String)

/**
 * Finds the programs the user installed in Linux: commands in the folders npm, pip, cargo, bun and go
 * install into. What the app's own system brought there is recorded when it is installed and left out, as
 * are the agents and the tools of a toolchain. The user may hide a program from the home screen.
 */
class Programs(context: Context, private val paths: LinuxPaths) {
    private val preferences = context.getSharedPreferences("programs", Context.MODE_PRIVATE)

    val hidden: Set<String> get() = preferences.getStringSet(HIDDEN, null).orEmpty()

    fun hide(program: Program) = preferences.edit { putStringSet(HIDDEN, hidden + program.name) }

    fun scan(): List<Program> {
        val system = systemPrograms() ?: return emptyList()
        val left = system + hidden + AGENTS + TOOLCHAINS
        val all = FOLDERS.flatMap { folder -> commands(folder).map { Program(it, "$folder/$it") } }.distinctBy { it.name }
        val names = all.map { it.name }.toSet()
        return all.filter { it.name !in left && !isHelper(it.name, names) }.sortedBy { it.name.lowercase() }
    }

    /**
     * Records the system's own programs, which are not the user's. A new system records all there are; a part
     * added to a working one records what it brought, given what was there before ([before]).
     */
    fun recordSystem(before: Set<String>? = null) {
        val now = commands(SYSTEM_FOLDER).toSet()
        val recorded = if (before == null) now else systemPrograms().orEmpty() + (now - before)
        val file = systemFile()
        file.parentFile?.mkdirs()
        file.writeText(recorded.sorted().joinToString("\n", postfix = "\n"))
    }

    /** The commands in the folder programs are installed into, to compare with after a part is added. */
    fun systemCommands(): Set<String> = commands(SYSTEM_FOLDER).toSet()

    /** Null without a system. A system installed before the app kept the list counts all it has as its own. */
    private fun systemPrograms(): Set<String>? {
        val file = systemFile()
        if (!file.isFile) {
            if (!File(paths.rootfs, SYSTEM_FOLDER.removePrefix("/")).isDirectory) return null
            recordSystem()
        }
        return file.readLines().map(String::trim).filter(String::isNotEmpty).toSet()
    }

    private fun systemFile() = File(paths.config, SYSTEM_FILE)

    /** The names of the programs in [guestFolder]: files that run and links, which point inside Linux. */
    private fun commands(guestFolder: String): List<String> {
        val folder = File(paths.rootfs, guestFolder.removePrefix("/"))
        return folder.listFiles().orEmpty()
            .filter { !it.name.startsWith(".") && (Files.isSymbolicLink(it.toPath()) || it.isFile && it.canExecute()) }
            .map { it.name }
    }

    companion object {
        private const val HIDDEN = "hidden"
        private const val SYSTEM_FILE = "system-programs"

        /** Where npm -g and pip put commands here: Node.js lives in /usr/local. */
        private const val SYSTEM_FOLDER = "/usr/local/bin"

        private val FOLDERS = listOf(
            SYSTEM_FOLDER,
            "${LinuxPaths.GUEST_HOME}/.local/bin",
            "${LinuxPaths.GUEST_HOME}/.cargo/bin",
            "${LinuxPaths.GUEST_HOME}/.bun/bin",
            "${LinuxPaths.GUEST_HOME}/go/bin",
        )

        private val AGENTS = Agent.entries.map { it.command }.toSet()

        /** Tools that come with a language rather than programs of their own. */
        private val TOOLCHAINS = setOf(
            "cargo", "cargo-clippy", "cargo-fmt", "cargo-miri", "clippy-driver", "rls", "rust-analyzer", "rust-gdb",
            "rust-gdbgui", "rust-lldb", "rustc", "rustdoc", "rustfmt", "rustup",
            "bun", "bunx", "node", "npm", "npx", "corepack", "pnpm", "pnpx", "yarn", "yarnpkg",
            "pip", "pip3", "python", "python3", "go", "gofmt",
        )

        /**
         * Whether [name] is a helper a package installs beside its main command, such as `tool-fonts` beside
         * `tool`: it gets no icon of its own. [names] are all the commands there are.
         */
        internal fun isHelper(name: String, names: Set<String>): Boolean =
            names.any { it != name && name.startsWith("$it-") }

        /** The user's folders of programs, which a terminal adds to PATH so that they run by name. */
        val USER_PATH = FOLDERS.drop(1).joinToString(":")
    }
}
