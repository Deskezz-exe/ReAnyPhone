package io.github.deskezz_exe.reanyphone.linux

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermission

/** Unpacks a root file system as an ordinary app user. */
object RootfsExtractor {

    /**
     * Unpacks the tar stream [input] into [target], which must be empty or missing.
     *
     * Hard links become copies (app storage does not allow them) and device nodes are skipped (the guest
     * gets /dev from Android). The owner always keeps access, so that the app can update and delete files.
     */
    fun extract(input: InputStream, target: File, onEntry: (Int) -> Unit = {}) {
        val root = target.toPath()
        Files.createDirectories(root)
        val realRoot = root.toRealPath()
        val directoryModes = mutableListOf<Pair<Path, Int>>()
        val safeParents = mutableSetOf<Path>()
        val buffer = ByteArray(64 * 1024)
        val tar = TarReader(input)
        var count = 0

        while (true) {
            val entry = tar.next() ?: break
            val path = resolve(root, entry.name)
            if (path != root) {
                if (safeParents.add(path.parent)) {
                    createMissing(realRoot, path.parent, entry.name)
                    requireInside(realRoot, path.parent, entry.name)
                }
                when (entry.type) {
                    TarEntry.Type.Directory -> {
                        if (!Files.isDirectory(path)) Files.createDirectory(path)
                        directoryModes += path to entry.mode
                    }
                    TarEntry.Type.File -> {
                        Files.deleteIfExists(path)
                        Files.newOutputStream(path).use { output ->
                            while (true) {
                                val read = tar.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                            }
                        }
                        setMode(path, entry.mode or OWNER_READ_WRITE)
                        Files.setLastModifiedTime(path, FileTime.fromMillis(entry.modifiedAt * 1000))
                    }
                    TarEntry.Type.SymbolicLink -> {
                        Files.deleteIfExists(path)
                        Files.createSymbolicLink(path, path.fileSystem.getPath(entry.linkName))
                        // A link may now stand where a checked directory path used to lead.
                        safeParents.clear()
                    }
                    TarEntry.Type.HardLink -> {
                        val source = resolve(root, entry.linkName)
                        requireInside(realRoot, source.parent, entry.linkName)
                        Files.copy(
                            source,
                            path,
                            LinkOption.NOFOLLOW_LINKS,
                            StandardCopyOption.COPY_ATTRIBUTES,
                            StandardCopyOption.REPLACE_EXISTING,
                        )
                    }
                    TarEntry.Type.Other -> Unit
                }
            }
            onEntry(++count)
        }
        if (count == 0) throw IOException("The archive is empty")
        // Last, so that read-only directories could still be filled.
        directoryModes.forEach { (path, mode) -> setMode(path, mode or OWNER_ALL) }
    }

    /** Deletes [target] with everything in it. Never follows symbolic links, which may point anywhere. */
    fun delete(target: File) {
        if (!Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(
            target.toPath(),
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    Files.delete(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    if (exc != null) throw exc
                    Files.delete(dir)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }

    /** Turns a name from the archive into a path below [root], refusing names that point outside. */
    internal fun resolve(root: Path, name: String): Path {
        val parts = name.split('/').filter { it.isNotEmpty() && it != "." }
        if (name.startsWith("/") || ".." in parts) throw IOException("Unsafe path in the archive: $name")
        return parts.fold(root) { path, part -> path.resolve(part) }
    }

    /** Some archives list only files. Checks every step, so that no link leads the new folders outside. */
    private fun createMissing(realRoot: Path, directory: Path, name: String) {
        if (Files.exists(directory)) return
        createMissing(realRoot, directory.parent, name)
        requireInside(realRoot, directory.parent, name)
        Files.createDirectory(directory)
    }

    private fun requireInside(realRoot: Path, directory: Path, name: String) {
        if (!directory.toRealPath().startsWith(realRoot)) {
            throw IOException("Unsafe path in the archive: $name")
        }
    }

    private fun setMode(path: Path, mode: Int) {
        // Set-user-ID and similar bits are dropped: they have no effect inside app storage.
        if (POSIX_VIEW in path.fileSystem.supportedFileAttributeViews()) {
            Files.setPosixFilePermissions(path, permissionsOf(mode))
        }
    }

    internal fun permissionsOf(mode: Int): Set<PosixFilePermission> =
        // Declared from the owner's read bit (0400) down to the others' execute bit (0001).
        PosixFilePermission.entries.filterTo(mutableSetOf()) { mode and (0x100 shr it.ordinal) != 0 }

    private const val POSIX_VIEW = "posix"
    private const val OWNER_READ_WRITE = 0x180 // 0600
    private const val OWNER_ALL = 0x1C0 // 0700
}
