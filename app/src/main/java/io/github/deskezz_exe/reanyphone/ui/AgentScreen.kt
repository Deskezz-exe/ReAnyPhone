package io.github.deskezz_exe.reanyphone.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.view.ViewGroup
import android.webkit.HttpAuthHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.deskezz_exe.reanyphone.BuildConfig
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.agent.AgentState
import io.github.deskezz_exe.reanyphone.agent.Login
import io.github.deskezz_exe.reanyphone.setup.Selection

/** The agent's own web interface, served from inside the phone's Linux. */
@Composable
fun AgentScreen(viewModel: AppViewModel, selection: Selection) {
    val state by viewModel.agentServer.state.collectAsState()
    LaunchedEffect(Unit) {
        if (viewModel.agentServer.state.value == AgentState.Stopped) viewModel.startAgent()
    }
    when (val s = state) {
        is AgentState.Ready -> AgentWeb(s.url, s.login)
        AgentState.Starting -> Message(stringResource(R.string.agent_starting, selection.agent.title)) {
            CircularProgressIndicator()
            Text(
                stringResource(R.string.agent_starting_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        AgentState.Stopped -> Message(stringResource(R.string.agent_stopped, selection.agent.title)) {
            Button(onClick = viewModel::startAgent) { Text(stringResource(R.string.agent_start)) }
        }
        is AgentState.Failed -> Message(stringResource(R.string.agent_failed, selection.agent.title)) {
            Button(onClick = viewModel::startAgent) { Text(stringResource(R.string.agent_restart)) }
            SelectionContainer {
                Text(s.log, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun Message(title: String, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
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

@SuppressLint("SetJavaScriptEnabled") // The page is the agent's own interface, served by the app itself.
@Composable
private fun AgentWeb(url: String, login: Login?) {
    val context = LocalContext.current
    val activity = context as? Activity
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
    // The client changes with the login, which is new every time the agent starts.
    webView.webViewClient = object : WebViewClient() {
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
    LaunchedEffect(url, login) { webView.loadUrl(pageUrl(url, login)) }
    DisposableEffect(webView) { onDispose { webView.destroy() } }
    BackHandler {
        if (webView.canGoBack()) webView.goBack() else activity?.moveTaskToBack(true)
    }
    AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize().systemBarsPadding().imePadding())
}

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

private val LOCAL_HOSTS = setOf("127.0.0.1", "localhost")

/**
 * The OpenCode page sends its own requests and ignores the browser login, so the password goes in
 * `auth_token`, which the page reads once and removes from the address.
 */
private fun pageUrl(url: String, login: Login?): String {
    if (login == null) return url
    val token = Base64.encodeToString("${login.user}:${login.password}".toByteArray(), Base64.NO_WRAP)
    return Uri.parse(url).buildUpon().appendQueryParameter("auth_token", token).build().toString()
}
