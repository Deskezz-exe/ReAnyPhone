package io.github.deskezz_exe.reanyphone

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import io.github.deskezz_exe.reanyphone.setup.AppLanguage
import io.github.deskezz_exe.reanyphone.ui.AgentScreen
import io.github.deskezz_exe.reanyphone.ui.AppViewModel
import io.github.deskezz_exe.reanyphone.ui.CleanupScreen
import io.github.deskezz_exe.reanyphone.ui.FilesScreen
import io.github.deskezz_exe.reanyphone.ui.HomeScreen
import io.github.deskezz_exe.reanyphone.ui.InstallScreen
import io.github.deskezz_exe.reanyphone.ui.ReAnyPhoneTheme
import io.github.deskezz_exe.reanyphone.ui.Screen
import io.github.deskezz_exe.reanyphone.ui.SettingsScreen
import io.github.deskezz_exe.reanyphone.ui.ShellScreen
import io.github.deskezz_exe.reanyphone.ui.SetupScreen
import io.github.deskezz_exe.reanyphone.ui.TerminalScreen
import io.github.deskezz_exe.reanyphone.ui.UpdatesScreen

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    private val viewModel: AppViewModel by viewModels()
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { viewModel.screen.value == Screen.Loading }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ReAnyPhoneTheme {
                Surface(Modifier.fillMaxSize()) {
                    val screen by viewModel.screen.collectAsState()
                    when (val s = screen) {
                        Screen.Loading -> Unit
                        Screen.Setup -> SetupScreen(viewModel, onExit = ::finish)
                        Screen.Install -> {
                            // The installation and the agent report through notifications.
                            LaunchedEffect(Unit) { askForNotifications() }
                            InstallScreen(viewModel)
                        }
                        Screen.Home -> HomeScreen(viewModel)
                        Screen.Settings -> SettingsScreen(viewModel)
                        Screen.Files -> FilesScreen(viewModel)
                        Screen.Cleanup -> CleanupScreen(viewModel)
                        Screen.Updates -> UpdatesScreen(viewModel)
                        is Screen.AgentPage -> AgentScreen(viewModel, s.agent)
                        is Screen.Shell -> ShellScreen(viewModel, s.agent)
                        is Screen.Terminal -> TerminalScreen(viewModel, s.target)
                    }
                }
            }
        }
    }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
