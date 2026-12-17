package io.github.deskezz_exe.reanyphone.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.files.FileEntry
import io.github.deskezz_exe.reanyphone.files.UserFiles
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The user's own files in the phone's Linux, starting in the agent's workspace: open them in other apps,
 * share them, bring files in from the phone and save results out to it.
 */
@Composable
fun FilesScreen(viewModel: AppViewModel) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val root = viewModel.userHome
    var path by rememberSaveable { mutableStateOf(viewModel.workspace.also { it.mkdirs() }.path) }
    val dir = File(path)
    var showHidden by rememberSaveable { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf<List<FileEntry>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<FileEntry?>(null) }
    var deleting by remember { mutableStateOf<FileEntry?>(null) }
    var creating by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf<FileEntry?>(null) }

    LaunchedEffect(path, showHidden, reload) {
        entries = withContext(Dispatchers.IO) { UserFiles.list(dir, showHidden) }
    }

    /** Runs [work] away from the screen, shows [done] after it and reads the folder again. */
    fun act(done: Int?, work: () -> Unit) {
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { work() }
                done?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
            } catch (e: Exception) {
                Toast.makeText(context, resources.getString(R.string.files_failed, e.message ?: e.toString()), Toast.LENGTH_LONG).show()
            } finally {
                busy = false
                reload++
            }
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) act(R.string.files_imported) { uris.forEach { UserFiles.importFrom(context.contentResolver, it, dir) } }
    }
    val fileSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val entry = exporting
        exporting = null
        if (uri != null && entry != null) act(R.string.files_exported) { UserFiles.exportFile(context.contentResolver, entry.file, uri) }
    }
    val folderSaver = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val entry = exporting
        exporting = null
        if (uri != null && entry != null) act(R.string.files_exported) { UserFiles.exportFolder(context.contentResolver, entry.file, uri) }
    }

    BackHandler { if (dir != root) path = dir.parent ?: root.path else viewModel.showHome() }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar {
            BackButton(viewModel::showHome)
            Text(stringResource(R.string.files_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            BarButton(R.drawable.ic_import, stringResource(R.string.files_import)) { importer.launch(arrayOf("*/*")) }
            BarButton(R.drawable.ic_add_folder, stringResource(R.string.files_new_folder)) { creating = true }
            BarButton(
                R.drawable.ic_visibility,
                stringResource(if (showHidden) R.string.files_hide_hidden else R.string.files_show_hidden),
                attention = showHidden,
            ) { showHidden = !showHidden }
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 960.dp).fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (dir != root) {
                        BarButton(R.drawable.ic_up, stringResource(R.string.files_up)) { path = dir.parent ?: root.path }
                    }
                    Text(
                        guestPath(root, dir),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis,
                        modifier = Modifier.padding(horizontal = 8.dp).weight(1f),
                    )
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                HorizontalDivider()
                val list = entries
                when {
                    list == null -> Unit
                    list.isEmpty() -> Text(
                        stringResource(R.string.files_empty),
                        Modifier.padding(24.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(list, key = { it.file.path }) { entry ->
                            FileRow(
                                entry = entry,
                                onClick = {
                                    when {
                                        entry.isDirectory -> path = entry.file.path
                                        entry.isLink -> Toast.makeText(context, R.string.files_link, Toast.LENGTH_SHORT).show()
                                        else -> openFile(context, entry.file)
                                    }
                                },
                                onShare = { shareFile(context, entry.file) },
                                onExport = {
                                    exporting = entry
                                    if (entry.isDirectory) folderSaver.launch(null) else fileSaver.launch(entry.name)
                                },
                                onRename = { renaming = entry },
                                onDelete = { deleting = entry },
                            )
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        NameDialog(R.string.files_new_folder, "", onDismiss = { creating = false }) { name ->
            creating = false
            act(null) { if (!File(dir, name).mkdirs()) error(resources.getString(R.string.files_exists, name)) }
        }
    }
    renaming?.let { entry ->
        NameDialog(R.string.files_rename, entry.name, onDismiss = { renaming = null }) { name ->
            renaming = null
            act(null) {
                val target = File(dir, name)
                if (target.exists()) error(resources.getString(R.string.files_exists, name))
                if (!entry.file.renameTo(target)) error(resources.getString(R.string.files_rename_failed))
            }
        }
    }
    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.files_delete_title, entry.name)) },
            text = {
                Text(stringResource(if (entry.isDirectory) R.string.files_delete_folder_text else R.string.files_delete_text))
            },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    act(R.string.files_deleted) { UserFiles.delete(entry.file) }
                }) { Text(stringResource(R.string.files_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.phone_files_cancel)) } },
        )
    }
}

@Composable
private fun FileRow(
    entry: FileEntry,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            painterResource(iconOf(entry)),
            contentDescription = null,
            tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(entry.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            val modified = DateUtils.formatDateTime(
                context,
                entry.modified,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
            )
            Text(
                if (entry.isDirectory || entry.isLink) modified else "${context.size(entry.size)} · $modified",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(painterResource(R.drawable.ic_more), contentDescription = stringResource(R.string.files_actions))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (!entry.isDirectory && !entry.isLink) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.files_share)) }, onClick = { menu = false; onShare() })
                }
                if (!entry.isLink) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.files_export)) }, onClick = { menu = false; onExport() })
                }
                DropdownMenuItem(text = { Text(stringResource(R.string.files_rename)) }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text(stringResource(R.string.files_delete)) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

@Composable
private fun NameDialog(title: Int, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val valid = name.isNotBlank() && '/' !in name && name != "." && name != ".."
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.files_name)) }) },
        confirmButton = { TextButton(onClick = { onDone(name.trim()) }, enabled = valid) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.phone_files_cancel)) } },
    )
}

@DrawableRes
private fun iconOf(entry: FileEntry): Int {
    if (entry.isDirectory) return R.drawable.ic_folder
    if (entry.isLink) return R.drawable.ic_link
    val type = UserFiles.mimeOf(entry.name)
    return when {
        type.startsWith("video/") -> R.drawable.ic_movie
        type.startsWith("image/") -> R.drawable.ic_image
        type.startsWith("audio/") -> R.drawable.ic_music
        else -> R.drawable.ic_file
    }
}

/** How the agent sees [dir]: under /root inside Linux. */
private fun guestPath(root: File, dir: File) = LinuxPaths.GUEST_HOME + dir.path.removePrefix(root.path)

private fun uriOf(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.files", file)

private fun openFile(context: Context, file: File) {
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uriOf(context, file), UserFiles.mimeOf(file.name))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(intent, file.name))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.files_no_app, Toast.LENGTH_SHORT).show()
    }
}

private fun shareFile(context: Context, file: File) {
    val intent = Intent(Intent.ACTION_SEND)
        .setType(UserFiles.mimeOf(file.name))
        .putExtra(Intent.EXTRA_STREAM, uriOf(context, file))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(intent, file.name))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.files_no_app, Toast.LENGTH_SHORT).show()
    }
}
