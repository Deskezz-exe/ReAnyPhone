package io.github.deskezz_exe.reanyphone.ui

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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.install.InstallFailure
import io.github.deskezz_exe.reanyphone.install.InstallProgress
import io.github.deskezz_exe.reanyphone.install.InstallState
import io.github.deskezz_exe.reanyphone.install.StepStatus
import io.github.deskezz_exe.reanyphone.install.StepView

/** Progress of the installation, with every step listed, or what stopped it. */
@Composable
fun InstallScreen(viewModel: AppViewModel) {
    val state by viewModel.installer.state.collectAsState()
    val progress = when (val s = state) {
        is InstallState.Running -> s.progress
        is InstallState.Failed -> s.progress
        else -> null
    }
    val failure = state as? InstallState.Failed

    Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(if (failure != null) R.string.install_failed_title else R.string.install_title),
                style = MaterialTheme.typography.headlineMedium,
            )
            Header(progress, failure != null)
            progress?.steps?.forEach { StepRow(it) }
            failure?.let { Failure(it) }
        }
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (failure == null) {
                Text(
                    stringResource(R.string.install_background),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = viewModel::cancelInstall, Modifier.fillMaxWidth().height(52.dp)) {
                    Text(stringResource(R.string.install_cancel))
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = viewModel::backToSetup, Modifier.weight(1f).height(52.dp)) {
                        Text(stringResource(R.string.install_back))
                    }
                    Button(onClick = viewModel::retryInstall, Modifier.weight(1f).height(52.dp)) {
                        Text(stringResource(R.string.install_retry))
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(progress: InstallProgress?, failed: Boolean) {
    val context = LocalContext.current
    if (progress == null) {
        Text(stringResource(R.string.install_preparing), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    Text(
        "${(progress.fraction * 100).toInt()}%",
        style = MaterialTheme.typography.displaySmall,
        fontWeight = FontWeight.SemiBold,
    )
    LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth().height(8.dp))
    if (failed) return
    val details = buildList {
        if (progress.toDownload > 0) {
            add(stringResource(R.string.install_amount, context.size(progress.downloaded), context.size(progress.toDownload)))
        }
        if (progress.waitingForNetwork) {
            add(stringResource(R.string.install_waiting_for_network))
        } else {
            progress.bytesPerSecond?.let { add(stringResource(R.string.install_speed, context.size(it))) }
            progress.secondsLeft?.let { add(stringResource(R.string.install_time_left, context.duration(it))) }
        }
    }
    Text(
        details.joinToString(" · "),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun StepRow(step: StepView) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            when (step.status) {
                StepStatus.Running -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                StepStatus.Done -> Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                StepStatus.Failed -> Text("✕", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                StepStatus.Pending -> Text("•", color = MaterialTheme.colorScheme.outline)
            }
        }
        Spacer(Modifier.size(12.dp))
        Text(
            stringResource(step.label.text, step.label.argument.orEmpty()),
            style = MaterialTheme.typography.bodyLarge,
            color = if (step.status == StepStatus.Pending) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

@Composable
private fun Failure(failure: InstallState.Failed) {
    var showDetails by rememberSaveable { mutableStateOf(false) }
    Text(
        stringResource(
            when (failure.reason) {
                InstallFailure.NoSpace -> R.string.install_failed_no_space
                InstallFailure.Corrupt -> R.string.install_failed_corrupt
                InstallFailure.Unavailable -> R.string.install_failed_unavailable
                InstallFailure.ToolsDoNotStart -> R.string.install_failed_tools
                InstallFailure.Unknown -> R.string.install_failed_unknown
            },
        ),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.error,
    )
    TextButton(onClick = { showDetails = !showDetails }) { Text(stringResource(R.string.install_details)) }
    if (showDetails) {
        SelectionContainer {
            Text(failure.details, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
    }
}
