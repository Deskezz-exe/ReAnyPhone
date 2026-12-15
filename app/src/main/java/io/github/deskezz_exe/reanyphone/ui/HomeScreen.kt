package io.github.deskezz_exe.reanyphone.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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

/** What the user sees on opening the app: the agents, the memory and the way to the settings. */
@Composable
fun HomeScreen(viewModel: AppViewModel) {
    val activity = LocalActivity.current
    val installed by viewModel.installedAgents.collectAsState()
    val running by viewModel.agentServer.agent.collectAsState()
    val state by viewModel.agentServer.state.collectAsState()
    val memory by viewModel.memory.collectAsStateWithLifecycle()
    var optimizing by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf<Agent?>(null) }
    var installing by remember { mutableStateOf<Agent?>(null) }
    BackHandler { activity?.moveTaskToBack(true) }
    LaunchedEffect(Unit) { viewModel.warmUp() }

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
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(R.string.home_agents), style = MaterialTheme.typography.titleLarge)
                BoxWithConstraints {
                    val columns = if (maxWidth >= TWO_COLUMNS_WIDTH) 2 else 1
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        maxItemsInEachRow = columns,
                    ) {
                        Agent.entries.forEach { agent ->
                            AgentCard(
                                agent = agent,
                                installed = agent in installed,
                                status = statusOf(agent, running, state, agent in installed),
                                running = running == agent && state !is AgentState.Failed,
                                onOpen = { open(agent) },
                                onStop = viewModel::stopAgent,
                                onInstall = { installing = agent },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                Text(
                    stringResource(R.string.home_one_at_a_time),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
private fun AgentCard(
    agent: Agent,
    installed: Boolean,
    status: Status,
    running: Boolean,
    onOpen: () -> Unit,
    onStop: () -> Unit,
    onInstall: () -> Unit,
    modifier: Modifier,
) {
    Surface(
        modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = if (installed) onOpen else onInstall),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AgentIcon(agent, 64.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(agent.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    StatusLine(status)
                }
            }
            Text(
                stringResource(agent.description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (installed) {
                    Button(onClick = onOpen) { Text(stringResource(R.string.home_open)) }
                    if (running) OutlinedButton(onClick = onStop) { Text(stringResource(R.string.agent_stop)) }
                } else {
                    OutlinedButton(onClick = onInstall) { Text(stringResource(R.string.home_install)) }
                }
            }
        }
    }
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
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(stringResource(text), style = MaterialTheme.typography.labelLarge, color = color)
    }
}

/** Says what installing [agent] downloads and whether it fits, before anything starts. */
@Composable
private fun InstallAgentDialog(viewModel: AppViewModel, agent: Agent, onDismiss: () -> Unit) {
    val plan = remember(agent) { viewModel.plan(Selection(agent, viewModel.lastSelection?.whisper)) }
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
