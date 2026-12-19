package io.github.deskezz_exe.reanyphone.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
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
 * The side of the shell: working folders with their chats inside, chats outside folders beside them, and the
 * agent's plugins and MCP servers. A folder opens and closes, its + starts a new chat in it; a chat opens again
 * where it was.
 */
@Composable
internal fun ShellSidebar(
    viewModel: AppViewModel,
    agent: Agent,
    folder: String,
    tab: SideTab,
    onTab: (SideTab) -> Unit,
    onCommand: (String) -> Unit,
    onApply: () -> Unit,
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
                SideTab.Chats -> ChatsPane(viewModel, agent, folder, onNewChat, onChat)
                SideTab.Plugins -> ToolsPane(viewModel, agent, folder, plugins = true, reads, onCommand, onApply)
                SideTab.Mcp -> ToolsPane(viewModel, agent, folder, plugins = false, reads, onCommand, onApply)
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
    agent: Agent,
    folder: String,
    onNewChat: (String) -> Unit,
    onChat: (AgentChat) -> Unit,
) {
    val allChats by viewModel.chats.collectAsState()
    val folders by viewModel.folders.collectAsState()
    val running by viewModel.agentServer.agent.collectAsState()
    val launch by viewModel.agentServer.running.collectAsState()
    var removing by remember { mutableStateOf<String?>(null) }
    // Folders the user closed, and folders that show all their chats.
    val closed = remember { mutableStateMapOf<String, Boolean>() }
    val showAll = remember { mutableStateMapOf<String, Boolean>() }

    // Each agent has its own chats: the sidebar shows the ones of the agent on screen.
    val chats = allChats.filter { it.agent == agent }
    fun inFolder(chat: AgentChat, path: String) = chat.cwd == path || chat.cwd.startsWith("$path/")
    // A chat belongs to the deepest folder it is in, so that it shows once.
    fun home(chat: AgentChat) = folders.filter { inFolder(chat, it) }.maxByOrNull { it.length }
    val loose = chats.filter { home(it) == null }
    val currentId = remember(allChats, running, launch) { viewModel.currentChat(allChats)?.id }
    // A chat just begun has no file yet: it shows as "New chat" in its folder until its first message names it.
    // One left without a message leaves nothing behind.
    val fresh = running == agent && launch.shell && currentId == null
    val freshHome = if (fresh) folders.filter { launch.cwd == it || launch.cwd.startsWith("$it/") }.maxByOrNull { it.length } else null
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    @Composable
    fun ChatRow(chat: AgentChat, nested: Boolean) {
        val current = running == chat.agent && chat.id == currentId
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (nested) {
                // The line under the folder: what hangs on it is inside the folder.
                Spacer(Modifier.width(FOLDER_ICON_CENTER))
                Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
            }
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(if (current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .clickable { onChat(chat) }
                    .padding(start = if (nested) 18.dp else ROW_START, end = 10.dp, top = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!nested) {
                    Icon(painterResource(R.drawable.ic_chat), contentDescription = null, tint = muted, modifier = Modifier.size(ICON_SIZE))
                }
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
    }

    @Composable
    fun NewChatRow(nested: Boolean) {
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (nested) {
                Spacer(Modifier.width(FOLDER_ICON_CENTER))
                Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
            }
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(start = if (nested) 18.dp else ROW_START, end = 10.dp, top = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!nested) {
                    Icon(painterResource(R.drawable.ic_chat), contentDescription = null, tint = muted, modifier = Modifier.size(ICON_SIZE))
                }
                Text(
                    stringResource(R.string.shell_new_chat),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                )
                Box(Modifier.size(8.dp).clip(CircleShape).background(LIVE_GREEN))
            }
        }
    }

    @Composable
    fun NestedNote(text: String, onClick: (() -> Unit)? = null) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 8.dp)) {
            Spacer(Modifier.width(FOLDER_ICON_CENTER))
            Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
            Text(
                text,
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                    .padding(start = 18.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
            )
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
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        folders.forEach { path ->
            val inside = chats.filter { home(it) == path }
            val open = closed[path] != true
            item(key = "folder:$path") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (path == folder) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent)
                        .combinedClickable(onClick = { closed[path] = open }, onLongClick = { removing = path })
                        .padding(start = 4.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_expand),
                        contentDescription = null,
                        tint = muted,
                        modifier = Modifier.size(CHEVRON_SIZE).rotate(if (open) 0f else -90f),
                    )
                    Spacer(Modifier.width(CHEVRON_GAP))
                    Icon(painterResource(R.drawable.ic_folder), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(ICON_SIZE))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        folderName(path),
                        Modifier.weight(1f).padding(vertical = 9.dp),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!open && inside.isNotEmpty()) {
                        Text("${inside.size}", color = muted, style = MaterialTheme.typography.labelMedium)
                    }
                    // A new chat in this folder.
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).clickable { onNewChat(path) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_add),
                            contentDescription = stringResource(R.string.shell_new_chat_in, folderName(path)),
                            tint = muted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            if (open && freshHome == path) item(key = "fresh:$path") { NewChatRow(nested = true) }
            if (open) {
                val all = showAll[path] == true
                val shown = if (all) inside else inside.take(FOLDER_CHATS)
                items(shown, key = { "${it.agent.id}:${it.id}:$path" }) { ChatRow(it, nested = true) }
                when {
                    inside.isEmpty() && freshHome != path -> item(key = "empty:$path") { NestedNote(stringResource(R.string.shell_folder_empty)) }
                    inside.size > FOLDER_CHATS -> item(key = "more:$path") {
                        NestedNote(stringResource(if (all) R.string.shell_show_less else R.string.shell_show_more)) { showAll[path] = !all }
                    }
                }
            }
        }
        val freshLoose = fresh && freshHome == null
        if (folders.isNotEmpty() && (loose.isNotEmpty() || freshLoose)) item(key = "gap") { Spacer(Modifier.size(8.dp)) }
        if (freshLoose) item(key = "fresh") { NewChatRow(nested = false) }
        if (folders.isEmpty() && chats.isEmpty() && !fresh) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.shell_no_chats),
                    Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    color = muted,
                )
            }
        }
        items(loose, key = { "${it.agent.id}:${it.id}" }) { ChatRow(it, nested = false) }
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
private const val FOLDER_CHATS = 5
private val CHEVRON_SIZE = 18.dp
private val CHEVRON_GAP = 4.dp
private val ICON_SIZE = 20.dp

// A loose chat's icon stands where a folder's icon does: both are at the top level.
private val ROW_START = 4.dp + CHEVRON_SIZE + CHEVRON_GAP

// The line of a folder's chats runs under the middle of the folder's icon.
private val FOLDER_ICON_CENTER = ROW_START + ICON_SIZE / 2
