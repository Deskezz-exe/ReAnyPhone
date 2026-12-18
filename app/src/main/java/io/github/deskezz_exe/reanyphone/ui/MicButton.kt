package io.github.deskezz_exe.reanyphone.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.setup.SpeechModel
import io.github.deskezz_exe.reanyphone.speech.Recording
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What dictation is doing, for whichever button shows it. */
sealed interface DictationState {
    data object Idle : DictationState

    /** [level] is how loud the voice is, from 0 to 1. */
    data class Recording(val seconds: Int, val level: Float) : DictationState
    data object Working : DictationState
}

/**
 * Dictation for the agent's chat: the first [tap] starts recording, the second stops it, and the text goes
 * to the `onText` of [rememberDictation]. The speech server starts while the user speaks, so the text comes
 * soon after the second tap.
 */
class Dictation internal constructor() {
    internal var source: () -> DictationState = { DictationState.Idle }
    internal var onTap: () -> Unit = {}

    /** Read from the state behind it, so that whoever reads it is told of changes. */
    val state: DictationState get() = source()

    fun tap() = onTap()
}

/**
 * Keeps [Dictation] going and shows its dialogs. [onStart] runs as the recording begins, for the page to show
 * where the text will go.
 */
@Composable
fun rememberDictation(viewModel: AppViewModel, onStart: () -> Unit, onText: (String) -> Unit): Dictation {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val active by viewModel.speechModels.active.collectAsState()
    val dictation = remember { Dictation() }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var model by remember { mutableStateOf<SpeechModel?>(null) }
    var working by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    var level by remember { mutableFloatStateOf(0f) }
    var noModel by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val currentOnStart by rememberUpdatedState(onStart)
    val currentOnText by rememberUpdatedState(onText)
    LaunchedEffect(Unit) { viewModel.speechModels.refresh() }

    @SuppressLint("MissingPermission") // Called only once the permission is there.
    fun begin() {
        val chosen = active ?: return
        try {
            recording = Recording(scope) { level = it }
            model = chosen
            seconds = 0
            viewModel.speechServer.warmUp(chosen)
            currentOnStart()
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin() else error = resources.getString(R.string.mic_permission)
    }

    fun finish() {
        val current = recording ?: return
        val chosen = model ?: return
        recording = null
        working = true
        scope.launch {
            try {
                val wav = current.finish()
                // Under half a second is a tap by mistake, not speech.
                if (wav.size > MIN_BYTES) {
                    val text = viewModel.speechServer.transcribe(chosen, wav)
                    if (text.isNotBlank()) currentOnText(text)
                } else {
                    viewModel.speechServer.stop()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                working = false
            }
        }
    }

    dictation.onTap = {
        when {
            working -> Unit
            recording != null -> finish()
            active == null -> noModel = true
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED -> begin()
            else -> permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(recording) {
        val current = recording ?: return@LaunchedEffect
        while (recording === current) {
            seconds = current.seconds
            if (seconds >= MAX_SECONDS) finish()
            delay(250)
        }
    }
    dictation.source = {
        when {
            working -> DictationState.Working
            recording != null -> DictationState.Recording(seconds, level.coerceIn(0f, 1f))
            else -> DictationState.Idle
        }
    }

    if (noModel) {
        AlertDialog(
            onDismissRequest = { noModel = false },
            title = { Text(stringResource(R.string.mic_no_model_title)) },
            text = { Text(stringResource(R.string.mic_no_model_text)) },
            confirmButton = {
                TextButton(onClick = {
                    noModel = false
                    viewModel.showHome()
                }) { Text(stringResource(R.string.mic_to_home)) }
            },
            dismissButton = { TextButton(onClick = { noModel = false }) { Text(stringResource(R.string.phone_files_cancel)) } },
        )
    }
    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text(stringResource(R.string.mic_failed)) },
            text = { SelectionContainer { Text(message, style = MaterialTheme.typography.bodySmall) } },
            confirmButton = { TextButton(onClick = { error = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
    return dictation
}

/** The button for [dictation] in the app's own bar. */
@Composable
fun MicButton(dictation: Dictation) {
    val state = dictation.state
    val recording = state is DictationState.Recording
    val label = stringResource(if (recording) R.string.mic_stop else R.string.mic_start)
    Box(
        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).clickable(onClickLabel = label) { dictation.tap() }
            .background(if (recording) RECORDING_RED else Color.Transparent)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            DictationState.Working -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
            is DictationState.Recording -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // The dot grows with the voice, so the user sees that the microphone hears them.
                Box(Modifier.size((8 + 8 * state.level).dp).clip(CircleShape).background(Color.White))
                Text(
                    "%d:%02d".format(state.seconds / 60, state.seconds % 60),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                )
                Icon(painterResource(R.drawable.ic_stop), contentDescription = label, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            DictationState.Idle -> Icon(painterResource(R.drawable.ic_mic), contentDescription = label)
        }
    }
}

private val RECORDING_RED = Color(0xFFD64545)
private const val MAX_SECONDS = 300
private const val MIN_BYTES = 44 + Recording.RATE
