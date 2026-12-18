package io.github.deskezz_exe.reanyphone.ui

import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.terminal.TerminalState
import io.github.deskezz_exe.reanyphone.terminal.TerminalTarget

/**
 * A terminal in the phone's Linux: the shell, or a program the user installed and the shell after it. It
 * goes on while the user is elsewhere; Close ends it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TerminalScreen(viewModel: AppViewModel, target: TerminalTarget) {
    val states by viewModel.terminals.states.collectAsState()
    val state = states[target.id] ?: TerminalState.Starting
    val light by viewModel.settings.lightAgentPage.collectAsState()
    val title = target.program?.name ?: stringResource(R.string.terminal_title)
    var page by remember { mutableStateOf<WebView?>(null) }
    val input = rememberPageInput(viewModel) { page }

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        TopBar {
            BackButton(viewModel::showHome)
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (state !is TerminalState.Ended) {
                TextButton(onClick = { viewModel.closeTerminal(target) }) { Text(stringResource(R.string.terminal_close)) }
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (val s = state) {
                is TerminalState.Ready -> {
                    // A page closed in the background comes back as a new one, on the same terminal.
                    var generation by remember { mutableIntStateOf(0) }
                    key(generation, s.url) {
                        AgentWeb(
                            s.url,
                            login = null,
                            closeInBackground = light,
                            bridge = input.bridge,
                            pageButtons = false,
                            ownTextSize = true,
                            onBack = viewModel::showHome,
                            onPage = { page = it },
                        ) {
                            generation++
                        }
                    }
                }
                TerminalState.Starting -> Message(stringResource(R.string.terminal_starting)) { CircularProgressIndicator() }
                is TerminalState.Ended -> Message(stringResource(R.string.terminal_ended)) {
                    Button(onClick = { viewModel.openTerminal(target) }) { Text(stringResource(R.string.terminal_open_again)) }
                    if (s.log.isNotBlank()) {
                        SelectionContainer {
                            Text(s.log, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
        if (state is TerminalState.Ready) InputBar(terminal = true, page = page, input = input)
    }
}
