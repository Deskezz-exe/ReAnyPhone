package io.github.deskezz_exe.reanyphone.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.setup.PhoneFiles

/**
 * Turns the agents' access to the phone's files on and off. Turning it on asks first and, where Android has
 * not allowed it yet, opens the system page or dialog that does; the dialog is drawn where this is called.
 */
@Composable
fun rememberPhoneFilesToggle(viewModel: AppViewModel): (Boolean) -> Unit {
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    val legacyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.applyPhoneFiles()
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
    return { on -> if (on) asking = true else viewModel.setPhoneFiles(false) }
}

/** The switch in the agent's bar; narrow bars show a folder in place of the words. */
@Composable
fun PhoneFilesBarSwitch(viewModel: AppViewModel, showLabel: Boolean) {
    val on by viewModel.phoneFilesOn.collectAsState()
    val toggle = rememberPhoneFilesToggle(viewModel)
    val label = stringResource(R.string.phone_files)
    Row(
        Modifier.clip(RoundedCornerShape(20.dp))
            .toggleable(on, role = Role.Switch, onValueChange = toggle)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showLabel) {
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        } else {
            Icon(painterResource(R.drawable.ic_folder), contentDescription = label, Modifier.size(20.dp))
        }
        Switch(checked = on, onCheckedChange = null)
    }
}
