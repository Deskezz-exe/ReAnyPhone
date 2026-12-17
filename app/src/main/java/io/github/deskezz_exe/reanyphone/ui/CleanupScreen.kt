package io.github.deskezz_exe.reanyphone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.files.CleanupItem
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import kotlinx.coroutines.launch

/** Frees space: caches, temporary files and leftovers are picked already, the user's big files on request. */
@Composable
fun CleanupScreen(viewModel: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val running by viewModel.agentServer.agent.collectAsState()
    var scan by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<CleanupItem>?>(null) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var cleaning by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    var freed by remember { mutableStateOf<Long?>(null) }
    BackHandler(onBack = viewModel::showHome)
    LaunchedEffect(scan) {
        items = null
        val found = viewModel.scanCleanup()
        items = found
        selected = found.filter { it.selected }.mapTo(mutableSetOf()) { it.id }
    }
    val chosen = items.orEmpty().filter { it.id in selected }
    val total = chosen.sumOf { it.size }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar {
            BackButton(viewModel::showHome)
            Text(stringResource(R.string.cleanup_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            val list = items
            if (list == null || cleaning) {
                Column(
                    Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator()
                    Text(stringResource(if (cleaning) R.string.cleanup_cleaning else R.string.cleanup_scanning))
                }
            } else {
                Column(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    freed?.let {
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(16.dp)) {
                            Text(
                                stringResource(R.string.cleanup_freed, context.size(it)),
                                Modifier.fillMaxWidth().padding(16.dp),
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.cleanup_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val groups = list.filter { it.title != null }
                    val files = list.filter { it.title == null }
                    if (list.isEmpty()) {
                        Text(stringResource(R.string.cleanup_nothing), Modifier.padding(vertical = 16.dp))
                    }
                    groups.forEach { item ->
                        ItemRow(
                            checked = item.id in selected,
                            title = stringResource(item.title!!),
                            subtitle = item.description?.let { stringResource(it) },
                            size = context.size(item.size),
                        ) { selected = if (it) selected + item.id else selected - item.id }
                    }
                    if (files.isNotEmpty()) {
                        Text(
                            stringResource(R.string.cleanup_big_files),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        Text(
                            stringResource(R.string.cleanup_big_files_text),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        files.forEach { item ->
                            val parent = item.file.parentFile?.path.orEmpty().removePrefix(viewModel.userHome.path)
                            ItemRow(
                                checked = item.id in selected,
                                title = item.file.name,
                                subtitle = LinuxPaths.GUEST_HOME + parent,
                                size = context.size(item.size),
                            ) { selected = if (it) selected + item.id else selected - item.id }
                        }
                    }
                }
            }
        }
        if (items != null && !cleaning) {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                Button(onClick = { confirming = true }, enabled = total > 0, modifier = Modifier.widthIn(min = 240.dp)) {
                    Text(stringResource(R.string.cleanup_button, context.size(total)))
                }
            }
        }
    }

    if (confirming) {
        val restarts = running != null && chosen.any { it.touchesAgent }
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.cleanup_confirm_title, context.size(total))) },
            text = {
                Text(
                    stringResource(R.string.cleanup_confirm_text) +
                        if (restarts) "\n\n" + stringResource(R.string.cleanup_confirm_restart) else "",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    cleaning = true
                    scope.launch {
                        freed = viewModel.clean(chosen)
                        cleaning = false
                        scan++
                    }
                }) { Text(stringResource(R.string.files_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.phone_files_cancel)) } },
        )
    }
}

@Composable
private fun ItemRow(checked: Boolean, title: String, subtitle: String?, size: String, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.size(12.dp))
        Text(size, style = MaterialTheme.typography.bodyMedium)
    }
}
