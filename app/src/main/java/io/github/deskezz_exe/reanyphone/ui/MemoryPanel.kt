package io.github.deskezz_exe.reanyphone.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.system.AppProcess
import io.github.deskezz_exe.reanyphone.system.BackgroundWork
import io.github.deskezz_exe.reanyphone.system.MemorySnapshot
import io.github.deskezz_exe.reanyphone.system.ProcessRole
import java.util.Locale

/** The memory in use and the phone's total, in the top bar; a tap opens the details. */
@Composable
fun MemoryChip(memory: MemorySnapshot?, attention: Boolean, showLabel: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.memory_optimize), onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                if (memory == null) "…" else stringResource(
                    R.string.memory_short,
                    gigabytes(memory.usedBytes),
                    gigabytes(memory.totalBytes),
                ),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
            Meter(memory, Modifier.width(64.dp), segmentHeight = 3)
        }
        if (showLabel) {
            Text(
                stringResource(R.string.memory_optimize),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
        if (attention) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
        }
    }
}

/**
 * A meter in steps rather than a smooth bar: it changes only when the value moves a step, so the
 * screen is not redrawn for nothing while the agent works.
 */
@Composable
private fun Meter(memory: MemorySnapshot?, modifier: Modifier, segmentHeight: Int) {
    val share = if (memory == null || memory.totalBytes <= 0) 0f else memory.usedBytes.toFloat() / memory.totalBytes
    val filled = (share * SEGMENTS + 0.5f).toInt().coerceIn(0, SEGMENTS)
    val on = if (memory?.low == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val off = MaterialTheme.colorScheme.outlineVariant
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(SEGMENTS) {
            Box(Modifier.weight(1f).height(segmentHeight.dp).background(if (it < filled) on else off))
        }
    }
}

/** What the app runs, how much memory it takes, and what keeps the agent going in the background. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptimizeSheet(
    memory: MemorySnapshot?,
    background: BackgroundWork,
    onStop: (AppProcess) -> Unit,
    onRestartAgent: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var confirming by remember { mutableStateOf<AppProcess?>(null) }
    var stopping by remember { mutableStateOf(emptySet<Int>()) }
    // The user changes these on system pages; read them again on the way back.
    var visits by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        visits++
        onPauseOrDispose {}
    }
    val running = memory?.processes.orEmpty().map { it.pid }.toSet()
    val stillStopping = stopping intersect running

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(
            Modifier.fillMaxWidth().navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Header(stringResource(R.string.memory_title)) }
            item { Summary(memory) }
            item { Header(stringResource(R.string.memory_processes)) }
            items(memory?.processes.orEmpty(), key = { it.pid }) { process ->
                ProcessRow(process, stopping = process.pid in stillStopping) { confirming = process }
            }
            item { Hint(stringResource(R.string.memory_processes_hint)) }
            item { HorizontalDivider(Modifier.padding(horizontal = 20.dp)) }
            item { Header(stringResource(R.string.background_title)) }
            item { Hint(stringResource(R.string.background_text)) }
            item { BackgroundSteps(context, background, visits) }
            item { Box(Modifier.height(16.dp)) }
        }
    }

    confirming?.let { process ->
        val agent = process.role == ProcessRole.Agent
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = {
                Text(
                    if (agent) stringResource(R.string.memory_restart_title)
                    else stringResource(R.string.memory_stop_title, process.title),
                )
            },
            text = {
                Text(stringResource(if (agent) R.string.memory_restart_text else R.string.memory_stop_text))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = null
                    if (agent) {
                        onRestartAgent()
                    } else {
                        stopping = stillStopping + process.family
                        onStop(process)
                    }
                }) { Text(stringResource(if (agent) R.string.memory_restart else R.string.memory_stop)) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = null }) { Text(stringResource(R.string.phone_files_cancel)) }
            },
        )
    }
}

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp))
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
}

@Composable
private fun Summary(memory: MemorySnapshot?) {
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Meter(memory, Modifier.fillMaxWidth(), segmentHeight = 8)
        if (memory == null) return@Column
        Text(
            stringResource(
                R.string.memory_used,
                gigabytes(memory.usedBytes),
                gigabytes(memory.totalBytes),
                gigabytes(memory.availableBytes),
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            stringResource(R.string.memory_app, memorySize(memory.appBytes)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (memory.low) {
            Text(
                stringResource(R.string.memory_low),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun ProcessRow(process: AppProcess, stopping: Boolean, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp + 16.dp * process.depth.coerceAtMost(MAX_INDENT), end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val role = when (process.role) {
                ProcessRole.App -> stringResource(R.string.memory_role_app)
                ProcessRole.Agent -> stringResource(R.string.memory_role_agent)
                ProcessRole.Command -> null
            }
            Text(
                if (role == null) process.title else "${process.title} · $role",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val cpu = process.cpuPercent?.let { stringResource(R.string.memory_cpu, it) }
            Text(
                listOfNotNull(memorySize(process.memoryBytes), cpu).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (process.role != ProcessRole.App) {
                Text(
                    process.command,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when {
            process.role == ProcessRole.App -> Unit
            stopping -> Text(stringResource(R.string.memory_stopping), style = MaterialTheme.typography.labelLarge)
            else -> OutlinedButton(onClick = onAction) {
                Text(stringResource(if (process.role == ProcessRole.Agent) R.string.memory_restart else R.string.memory_stop))
            }
        }
    }
}

@Composable
private fun BackgroundSteps(context: Context, background: BackgroundWork, visits: Int) {
    // Read again whenever the user comes back from a system page.
    val battery = remember(visits) { background.batteryUnrestricted }
    val childLimitOff = remember(visits) { background.childProcessLimitOff }
    val developerOptions = remember(visits) { background.developerOptionsOn }
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Step(
            title = stringResource(R.string.background_battery),
            text = stringResource(if (battery) R.string.background_battery_done else R.string.background_battery_text),
            done = battery,
            action = if (battery) null else stringResource(R.string.background_allow),
        ) { openFirst(context, background.batteryIntents()) }
        if (background.hasAutostartSetting) {
            Step(
                title = stringResource(R.string.background_autostart),
                text = stringResource(R.string.background_autostart_text),
                done = null,
                action = stringResource(R.string.background_open),
            ) { openFirst(context, background.autostartIntents()) }
        }
        if (background.hasChildProcessLimit) {
            when {
                childLimitOff -> Step(
                    title = stringResource(R.string.background_children),
                    text = stringResource(R.string.background_children_off),
                    done = true,
                    action = null,
                ) {}
                !background.childProcessSwitchInSettings -> Step(
                    title = stringResource(R.string.background_children),
                    text = stringResource(R.string.background_children_adb),
                    done = null,
                    action = null,
                    code = background.childProcessAdbCommand,
                ) {}
                developerOptions -> Step(
                    title = stringResource(R.string.background_children),
                    text = stringResource(R.string.background_children_switch),
                    done = null,
                    action = stringResource(R.string.background_open),
                    code = background.childProcessAdbCommand,
                ) { openFirst(context, background.developerOptionsIntents()) }
                else -> Step(
                    title = stringResource(R.string.background_children),
                    text = stringResource(R.string.background_children_developer),
                    done = null,
                    action = stringResource(R.string.background_open),
                    code = background.childProcessAdbCommand,
                ) { openFirst(context, background.aboutPhoneIntents()) }
            }
        }
        Step(
            title = stringResource(R.string.background_recents),
            text = stringResource(R.string.background_recents_text),
            done = null,
            action = null,
        ) {}
    }
}

/** One thing to set; [done] is null where the app cannot tell. */
@Composable
private fun Step(title: String, text: String, done: Boolean?, action: String?, code: String? = null, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val mark = when (done) {
                true -> "✓ "
                false -> "✗ "
                null -> ""
            }
            Text(
                mark + title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = when (done) {
                    true -> MaterialTheme.colorScheme.primary
                    false -> MaterialTheme.colorScheme.error
                    null -> Color.Unspecified
                },
            )
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (code != null) {
                SelectionContainer {
                    Text(code, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        }
        if (action != null) OutlinedButton(onClick = onAction) { Text(action) }
    }
}

/** Gigabytes with one decimal, counted in 1024s as Android counts memory. */
private fun gigabytes(bytes: Long): String = String.format(Locale.getDefault(), "%.1f", bytes / GIB)

@Composable
private fun memorySize(bytes: Long): String =
    if (bytes >= GIB) stringResource(R.string.memory_gb, gigabytes(bytes))
    else stringResource(R.string.memory_mb, (bytes / MIB).toInt())

private const val GIB = 1024.0 * 1024 * 1024
private const val MIB = 1024L * 1024

private const val SEGMENTS = 10
private const val MAX_INDENT = 4
