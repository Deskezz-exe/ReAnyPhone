package io.github.deskezz_exe.reanyphone.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.shell.AgentChat
import io.github.deskezz_exe.reanyphone.shell.AgentTool
import io.github.deskezz_exe.reanyphone.shell.ShellCommands

/**
 * The side of the shell: working folders with their chats, chats outside folders, and the agent's plugins
 * and MCP servers. A folder starts a new chat in it; a chat opens again where it was.
 */
@Composable
internal fun ShellSidebar(
    viewModel: AppViewModel,
    agent: Agent,
    folder: String,
    tab: SideTab,
    onTab: (SideTab) -> Unit,
    onCommand: (String) -> Unit,
    onNewChat: (String) -> Unit,
    onChat: (AgentChat) -> Unit,
) {
    var adding by remember { mutableStateOf(false) }
    // Counts the taps on Refresh, so that the plugins and MCP servers are read again too.
    var reads by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { viewModel.refreshChats() }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.shell_sidebar),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            BarButton(R.drawable.ic_refresh, stringResource(R.string.shell_refresh)) {
                viewModel.refreshChats()
                reads++
            }
            BarButton(R.drawable.ic_add_folder, stringResource(R.string.shell_add_folder)) { adding = true }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                SideTab.Chats -> ChatsPane(viewModel, folder, onNewChat, onChat)
                SideTab.Plugins -> ToolsPane(viewModel, agent, folder, plugins = true, reads, onCommand)
                SideTab.Mcp -> ToolsPane(viewModel, agent, folder, plugins = false, reads, onCommand)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth()) {
            SideTab.entries.forEach { entry ->
                val selected = entry == tab
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clickable { onTab(entry) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(
                            when (entry) {
                                SideTab.Chats -> R.string.shell_chats
                                SideTab.Plugins -> R.string.shell_plugins
                                SideTab.Mcp -> R.string.shell_mcp
                            },
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    if (selected) {
                        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 2.dp).background(MaterialTheme.colorScheme.primary))
                    }
                }
            }
        }
    }
    if (adding) {
        AddFolderDialog(viewModel, onDismiss = { adding = false }) { path ->
            adding = false
            onNewChat(path)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatsPane(
    viewModel: AppViewModel,
    folder: String,
    onNewChat: (String) -> Unit,
    onChat: (AgentChat) -> Unit,
) {
    val chats by viewModel.chats.collectAsState()
    val folders by viewModel.folders.collectAsState()
    val running by viewModel.agentServer.agent.collectAsState()
    val launch by viewModel.agentServer.running.collectAsState()
    var removing by remember { mutableStateOf<String?>(null) }

    fun inFolder(chat: AgentChat, path: String) = chat.cwd == path || chat.cwd.startsWith("$path/")
    val loose = chats.filter { chat -> folders.none { inFolder(chat, it) } }
    // The chat on screen: the one opened again, or the newest the agent began since it started.
    val currentId = when {
        running == null || !launch.shell -> null
        launch.resume != null -> launch.resume
        else -> chats.filter { it.agent == running && it.cwd == launch.cwd && it.updated >= launch.since - CLOCK_SLACK_MS }
            .maxByOrNull { it.updated }?.id
    }

    @Composable
    fun ChatRow(chat: AgentChat, indent: Boolean) {
        val current = running == chat.agent && chat.id == currentId
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp))
                .background(if (current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                .clickable { onChat(chat) }
                .padding(start = if (indent) 30.dp else 10.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AgentIcon(chat.agent, 18.dp, Modifier.clip(RoundedCornerShape(4.dp)))
            Text(
                chat.title,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = if (current) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (current) Box(Modifier.size(8.dp).clip(CircleShape).background(LIVE_GREEN))
        }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "new") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).clip(RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                    .clickable { onNewChat(folder) }
                    .heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.shell_new_chat), style = MaterialTheme.typography.labelLarge)
                Text(
                    " · " + folderName(folder),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (folders.isNotEmpty()) {
            item(key = "folders") { GroupTitle(R.drawable.ic_folder, stringResource(R.string.shell_folders)) }
        }
        folders.forEach { path ->
            val inside = chats.filter { inFolder(it, path) }
            item(key = "folder:$path") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (path == folder) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent)
                        .combinedClickable(onClick = { onNewChat(path) }, onLongClick = { removing = path })
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_folder), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Text(folderName(path), Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${inside.size}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                }
            }
            items(inside, key = { "${it.agent.id}:${it.id}:$path" }) { ChatRow(it, indent = true) }
        }
        item(key = "loose") { GroupTitle(R.drawable.ic_chat, stringResource(R.string.shell_loose)) }
        if (chats.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.shell_no_chats),
                    Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(loose, key = { "${it.agent.id}:${it.id}" }) { ChatRow(it, indent = false) }
        item(key = "end") { Spacer(Modifier.size(12.dp)) }
    }
    removing?.let { path ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.shell_remove_folder_title, folderName(path))) },
            text = { Text(stringResource(R.string.shell_remove_folder_text)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeFolder(path)
                    removing = null
                }) { Text(stringResource(R.string.shell_remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.shell_cancel)) } },
        )
    }
}

@Composable
private fun GroupTitle(icon: Int, title: String) {
    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The agent's plugins or MCP servers, read from its settings, and the way to manage them in the agent. */
@Composable
private fun ToolsPane(viewModel: AppViewModel, agent: Agent, folder: String, plugins: Boolean, reads: Int, onCommand: (String) -> Unit) {
    var tools by remember(agent, plugins, folder) { mutableStateOf<List<AgentTool>?>(null) }
    LaunchedEffect(agent, plugins, folder, reads) {
        tools = if (plugins) viewModel.agentPlugins(agent) else viewModel.agentMcp(agent, folder)
    }
    val commands = remember(agent) { ShellCommands.of(agent) }
    val command = if (plugins) commands.plugins else commands.mcp
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)) {
        val list = tools.orEmpty()
        if (tools != null && list.isEmpty()) {
            item {
                val note = when {
                    plugins && command == null && agent != Agent.OpenCode -> stringResource(R.string.shell_plugins_unsupported, agent.title)
                    plugins -> stringResource(R.string.shell_plugins_none, agent.title)
                    agent == Agent.OpenCode -> stringResource(R.string.shell_mcp_opencode)
                    else -> stringResource(R.string.shell_mcp_none, agent.title)
                }
                Text(note, Modifier.padding(horizontal = 18.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(list, key = { it.name }) { tool ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(tool.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (tool.detail.isNotBlank()) {
                        Text(
                            tool.detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                tool.enabled?.let { on ->
                    Text(
                        stringResource(if (on) R.string.shell_on else R.string.shell_off),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (on) LIVE_GREEN else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (!plugins && agent == Agent.ClaudeCode && tools != null) {
            item {
                Text(
                    stringResource(R.string.shell_mcp_claude_account),
                    Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (command != null) {
            item {
                OutlinedButton(
                    onClick = { onCommand(command) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                ) { Text(stringResource(R.string.shell_manage, agent.title)) }
            }
        }
    }
}

/** Adds a working folder: a new one by name, or one the workspace already has. */
@Composable
private fun AddFolderDialog(viewModel: AppViewModel, onDismiss: () -> Unit, onAdded: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var existing by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { existing = viewModel.workspaceFolders() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shell_add_folder)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.shell_folder_name)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = { viewModel.createFolder(name)?.let(onAdded) }, enabled = name.isNotBlank()) {
                        Text(stringResource(R.string.shell_create))
                    }
                }
                if (existing.isNotEmpty()) {
                    Text(stringResource(R.string.shell_existing_folders), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyColumn(Modifier.heightIn(max = 240.dp)) {
                        items(existing) { path ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                                    viewModel.addFolder(path)
                                    onAdded(path)
                                }.padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(painterResource(R.drawable.ic_folder), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                Text(path.removePrefix("${LinuxPaths.GUEST_WORKSPACE}/"))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.shell_cancel)) } },
    )
}

private val LIVE_GREEN = Color(0xFF7BC67E)
private const val CLOCK_SLACK_MS = 5_000L
