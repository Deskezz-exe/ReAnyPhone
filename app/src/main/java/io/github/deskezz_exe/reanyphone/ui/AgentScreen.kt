package io.github.deskezz_exe.reanyphone.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.HttpAuthHandler
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.deskezz_exe.reanyphone.BuildConfig
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.agent.AgentState
import io.github.deskezz_exe.reanyphone.agent.Login
import io.github.deskezz_exe.reanyphone.setup.Agent
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The agent's own web interface, served from inside the phone's Linux, under a bar with the way back home. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentScreen(viewModel: AppViewModel, agent: Agent) {
    val running by viewModel.agentServer.agent.collectAsState()
    val serverState by viewModel.agentServer.state.collectAsState()
    // Until the other agent has stopped, its state is not this one's.
    val state = if (running == agent) serverState else AgentState.Starting
    val memory by viewModel.memory.collectAsStateWithLifecycle()
    var optimizing by remember { mutableStateOf(false) }
    // The agent's page while it is open, for the microphone to type into.
    var page by remember { mutableStateOf<WebView?>(null) }
    // Whether the keyboard and microphone sit in the page's own bar; OpenCode has one, the others get the app's.
    var inPageBar by remember(agent) { mutableStateOf(agent.pageButtons) }
    LaunchedEffect(state) { if ((state as? AgentState.Ready)?.terminal == true) inPageBar = false }
    LaunchedEffect(agent) { viewModel.ensureRunning(agent) }
    LifecycleResumeEffect(Unit) {
        viewModel.applyPhoneFiles()
        onPauseOrDispose {}
    }
    val input = rememberPageInput(viewModel) { page }
    input.bridge.onBar = { inPageBar = it }
    // The page's buttons show what the app's would.
    LaunchedEffect(page, inPageBar) {
        val open = page ?: return@LaunchedEffect
        if (!inPageBar) return@LaunchedEffect
        snapshotFlow { pageButtonsState(input.keyboardShown, input.dictation.state) }.collect { open.evaluateJavascript(it, null) }
    }
    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        TopBar { width ->
            BackButton(viewModel::showHome)
            AgentIcon(agent, 28.dp)
            Text(
                agent.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            PhoneFilesBarSwitch(viewModel, showLabel = width >= TWO_COLUMNS_WIDTH)
            MemoryChip(memory, attention = false, showLabel = width >= WIDE_WIDTH) { optimizing = true }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            AgentContent(viewModel, agent, state, input.bridge) {
                page = it
                if (it == null) inPageBar = agent.pageButtons && (state as? AgentState.Ready)?.terminal != true
            }
        }
        if (!inPageBar || state !is AgentState.Ready) {
            InputBar((state as? AgentState.Ready)?.terminal ?: agent.terminal, page, input)
        }
    }
    if (optimizing) {
        OptimizeSheet(
            memory = memory,
            onStop = viewModel::stopProcess,
            onRestartAgent = viewModel::restartAgent,
            onDismiss = { optimizing = false },
        )
    }
}

/** OpenCode has a bar of its own under the chat field; the keyboard and microphone go in its middle. */
private val Agent.pageButtons: Boolean get() = this == Agent.OpenCode

/**
 * The bar under the agent's page: dictation and the keyboard. The page's text fields do not open the
 * keyboard by themselves, which would cover half the chat on every tap; the keyboard button opens it for
 * the field in use. A terminal also gets the keys a phone keyboard lacks.
 */
@Composable
internal fun InputBar(terminal: Boolean, page: WebView?, input: PageInput) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        // Narrow screens keep the keys used most: up and down pick in the agents' menus.
        val allArrows = maxWidth >= TERMINAL_WIDE_WIDTH
        val sendLabel = maxWidth >= COMPACT_WIDTH
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            fun key(name: String) = page?.evaluateJavascript("window.__terminal && window.__terminal.key('$name')", null)
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                if (input.keyboardShown) {
                    BarButton(R.drawable.ic_keyboard_hide, stringResource(R.string.keyboard_hide), onClick = input.toggleKeyboard)
                } else {
                    BarButton(R.drawable.ic_keyboard, stringResource(R.string.keyboard_show), onClick = input.toggleKeyboard)
                }
                if (terminal) {
                    KeyButton("Esc") { key("esc") }
                    KeyButton("Tab") { key("tab") }
                }
            }
            MicButton(input.dictation)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                if (terminal) {
                    if (allArrows) KeyButton("←") { key("left") }
                    KeyButton("↑") { key("up") }
                    KeyButton("↓") { key("down") }
                    if (allArrows) KeyButton("→") { key("right") }
                    Spacer(Modifier.width(4.dp))
                    SendButton(showLabel = sendLabel) { key("enter") }
                }
            }
        }
    }
}

/** Enter, for those who do not know that it sends what they typed to the agent. */
@Composable
private fun SendButton(showLabel: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.terminal_send)
    Row(
        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClickLabel = label, onClick = onClick).padding(horizontal = if (showLabel) 14.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showLabel) Text(label, style = MaterialTheme.typography.labelLarge)
        Icon(painterResource(R.drawable.ic_up), contentDescription = if (showLabel) null else label, modifier = Modifier.size(20.dp))
    }
}

/** From this width the terminal's bar has all four arrows. */
private val TERMINAL_WIDE_WIDTH = 600.dp

/** A key of the terminal, in the bar. */
@Composable
private fun KeyButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 40.dp).widthIn(min = 36.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/** The keyboard and dictation for a page of the app: the agent's or the terminal's. */
internal class PageInput(
    val bridge: PageBridge,
    val dictation: Dictation,
    private val keyboard: State<Boolean>,
    val toggleKeyboard: () -> Unit,
) {
    val keyboardShown: Boolean get() = keyboard.value
}

/** Dictation types into [page]; the keyboard button opens the keyboard for the page's field in use. */
@Composable
internal fun rememberPageInput(viewModel: AppViewModel, page: () -> WebView?): PageInput {
    val context = LocalContext.current
    val currentPage = rememberUpdatedState(page)
    val dictation = rememberDictation(
        viewModel,
        onStart = { currentPage.value()?.focusField() },
        onText = { text ->
            val open = currentPage.value()
            if (open != null) open.insertText(text) { copyText(context, text) } else copyText(context, text)
        },
    )
    val keyboard = rememberUpdatedState(WindowInsets.isImeVisible)
    // Once the keyboard is gone, the page's text fields stop opening it by themselves again.
    val open = page()
    LaunchedEffect(keyboard.value, open) {
        if (!keyboard.value) open?.evaluateJavascript(KEYBOARD_OFF, null)
    }
    val input = remember(dictation) {
        PageInput(PageBridge(), dictation, keyboard) {
            val shown = currentPage.value() ?: return@PageInput
            if (keyboard.value) {
                context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(shown.windowToken, 0)
            } else {
                shown.showKeyboard()
            }
        }
    }
    input.bridge.onKeyboard = input.toggleKeyboard
    input.bridge.onMic = dictation::tap
    return input
}

/**
 * What the agent's page may ask of the app: its buttons for the keyboard and the microphone, and whether
 * they found room in the page's bar. The page calls from its own thread; the answers run on the main one.
 */
internal class PageBridge {
    var onKeyboard: () -> Unit = {}
    var onOutput: () -> Unit = {}
    var onMic: () -> Unit = {}
    var onBar: (Boolean) -> Unit = {}
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun keyboard() {
        main.post { onKeyboard() }
    }

    @JavascriptInterface
    fun mic() {
        main.post { onMic() }
    }

    /** The terminal's program printed something. */
    @JavascriptInterface
    fun output() {
        main.post { onOutput() }
    }

    @JavascriptInterface
    fun bar(shown: Boolean) {
        main.post { onBar(shown) }
    }
}

/** Tells the page's buttons what to show. */
private fun pageButtonsState(keyboardShown: Boolean, dictation: DictationState): String {
    val state = JSONObject().put("keyboard", keyboardShown)
    when (dictation) {
        DictationState.Idle -> state.put("mic", "idle")
        DictationState.Working -> state.put("mic", "working")
        is DictationState.Recording -> state.put("mic", "recording")
            .put("seconds", dictation.seconds).put("level", dictation.level.toDouble())
    }
    return "window.__rapBar && window.__rapBar.set($state)"
}

/** Opens the first of [intents] the device has a screen for. */
internal fun openFirst(context: Context, intents: List<Intent>) {
    for (intent in intents) {
        try {
            context.startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            // Try the next one.
        } catch (_: SecurityException) {
            // Some phone makers keep their pages closed to other apps; try the next one.
        }
    }
}

@Composable
internal fun AgentContent(viewModel: AppViewModel, agent: Agent, state: AgentState, bridge: PageBridge, onPage: (WebView?) -> Unit) {
    val light by viewModel.settings.lightAgentPage.collectAsState()
    when (val s = state) {
        is AgentState.Ready -> {
            // A page closed in the background comes back as a new one, opened on the same address.
            var generation by remember { mutableIntStateOf(0) }
            key(generation) {
                AgentWeb(
                    s.url,
                    s.login,
                    closeInBackground = light,
                    bridge = bridge,
                    pageButtons = agent.pageButtons && !s.terminal,
                    ownTextSize = s.terminal,
                    onBack = viewModel::showHome,
                    onPage = onPage,
                ) {
                    generation++
                }
            }
        }
        AgentState.Starting -> Starting(
            agent,
            // Read on every tick: the start this screen waits for may not have begun yet.
            startedAt = {
                val server = viewModel.agentServer
                if (server.agent.value == agent) server.startedAt else 0L
            },
            expectedMillis = remember(agent) { viewModel.settings.startupMillis(agent) },
        )
        AgentState.Stopped -> Message(stringResource(R.string.agent_stopped, agent.title)) {
            Button(onClick = viewModel::startAgent) { Text(stringResource(R.string.agent_start)) }
        }
        is AgentState.Failed -> Message(stringResource(R.string.agent_failed, agent.title)) {
            Button(onClick = viewModel::startAgent) { Text(stringResource(R.string.agent_restart)) }
            SelectionContainer {
                Text(s.log, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

/**
 * How long the start has taken so far and, from the last start, about how much is left. Counted in
 * seconds rather than drawn as a spinner alone: phones that save battery turn animations off.
 */
@Composable
private fun Starting(agent: Agent, startedAt: () -> Long, expectedMillis: Long) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(TICK_MS)
            now = SystemClock.elapsedRealtime()
        }
    }
    // Read before anything else: a read skipped once would never bring the next tick here.
    val current = now
    val since = startedAt()
    val elapsed = if (since == 0L) 0L else (current - since).coerceAtLeast(0)
    Message(stringResource(R.string.agent_starting, agent.title)) {
        if (expectedMillis > 0) {
            LinearProgressIndicator(
                progress = { (elapsed.toFloat() / expectedMillis).coerceAtMost(MAX_SHOWN_PROGRESS) },
                modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
            )
        } else {
            CircularProgressIndicator()
        }
        Text(
            stringResource(R.string.agent_starting_elapsed, (elapsed / 1000).toInt()),
            style = MaterialTheme.typography.titleMedium,
        )
        val hint = when {
            expectedMillis <= 0 -> stringResource(R.string.agent_starting_first)
            elapsed > expectedMillis * 2 && elapsed > SLOW_MS ->
                stringResource(R.string.agent_starting_slow)
            else -> stringResource(R.string.agent_starting_usual, ((expectedMillis + 500) / 1000).toInt())
        }
        Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun Message(title: String, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LogoTile(96.dp)
            Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            content()
        }
    }
}

/**
 * The agent's page. It takes a few hundred megabytes, so with [closeInBackground] it is closed when the app
 * has stayed in the background for a while; [onClosed] then asks for a new one, made when the app returns.
 * The agent itself goes on working all the time.
 */
@SuppressLint("SetJavaScriptEnabled") // The page is the agent's own interface, served by the app itself.
@Composable
internal fun AgentWeb(
    url: String,
    login: Login?,
    closeInBackground: Boolean,
    bridge: PageBridge,
    pageButtons: Boolean,
    /**
     * A terminal sizes its letters itself: scaled by the system's text size, they no longer fill the cells
     * it measured, and xterm.js spreads them apart to fill the gaps.
     */
    ownTextSize: Boolean = false,
    onBack: () -> Unit,
    onPage: (WebView?) -> Unit,
    onClosed: () -> Unit,
) {
    val context = LocalContext.current
    val files = remember { FileRequests() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        files.finish(uris.toTypedArray())
    }
    val webView = remember {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        WebView(context).apply {
            // AndroidView sizes views by their content; a WebView sized that way reports a zero
            // viewport height to the page, and layouts built on vh units collapse.
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = false
            if (ownTextSize) settings.textZoom = 100
            addJavascriptInterface(bridge, "ReAnyPhone")
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    view: WebView,
                    callback: ValueCallback<Array<Uri>>,
                    params: FileChooserParams,
                ): Boolean {
                    files.start(callback)
                    picker.launch(arrayOf("*/*"))
                    return true
                }
            }
        }
    }
    var closed by remember { mutableStateOf(false) }

    /**
     * Destroys the page. Its renderer, a process of its own, would otherwise stay alive with a few hundred
     * megabytes after the last page is gone.
     */
    fun close() {
        if (closed) return
        closed = true
        onPage(null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) webView.webViewRenderProcess?.terminate()
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
    }

    // The client changes with the login, which is new every time the agent starts.
    webView.webViewClient = object : WebViewClient() {
        /** Android may end the renderer to free memory; the page then opens again instead of the app crashing. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (!closed) {
                close()
                onClosed()
            }
            return true
        }

        override fun onPageFinished(view: WebView, url: String?) {
            view.evaluateJavascript(QUIET_FIELDS, null)
            if (pageButtons) view.evaluateJavascript(pageButtonsScript(context), null)
        }

        override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String?) {
            if (login != null && host in LOCAL_HOSTS) handler.proceed(login.user, login.password) else handler.cancel()
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.url.host in LOCAL_HOSTS) return false
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, request.url))
            } catch (_: ActivityNotFoundException) {
                // Nothing on the device opens such links.
            }
            return true
        }
    }
    LaunchedEffect(url, login) {
        webView.loadUrl(pageUrl(url, login))
        onPage(webView)
    }
    val scope = rememberCoroutineScope()
    // The close that waits while the app is in the background. Coming back cancels it: left running, it would
    // end the page minutes later, with whatever the user had typed into it.
    val pendingClose = remember { PendingJob() }
    LifecycleStartEffect(webView, closeInBackground) {
        pendingClose.cancel()
        if (!closed) {
            webView.onResume()
            webView.resumeTimers()
        }
        onStopOrDispose {
            if (!closed) {
                // The page's scripts wait; the agent's work goes on in Linux.
                webView.onPause()
                webView.pauseTimers()
            }
            // Runs while the app is in the background, where the screen is not drawn and cannot swap the page.
            if (closeInBackground && !closed && lifecycle.currentState == Lifecycle.State.CREATED) {
                pendingClose.job = scope.launch {
                    delay(CLOSE_IN_BACKGROUND_MS)
                    close()
                    onClosed()
                }
            }
        }
    }
    DisposableEffect(webView) {
        onDispose {
            if (!closed) {
                // Timers are paused for every page of the app at once; the next page needs them.
                webView.resumeTimers()
                close()
            }
        }
    }
    BackHandler {
        if (webView.canGoBack()) webView.goBack() else onBack()
    }
    AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
}

/** A job that may be waiting; cancelling it twice, or with none, does nothing. */
private class PendingJob {
    var job: Job? = null

    fun cancel() {
        job?.cancel()
        job = null
    }
}

/**
 * Types [text] where the page's cursor is, as if from the keyboard, so that the page notices. With no text
 * field focused it uses the first one on the page; with none at all, [fallback] gets the job.
 */
private fun WebView.insertText(text: String, fallback: () -> Unit) {
    evaluateJavascript(INSERT_TEXT.replace("%TEXT%", JSONObject.quote(text))) { result ->
        if (result?.contains("ok") != true) fallback()
    }
}

/** Puts [text] on the clipboard for the user to paste, where the page cannot take it. */
private fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ReAnyPhone", text))
    Toast.makeText(context, R.string.mic_copied, Toast.LENGTH_LONG).show()
}

/** The script that puts the keyboard and microphone in the page's own bar, with the words for them. */
private fun pageButtonsScript(context: Context): String {
    val labels = JSONObject()
        .put("keyboardShow", context.getString(R.string.keyboard_show))
        .put("keyboardHide", context.getString(R.string.keyboard_hide))
        .put("micStart", context.getString(R.string.mic_start))
        .put("micStop", context.getString(R.string.mic_stop))
    val script = context.assets.open("page-buttons.js").bufferedReader().use { it.readText() }
    return script.replace("__LABELS__", labels.toString())
}

/** Puts the cursor in the page's text field, so the user sees where the dictated text will go. */
private fun WebView.focusField() {
    requestFocus()
    evaluateJavascript("window.__rap && window.__rap.focus()", null)
}

/** Lets the page's text fields open the keyboard again and opens it for the field in use. */
private fun WebView.showKeyboard() {
    requestFocus()
    evaluateJavascript(KEYBOARD_ON) {
        // After the page has told the keyboard that the field takes text.
        postDelayed({ context.getSystemService(InputMethodManager::class.java).showSoftInput(this, 0) }, KEYBOARD_DELAY_MS)
    }
}

/**
 * Keeps the page's text fields from opening the keyboard by themselves (`inputmode="none"`), also for
 * fields the page adds later, and remembers the field last in use. Run once per page.
 */
private const val QUIET_FIELDS = """
(function () {
  if (window.__rap) return 'ok';
  var rap = window.__rap = { keyboard: false, last: null };
  var FIELDS = 'textarea, input, [contenteditable]';
  var editable = function (el) {
    return !!el && el.nodeType === 1 && (el.isContentEditable || el.tagName === 'TEXTAREA' ||
      (el.tagName === 'INPUT' && /^(text|search)?${'$'}/i.test(el.getAttribute('type') || '')));
  };
  var visible = function (el) {
    return !!el && el.isConnected && !el.disabled && !el.readOnly && el.getClientRects().length > 0;
  };
  var quiet = function (el) {
    if (!editable(el)) return;
    var mode = el.getAttribute('inputmode');
    if (rap.keyboard) {
      if (mode === 'none' && el.hasAttribute('data-rap-im')) {
        var was = el.getAttribute('data-rap-im');
        el.removeAttribute('data-rap-im');
        if (was) el.setAttribute('inputmode', was); else el.removeAttribute('inputmode');
      }
    } else if (mode !== 'none') {
      el.setAttribute('data-rap-im', mode || '');
      el.setAttribute('inputmode', 'none');
    }
  };
  var all = function () { document.querySelectorAll(FIELDS).forEach(quiet); };
  new MutationObserver(function (records) {
    records.forEach(function (r) {
      if (r.type === 'attributes') { quiet(r.target); return; }
      r.addedNodes.forEach(function (n) {
        if (n.nodeType !== 1) return;
        quiet(n);
        n.querySelectorAll(FIELDS).forEach(quiet);
      });
    });
  }).observe(document.documentElement, {
    subtree: true, childList: true, attributes: true, attributeFilter: ['inputmode', 'contenteditable', 'type']
  });
  document.addEventListener('focusin', function (e) { if (editable(e.target)) rap.last = e.target; }, true);
  rap.field = function () {
    var el = document.activeElement;
    if (editable(el) && visible(el)) return el;
    if (editable(rap.last) && visible(rap.last)) return rap.last;
    var list = document.querySelectorAll(FIELDS);
    for (var i = 0; i < list.length; i++) if (editable(list[i]) && visible(list[i])) return list[i];
    return null;
  };
  rap.focus = function () {
    var el = rap.field();
    if (!el) return 'none';
    if (document.activeElement === el) return 'ok';
    var before = rap.last === el;
    el.focus();
    if (!before) {
      // A field met for the first time gets the cursor at the end of what is already there.
      if (el.isContentEditable) {
        var s = window.getSelection();
        s.selectAllChildren(el);
        s.collapseToEnd();
      } else if (el.value != null) {
        el.selectionStart = el.selectionEnd = el.value.length;
      }
    }
    el.scrollIntoView({ block: 'nearest' });
    return 'ok';
  };
  rap.setKeyboard = function (on) { rap.keyboard = on; all(); };
  all();
  return 'ok';
})()
"""

private const val KEYBOARD_ON = """
(function () {
  var rap = window.__rap;
  if (!rap) return 'none';
  var el = rap.field();
  rap.setKeyboard(true);
  if (!el) return 'none';
  // Focused anew, so the page tells the keyboard that the field now takes text.
  if (document.activeElement === el) el.blur();
  rap.focus();
  return 'ok';
})()
"""

private const val KEYBOARD_OFF = "window.__rap && window.__rap.setKeyboard(false)"
private const val KEYBOARD_DELAY_MS = 80L

private const val INSERT_TEXT = """
(function (text) {
  if (window.__rap) window.__rap.focus();
  var field = document.activeElement;
  var usable = function (el) {
    return el && (el.isContentEditable || el.tagName === 'TEXTAREA' ||
      (el.tagName === 'INPUT' && /^(text|search)?${'$'}/i.test(el.type || '')));
  };
  if (!usable(field)) {
    field = document.querySelector('textarea, [contenteditable="true"], [contenteditable=""]');
    if (!field) return 'none';
    field.focus();
  }
  if (document.execCommand('insertText', false, text)) return 'ok';
  if ('value' in field) {
    var start = field.selectionStart == null ? field.value.length : field.selectionStart;
    var end = field.selectionEnd == null ? start : field.selectionEnd;
    var setter = Object.getOwnPropertyDescriptor(Object.getPrototypeOf(field), 'value').set;
    setter.call(field, field.value.slice(0, start) + text + field.value.slice(end));
    field.dispatchEvent(new Event('input', { bubbles: true }));
    return 'ok';
  }
  return 'none';
})(%TEXT%)
"""

/** The page's pending request for files; the picker answers it. */
private class FileRequests {
    private var callback: ValueCallback<Array<Uri>>? = null

    fun start(callback: ValueCallback<Array<Uri>>) {
        this.callback?.onReceiveValue(null)
        this.callback = callback
    }

    fun finish(uris: Array<Uri>) {
        callback?.onReceiveValue(uris)
        callback = null
    }
}

private const val TICK_MS = 500L
private const val SLOW_MS = 60_000L

/** The bar stops short of the end until the agent answers: this start may take longer than the last. */
private const val MAX_SHOWN_PROGRESS = 0.95f

/** A page left in the background longer than this gives its memory back. */
private const val CLOSE_IN_BACKGROUND_MS = 5 * 60 * 1000L

private val LOCAL_HOSTS = setOf("127.0.0.1", "localhost")

/**
 * The OpenCode page sends its own requests and ignores the browser login, so the password goes in
 * `auth_token`, which the page reads once and removes from the address.
 */
private fun pageUrl(url: String, login: Login?): String {
    if (login == null) return url
    val token = Base64.encodeToString("${login.user}:${login.password}".toByteArray(), Base64.NO_WRAP)
    return url.toUri().buildUpon().appendQueryParameter("auth_token", token).build().toString()
}
