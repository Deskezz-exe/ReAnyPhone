package io.github.deskezz_exe.reanyphone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.deskezz_exe.reanyphone.BuildConfig
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.update.AgentUpdateState
import io.github.deskezz_exe.reanyphone.update.AgentVersions
import io.github.deskezz_exe.reanyphone.update.AppUpdateState
import io.github.deskezz_exe.reanyphone.update.Versions

/** Versions of the app, of Linux and of the agents, with the updates there are for them. */
@Composable
fun UpdatesScreen(viewModel: AppViewModel) {
    BackHandler(onBack = viewModel::showHome)
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar {
            BackButton(viewModel::showHome)
            Text(stringResource(R.string.updates_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppCard(viewModel)
                LinuxCard(viewModel)
                AgentsCard(viewModel)
            }
        }
    }
}

@Composable
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun AppCard(viewModel: AppViewModel) {
    val context = LocalContext.current
    val updates = viewModel.appUpdates
    val latest by updates.latest.collectAsState()
    val state by updates.state.collectAsState()
    LaunchedEffect(Unit) { updates.check() }
    Card("ReAnyPhone") {
        Note(stringResource(R.string.updates_installed, BuildConfig.APP_VERSION))
        val release = latest
        when (val s = state) {
            AppUpdateState.Checking -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Note(stringResource(R.string.updates_checking))
            }
            is AppUpdateState.Downloading -> {
                Note(stringResource(R.string.updates_downloading_app, release?.version.orEmpty()))
                LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth())
            }
            AppUpdateState.Installing -> Note(stringResource(R.string.updates_confirm_install))
            is AppUpdateState.Failed -> Error(s.message)
            AppUpdateState.Idle -> Unit
        }
        if (state == AppUpdateState.Idle || state is AppUpdateState.Failed) {
            when {
                release == null -> Unit
                !updates.isNewer(release) -> Note(stringResource(R.string.updates_latest))
                !updates.canInstall -> Note(stringResource(R.string.updates_debug, release.version))
                else -> {
                    Text(stringResource(R.string.updates_available, release.version), style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = {
                        if (updates.mayInstall()) updates.install(release) else openFirst(context, listOf(updates.installPermissionIntent()))
                    }) { Text(stringResource(R.string.updates_install, context.size(release.size))) }
                    if (!updates.mayInstall()) Note(stringResource(R.string.updates_permission))
                }
            }
            TextButton(onClick = viewModel::checkForUpdates) { Text(stringResource(R.string.updates_check)) }
        }
    }
}

@Composable
private fun LinuxCard(viewModel: AppViewModel) {
    val manifest = viewModel.installer.manifest
    Card(stringResource(R.string.updates_linux, manifest.version)) {
        Note(manifest.components.entries.joinToString(" · ") { (name, version) -> "$name $version" })
        Note(stringResource(R.string.updates_linux_text))
    }
}

@Composable
private fun AgentsCard(viewModel: AppViewModel) {
    val installed by viewModel.installedAgents.collectAsState()
    val running by viewModel.agentServer.agent.collectAsState()
    val states by viewModel.agentUpdates.states.collectAsState()
    val versions = remember { mutableStateMapOf<Agent, AgentVersions>() }
    var confirm by remember { mutableStateOf<Pair<Agent, String?>?>(null) }
    LaunchedEffect(installed, states) {
        installed.forEach { agent -> versions[agent] = viewModel.agentUpdates.versions(agent, lookOnline = true) }
    }
    Card(stringResource(R.string.home_agents)) {
        if (installed.isEmpty()) Note(stringResource(R.string.home_status_not_installed))
        Agent.entries.filter { it in installed }.forEach { agent ->
            val v = versions[agent]
            val state = states[agent] ?: AgentUpdateState.Idle
            Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AgentIcon(agent, 32.dp)
                    Column(Modifier.weight(1f)) {
                        Text(agent.title, style = MaterialTheme.typography.titleSmall)
                        Note(stringResource(R.string.updates_installed, v?.installed ?: "…"))
                    }
                }
                when (state) {
                    is AgentUpdateState.Working -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            state.line.ifBlank { stringResource(R.string.updates_working) },
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    is AgentUpdateState.Failed -> Error(state.message)
                    is AgentUpdateState.Done -> {
                        Note(stringResource(R.string.updates_agent_done, state.version))
                        if (running == agent) {
                            OutlinedButton(onClick = {
                                viewModel.restartAgent()
                                viewModel.agentUpdates.forget(agent)
                            }) { Text(stringResource(R.string.updates_restart_agent)) }
                        }
                    }
                    AgentUpdateState.Idle -> Unit
                }
                if (state !is AgentUpdateState.Working) {
                    val latest = v?.latest
                    val current = v?.installed
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (latest != null && current != null && Versions.isNewer(latest, current)) {
                            Button(onClick = { confirm = agent to latest }) { Text(stringResource(R.string.updates_update_to, latest)) }
                        } else if (latest != null) {
                            Note(stringResource(R.string.updates_agent_latest))
                        }
                        v?.previous?.let { previous ->
                            OutlinedButton(onClick = { confirm = agent to null }) {
                                Text(stringResource(R.string.updates_roll_back, previous))
                            }
                        }
                    }
                }
            }
        }
    }
    confirm?.let { (agent, version) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = {
                Text(
                    if (version != null) {
                        stringResource(R.string.updates_update_title, agent.title, version)
                    } else {
                        stringResource(R.string.updates_roll_back_title, agent.title, versions[agent]?.previous.orEmpty())
                    },
                )
            },
            text = {
                Text(stringResource(if (version != null) R.string.updates_update_text else R.string.updates_roll_back_text))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    if (version != null) viewModel.agentUpdates.update(agent, version) else viewModel.agentUpdates.rollBack(agent)
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.phone_files_cancel)) } },
        )
    }
}

@Composable
private fun Error(message: String) {
    SelectionContainer {
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            maxLines = 8,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
