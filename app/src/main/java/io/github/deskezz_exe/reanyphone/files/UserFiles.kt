package io.github.deskezz_exe.reanyphone.files

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** One file or folder of the user's home in Linux. A link points somewhere inside Linux, not on the phone. */
data class FileEntry(
    val file: File,
    val isDirectory: Boolean,
    val isLink: Boolean,
    val size: Long,
    val modified: Long,
) {
    val name: String get() = file.name
}

/**
 * The user's files in the phone's Linux: listing, copying in and out through Android's file picker, and
 * deleting. Links are never followed: inside Linux they mean other places than they would here.
 */
object UserFiles {

    fun list(dir: File, showHidden: Boolean): List<FileEntry> =
        dir.listFiles().orEmpty()
            .filter { showHidden || !it.name.startsWith(".") }
            .map { file ->
                val path = file.toPath()
                val link = Files.isSymbolicLink(path)
                val directory = !link && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                FileEntry(file, directory, link, if (directory || link) 0 else file.length(), file.lastModified())
            }
            .sortedWith(compareBy<FileEntry>({ !it.isDirectory }, { it.name.lowercase() }))

    /** Deletes [file], with everything inside if it is a folder. A link goes, not what it points to. */
    fun delete(file: File) {
        val path = file.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        if (Files.isSymbolicLink(path) || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            Files.delete(path)
            return
        }
        Files.walkFileTree(
            path,
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    Files.deleteIfExists(file)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                    Files.deleteIfExists(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    Files.deleteIfExists(dir)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }

    /** Bytes [file] takes, with everything inside a folder. */
    fun sizeOf(file: File): Long {
        val path = file.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return 0
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return if (Files.isSymbolicLink(path)) 0 else file.length()
        var total = 0L
        Files.walkFileTree(
            path,
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isRegularFile) total += attrs.size()
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException) = FileVisitResult.CONTINUE
            },
        )
        return total
    }

    /** Every regular file under [root], links and hidden folders left out, for [visit]. */
    fun walkVisible(root: File, visit: (File, Long) -> Unit) {
        if (!root.isDirectory) return
        Files.walkFileTree(
            root.toPath(),
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult =
                    if (dir != root.toPath() && dir.fileName.toString().startsWith(".")) {
                        FileVisitResult.SKIP_SUBTREE
                    } else {
                        FileVisitResult.CONTINUE
                    }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isRegularFile && !file.fileName.toString().startsWith(".")) visit(file.toFile(), attrs.size())
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException) = FileVisitResult.CONTINUE
            },
        )
    }

    /** A name in [dir] that nothing has yet: `clip.mp4`, then `clip (1).mp4` and so on. */
    fun freeName(dir: File, name: String): File {
        val clean = name.replace('/', '_').ifBlank { "file" }
        var candidate = File(dir, clean)
        if (!candidate.exists()) return candidate
        val dot = clean.lastIndexOf('.').takeIf { it > 0 } ?: clean.length
        val stem = clean.substring(0, dot)
        val extension = clean.substring(dot)
        var n = 1
        while (candidate.exists()) candidate = File(dir, "$stem ($n)$extension").also { n++ }
        return candidate
    }

    fun mimeOf(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"

    /** Copies the phone's file [uri] into [dir], under its own name. */
    fun importFrom(resolver: ContentResolver, uri: Uri, dir: File): File {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        val target = freeName(dir, name)
        val input = resolver.openInputStream(uri) ?: throw IOException("Cannot read $uri")
        try {
            input.use { source -> target.outputStream().use { source.copyTo(it, BUFFER) } }
        } catch (e: IOException) {
            target.delete()
            throw e
        }
        return target
    }

    /** Copies [file] into the phone's document [uri], made by the file picker. */
    fun exportFile(resolver: ContentResolver, file: File, uri: Uri) {
        val output = resolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot write $uri")
        output.use { target -> file.inputStream().use { it.copyTo(target, BUFFER) } }
    }

    /** Copies the folder [dir] with everything in it into the phone's folder [tree], picked by the user. */
    fun exportFolder(resolver: ContentResolver, dir: File, tree: Uri) {
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        copyFolder(resolver, dir, root)
    }

    private fun copyFolder(resolver: ContentResolver, dir: File, parent: Uri) {
        val folder = DocumentsContract.createDocument(resolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, dir.name)
            ?: throw IOException("Cannot make ${dir.name}")
        list(dir, showHidden = true).filterNot { it.isLink }.forEach { entry ->
            if (entry.isDirectory) {
                copyFolder(resolver, entry.file, folder)
            } else {
                val document = DocumentsContract.createDocument(resolver, folder, mimeOf(entry.name), entry.name)
                    ?: throw IOException("Cannot make ${entry.name}")
                exportFile(resolver, entry.file, document)
            }
        }
    }

    private const val BUFFER = 256 * 1024
}
