package io.github.deskezz_exe.reanyphone.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.setup.Agent
import io.github.deskezz_exe.reanyphone.setup.EnvironmentManifest
import io.github.deskezz_exe.reanyphone.setup.Selection
import io.github.deskezz_exe.reanyphone.setup.WhisperModel

/** The first screen: which agent to install and whether to add speech recognition. */
@Composable
fun SetupScreen(viewModel: AppViewModel, onExit: () -> Unit) {
    val context = LocalContext.current
    val manifest = viewModel.installer.manifest
    val last = remember { viewModel.lastSelection }
    var agentId by rememberSaveable { mutableStateOf(last?.agent?.id) }
    var whisperOn by rememberSaveable { mutableStateOf(last == null || last.whisper != null) }
    var modelId by rememberSaveable { mutableStateOf((last?.whisper ?: WhisperModel.Default).id) }
    val agent = Agent.byId(agentId)
    val model = WhisperModel.byId(modelId) ?: WhisperModel.Default
    val selection = agent?.let { Selection(it, model.takeIf { whisperOn }) }

    val base = manifest.part(EnvironmentManifest.BASE).size
    val toDownload = selection?.let { viewModel.plan(it).downloadSize }
        ?: (base + if (whisperOn) manifest.part(EnvironmentManifest.WHISPER).size + model.size else 0)
    val plan = selection?.let(viewModel::plan)
    val free = remember { viewModel.freeSpace() }
    val needed = plan?.let { it.requiredSpace - viewModel.alreadyDownloaded(it) }
    val enoughSpace = needed == null || needed <= free

    Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.weight(1f).widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.logo_full), contentDescription = null, Modifier.size(56.dp))
                Spacer(Modifier.size(12.dp))
                Text("ReAnyPhone", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
            Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                stringResource(R.string.setup_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(stringResource(R.string.setup_agent), style = MaterialTheme.typography.titleMedium)
            Agent.entries.forEach { option ->
                OptionCard(
                    selected = option == agent,
                    onClick = { agentId = option.id },
                    title = option.title,
                    trailing = context.size(manifest.part(option.part).size),
                    description = stringResource(option.description),
                )
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth().toggleable(whisperOn, role = Role.Switch) { whisperOn = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.whisper_switch),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.size(12.dp))
                        Switch(checked = whisperOn, onCheckedChange = null)
                    }
                    Text(
                        stringResource(R.string.whisper_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (whisperOn) {
                        WhisperModel.entries.forEach { option ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .selectable(option == model, role = Role.RadioButton) { modelId = option.id }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = option == model, onClick = null)
                                Spacer(Modifier.size(12.dp))
                                Text(option.title, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    " · " + stringResource(option.quality),
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    context.size(option.size + manifest.part(EnvironmentManifest.WHISPER).size),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Text(
                stringResource(R.string.setup_always, context.size(base)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.setup_total, context.size(toDownload)),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            val note = when {
                agent == null -> stringResource(R.string.setup_pick_agent)
                !enoughSpace -> stringResource(R.string.setup_no_space, context.size(needed), context.size(free))
                else -> stringResource(R.string.setup_space, context.size(needed ?: 0))
            }
            Text(
                note,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enoughSpace) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onExit, Modifier.weight(1f).height(52.dp)) {
                    Text(stringResource(R.string.button_exit))
                }
                Button(
                    onClick = { selection?.let(viewModel::install) },
                    enabled = selection != null && enoughSpace,
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Text(stringResource(R.string.button_install))
                }
            }
        }
    }
}

@Composable
private fun OptionCard(selected: Boolean, onClick: () -> Unit, title: String, trailing: String, description: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = null)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(trailing, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box(Modifier.padding(top = 4.dp)) {
                    Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
