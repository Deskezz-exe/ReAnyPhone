package io.github.deskezz_exe.reanyphone.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.setup.EnvironmentManifest
import io.github.deskezz_exe.reanyphone.setup.Selection

/**
 * The first screen. Nothing to choose: it installs Linux with [Selection.FIRST]'s agent and speech model, and
 * the home screen offers the rest afterwards. The one button is there for the size: the user sees it first.
 */
@Composable
fun SetupScreen(viewModel: AppViewModel, onExit: () -> Unit) {
    val context = LocalContext.current
    val manifest = viewModel.installer.manifest
    val plan = remember { viewModel.plan(Selection.FIRST) }
    val free = remember { viewModel.freeSpace() }
    val needed = remember(plan) { plan.requiredSpace - viewModel.alreadyDownloaded(plan) }
    val enoughSpace = needed <= free
    val agent = Selection.FIRST.agent
    val speech = Selection.FIRST.speech

    Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.weight(1f).widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogoTile(56.dp)
                Spacer(Modifier.size(12.dp))
                Text("ReAnyPhone", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
            Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                stringResource(R.string.setup_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Included(
                        "Linux",
                        stringResource(R.string.setup_linux_text),
                        context.size(manifest.part(EnvironmentManifest.BASE).size),
                    )
                    Included(agent.title, stringResource(agent.description), context.size(manifest.part(agent.part).size))
                    speech.forEach { model ->
                        Included(
                            model.title,
                            stringResource(R.string.setup_speech_text),
                            context.size(model.size + manifest.part(EnvironmentManifest.WHISPER).size),
                        )
                    }
                }
            }
            Text(
                stringResource(R.string.setup_later),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.setup_total, context.size(plan.downloadSize)),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Text(
                if (enoughSpace) {
                    stringResource(R.string.setup_space, context.size(needed))
                } else {
                    stringResource(R.string.setup_no_space, context.size(needed), context.size(free))
                },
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
                    onClick = viewModel::installFirst,
                    enabled = enoughSpace,
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Text(stringResource(R.string.button_install))
                }
            }
        }
    }
}

@Composable
private fun Included(title: String, text: String, size: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(size, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
