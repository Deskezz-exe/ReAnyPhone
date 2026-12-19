package io.github.deskezz_exe.reanyphone.ui

import android.content.ClipboardManager
import android.net.Uri
import android.os.SystemClock
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.agent.AgentState
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.shell.ShellCommands
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** A file the user added to the next message: its name and where the agent finds it. */
private data class Attachment(val name: String, val path: String)

/** Which page of the sidebar is open. */
internal enum class SideTab { Chats, Plugins, Mcp }

/**
 * The agent's terminal with simple controls around it: a bar with the agent, the folder and everyday
 * commands, chats and folders at the side, and under the terminal the few keys its menus need, the files
 * for the next message and a text box with the microphone. Every control types into the agent's own
 * terminal, as the user would.
 */
@Composable
fun ShellScreen(viewModel: AppViewModel, agent: Agent) {
    val running by viewModel.agentServer.agent.collectAsState()
    val serverState by viewModel.agentServer.state.collectAsState()
    val launch by viewModel.agentServer.running.collectAsState()
    val state = if (running == agent) serverState else AgentState.Starting
    val folder = if (running == agent && launch.shell) launch.cwd else viewModel.shellFolder()
    LaunchedEffect(agent) { viewModel.ensureShell(agent) }
    LifecycleResumeEffect(Unit) {
        viewModel.applyPhoneFiles()
        onPauseOrDispose {}
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val commands = remember(agent) { ShellCommands.of(agent) }
    var page by remember { mutableStateOf<WebView?>(null) }
    val bridge = remember { PageBridge() }
    var text by rememberSaveable(agent) { mutableStateOf("") }
    val attachments = remember { mutableStateListOf<Attachment>() }
    var sideTab by remember { mutableStateOf(SideTab.Chats) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    // While the text starts with "/", it is typed into the agent's own line too, where its command list opens.
    var slash by remember(agent) { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    val focus = remember { FocusRequester() }

    // The agent counts as at work from a message until its terminal has been quiet for a moment.
    var working by remember { mutableStateOf(false) }
    var lastOutput by remember { mutableLongStateOf(0L) }
    var sentAt by remember { mutableLongStateOf(0L) }
    bridge.onOutput = { lastOutput = SystemClock.elapsedRealtime() }
    LaunchedEffect(working) {
        while (working) {
            delay(WORK_TICK_MS)
            val now = SystemClock.elapsedRealtime()
            if (now - maxOf(lastOutput, sentAt) > QUIET_MS) working = false
        }
        // The agent has written its chat down by now: the sidebar shows it.
        viewModel.refreshChats()
    }
    // A new chat gets its name in the sidebar soon after its first message, while the agent is still at work.
    LaunchedEffect(sentAt) {
        if (sentAt == 0L) return@LaunchedEffect
        for (wait in NAME_CHECKS_MS) {
            delay(wait)
            viewModel.refreshChats()
        }
    }
    // A chat started or opened again shows in the sidebar as soon as its agent is up.
    LaunchedEffect(launch, state is AgentState.Ready) {
        if (state is AgentState.Ready) {
            delay(CHAT_WRITE_MS)
            viewModel.refreshChats()
        }
    }

    fun js(script: String) = page?.evaluateJavascript(script, null)
    fun key(name: String) = js("window.__terminal && window.__terminal.key('$name')")
    fun submit(message: String) = js("window.__terminal && window.__terminal.submit(${JSONObject.quote(message)})")
    fun type(keys: String) = js("window.__terminal && window.__terminal.type(${JSONObject.quote(keys)})")

    /** Puts [new] in the text box; in a command, the agent's line follows each change. */
    fun edit(new: String) {
        val old = text
        if (!slash && old.isEmpty() && new.startsWith("/") && page != null) slash = true
        if (slash) {
            val kept = if (new.startsWith("/")) old.commonPrefixWith(new).length else 0
            type(BACKSPACE.repeat(old.length - kept) + if (new.startsWith("/")) new.substring(kept) else "")
            if (!new.startsWith("/")) slash = false
        }
        text = new
    }

    /** Runs [action], first asking when it stops another agent, or interrupts this one at work. */
    fun guarded(target: Agent, restarts: Boolean, action: () -> Unit) {
        val now = viewModel.agentServer.agent.value
        confirm = when {
            now != null && now != target -> Confirm(R.string.home_switch_title, R.string.home_switch_text, R.string.home_switch, target.title, now.title, action)
            restarts && working -> Confirm(R.string.shell_interrupt_title, R.string.shell_interrupt_text, R.string.shell_interrupt, target.title, target.title, action)
            else -> {
                action()
                null
            }
        }
    }

    /** Types one of the agent's commands, which opens its own menu. */
    fun command(name: String?) {
        if (name == null) return
        submit(name)
    }

    fun send() {
        // Until the agent's terminal is open, the text stays in the box.
        if (page == null) return
        if (slash) {
            // The command is in the agent's line already: Enter runs it.
            key("enter")
            slash = false
            text = ""
            return
        }
        val message = listOf(text.trim(), attachments.joinToString("\n") { it.path }).filter { it.isNotEmpty() }.joinToString("\n\n")
        if (message.isEmpty()) {
            // An empty message is the Enter key: it confirms what is picked in the agent's menu.
            key("enter")
            return
        }
        js("window.__terminal && window.__terminal.scrollToBottom()")
        submit(message)
        text = ""
        attachments.clear()
        sentAt = SystemClock.elapsedRealtime()
        working = true
    }

    // A command half typed stays in the agent's line when the screen goes: it is cleared on the way out.
    val typed by rememberUpdatedState(if (slash) text.length else 0)
    val terminal by rememberUpdatedState(page)
    DisposableEffect(agent) {
        onDispose {
            if (typed > 0) terminal?.evaluateJavascript("window.__terminal && window.__terminal.type(${JSONObject.quote(BACKSPACE.repeat(typed))})", null)
        }
    }

    fun escape() {
        if (slash) {
            // Clearing the agent's line closes its command list.
            type(BACKSPACE.repeat(text.length))
            slash = false
            text = ""
            return
        }
        key("esc")
    }

    fun stop() {
        key("esc")
        // OpenCode asks for a second Esc before it stops.
        if (agent == Agent.OpenCode) page?.postDelayed({ key("esc") }, SECOND_ESC_MS)
        working = false
    }

    fun addFiles(uris: List<Uri>) {
        scope.launch {
            for (uri in uris) {
                val path = viewModel.attach(uri, folder)
                if (path == null) {
                    Toast.makeText(context, R.string.shell_attach_failed, Toast.LENGTH_SHORT).show()
                } else {
                    attachments += Attachment(path.substringAfterLast('/'), path)
                }
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { addFiles(it) }

    fun paste() {
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
        val item = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
        val uri = item?.uri
        val pasted = item?.coerceToText(context)?.toString().orEmpty()
        when {
            uri != null -> addFiles(listOf(uri))
            pasted.isNotEmpty() -> text = if (text.isBlank()) pasted else text.trimEnd() + " " + pasted
            else -> Toast.makeText(context, R.string.shell_paste_empty, Toast.LENGTH_SHORT).show()
        }
    }

    val dictation = rememberDictation(viewModel, onStart = {}) { spoken ->
        text = if (text.isBlank()) spoken else text.trimEnd() + " " + spoken
    }

    fun openSide(tab: SideTab) {
        sideTab = tab
        viewModel.refreshChats()
        scope.launch { drawer.open() }
    }

    // The sidebar keeps the width the user dragged its edge to.
    var sideWidth by remember { mutableFloatStateOf(viewModel.settings.sidebarWidth.takeIf { it > 0f } ?: SIDEBAR_WIDTH.value) }
    val density = LocalDensity.current

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= SIDEBAR_WIDTH_FROM
        val width = maxWidth
        val widest = (maxWidth * SIDEBAR_SHARE).coerceAtLeast(SIDEBAR_MIN)
        val side = sideWidth.dp.coerceIn(SIDEBAR_MIN, widest)
        val sidebar: @Composable () -> Unit = {
            ShellSidebar(
                viewModel = viewModel,
                agent = agent,
                folder = folder,
                tab = sideTab,
                onTab = { sideTab = it },
                onCommand = { name ->
                    command(name)
                    scope.launch { drawer.close() }
                },
                onApply = { guarded(agent, restarts = true) { viewModel.restartShell() } },
                onNewChat = { cwd ->
                    guarded(agent, restarts = true) { if (!viewModel.newChat(agent, cwd)) command(commands.newChat) }
                    scope.launch { drawer.close() }
                },
                onChat = { chat ->
                    guarded(chat.agent, viewModel.restartsFor(chat.agent, chat = chat)) { viewModel.openChat(chat) }
                    scope.launch { drawer.close() }
                },
            )
        }
        val main: @Composable () -> Unit = {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                ShellBar(
                    viewModel = viewModel,
                    agent = agent,
                    folder = folder,
                    width = if (wide) width - side - SIDEBAR_HANDLE else width,
                    showMenu = !wide,
                    commands = commands,
                    onMenu = { openSide(SideTab.Chats) },
                    onModel = { command(commands.model) },
                    onFiles = { picker.launch(arrayOf("*/*")) },
                    onConnectors = {
                        if (wide) sideTab = SideTab.Mcp else openSide(SideTab.Mcp)
                    },
                    onPlugins = {
                        if (wide) sideTab = SideTab.Plugins else openSide(SideTab.Plugins)
                    },
                    onCommand = ::command,
                    onNewChat = { guarded(agent, restarts = true) { if (!viewModel.newChat(agent, folder)) command(commands.newChat) } },
                    onSwitch = { other -> guarded(other, restarts = true) { viewModel.newChat(other, folder) } },
                    onEffort = { level ->
                        when (agent) {
                            Agent.ClaudeCode -> command("/effort $level")
                            Agent.Codex -> guarded(agent, restarts = true) { viewModel.setCodexEffort(level) }
                            else -> key("ctrl-t")
                        }
                    },
                )
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    AgentContent(viewModel, agent, state, bridge) { page = it }
                }
                if (attachments.isNotEmpty()) {
                    AttachmentRow(attachments.toList()) { attachments.remove(it) }
                }
                KeysRow(
                    onEsc = ::escape,
                    onSlash = {
                        edit(text + "/")
                        focus.requestFocus()
                    },
                    onUp = { key("up") },
                    onDown = { key("down") },
                    onPaste = ::paste,
                )
                Composer(
                    text = text,
                    onText = ::edit,
                    focus = focus,
                    dictation = dictation,
                    canStop = working && !slash && text.isBlank() && attachments.isEmpty(),
                    onSend = ::send,
                    onStop = ::stop,
                )
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(side).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainer).systemBarsPadding()) {
                    sidebar()
                }
                // The edge of the sidebar: a finger drags it to make the sidebar narrower or wider.
                Box(
                    Modifier.width(SIDEBAR_HANDLE).fillMaxHeight()
                        .draggable(
                            rememberDraggableState { delta ->
                                val now = sideWidth.dp.coerceIn(SIDEBAR_MIN, widest)
                                sideWidth = (now + with(density) { delta.toDp() }).coerceIn(SIDEBAR_MIN, widest).value
                            },
                            Orientation.Horizontal,
                            onDragStopped = { viewModel.settings.sidebarWidth = sideWidth },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Box(Modifier.size(width = 4.dp, height = 36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outline))
                }
                Box(Modifier.weight(1f)) { main() }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawer,
                drawerContent = {
                    ModalDrawerSheet(
                        Modifier.widthIn(max = SIDEBAR_WIDTH),
                        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Box(Modifier.systemBarsPadding()) { sidebar() }
                    }
                },
            ) { main() }
        }
    }
    confirm?.let { asked ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(asked.title, asked.name)) },
            text = { Text(stringResource(asked.text, asked.other)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    asked.action()
                }) { Text(stringResource(asked.button)) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.shell_cancel)) } },
        )
    }
}

/** A question before an action that stops or interrupts an agent. */
private class Confirm(
    @StringRes val title: Int,
    @StringRes val text: Int,
    @StringRes val button: Int,
    val name: String,
    val other: String,
    val action: () -> Unit,
)

/** The bar at the top: the way to the sidebar, the agent and its folder, and its everyday commands. */
@Composable
private fun ShellBar(
    viewModel: AppViewModel,
    agent: Agent,
    folder: String,
    width: Dp,
    showMenu: Boolean,
    commands: ShellCommands,
    onMenu: () -> Unit,
    onModel: () -> Unit,
    onFiles: () -> Unit,
    onConnectors: () -> Unit,
    onPlugins: () -> Unit,
    onCommand: (String?) -> Unit,
    onNewChat: () -> Unit,
    onSwitch: (Agent) -> Unit,
    onEffort: (String) -> Unit,
) {
    val installed by viewModel.installedAgents.collectAsState()
    val running by viewModel.agentServer.agent.collectAsState()
    var picking by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val roomy = width >= COMPACT_WIDTH
    val wide = width >= WIDE_WIDTH
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
            .heightIn(min = 56.dp).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showMenu) BarButton(R.drawable.ic_menu, stringResource(R.string.shell_sidebar), onClick = onMenu)
        Box {
            // The agent's icon with an arrow: a tap shows the other agents.
            Row(
                Modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(onClickLabel = stringResource(R.string.shell_agent_pick)) { picking = true }
                    .padding(start = 6.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AgentIcon(agent, 26.dp, Modifier.clip(RoundedCornerShape(7.dp)))
                if (wide) {
                    Column(Modifier.widthIn(max = 220.dp)) {
                        Text(agent.title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        Text(
                            folderName(folder),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(painterResource(R.drawable.ic_expand), contentDescription = null, Modifier.size(20.dp))
            }
            DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                Agent.shown.filter { it.hasTerminal && it in installed }.forEach { other ->
                    DropdownMenuItem(
                        leadingIcon = { AgentIcon(other, 26.dp, Modifier.clip(RoundedCornerShape(7.dp))) },
                        text = {
                            Column {
                                Text(other.title, fontWeight = if (other == agent) FontWeight.SemiBold else FontWeight.Normal)
                                Text(
                                    stringResource(if (running == other) R.string.shell_running else R.string.shell_stopped),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        onClick = {
                            picking = false
                            if (other != agent) onSwitch(other)
                        },
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (commands.model != null) {
            BarChip(R.drawable.ic_model, stringResource(R.string.shell_model), showLabel = roomy, onClick = onModel)
        }
        if (agent != Agent.DeepSeek) EffortChip(viewModel, agent, showLabel = roomy, onEffort = onEffort)
        BarChip(R.drawable.ic_attach, stringResource(R.string.shell_files), showLabel = wide, onClick = onFiles)
        BarChip(R.drawable.ic_plug, stringResource(R.string.shell_connectors), showLabel = wide, onClick = onConnectors)
        Box {
            BarChip(R.drawable.ic_more, stringResource(R.string.shell_more), showLabel = false) { more = true }
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                @Composable
                fun item(label: Int, action: () -> Unit) {
                    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
                        more = false
                        action()
                    })
                }
                if (commands.newChat != null) item(R.string.shell_new_chat, onNewChat)
                if (commands.pastChats != null) item(R.string.shell_past_chats) { onCommand(commands.pastChats) }
                if (commands.compact != null) item(R.string.shell_compact) { onCommand(commands.compact) }
                if (commands.login != null) item(R.string.shell_login) { onCommand(commands.login) }
                item(R.string.shell_plugins, onPlugins)
                HorizontalDivider()
                item(R.string.shell_without) { viewModel.openAgentPage(agent) }
                item(R.string.back) { viewModel.showHome() }
            }
        }
    }
}

/**
 * The agent's effort: its levels in a list, the one in use marked. Claude Code takes a level at once, Codex
 * when it starts again on the same chat, and OpenCode steps through the variants of its model.
 */
@Composable
private fun EffortChip(viewModel: AppViewModel, agent: Agent, showLabel: Boolean, onEffort: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var effort by remember(agent) { mutableStateOf<Pair<String?, List<String>>>(null to emptyList()) }
    LaunchedEffect(agent, open) { effort = viewModel.effort(agent) }
    val (current, levels) = effort
    val name = stringResource(R.string.shell_effort)
    Box {
        BarChip(R.drawable.ic_effort, current?.let { stringResource(R.string.shell_effort_level, it) } ?: name, showLabel = showLabel) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            levels.forEach { level ->
                DropdownMenuItem(
                    text = { Text(level, fontWeight = if (level == current) FontWeight.SemiBold else FontWeight.Normal) },
                    trailingIcon = if (level == current) {
                        { Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(18.dp)) }
                    } else null,
                    onClick = {
                        open = false
                        if (agent == Agent.ClaudeCode) effort = level to levels
                        onEffort(level)
                    },
                )
            }
            if (agent == Agent.OpenCode) {
                DropdownMenuItem(text = { Text(stringResource(R.string.shell_effort_next)) }, onClick = {
                    open = false
                    onEffort("")
                })
            }
            val note = when (agent) {
                Agent.Codex -> R.string.shell_effort_restart
                Agent.OpenCode -> R.string.shell_effort_opencode
                else -> null
            }
            if (note != null) {
                Text(
                    stringResource(note),
                    Modifier.widthIn(max = 260.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A round button of the bar, with its name beside the icon where there is room. */
@Composable
private fun BarChip(@DrawableRes icon: Int, label: String, showLabel: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
            .clickable(onClickLabel = label, onClick = onClick)
            .padding(horizontal = if (showLabel) 12.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(painterResource(icon), contentDescription = if (showLabel) null else label, Modifier.size(20.dp))
        if (showLabel) Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** The files for the next message, each with a large button to take it off again. */
@Composable
private fun AttachmentRow(files: List<Attachment>, onRemove: (Attachment) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
            .horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        files.forEach { file ->
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_file), contentDescription = null, Modifier.size(18.dp))
                Text(
                    file.name,
                    Modifier.padding(start = 6.dp).widthIn(max = 200.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val label = stringResource(R.string.shell_remove_file, file.name)
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = label) { onRemove(file) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = label, Modifier.size(20.dp))
                }
            }
        }
    }
}

/** The keys the agents' menus need: Esc to step back or interrupt, up and down to pick, and paste. */
@Composable
private fun KeysRow(onEsc: () -> Unit, onSlash: () -> Unit, onUp: () -> Unit, onDown: () -> Unit, onPaste: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KeyChip(label = "Esc", accent = true, onClick = onEsc)
        KeyChip(icon = R.drawable.ic_slash, label = stringResource(R.string.shell_slash), onClick = onSlash)
        KeyChip(icon = R.drawable.ic_arrow_up, label = stringResource(R.string.shell_key_up), onClick = onUp)
        KeyChip(icon = R.drawable.ic_arrow_down, label = stringResource(R.string.shell_key_down), onClick = onDown)
        Spacer(Modifier.weight(1f))
        KeyChip(icon = R.drawable.ic_paste, label = stringResource(R.string.shell_paste), showLabel = true, onClick = onPaste)
    }
}

@Composable
private fun KeyChip(
    label: String,
    @DrawableRes icon: Int? = null,
    accent: Boolean = false,
    showLabel: Boolean = icon == null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.heightIn(min = 40.dp).widthIn(min = 52.dp).clip(RoundedCornerShape(10.dp))
            .background(if (accent) colors.primaryContainer else colors.surfaceContainerHigh)
            .clickable(onClickLabel = label, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = if (showLabel) null else label, Modifier.size(20.dp))
        if (showLabel) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (accent) colors.onPrimaryContainer else colors.onSurface,
            )
        }
    }
}

/** The text box, with the microphone beside the button that sends, or stops the agent while it works. */
@Composable
private fun Composer(
    text: String,
    onText: (String) -> Unit,
    focus: FocusRequester,
    dictation: Dictation,
    canStop: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(colors.surfaceContainer).padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
                .background(colors.surfaceContainerHigh)
                .border(1.dp, colors.outlineVariant, RoundedCornerShape(24.dp))
                .padding(horizontal = 18.dp, vertical = 13.dp),
        ) {
            if (text.isEmpty()) {
                Text(stringResource(R.string.shell_input_hint), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            }
            // Text set from outside, like a paste or the "/" key, puts the cursor at its end.
            var field by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
            val shown = if (field.text == text) field else TextFieldValue(text, TextRange(text.length))
            BasicTextField(
                value = shown,
                onValueChange = {
                    field = it
                    if (it.text != text) onText(it.text)
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                maxLines = 6,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        ShellMicButton(dictation)
        val stopping = canStop
        val label = stringResource(
            when {
                stopping -> R.string.shell_stop
                text.isBlank() -> R.string.shell_enter
                else -> R.string.shell_send
            },
        )
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .background(if (stopping) RECORDING else colors.primary)
                .clickable(onClickLabel = label) { if (stopping) onStop() else onSend() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(if (stopping) R.drawable.ic_stop else R.drawable.ic_send),
                contentDescription = label,
                tint = if (stopping) Color.White else colors.onPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** The microphone: a tap starts, a second tap stops and puts the words in the text box. */
@Composable
private fun ShellMicButton(dictation: Dictation) {
    val state = dictation.state
    val recording = state is DictationState.Recording
    val label = stringResource(if (recording) R.string.mic_stop else R.string.mic_start)
    Row(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (recording) RECORDING else MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClickLabel = label) { dictation.tap() }
            .padding(horizontal = if (recording) 14.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        when (state) {
            DictationState.Working -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
            is DictationState.Recording -> {
                Box(Modifier.size((8 + 8 * state.level).dp).clip(CircleShape).background(Color.White))
                Text("%d:%02d".format(state.seconds / 60, state.seconds % 60), color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            DictationState.Idle -> Icon(painterResource(R.drawable.ic_mic), contentDescription = label, Modifier.size(22.dp))
        }
    }
}

/** A folder's name for the bar; the workspace itself by its own name. */
@Composable
internal fun folderName(path: String): String =
    if (path.trimEnd('/') == LinuxPaths.GUEST_WORKSPACE) stringResource(R.string.shell_workspace) else path.trimEnd('/').substringAfterLast('/')

private val RECORDING = Color(0xFFD64545)

/** From this width the sidebar stays open beside the terminal. */
private val SIDEBAR_WIDTH_FROM = 840.dp
internal val SIDEBAR_WIDTH = 300.dp
private val SIDEBAR_MIN = 200.dp

/** How long after a message the sidebar looks for the chat's name again: the agents write it down in a few seconds. */
private val NAME_CHECKS_MS = listOf(3_000L, 6_000L, 12_000L)
private val SIDEBAR_HANDLE = 12.dp
private const val SIDEBAR_SHARE = 0.5f
private const val WORK_TICK_MS = 500L
private const val QUIET_MS = 2_500L
private const val BACKSPACE = "\u007f"
private const val SECOND_ESC_MS = 150L
private const val CHAT_WRITE_MS = 3_000L
