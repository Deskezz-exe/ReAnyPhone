package io.github.deskezz_exe.reanyphone.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.deskezz_exe.reanyphone.BuildConfig
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.setup.PhoneFiles

/** The app's own settings: what the agents may see, how the app saves memory and keeps working in the background. */
@Composable
fun SettingsScreen(viewModel: AppViewModel) {
    val context = LocalContext.current
    val phoneFilesOn by viewModel.phoneFilesOn.collectAsState()
    val lightPage by viewModel.settings.lightAgentPage.collectAsState()
    val startOnOpen by viewModel.settings.startOnOpen.collectAsState()
    var asking by remember { mutableStateOf(false) }
    val legacyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.applyPhoneFiles()
    }
    // The user changes some of these on system pages; read them again on the way back.
    var visits by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        visits++
        viewModel.applyPhoneFiles()
        onPauseOrDispose {}
    }
    BackHandler(onBack = viewModel::showHome)

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar {
            BackButton(viewModel::showHome)
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleMedium)
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Section(stringResource(R.string.settings_agents))
                SwitchRow(
                    title = stringResource(R.string.phone_files),
                    text = stringResource(R.string.settings_phone_files_text),
                    checked = phoneFilesOn,
                ) { on -> if (on) asking = true else viewModel.setPhoneFiles(false) }
                SwitchRow(
                    title = stringResource(R.string.settings_start_on_open),
                    text = stringResource(R.string.settings_start_on_open_text),
                    checked = startOnOpen,
                    onChange = viewModel.settings::setStartOnOpen,
                )
                SwitchRow(
                    title = stringResource(R.string.settings_light_page),
                    text = stringResource(R.string.settings_light_page_text),
                    checked = lightPage,
                    onChange = viewModel.settings::setLightAgentPage,
                )
                HorizontalDivider()
                Section(stringResource(R.string.background_title))
                Hint(stringResource(R.string.background_text))
                BackgroundSteps(context, viewModel.backgroundWork, visits)
                HorizontalDivider()
                Section(stringResource(R.string.settings_about))
                Hint(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, viewModel.installer.manifest.version))
                TextButton(onClick = viewModel::showUpdates) { Text(stringResource(R.string.updates_title)) }
                TextButton(
                    onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, REPOSITORY.toUri())) },
                ) { Text(stringResource(R.string.settings_source)) }
            }
        }
    }

    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.phone_files_title)) },
            text = {
                val hint = if (viewModel.phoneFilesAllowedByAndroid) "" else "\n\n" + stringResource(R.string.phone_files_permission)
                Text(stringResource(R.string.phone_files_text) + hint)
            },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    viewModel.setPhoneFiles(true)
                    if (!viewModel.phoneFilesAllowedByAndroid) {
                        if (PhoneFiles.USES_SETTINGS_PAGE) {
                            openFirst(context, viewModel.phoneFilesPermissionIntents())
                        } else {
                            legacyPermission.launch(PhoneFiles.LEGACY_PERMISSION)
                        }
                    }
                }) { Text(stringResource(R.string.phone_files_allow)) }
            },
            dismissButton = {
                TextButton(onClick = { asking = false }) { Text(stringResource(R.string.phone_files_cancel)) }
            },
        )
    }
}

@Composable
private fun Section(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SwitchRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

private const val REPOSITORY = "https://github.com/Deskezz-exe/ReAnyPhone"
