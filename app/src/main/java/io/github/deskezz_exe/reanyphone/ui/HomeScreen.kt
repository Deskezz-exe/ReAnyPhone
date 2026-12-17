package io.github.deskezz_exe.reanyphone.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import io.github.deskezz_exe.reanyphone.setup.SpeechModel
import io.github.deskezz_exe.reanyphone.speech.ModelStatus
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.agent.AgentState
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.setup.Selection

/**
 * What the user sees on opening the app, laid out like a phone's home screen: the agents, the speech models
 * and the tools, each a small icon with its name, its state and its buttons.
 */
@Composable
fun HomeScreen(viewModel: AppViewModel) {
    val activity = LocalActivity.current
    val installed by viewModel.installedAgents.collectAsState()
    val running by viewModel.agentServer.agent.collectAsState()
    val state by viewModel.agentServer.state.collectAsState()
    val memory by viewModel.memory.collectAsStateWithLifecycle()
    val models by viewModel.speechModels.status.collectAsState()
    val activeModel by viewModel.speechModels.active.collectAsState()
    val updateAvailable by viewModel.appUpdateAvailable.collectAsState()
    val latest by viewModel.appUpdates.latest.collectAsState()
    var optimizing by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf<Agent?>(null) }
    var installing by remember { mutableStateOf<Agent?>(null) }
    var deleting by remember { mutableStateOf<SpeechModel?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    BackHandler { activity?.moveTaskToBack(true) }
    LaunchedEffect(Unit) {
        viewModel.warmUp()
        viewModel.refreshSpeechModels()
    }

    fun open(agent: Agent) {
        val other = running
        if (other != null && other != agent && state !is AgentState.Failed) switching = agent else viewModel.openAgent(agent)
    }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar { width ->
            Box(Modifier.padding(start = 4.dp)) { LogoTile(32.dp) }
            Text(
                "ReAnyPhone",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            MemoryChip(memory, attention = false, showLabel = width >= WIDE_WIDTH) { optimizing = true }
            BarButton(
                R.drawable.ic_settings,
                stringResource(R.string.settings_title),
                attention = !viewModel.backgroundWork.batteryUnrestricted,
                onClick = viewModel::showSettings,
            )
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 960.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                latest?.takeIf { updateAvailable }?.let { release ->
                    UpdateBanner(release.version, onClick = viewModel::showUpdates)
                }
                Section(stringResource(R.string.home_agents))
                Tiles {
                    Agent.entries.forEach { agent ->
                        val isInstalled = agent in installed
                        val isRunning = running == agent && state !is AgentState.Failed
                        Tile(
                            icon = { AgentIcon(agent, TILE_ICON) },
                            title = agent.title,
                            onClick = if (isInstalled) ({ open(agent) }) else ({ installing = agent }),
                            status = { StatusLine(statusOf(agent, running, state, isInstalled)) },
                        ) {
                            if (isInstalled) {
                                SmallButton(stringResource(R.string.home_open), filled = true) { open(agent) }
                                if (isRunning) SmallButton(stringResource(R.string.agent_stop), onClick = viewModel::stopAgent)
                            } else {
                                SmallButton(stringResource(R.string.home_install)) { installing = agent }
                            }
                        }
                    }
                }
                Hint(stringResource(R.string.home_one_at_a_time))

                Section(stringResource(R.string.home_voice))
                Tiles {
                    SpeechModel.entries.forEach { model ->
                        ModelTile(
                            model = model,
                            status = models[model] ?: ModelStatus.Absent,
                            active = model == activeModel,
                            onDownload = { viewModel.speechModels.download(model) },
                            onCancel = { viewModel.speechModels.cancel(model) },
                            onSelect = { viewModel.speechModels.select(model) },
                            onDelete = { deleting = model },
                            onFailure = { failure = it },
                        )
                    }
                }
                Hint(stringResource(R.string.home_voice_hint))

                Section(stringResource(R.string.home_tools))
                Tiles {
                    ToolTile(R.drawable.ic_folder, stringResource(R.string.files_title), TOOL_FILES, onClick = viewModel::showFiles)
                    ToolTile(R.drawable.ic_cleanup, stringResource(R.string.cleanup_title), TOOL_CLEANUP, onClick = viewModel::showCleanup)
                    ToolTile(
                        R.drawable.ic_update,
                        stringResource(R.string.updates_title),
                        TOOL_UPDATES,
                        attention = updateAvailable,
                        onClick = viewModel::showUpdates,
                    )
                }
            }
        }
    }

    if (optimizing) {
        OptimizeSheet(
            memory = memory,
            onStop = viewModel::stopProcess,
            onRestartAgent = viewModel::restartAgent,
            onDismiss = { optimizing = false },
        )
    }
    switching?.let { agent ->
        AlertDialog(
            onDismissRequest = { switching = null },
            title = { Text(stringResource(R.string.home_switch_title, agent.title)) },
            text = { Text(stringResource(R.string.home_switch_text, running?.title.orEmpty())) },
            confirmButton = {
                TextButton(onClick = {
                    switching = null
                    viewModel.openAgent(agent)
                }) { Text(stringResource(R.string.home_switch)) }
            },
            dismissButton = {
                TextButton(onClick = { switching = null }) { Text(stringResource(R.string.phone_files_cancel)) }
            },
        )
    }
    installing?.let { agent -> InstallAgentDialog(viewModel, agent) { installing = null } }
    deleting?.let { model ->
        val context = LocalContext.current
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.speech_delete_title, model.title)) },
            text = { Text(stringResource(R.string.speech_delete_text, context.size(model.size))) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    viewModel.deleteSpeechModel(model)
                }) { Text(stringResource(R.string.files_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.phone_files_cancel)) } },
        )
    }
    failure?.let { message ->
        AlertDialog(
            onDismissRequest = { failure = null },
            title = { Text(stringResource(R.string.speech_failed_title)) },
            text = { SelectionContainer { Text(message, style = MaterialTheme.typography.bodySmall) } },
            confirmButton = { TextButton(onClick = { failure = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Tiles(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(TILE_GAP),
        verticalArrangement = Arrangement.spacedBy(TILE_GAP),
        content = content,
    )
}

/** An agent or a model: its icon, name and state, and its buttons below. */
@Composable
private fun Tile(
    icon: @Composable () -> Unit,
    title: String,
    onClick: () -> Unit,
    status: @Composable () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
) {
    Surface(
        Modifier.width(TILE_WIDTH).clip(TILE_SHAPE).clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = TILE_SHAPE,
    ) {
        Column(
            Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            icon()
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            status()
            Row(
                Modifier.padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                content = buttons,
            )
        }
    }
}

@Composable
private fun SmallButton(text: String, filled: Boolean = false, onClick: () -> Unit) {
    val padding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
    val modifier = Modifier.heightIn(min = 32.dp)
    if (filled) {
        Button(onClick = onClick, modifier = modifier, contentPadding = padding) {
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier, contentPadding = padding) {
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

@Composable
private fun ModelTile(
    model: SpeechModel,
    status: ModelStatus,
    active: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    onFailure: (String) -> Unit,
) {
    val context = LocalContext.current
    val onClick = when (status) {
        ModelStatus.Installed -> onSelect
        is ModelStatus.Failed -> ({ onFailure(status.message) })
        else -> ({})
    }
    Tile(
        icon = { Image(painterResource(model.icon), contentDescription = null, Modifier.size(TILE_ICON)) },
        title = model.title,
        onClick = onClick,
        status = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(model.languages),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when (status) {
                    ModelStatus.Absent -> SmallStatus(context.size(model.size), MaterialTheme.colorScheme.onSurfaceVariant)
                    is ModelStatus.Downloading -> {
                        LinearProgressIndicator(progress = { status.fraction }, modifier = Modifier.width(96.dp).padding(vertical = 5.dp))
                        SmallStatus(
                            if (status.waiting) {
                                stringResource(R.string.install_waiting_for_network)
                            } else {
                                "${(status.fraction * 100).toInt()}%"
                            },
                            MaterialTheme.colorScheme.secondary,
                        )
                    }
                    ModelStatus.Installed -> if (active) {
                        SmallStatus(stringResource(R.string.speech_active), RUNNING_GREEN, dot = true)
                    } else {
                        SmallStatus(stringResource(R.string.speech_installed), MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    is ModelStatus.Failed -> SmallStatus(stringResource(R.string.speech_failed), MaterialTheme.colorScheme.error)
                }
            }
        },
    ) {
        when (status) {
            ModelStatus.Absent, is ModelStatus.Failed -> SmallButton(stringResource(R.string.speech_download), onClick = onDownload)
            is ModelStatus.Downloading -> SmallButton(stringResource(R.string.phone_files_cancel), onClick = onCancel)
            ModelStatus.Installed -> {
                if (!active) SmallButton(stringResource(R.string.speech_select), filled = true, onClick = onSelect)
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_delete),
                        contentDescription = stringResource(R.string.files_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallStatus(text: String, color: Color, dot: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (dot) Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A tool like an app on a phone's home screen: a coloured icon with its name under it. */
@Composable
private fun ToolTile(@DrawableRes icon: Int, title: String, color: Color, attention: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.width(TOOL_WIDTH).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            Box(Modifier.size(TILE_ICON).clip(RoundedCornerShape(14.dp)).background(color), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            if (attention) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).size(14.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error),
                )
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun UpdateBanner(version: String, onClick: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(R.drawable.ic_update), contentDescription = null)
            Text(stringResource(R.string.updates_banner, version), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.updates_open), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

private enum class Status { NotInstalled, Stopped, Starting, Running, Failed }

private fun statusOf(agent: Agent, running: Agent?, state: AgentState, installed: Boolean) = when {
    !installed -> Status.NotInstalled
    running != agent -> Status.Stopped
    state is AgentState.Ready -> Status.Running
    state is AgentState.Failed -> Status.Failed
    state == AgentState.Starting -> Status.Starting
    else -> Status.Stopped
}

@Composable
private fun StatusLine(status: Status) {
    val (text, color) = when (status) {
        Status.NotInstalled -> R.string.home_status_not_installed to MaterialTheme.colorScheme.onSurfaceVariant
        Status.Stopped -> R.string.home_status_stopped to MaterialTheme.colorScheme.onSurfaceVariant
        Status.Starting -> R.string.home_status_starting to MaterialTheme.colorScheme.secondary
        Status.Running -> R.string.home_status_running to RUNNING_GREEN
        Status.Failed -> R.string.home_status_failed to MaterialTheme.colorScheme.error
    }
    SmallStatus(stringResource(text), color, dot = true)
}

/** Says what installing [agent] downloads and whether it fits, before anything starts. */
@Composable
private fun InstallAgentDialog(viewModel: AppViewModel, agent: Agent, onDismiss: () -> Unit) {
    val plan = remember(agent) { viewModel.plan(Selection(agent)) }
    val free = remember { viewModel.freeSpace() }
    val needed = plan.requiredSpace - viewModel.alreadyDownloaded(plan)
    val fits = needed <= free
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_install_title, agent.title)) },
        text = {
            Text(
                if (fits) {
                    stringResource(R.string.home_install_text, context.size(plan.downloadSize), context.size(needed))
                } else {
                    stringResource(R.string.setup_no_space, context.size(needed), context.size(free))
                },
            )
        },
        confirmButton = {
            if (fits) {
                TextButton(onClick = {
                    onDismiss()
                    viewModel.installAgent(agent)
                }) { Text(stringResource(R.string.home_install)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.phone_files_cancel)) } },
    )
}

private val RUNNING_GREEN = Color(0xFF7BC98F)
private val TILE_WIDTH = 160.dp
private val TILE_GAP = 8.dp
private val TILE_ICON = 52.dp
private val TILE_SHAPE = RoundedCornerShape(18.dp)
private val TOOL_WIDTH = 84.dp
private val TOOL_FILES = Color(0xFF3D7BD9)
private val TOOL_CLEANUP = Color(0xFFD9822B)
private val TOOL_UPDATES = Color(0xFF6B5BD2)
