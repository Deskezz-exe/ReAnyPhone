package io.github.deskezz_exe.reanyphone.files

import androidx.annotation.StringRes
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.SpeechModel
import java.io.File

/**
 * Something the cleanup offers to delete. [title] names a group, such as caches; a big file of the user's
 * has none and goes by [file]'s name. [selected] says whether it is picked before the user looks.
 */
data class CleanupItem(
    val id: String,
    @StringRes val title: Int?,
    @StringRes val description: Int?,
    val files: List<File>,
    val size: Long,
    val selected: Boolean,
    /** Deleting it is safer with the agent restarted, since the agent may be using it. */
    val touchesAgent: Boolean = false,
) {
    val file: File get() = files.single()
}

/**
 * Finds what can go without harm: caches, temporary files, leftovers of downloads and old models, and the
 * user's biggest files. Never Linux itself, nor the agents' settings and chats.
 */
class Cleanup(private val paths: LinuxPaths) {

    /** [downloadsBusy] keeps away from downloads that something is still working on. */
    fun scan(downloadsBusy: Boolean): List<CleanupItem> = buildList {
        group("caches", R.string.cleanup_caches, R.string.cleanup_caches_text, caches(), true, touchesAgent = true)
        group("temporary", R.string.cleanup_temporary, R.string.cleanup_temporary_text, temporary(), true, touchesAgent = true)
        if (!downloadsBusy) {
            group("downloads", R.string.cleanup_downloads, R.string.cleanup_downloads_text, children(paths.downloads), true)
            group("models", R.string.cleanup_models, R.string.cleanup_models_text, oldModels(), true)
        }
        bigFiles().forEach { (file, size) ->
            add(CleanupItem("file:${file.path}", null, null, listOf(file), size, selected = false))
        }
    }

    /** Deletes [items] and returns how many bytes that gave back. */
    fun clean(items: List<CleanupItem>): Long {
        var freed = 0L
        items.flatMap { it.files }.forEach { file ->
            val size = UserFiles.sizeOf(file)
            try {
                UserFiles.delete(file)
                freed += size
            } catch (_: Exception) {
                // Whatever could not go stays; the rest is gone.
                freed += size - UserFiles.sizeOf(file)
            }
        }
        return freed
    }

    private fun MutableList<CleanupItem>.group(
        id: String,
        @StringRes title: Int,
        @StringRes description: Int,
        files: List<File>,
        selected: Boolean,
        touchesAgent: Boolean = false,
    ) {
        val size = files.sumOf(UserFiles::sizeOf)
        if (size > 0) add(CleanupItem(id, title, description, files, size, selected, touchesAgent))
    }

    private fun home(path: String) = File(paths.userHome, path)

    /** What package managers and tools keep to work faster next time; they download it again when needed. */
    private fun caches() = CACHES.map(::home).filter { it.exists() }

    private fun temporary() = children(File(paths.rootfs, "tmp")) + children(paths.prootTmp)

    /** Whisper models from earlier versions of the app, and unfinished downloads of models no longer offered. */
    private fun oldModels(): List<File> {
        val current = SpeechModel.entries.flatMap { model -> model.files.map { model.target(paths, it) } }
            .flatMap { listOf(it, File(it.parentFile, it.name + ".part")) }.toSet()
        val folders = SpeechModel.entries.map { it.dir(paths) }.toSet()
        return folders.flatMap { folder ->
            folder.listFiles().orEmpty().filter { it !in current && it !in folders }
        } + File(paths.userHome, LinuxPaths.GUEST_GIGAAM_MODEL.removePrefix("${LinuxPaths.GUEST_HOME}/")).parentFile
            .listFiles().orEmpty().filter { it !in folders }
    }

    private fun bigFiles(): List<Pair<File, Long>> {
        val found = mutableListOf<Pair<File, Long>>()
        UserFiles.walkVisible(paths.userHome) { file, size -> if (size >= BIG_FILE) found += file to size }
        return found.sortedByDescending { it.second }.take(MAX_BIG_FILES)
    }

    private fun children(dir: File) = dir.listFiles().orEmpty().toList()

    private companion object {
        const val BIG_FILE = 20L * 1024 * 1024
        const val MAX_BIG_FILES = 30

        val CACHES = listOf(
            ".cache",
            ".npm/_cacache",
            ".npm/_logs",
            ".npm/_npx",
            ".bun/install/cache",
            ".local/share/pnpm/store",
            ".node-gyp",
        )
    }
}
