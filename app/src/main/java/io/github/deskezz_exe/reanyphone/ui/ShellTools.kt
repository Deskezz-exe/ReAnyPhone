package io.github.deskezz_exe.reanyphone.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.shell.AgentTool
import io.github.deskezz_exe.reanyphone.shell.ShellCommands
import io.github.deskezz_exe.reanyphone.shell.ToolChange
import io.github.deskezz_exe.reanyphone.shell.ToolOffer
import kotlinx.coroutines.launch

/**
 * The MCP servers or the plugins of the agent on screen, as the agent lists them: a switch to turn one on
 * or off where the agent allows it, a button to remove it, and a way to add one. The agent takes a change
 * when it starts again, which the pane offers once something has changed.
 */
@Composable
internal fun ToolsPane(
    viewModel: AppViewModel,
    agent: Agent,
    folder: String,
    plugins: Boolean,
    reads: Int,
    onCommand: (String) -> Unit,
    onApply: () -> Unit,
) {
    val context = LocalContext.current
    val failed = stringResource(R.string.shell_tool_failed)
    val scope = rememberCoroutineScope()
    var tools by remember(agent, plugins, folder) { mutableStateOf<List<AgentTool>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(setOf<String>()) }
    var changed by remember(agent, plugins) { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<AgentTool?>(null) }
    LaunchedEffect(agent, plugins, folder, reads, reload) {
        tools = null
        tools = if (plugins) viewModel.agentPlugins(agent) else viewModel.agentMcp(agent, folder)
    }
    val commands = remember(agent) { ShellCommands.of(agent) }
    val command = if (plugins) commands.plugins else commands.mcp

    /** Runs a change; a failed one shows the agent's own words. */
    fun apply(id: String, change: suspend () -> ToolChange, after: (Boolean) -> Unit) {
        scope.launch {
            busy = busy + id
            val result = change()
            busy = busy - id
            if (result.ok) changed = true
            else Toast.makeText(context, result.message.ifBlank { failed }, Toast.LENGTH_LONG).show()
            after(result.ok)
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp)) {
        item(key = "head") {
            Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(if (plugins) R.string.shell_plugins_of else R.string.shell_mcp_of, agent.title),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { adding = true }) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.shell_add))
                }
            }
        }
        if (changed) {
            item(key = "apply") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.shell_tools_apply_note, agent.title), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = {
                        changed = false
                        onApply()
                    }) { Text(stringResource(R.string.shell_tools_apply)) }
                }
            }
        }
        val list = tools
        if (list == null) {
            item(key = "loading") {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(10.dp))
                    Text(stringResource(R.string.shell_tools_loading, agent.title), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        } else if (list.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(if (plugins) R.string.shell_plugins_none else R.string.shell_mcp_none, agent.title),
                    Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(list.orEmpty(), key = { it.id }) { tool ->
            ToolRow(
                tool = tool,
                busy = tool.id in busy,
                onToggle = { on ->
                    apply(tool.id, {
                        if (plugins) viewModel.setPluginEnabled(agent, tool.id, on) else viewModel.setMcpEnabled(agent, folder, tool.id, on)
                    }) { ok -> if (ok) tools = tools?.map { if (it.id == tool.id) it.copy(enabled = on) else it } }
                },
                onRemove = { removing = tool },
            )
        }
        if (command != null) {
            item(key = "agent") {
                OutlinedButton(
                    onClick = { onCommand(command) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                ) { Text(stringResource(R.string.shell_manage, agent.title)) }
            }
        }
    }

    removing?.let { tool ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.shell_remove_tool_title, tool.name)) },
            text = { Text(stringResource(if (plugins) R.string.shell_remove_plugin_text else R.string.shell_remove_mcp_text, agent.title)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    apply(tool.id, {
                        if (plugins) viewModel.removePlugin(agent, tool.id) else viewModel.removeMcp(agent, folder, tool.id)
                    }) { ok -> if (ok) reload++ }
                }) { Text(stringResource(R.string.shell_tool_remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.shell_cancel)) } },
        )
    }
    if (adding) {
        val onDone: (ToolChange) -> Unit = { result ->
            if (result.ok) {
                changed = true
                reload++
            } else {
                Toast.makeText(context, result.message.ifBlank { failed }, Toast.LENGTH_LONG).show()
            }
        }
        if (plugins) {
            AddPluginDialog(viewModel, agent, onDismiss = { adding = false }, onDone = onDone)
        } else {
            AddMcpDialog(viewModel, agent, onDismiss = { adding = false }, onDone = onDone)
        }
    }
}

@Composable
private fun ToolRow(tool: AgentTool, busy: Boolean, onToggle: (Boolean) -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(tool.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (tool.detail.isNotBlank()) {
                Text(
                    tool.detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (busy) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        } else {
            if (tool.canToggle && tool.enabled != null) Switch(checked = tool.enabled, onCheckedChange = onToggle)
            if (tool.canRemove) {
                val label = stringResource(R.string.shell_remove_named, tool.name)
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = label, onClick = onRemove),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_delete), contentDescription = label, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Adds an MCP server by its name and its address or command, with the agent's own command. */
@Composable
private fun AddMcpDialog(viewModel: AppViewModel, agent: Agent, onDismiss: () -> Unit, onDone: (ToolChange) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text(stringResource(R.string.shell_add_mcp, agent.title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.replace(" ", "-") },
                    label = { Text(stringResource(R.string.shell_mcp_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text(stringResource(R.string.shell_mcp_target)) },
                    placeholder = { Text("https://… / npx -y …") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.shell_mcp_target_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(
                enabled = !working && name.isNotBlank() && target.isNotBlank(),
                onClick = {
                    working = true
                    scope.launch {
                        val result = viewModel.addMcp(agent, name.trim(), target.trim())
                        working = false
                        onDone(result)
                        if (result.ok) onDismiss()
                    }
                },
            ) {
                if (working) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.shell_add))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !working) { Text(stringResource(R.string.shell_cancel)) } },
    )
}

/**
 * Installs a plugin: one the agent's marketplaces offer, found by a search, or, for OpenCode, a package
 * by its name.
 */
@Composable
private fun AddPluginDialog(viewModel: AppViewModel, agent: Agent, onDismiss: () -> Unit, onDone: (ToolChange) -> Unit) {
    val scope = rememberCoroutineScope()
    val byName = agent == Agent.OpenCode
    var offers by remember { mutableStateOf<List<ToolOffer>?>(null) }
    var query by remember { mutableStateOf("") }
    var installing by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(agent) { if (!byName) offers = viewModel.pluginOffers(agent) }

    fun install(id: String) {
        installing = id
        scope.launch {
            val result = viewModel.installPlugin(agent, id)
            installing = null
            onDone(result)
            if (result.ok) onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = { if (installing == null) onDismiss() },
        title = { Text(stringResource(R.string.shell_add_plugin, agent.title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(if (byName) R.string.shell_plugin_package else R.string.shell_plugin_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!byName) {
                    val shown = offers
                    when {
                        shown == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.size(10.dp))
                            Text(stringResource(R.string.shell_tools_loading, agent.title), style = MaterialTheme.typography.bodySmall)
                        }
                        shown.isEmpty() -> Text(stringResource(R.string.shell_offers_none), style = MaterialTheme.typography.bodySmall)
                        else -> LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            // The marketplaces hold thousands: the most installed show first, a search finds the rest.
                            val found = shown.asSequence().filter {
                                query.isBlank() || it.name.contains(query, ignoreCase = true) || it.id.contains(query, ignoreCase = true) ||
                                    it.detail.contains(query, ignoreCase = true)
                            }.take(OFFERS_SHOWN).toList()
                            items(found, key = { it.id }) { offer ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(offer.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (offer.detail.isNotBlank()) {
                                            Text(offer.detail, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    if (installing == offer.id) {
                                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    } else {
                                        TextButton(onClick = { install(offer.id) }, enabled = installing == null) { Text(stringResource(R.string.shell_plugin_install)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (byName) {
                Button(onClick = { install(query.trim()) }, enabled = installing == null && query.isNotBlank()) {
                    if (installing != null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.shell_plugin_install))
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = installing == null) { Text(stringResource(R.string.shell_cancel)) } },
    )
}

private const val OFFERS_SHOWN = 150
