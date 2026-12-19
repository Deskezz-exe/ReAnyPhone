package io.github.deskezz_exe.reanyphone.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.agent.AgentState
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.setup.Selection
import io.github.deskezz_exe.reanyphone.setup.SpeechModel
import io.github.deskezz_exe.reanyphone.speech.ModelStatus
import io.github.deskezz_exe.reanyphone.terminal.Program
import io.github.deskezz_exe.reanyphone.terminal.TerminalState
import io.github.deskezz_exe.reanyphone.terminal.TerminalTarget
import io.github.deskezz_exe.reanyphone.update.Versions

/**
 * What the user sees on opening the app, laid out like a phone's home screen: one grid of icons for the
 * agents, the speech models and the tools. A tap opens what is installed and asks about what is not; the
 * running agent has a strip above the grid with a way to stop it.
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
    var removing by remember { mutableStateOf<Agent?>(null) }
    val beingRemoved by viewModel.removingAgents.collectAsState()
    var showingModel by remember { mutableStateOf<SpeechModel?>(null) }
    val programs by viewModel.programs.collectAsState()
    val terminals by viewModel.terminals.states.collectAsState()
    var hiding by remember { mutableStateOf<Program?>(null) }
    var closingShell by remember { mutableStateOf(false) }
    BackHandler { activity?.moveTaskToBack(true) }
    LaunchedEffect(Unit) {
        viewModel.warmUp()
        viewModel.refreshSpeechModels()
        viewModel.refreshPrograms()
    }

    /** Whether the terminal of [target] is open, for the mark on its icon. */
    fun opened(target: TerminalTarget) = terminals[target.id].let { it is TerminalState.Starting || it is TerminalState.Ready }
    val openTerminals = terminals.values.count { it is TerminalState.Starting || it is TerminalState.Ready }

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
        running?.let { agent ->
            AgentStrip(
                agent = agent,
                status = statusOf(agent, running, state, installed = true),
                onOpen = { open(agent) },
                onStop = viewModel::stopAgent,
            )
        }
        // Terminals go on in the background until closed: show that they do, and a way to end them.
        if (openTerminals > 0) TerminalsStrip(openTerminals, onCloseAll = viewModel::closeAllTerminals)
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(ICON_CELL),
                modifier = Modifier.widthIn(max = GRID_WIDTH).fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                latest?.takeIf { updateAvailable }?.let { release ->
                    item(key = "update", span = { GridItemSpan(maxLineSpan) }) {
                        UpdateBanner(release.version, onClick = viewModel::showUpdates)
                    }
                }
                Agent.shown.forEach { agent ->
                    item(key = agent.id) {
                        val isInstalled = agent in installed
                        val status = statusOf(agent, running, state, isInstalled)
                        val busy = agent in beingRemoved
                        HomeIcon(
                            label = agent.title,
                            state = if (busy) stringResource(R.string.home_removing, agent.title) else stringResource(status.text),
                            badge = when (status) {
                                Status.NotInstalled -> Badge.Download
                                Status.Running, Status.Starting -> Badge.Running
                                Status.Failed -> Badge.Error
                                Status.Stopped -> null
                            },
                            dimmed = !isInstalled || busy,
                            busy = busy,
                            onClick = {
                                when {
                                    busy -> Unit
                                    isInstalled -> open(agent)
                                    else -> installing = agent
                                }
                            },
                            // As on a phone: touch and hold to remove.
                            onLongClick = if (isInstalled && !busy) ({ removing = agent }) else null,
                        ) { Image(painterResource(agent.icon), contentDescription = null, Modifier.fillMaxSize()) }
                    }
                }
                SpeechModel.entries.forEach { model ->
                    item(key = model.id) {
                        val status = models[model] ?: ModelStatus.Absent
                        val active = model == activeModel && status == ModelStatus.Installed
                        HomeIcon(
                            label = model.title,
                            state = modelState(status, active),
                            badge = when (status) {
                                ModelStatus.Absent -> Badge.Download
                                is ModelStatus.Failed -> Badge.Error
                                ModelStatus.Installed -> if (active) Badge.Active else null
                                is ModelStatus.Downloading -> null
                            },
                            dimmed = status != ModelStatus.Installed,
                            progress = (status as? ModelStatus.Downloading)?.fraction,
                            onClick = { showingModel = model },
                        ) { Image(painterResource(model.icon), contentDescription = null, Modifier.fillMaxSize()) }
                    }
                }
                item(key = "files") {
                    HomeIcon(stringResource(R.string.files_title), onClick = viewModel::showFiles) {
                        ToolIcon(R.drawable.ic_folder, TOOL_FILES)
                    }
                }
                item(key = "terminal") {
                    val shell = TerminalTarget(null)
                    HomeIcon(
                        stringResource(R.string.terminal_title),
                        badge = if (opened(shell)) Badge.Running else null,
                        onClick = { viewModel.openTerminal(shell) },
                        onLongClick = if (opened(shell)) ({ closingShell = true }) else null,
                    ) { ToolIcon(R.drawable.ic_terminal, TOOL_TERMINAL) }
                }
                item(key = "cleanup") {
                    HomeIcon(stringResource(R.string.cleanup_title), onClick = viewModel::showCleanup) {
                        ToolIcon(R.drawable.ic_cleanup, TOOL_CLEANUP)
                    }
                }
                item(key = "updates") {
                    HomeIcon(
                        stringResource(R.string.updates_title),
                        badge = if (updateAvailable) Badge.Attention else null,
                        onClick = viewModel::showUpdates,
                    ) { ToolIcon(R.drawable.ic_update, TOOL_UPDATES) }
                }
                // What the user installed in a terminal, as on a phone: new apps come last.
                programs.forEach { program ->
                    item(key = "program:${program.name}") {
                        val target = TerminalTarget(program)
                        HomeIcon(
                            program.name,
                            badge = if (opened(target)) Badge.Running else null,
                            onClick = { viewModel.openTerminal(target) },
                            onLongClick = { hiding = program },
                        ) { ProgramIcon(program.name) }
                    }
                }
            }
        }
        val shellOn by viewModel.shellOn.collectAsState()
        ShellSwitch(shellOn, viewModel.settings::setShell)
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
    removing?.let { agent ->
        RemoveAgentDialog(agent, isRunning = running == agent && state !is AgentState.Failed, onRemove = {
            removing = null
            viewModel.removeAgent(agent)
        }) { removing = null }
    }
    hiding?.let { program ->
        val target = TerminalTarget(program)
        val isOpen = opened(target)
        AlertDialog(
            onDismissRequest = { hiding = null },
            title = { Text(stringResource(R.string.program_hide_title, program.name)) },
            text = {
                Text(
                    if (isOpen) {
                        stringResource(R.string.program_hide_text) + "\n\n" + stringResource(R.string.program_terminal_open)
                    } else {
                        stringResource(R.string.program_hide_text)
                    },
                )
            },
            confirmButton = {
                Row {
                    if (isOpen) {
                        TextButton(onClick = {
                            hiding = null
                            viewModel.closeTerminal(target)
                        }) { Text(stringResource(R.string.terminal_close_session)) }
                    }
                    TextButton(onClick = {
                        hiding = null
                        viewModel.hideProgram(program)
                    }) { Text(stringResource(R.string.program_hide)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { hiding = null }) { Text(stringResource(R.string.phone_files_cancel)) }
            },
        )
    }
    if (closingShell) {
        AlertDialog(
            onDismissRequest = { closingShell = false },
            title = { Text(stringResource(R.string.terminal_close_title)) },
            text = { Text(stringResource(R.string.terminal_close_text)) },
            confirmButton = {
                TextButton(onClick = {
                    closingShell = false
                    viewModel.closeTerminal(TerminalTarget(null))
                }) { Text(stringResource(R.string.terminal_close)) }
            },
            dismissButton = {
                TextButton(onClick = { closingShell = false }) { Text(stringResource(R.string.phone_files_cancel)) }
            },
        )
    }
    showingModel?.let { model ->
        ModelDialog(
            viewModel = viewModel,
            model = model,
            status = models[model] ?: ModelStatus.Absent,
            active = model == activeModel,
            onDismiss = { showingModel = null },
        )
    }
}

/** Marks in the icon's corner, like those of a phone's home screen. */
private enum class Badge { Download, Running, Active, Error, Attention }

/** An app on the home screen: a rounded icon with its name under it and a mark in the corner. */
@Composable
private fun HomeIcon(
    label: String,
    state: String? = null,
    badge: Badge? = null,
    dimmed: Boolean = false,
    progress: Float? = null,
    busy: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    icon: @Composable () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).combinedClickable(onLongClick = onLongClick, onClick = onClick)
            .semantics(mergeDescendants = true) { if (state != null) stateDescription = state }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(ICON_SIZE)) {
            Box(Modifier.fillMaxSize().clip(ICON_SHAPE).alpha(if (dimmed) 0.45f else 1f)) { icon() }
            if (busy) {
                CircularProgressIndicator(Modifier.align(Alignment.Center).size(34.dp), strokeWidth = 3.5.dp)
            }
            progress?.let {
                CircularProgressIndicator(
                    progress = { it },
                    modifier = Modifier.align(Alignment.Center).size(34.dp),
                    strokeWidth = 3.5.dp,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
            badge?.let { BadgeMark(it, Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp)) }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BadgeMark(badge: Badge, modifier: Modifier) {
    val ring = Modifier.border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
    when (badge) {
        Badge.Running, Badge.Attention -> Box(
            modifier.size(14.dp).clip(CircleShape).background(if (badge == Badge.Running) RUNNING_GREEN else ERROR_RED).then(ring),
        )
        else -> {
            val (icon, color) = when (badge) {
                Badge.Download -> R.drawable.ic_download to MaterialTheme.colorScheme.primary
                Badge.Active -> R.drawable.ic_check to ACTIVE_GREEN
                else -> null to ERROR_RED
            }
            Box(
                modifier.size(22.dp).clip(CircleShape).background(color).then(ring),
                contentAlignment = Alignment.Center,
            ) {
                if (icon != null) {
                    Icon(painterResource(icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                } else {
                    Text("!", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** A tool's icon: its glyph on a coloured square. */
@Composable
private fun ToolIcon(@DrawableRes icon: Int, color: Color, size: Dp = 30.dp) {
    Box(Modifier.fillMaxSize().background(color), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(size))
    }
}

/** A program from Linux has no icon of its own: the first letters of its name on a colour of its own. */
@Composable
private fun ProgramIcon(name: String) {
    val color = PROGRAM_COLORS[Math.floorMod(name.hashCode(), PROGRAM_COLORS.size)]
    val letters = name.split('-', '_', '.').filter { it.isNotEmpty() }.take(2)
        .joinToString("") { it.take(1) }.ifEmpty { name.take(1) }.uppercase()
    Box(Modifier.fillMaxSize().background(color), contentAlignment = Alignment.Center) {
        Text(letters, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

/** The agent that runs now, its state and a way to stop it. A tap on the strip opens the agent. */
/** The switch for the controls around the agents' terminals, at the foot of the home screen. */
@Composable
private fun ShellSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable { onChange(!on) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.shell_switch_title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.shell_switch_text),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        androidx.compose.material3.Switch(checked = on, onCheckedChange = onChange)
    }
}

@Composable
private fun AgentStrip(agent: Agent, status: Status, onOpen: () -> Unit, onStop: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AgentIcon(agent, 28.dp, Modifier.clip(RoundedCornerShape(8.dp)))
            Text(agent.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            StatusLine(status, Modifier.weight(1f))
            TextButton(onClick = onStop) { Text(stringResource(R.string.agent_stop)) }
        }
        HorizontalDivider()
    }
}

/** Terminals open in the background, how many, and a way to close them all. */
@Composable
private fun TerminalsStrip(count: Int, onCloseAll: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp))) { ToolIcon(R.drawable.ic_terminal, TOOL_TERMINAL, 18.dp) }
            Text(
                stringResource(R.string.terminals_open, count),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onCloseAll) { Text(stringResource(R.string.terminals_close_all)) }
        }
        HorizontalDivider()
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

private enum class Status(val text: Int) {
    NotInstalled(R.string.home_status_not_installed),
    Stopped(R.string.home_status_stopped),
    Starting(R.string.home_status_starting),
    Running(R.string.home_status_running),
    Failed(R.string.home_status_failed),
}

private fun statusOf(agent: Agent, running: Agent?, state: AgentState, installed: Boolean) = when {
    !installed -> Status.NotInstalled
    running != agent -> Status.Stopped
    state is AgentState.Ready -> Status.Running
    state is AgentState.Failed -> Status.Failed
    state == AgentState.Starting -> Status.Starting
    else -> Status.Stopped
}

@Composable
private fun StatusLine(status: Status, modifier: Modifier = Modifier) {
    val color = when (status) {
        Status.NotInstalled, Status.Stopped -> MaterialTheme.colorScheme.onSurfaceVariant
        Status.Starting -> MaterialTheme.colorScheme.secondary
        Status.Running -> RUNNING_GREEN
        Status.Failed -> MaterialTheme.colorScheme.error
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(stringResource(status.text), style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

@Composable
private fun modelState(status: ModelStatus, active: Boolean): String = when (status) {
    ModelStatus.Absent -> stringResource(R.string.home_status_not_installed)
    is ModelStatus.Downloading -> "${(status.fraction * 100).toInt()}%"
    ModelStatus.Installed -> stringResource(if (active) R.string.speech_active else R.string.speech_installed)
    is ModelStatus.Failed -> stringResource(R.string.speech_failed)
}

/**
 * Says that [agent] is not installed yet, what installing it downloads and whether it fits, and looks up
 * whether npm has a newer version than the one that comes with Linux.
 */
@Composable
private fun InstallAgentDialog(viewModel: AppViewModel, agent: Agent, onDismiss: () -> Unit) {
    val plan = remember(agent) { viewModel.plan(Selection(agent)) }
    val free = remember { viewModel.freeSpace() }
    val needed = plan.requiredSpace - viewModel.alreadyDownloaded(plan)
    val fits = needed <= free
    val context = LocalContext.current
    val bundled = viewModel.installer.manifest.components[agent.component]
    // Null while npm is asked, then the version or "" when it could not be reached.
    var latest by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(agent) { latest = viewModel.agentUpdates.versions(agent, lookOnline = true).latest.orEmpty() }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { AgentIcon(agent, 56.dp, Modifier.clip(ICON_SHAPE)) },
        title = { Text(stringResource(R.string.home_not_installed_title, agent.title), textAlign = TextAlign.Center) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (fits) {
                        val text = if (agent.fromNpm) R.string.home_install_npm_text else R.string.home_install_text
                        stringResource(text, context.size(plan.totalDownload), context.size(needed))
                    } else {
                        stringResource(R.string.setup_no_space, context.size(needed), context.size(free))
                    },
                )
                bundled?.let { Text(stringResource(R.string.home_install_version, it), style = MaterialTheme.typography.bodyMedium) }
                val online = latest
                Text(
                    when {
                        online == null -> stringResource(R.string.home_latest_checking)
                        online.isEmpty() -> stringResource(R.string.home_latest_unknown)
                        agent.fromNpm -> stringResource(R.string.home_latest_npm, online)
                        bundled != null && Versions.isNewer(online, bundled) -> stringResource(R.string.home_latest_newer, online)
                        else -> stringResource(R.string.home_latest_same)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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

/** Asks before [agent] goes away with everything it keeps. */
@Composable
private fun RemoveAgentDialog(agent: Agent, isRunning: Boolean, onRemove: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { AgentIcon(agent, 56.dp, Modifier.clip(ICON_SHAPE)) },
        title = { Text(stringResource(R.string.home_remove_title, agent.title), textAlign = TextAlign.Center) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.home_remove_text))
                if (isRunning) Text(stringResource(R.string.home_remove_running), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = onRemove) {
                Text(stringResource(R.string.home_remove), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.phone_files_cancel)) } },
    )
}

/** Everything about a speech model in one place: download it, choose it for the microphone, delete it. */
@Composable
private fun ModelDialog(viewModel: AppViewModel, model: SpeechModel, status: ModelStatus, active: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var deleting by remember { mutableStateOf(false) }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.speech_delete_title, model.title)) },
            text = { Text(stringResource(R.string.speech_delete_text, context.size(model.size))) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    viewModel.deleteSpeechModel(model)
                }) { Text(stringResource(R.string.files_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.phone_files_cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Image(painterResource(model.icon), contentDescription = null, Modifier.size(56.dp)) },
        title = { Text(model.title, textAlign = TextAlign.Center) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.speech_details, stringResource(model.languages), context.size(model.size)),
                    style = MaterialTheme.typography.bodyMedium,
                )
                when (status) {
                    ModelStatus.Absent -> Unit
                    is ModelStatus.Downloading -> {
                        LinearProgressIndicator(progress = { status.fraction }, modifier = Modifier.fillMaxWidth())
                        Text(
                            if (status.waiting) {
                                stringResource(R.string.install_waiting_for_network)
                            } else {
                                "${context.size(status.downloaded)} / ${context.size(status.total)}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    ModelStatus.Installed -> Text(
                        stringResource(if (active) R.string.speech_in_use else R.string.speech_installed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (active) ACTIVE_GREEN else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    is ModelStatus.Failed -> SelectionContainer {
                        Text(status.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 8)
                    }
                }
                Text(
                    stringResource(R.string.home_voice_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            when {
                status == ModelStatus.Absent || status is ModelStatus.Failed -> TextButton(onClick = {
                    viewModel.speechModels.download(model)
                }) { Text(stringResource(R.string.speech_download_size, context.size(model.size))) }
                status is ModelStatus.Downloading -> TextButton(onClick = { viewModel.speechModels.cancel(model) }) {
                    Text(stringResource(R.string.phone_files_cancel))
                }
                !active -> TextButton(onClick = {
                    viewModel.speechModels.select(model)
                    onDismiss()
                }) { Text(stringResource(R.string.speech_select)) }
                else -> TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) }
            }
        },
        dismissButton = {
            Row {
                if (status == ModelStatus.Installed) {
                    TextButton(onClick = { deleting = true }) {
                        Text(stringResource(R.string.files_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
                if (status != ModelStatus.Installed || !active) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.speech_close)) }
                }
            }
        },
    )
}

private val RUNNING_GREEN = Color(0xFF7BC98F)
private val ACTIVE_GREEN = Color(0xFF2E9E5B)
private val ERROR_RED = Color(0xFFD64545)
private val ICON_SIZE = 60.dp
private val ICON_CELL = 80.dp
private val ICON_SHAPE = RoundedCornerShape(16.dp)
private val GRID_WIDTH = 600.dp
private val TOOL_FILES = Color(0xFF3D7BD9)
private val TOOL_CLEANUP = Color(0xFFD9822B)
private val TOOL_UPDATES = Color(0xFF6B5BD2)
private val TOOL_TERMINAL = Color(0xFF2B2F36)
private val PROGRAM_COLORS = listOf(
    Color(0xFF00897B), Color(0xFF5E7CE2), Color(0xFFC2185B), Color(0xFF7CB342),
    Color(0xFFEF6C00), Color(0xFF8E24AA), Color(0xFF0288D1), Color(0xFF6D4C41),
)
