/*
 * SSH Remote
 * Copyright (C) 2026  Stefan Sundin
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.stefansundin.sshremote

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.biometric.AuthenticationResult
import androidx.biometric.AuthenticationResultCallback
import androidx.biometric.BiometricPrompt
import androidx.biometric.registerForAuthenticationResult
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.stefansundin.sshremote.data.CryptoManager
import com.stefansundin.sshremote.data.adhoccommand.AdHocCommandViewModel
import com.stefansundin.sshremote.data.adhoccommand.AdHocCommandViewModelFactory
import com.stefansundin.sshremote.data.host.ConnectionStatus
import com.stefansundin.sshremote.data.host.Host
import com.stefansundin.sshremote.data.host.HostViewModel
import com.stefansundin.sshremote.data.host.HostViewModelFactory
import com.stefansundin.sshremote.data.host.RemoteControlKey
import com.stefansundin.sshremote.data.identity.IdentityViewModel
import com.stefansundin.sshremote.data.identity.IdentityViewModelFactory
import com.stefansundin.sshremote.data.knownhost.KnownHostViewModel
import com.stefansundin.sshremote.data.knownhost.KnownHostViewModelFactory
import com.stefansundin.sshremote.data.settings.DeviceAuthSettings
import com.stefansundin.sshremote.data.settings.SettingsViewModel
import com.stefansundin.sshremote.data.settings.SettingsViewModelFactory
import com.stefansundin.sshremote.notification.NotificationController
import com.stefansundin.sshremote.ui.HardwareMenuKeyHandlerHost
import com.stefansundin.sshremote.ui.components.DeviceAuthOverlay
import com.stefansundin.sshremote.ui.screens.AdHocCommandScreen
import com.stefansundin.sshremote.ui.screens.AddIdentityScreen
import com.stefansundin.sshremote.ui.screens.EditHostScreen
import com.stefansundin.sshremote.ui.screens.EditRemoteControlScreen
import com.stefansundin.sshremote.ui.screens.HelpScreen
import com.stefansundin.sshremote.ui.screens.HostListScreen
import com.stefansundin.sshremote.ui.screens.IdentityListScreen
import com.stefansundin.sshremote.ui.screens.KnownHostListScreen
import com.stefansundin.sshremote.ui.screens.RemoteControlScreen
import com.stefansundin.sshremote.ui.screens.SettingsScreen
import com.stefansundin.sshremote.ui.theme.SSHRemoteTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

sealed class Screen(val route: String) {
    data object HostList : Screen("host_list")
    data object HostEdit : Screen("host_edit/{hostId}?scan={scan}&sshUri={sshUri}") {
        fun createRoute(hostId: String?, scan: Boolean = false, sshUri: String? = null): String {
            val encodedSshUri = Uri.encode(sshUri ?: "")
            return "host_edit/$hostId?scan=$scan&sshUri=$encodedSshUri"
        }
    }

    data object RemoteControl : Screen("remote_control/{hostId}/{initialPage}") {
        fun createRoute(hostId: String, initialPage: Int = 0) = "remote_control/$hostId/$initialPage"
    }

    data object EditRemoteControl : Screen("edit_remote_control/{hostId}/{initialPage}") {
        fun createRoute(hostId: String, initialPage: Int = 0) = "edit_remote_control/$hostId/$initialPage"
    }

    data object AdHocCommand : Screen("ad_hoc_command")
    data object Settings : Screen("settings")
    data object IdentityList : Screen("identity_list")
    data object KnownHostList : Screen("known_host_list")
    data object AddIdentity : Screen("add_identity?scan={scan}") {
        fun createRoute(scan: Boolean = false) = "add_identity?scan=$scan"
    }

    data object Help : Screen("help")
}

enum class Theme(@StringRes val labelRes: Int) {
    SYSTEM(R.string.theme_system),
    LIGHT(R.string.theme_light),
    DARK(R.string.theme_dark)
}

private enum class PendingShortcutConnectionState {
    NOT_REQUESTED,
    REQUESTED,
    STARTED,
}

private data class PendingShortcut(
    val hostId: String,
    val commandId: String? = null,
    val remoteControlKey: String? = null,
    val connectionState: PendingShortcutConnectionState = PendingShortcutConnectionState.NOT_REQUESTED,
) {
    val hasPayload: Boolean
        get() = commandId != null || remoteControlKey != null
}

private data class PendingShare(
    val text: String,
    val hostId: String,
    val connectionState: PendingShortcutConnectionState = PendingShortcutConnectionState.NOT_REQUESTED,
)

private fun NavController.safePopBackStack() {
    if (previousBackStackEntry != null) {
        popBackStack()
    }
}

class MainActivity : FragmentActivity(), HardwareMenuKeyHandlerHost {
    private val hardwareMenuKeyHandlers = linkedMapOf<Any, () -> Boolean>()

    override fun registerHardwareMenuKeyHandler(key: Any, handler: () -> Boolean) {
        hardwareMenuKeyHandlers[key] = handler
    }

    override fun unregisterHardwareMenuKeyHandler(key: Any) {
        hardwareMenuKeyHandlers.remove(key)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU && !isLocked.value) {
            val handled = hardwareMenuKeyHandlers.values.lastOrNull()?.invoke() == true
            if (handled) {
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private val cryptoManager = CryptoManager()

    private val sshRepository: SshRepository by lazy {
        val app = (application as SshRemoteApplication)
        app.sshRepository
    }

    private val hostViewModel: HostViewModel by viewModels {
        val app = (application as SshRemoteApplication)
        HostViewModelFactory(
            app.hostRepository,
            app.identityRepository,
            app.knownHostRepository,
            sshRepository,
            cryptoManager,
            app.settingsRepository,
            app.passwordDao,
            app.pendingVolumeRefreshTracker,
        )
    }

    private val settingsViewModel: SettingsViewModel by viewModels {
        val app = (application as SshRemoteApplication)
        SettingsViewModelFactory(
            app.settingsRepository,
            app.hostRepository,
            app.knownHostRepository,
            app.adHocCommandRepository,
        )
    }

    private val identityViewModel: IdentityViewModel by viewModels {
        val app = (application as SshRemoteApplication)
        IdentityViewModelFactory(
            app.identityRepository,
            cryptoManager,
        )
    }

    private val knownHostViewModel: KnownHostViewModel by viewModels {
        val app = (application as SshRemoteApplication)
        KnownHostViewModelFactory(app.knownHostRepository)
    }

    private val adHocCommandViewModel: AdHocCommandViewModel by viewModels {
        val app = (application as SshRemoteApplication)
        AdHocCommandViewModelFactory(app.adHocCommandRepository)
    }

    private var pendingShortcut = mutableStateOf<PendingShortcut?>(null)
    private var pendingShare = mutableStateOf<PendingShare?>(null)
    private var pendingSshUri = mutableStateOf<String?>(null)

    // A share that RouterActivity forwarded while locked before a host was chosen. It is handed back once unlocked.
    private var pendingRouterShare = mutableStateOf<Intent?>(null)

    // Device authentication state
    private var isLocked = mutableStateOf(false)
    private var authError = mutableStateOf<AuthenticationResult.Error?>(null)
    private var isAuthInProgress = false
    private var deviceAuthMethod: DeviceAuthMethod? = null
    private val deviceAuthGate get() = (application as SshRemoteApplication).deviceAuthGate
    private var authPromptJob: Job? = null
    private val authLauncher =
        registerForAuthenticationResult(
            object : AuthenticationResultCallback {
                override fun onAuthResult(result: AuthenticationResult) {
                    isAuthInProgress = false
                    if (isFinishing || isDestroyed) {
                        return
                    }

                    when (result) {
                        is AuthenticationResult.Success -> {
                            deviceAuthGate.onAuthenticated()
                            updateLockState()
                            NotificationController.refresh(this@MainActivity)
                        }

                        is AuthenticationResult.Error -> {
                            authError.value = result
                            if (result.errorCode == BiometricPrompt.ERROR_USER_CANCELED) {
                                moveTaskToBack(true)
                            }
                        }

                        is AuthenticationResult.CustomFallbackSelected -> {
                            moveTaskToBack(true)
                        }
                    }
                }

                override fun onAuthAttemptFailed() {
                    // Keep the prompt open and wait for final success or error callback.
                }
            },
        )

    private fun handleIntent(intent: Intent?, isRecreated: Boolean = false) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_VIEW && intent.data?.scheme.equals("ssh", ignoreCase = true)) {
            pendingSshUri.value = intent.dataString
            return
        }
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            val hostId = intent.getStringExtra(EXTRA_HOST_ID)
            if (hostId == null) {
                // After recreation the original intent may already have been forwarded to RouterActivity.
                if (!isRecreated) {
                    pendingRouterShare.value = Intent(intent)
                }
                return
            }
            pendingShare.value = PendingShare(text = text, hostId = hostId)
            return
        }
        if (intent.hasExtra(EXTRA_HOST_ID)) {
            val hostId = intent.getStringExtra(EXTRA_HOST_ID) ?: return
            pendingShortcut.value = PendingShortcut(
                hostId = hostId,
                commandId = intent.getStringExtra(EXTRA_COMMAND_ID),
                remoteControlKey = intent.getStringExtra(EXTRA_REMOTE_CONTROL_KEY),
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        splashScreen.setKeepOnScreenCondition {
            // Extend the splash screen until the theme and other settings have loaded, to avoid rendering the app using the wrong colors
            settingsViewModel.appearance.value == null
        }
        if (BuildConfig.DEBUG && savedInstanceState != null) {
            // Try to avoid activity recreation by adding to android:configChanges
            Log.w("MainActivity", "Activity recreated!")
        }
        enableEdgeToEdge()
        // Resolve the lock state before the first frame so locked content is never rendered.
        // The splash screen covers the (short) wait for the settings to load.
        runBlocking {
            val app = application as SshRemoteApplication
            val settings = app.settingsRepository.deviceAuthSettings.first()
            deviceAuthMethod = settings.method
            app.applyDeviceAuthSettings(settings)
            updateSecureFlag(settings)
        }
        updateLockState()
        handleIntent(intent, isRecreated = savedInstanceState != null)

        setContent {
            val appearance by settingsViewModel.appearance.collectAsState()
            val useDarkTheme = appearance?.isDarkTheme(systemIsDarkTheme = isSystemInDarkTheme())

            DisposableEffect(useDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) {
                        useDarkTheme ?: false
                    },
                    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) {
                        useDarkTheme ?: false
                    },
                )
                onDispose {}
            }

            val resolvedAppearance = appearance ?: run {
                return@setContent
            }

            SSHRemoteTheme(appearance = resolvedAppearance) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    val view = LocalView.current
                    val scope = rememberCoroutineScope()
                    val uiState by hostViewModel.uiState.collectAsState()
                    val navController = rememberNavController()
                    val currentBackStackEntry by navController.currentBackStackEntryAsState()
                    val currentRoute = currentBackStackEntry?.destination?.route
                    val app = LocalContext.current.applicationContext as SshRemoteApplication
                    var showBackupRestoredDialog by rememberSaveable { mutableStateOf(app.isRestoredFromBackup) }
                    val hosts by hostViewModel.allHosts.collectAsState()
                    val shareTargetEnabled by settingsViewModel.shareTargetEnabled.collectAsState()

                    LaunchedEffect(uiState.hostId, uiState.connectionStatus, currentRoute) {
                        app.activeConnectionTracker.update(
                            hostId = uiState.hostId,
                            connectionStatus = uiState.connectionStatus,
                            isEditingRemoteControl = currentRoute?.startsWith("edit_remote_control") == true,
                        )
                    }

                    // Auto-run a command after connecting via a home-screen shortcut.
                    LaunchedEffect(
                        uiState.connectionStatus,
                        uiState.hostId,
                        hosts,
                        pendingShortcut.value,
                        currentRoute,
                        isLocked.value,
                    ) {
                        if (isLocked.value) {
                            return@LaunchedEffect
                        }
                        val shortcut = pendingShortcut.value ?: return@LaunchedEffect
                        val allHosts = hosts ?: return@LaunchedEffect
                        if (shortcut.hasPayload && currentRoute?.startsWith("edit_remote_control") == true) {
                            pendingShortcut.value = null
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.shortcut_save_changes_before_using),
                                Toast.LENGTH_LONG,
                            ).show()
                            return@LaunchedEffect
                        }
                        if (
                            !shortcut.hasPayload ||
                            uiState.connectionStatus != ConnectionStatus.CONNECTED ||
                            uiState.hostId != shortcut.hostId
                        ) {
                            return@LaunchedEffect
                        }

                        val host = allHosts.find { it.id == shortcut.hostId }
                        if (host == null) {
                            pendingShortcut.value = null
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.shortcut_host_not_found),
                                Toast.LENGTH_SHORT,
                            ).show()
                            return@LaunchedEffect
                        }

                        when {
                            shortcut.commandId != null -> {
                                pendingShortcut.value = null
                                val command = host.commands.find { it.id == shortcut.commandId }
                                if (command != null) {
                                    val commandText = command.command
                                    if (!commandText.isNullOrBlank()) {
                                        scope.launch {
                                            Toast.makeText(
                                                this@MainActivity,
                                                R.string.executing_command,
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                            hostViewModel.runCommand(
                                                command = commandText,
                                                showOutput = command.showOutput,
                                                renderOutputAsMarkdown = command.renderOutputAsMarkdown,
                                                reuseShell = false,
                                            )
                                        }
                                    } else {
                                        Toast.makeText(
                                            this@MainActivity,
                                            getString(R.string.shortcut_command_not_found),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                } else {
                                    Toast.makeText(
                                        this@MainActivity,
                                        getString(R.string.shortcut_command_not_found),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }

                            shortcut.remoteControlKey != null -> {
                                pendingShortcut.value = null
                                try {
                                    val remoteKey = RemoteControlKey.valueOf(shortcut.remoteControlKey)
                                    when (val remoteCommand = host.remoteCommands?.get(remoteKey)) {
                                        null -> {
                                            Toast.makeText(
                                                this@MainActivity,
                                                getString(R.string.shortcut_command_not_found),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }

                                        else -> {
                                            if (remoteCommand.canAddRemoteShortcut()) {
                                                hostViewModel.runRemoteControlCommandWithResult(remoteKey)
                                            } else {
                                                Toast.makeText(
                                                    this@MainActivity,
                                                    getString(R.string.command_is_not_a_tap_command),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        }
                                    }
                                } catch (e: IllegalArgumentException) {
                                    Log.e(
                                        "MainActivity",
                                        "Invalid RemoteControlKey in shortcut: ${shortcut.remoteControlKey}",
                                        e,
                                    )
                                    Toast.makeText(
                                        this@MainActivity,
                                        getString(R.string.shortcut_remote_control_key_not_found),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        }
                    }

                    // Enable/disable the share target alias based on setting
                    LaunchedEffect(shareTargetEnabled) {
                        val componentName =
                            android.content.ComponentName(this@MainActivity, "com.stefansundin.sshremote.ShareTargetActivity")
                        val newState = if (shareTargetEnabled) {
                            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        } else {
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                        }
                        packageManager.setComponentEnabledSetting(componentName, newState, PackageManager.DONT_KILL_APP)
                    }


                    val onConnect = { host: Host ->
                        hostViewModel.disconnect()
                        val initialPage = host.startScreen.tabIndex
                        navController.navigate(Screen.RemoteControl.createRoute(host.id, initialPage)) {
                            popUpTo(Screen.HostList.route)
                        }
                    }

                    LaunchedEffect(
                        hosts,
                        pendingShortcut.value,
                        uiState.connectionStatus,
                        uiState.hostId,
                        isLocked.value,
                    ) {
                        if (isLocked.value) {
                            return@LaunchedEffect
                        }
                        val shortcut = pendingShortcut.value ?: return@LaunchedEffect
                        val allHosts = hosts ?: return@LaunchedEffect
                        val hostToConnect = allHosts.find { it.id == shortcut.hostId }

                        if (hostToConnect == null) {
                            pendingShortcut.value = null
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.shortcut_host_not_found),
                                Toast.LENGTH_SHORT,
                            ).show()
                            return@LaunchedEffect
                        }

                        val isSameConnectedHost =
                            uiState.connectionStatus == ConnectionStatus.CONNECTED && uiState.hostId == hostToConnect.id

                        if (isSameConnectedHost && !shortcut.hasPayload) {
                            pendingShortcut.value = null
                        } else if (!isSameConnectedHost && shortcut.connectionState == PendingShortcutConnectionState.NOT_REQUESTED) {
                            pendingShortcut.value =
                                shortcut.copy(connectionState = PendingShortcutConnectionState.REQUESTED)
                            onConnect(hostToConnect)
                        }
                    }

                    // Clear the pending shortcut after connection is started to avoid accidentally running a command when the user manually connects later
                    LaunchedEffect(pendingShortcut.value, uiState.connectionStatus, uiState.hostId, isLocked.value) {
                        if (isLocked.value) {
                            return@LaunchedEffect
                        }
                        val shortcut = pendingShortcut.value ?: return@LaunchedEffect
                        if (
                            shortcut.connectionState == PendingShortcutConnectionState.REQUESTED &&
                            uiState.hostId == shortcut.hostId &&
                            uiState.connectionStatus == ConnectionStatus.CONNECTING
                        ) {
                            pendingShortcut.value =
                                shortcut.copy(connectionState = PendingShortcutConnectionState.STARTED)
                            return@LaunchedEffect
                        }
                        if (
                            shortcut.connectionState == PendingShortcutConnectionState.STARTED &&
                            shortcut.hasPayload &&
                            uiState.hostId == shortcut.hostId &&
                            uiState.connectionStatus == ConnectionStatus.DISCONNECTED
                        ) {
                            pendingShortcut.value = null
                        }
                    }

                    // Handle incoming shared text – connect to target host if needed, then run share command.
                    LaunchedEffect(
                        hosts,
                        pendingShare.value,
                        uiState.connectionStatus,
                        uiState.hostId,
                        isLocked.value,
                    ) {
                        if (isLocked.value) {
                            return@LaunchedEffect
                        }
                        val share = pendingShare.value ?: return@LaunchedEffect
                        val allHosts = hosts ?: return@LaunchedEffect
                        val hostToConnect = allHosts.find { it.id == share.hostId }
                        if (hostToConnect == null) {
                            pendingShare.value = null
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.shortcut_host_not_found),
                                Toast.LENGTH_SHORT,
                            ).show()
                            return@LaunchedEffect
                        }
                        val isSameConnectedHost =
                            uiState.connectionStatus == ConnectionStatus.CONNECTED && uiState.hostId == hostToConnect.id
                        if (!isSameConnectedHost && share.connectionState == PendingShortcutConnectionState.NOT_REQUESTED) {
                            pendingShare.value = share.copy(connectionState = PendingShortcutConnectionState.REQUESTED)
                            onConnect(hostToConnect)
                        }
                    }

                    LaunchedEffect(
                        pendingShare.value,
                        uiState.connectionStatus,
                        uiState.hostId,
                        hosts,
                        isLocked.value,
                    ) {
                        if (isLocked.value) {
                            return@LaunchedEffect
                        }
                        val share = pendingShare.value ?: return@LaunchedEffect
                        if (uiState.connectionStatus != ConnectionStatus.CONNECTED || uiState.hostId != share.hostId) {
                            return@LaunchedEffect
                        }
                        val host = hosts?.find { it.id == share.hostId } ?: return@LaunchedEffect
                        val commandTemplate = host.resolveShareCommandTemplate()
                        pendingShare.value = null
                        if (commandTemplate?.hasTapCommand() == true) {
                            val command = commandTemplate.formatCommand(share.text)
                            scope.launch {
                                hostViewModel.runCommand(command, commandTemplate.showOutput, reuseShell = false)
                            }
                        }
                    }

                    LaunchedEffect(pendingShare.value, uiState.connectionStatus, uiState.hostId, isLocked.value) {
                        if (isLocked.value) {
                            return@LaunchedEffect
                        }
                        val share = pendingShare.value ?: return@LaunchedEffect
                        if (
                            share.connectionState == PendingShortcutConnectionState.REQUESTED &&
                            uiState.hostId == share.hostId &&
                            uiState.connectionStatus == ConnectionStatus.CONNECTING
                        ) {
                            pendingShare.value = share.copy(connectionState = PendingShortcutConnectionState.STARTED)
                            return@LaunchedEffect
                        }
                        if (
                            share.connectionState == PendingShortcutConnectionState.STARTED &&
                            uiState.hostId == share.hostId &&
                            uiState.connectionStatus == ConnectionStatus.DISCONNECTED
                        ) {
                            pendingShare.value = null
                        }
                    }

                    LaunchedEffect(pendingRouterShare.value, isLocked.value) {
                        if (isLocked.value) {
                            return@LaunchedEffect
                        }
                        val shareIntent = pendingRouterShare.value ?: return@LaunchedEffect
                        pendingRouterShare.value = null
                        startActivity(
                            Intent(this@MainActivity, RouterActivity::class.java).apply {
                                action = shareIntent.action
                                type = shareIntent.type
                                putExtras(shareIntent)
                            },
                        )
                    }

                    LaunchedEffect(pendingSshUri.value, isLocked.value) {
                        if (isLocked.value) {
                            return@LaunchedEffect
                        }
                        val sshUri = pendingSshUri.value ?: return@LaunchedEffect
                        pendingSshUri.value = null
                        navController.navigate(Screen.HostEdit.createRoute(hostId = null, sshUri = sshUri))
                    }

                    if (showBackupRestoredDialog && !isLocked.value) {
                        AlertDialog(
                            title = { Text(stringResource(R.string.restored_from_backup_title)) },
                            text = { Text(stringResource(R.string.restored_from_backup_text)) },
                            properties = DialogProperties(dismissOnClickOutside = false),
                            onDismissRequest = {
                                showBackupRestoredDialog = false
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        view.playSoundEffect(SoundEffectConstants.CLICK)
                                        showBackupRestoredDialog = false
                                    },
                                ) {
                                    Text(stringResource(R.string.ok))
                                }
                            },
                        )
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = Screen.HostList.route,
                            // Keep hardware keys and accessibility services away from the content while locked.
                            modifier = if (isLocked.value) {
                                Modifier
                                    .focusProperties { canFocus = false }
                                    .clearAndSetSemantics {}
                            } else {
                                Modifier
                            },
                            enterTransition = { EnterTransition.None },
                            exitTransition = { ExitTransition.None },
                        ) {
                            composable(Screen.HostList.route) {
                                HostListScreen(
                                    hosts = hosts,
                                    onConnectClicked = onConnect,
                                    onAdd = { openQrScanner ->
                                        navController.navigate(Screen.HostEdit.createRoute(null, scan = openQrScanner))
                                    },
                                    onEdit = { host ->
                                        navController.navigate(Screen.HostEdit.createRoute(host.id))
                                    },
                                    onClone = { host ->
                                        hostViewModel.cloneHost(host) { newHostId ->
                                            navController.navigate(Screen.HostEdit.createRoute(newHostId))
                                        }
                                    },
                                    onCreateShortcut = { host ->
                                        createShortcut(this@MainActivity, host)
                                    },
                                    onDelete = { host -> hostViewModel.delete(host) },
                                    onUndoDelete = { hostViewModel.undoDelete() },
                                    onSettings = {
                                        navController.navigate(Screen.Settings.route)
                                    },
                                    onHelp = {
                                        navController.navigate(Screen.Help.route)
                                    },
                                )
                            }

                            composable(
                                Screen.HostEdit.route,
                                arguments = listOf(
                                    navArgument("hostId") { type = NavType.StringType; nullable = true },
                                    navArgument("scan") { type = NavType.BoolType; defaultValue = false },
                                    navArgument("sshUri") {
                                        type = NavType.StringType; nullable = true; defaultValue = null
                                    },
                                ),
                            ) { backStackEntry ->
                                val hostId = backStackEntry.arguments?.getString("hostId")
                                val scan = backStackEntry.arguments?.getBoolean("scan") ?: false
                                val sshUri = backStackEntry.arguments?.getString("sshUri")
                                val host = hosts?.find { it.id == hostId }
                                val identities by identityViewModel.identities.collectAsState()
                                EditHostScreen(
                                    host = host,
                                    sshUri = sshUri,
                                    identities = identities,
                                    allUsers = hosts?.map { it.user } ?: emptyList(),
                                    onSave = { newHost, password ->
                                        scope.launch {
                                            hostViewModel.saveHost(newHost, password)
                                            navController.safePopBackStack()
                                        }
                                    },
                                    onNavigateUp = {
                                        navController.safePopBackStack()
                                    },
                                    hostViewModel = hostViewModel,
                                    settingsViewModel = settingsViewModel,
                                    scanQrCodeOnStart = scan,
                                )
                            }

                            composable(
                                Screen.RemoteControl.route,
                                arguments = listOf(
                                    navArgument("hostId") { type = NavType.StringType },
                                    navArgument("initialPage") { type = NavType.IntType },
                                ),
                            ) { backStackEntry ->
                                val hostId = backStackEntry.arguments?.getString("hostId")
                                val initialPage = backStackEntry.arguments?.getInt("initialPage")!!
                                val host = hosts?.find { it.id == hostId }
                                if (host != null) {
                                    RemoteControlScreen(
                                        host = host,
                                        uiState = uiState,
                                        identityViewModel = identityViewModel,
                                        hostViewModel = hostViewModel,
                                        sshRepository = sshRepository,
                                        onMouseMove = { dx, dy, template ->
                                            hostViewModel.onMouseMove(
                                                dx,
                                                dy,
                                                template,
                                            )
                                        },
                                        onMousePan = { dx, dy -> hostViewModel.onMousePan(dx, dy) },
                                        onDisconnect = {
                                            hostViewModel.disconnect()
                                            navController.safePopBackStack()
                                        },
                                        onAdHocCommandClicked = { navController.navigate(Screen.AdHocCommand.route) },
                                        onEditRemoteControlClicked = { page ->
                                            navController.navigate(
                                                Screen.EditRemoteControl.createRoute(
                                                    host.id,
                                                    page,
                                                ),
                                            )
                                        },
                                        onHelpClicked = { navController.navigate(Screen.Help.route) },
                                        onClearError = { hostViewModel.clearError() },
                                        initialPage = initialPage,
                                        settingsViewModel = settingsViewModel,
                                    )
                                } else {
                                    if (hosts == null) {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            CircularProgressIndicator()
                                        }
                                    } else {
                                        LaunchedEffect(Unit) {
                                            navController.safePopBackStack()
                                        }
                                    }
                                }
                            }

                            composable(
                                Screen.EditRemoteControl.route,
                                arguments = listOf(
                                    navArgument("hostId") { type = NavType.StringType },
                                    navArgument("initialPage") { type = NavType.IntType },
                                ),
                            ) { backStackEntry ->
                                val hostId = backStackEntry.arguments?.getString("hostId")
                                val initialPage = backStackEntry.arguments?.getInt("initialPage")!!
                                val host = hosts?.find { it.id == hostId }

                                if (host != null) {
                                    EditRemoteControlScreen(
                                        host = host,
                                        onSave = { remoteCommands, commands, shareInBackground, smartVolume, navigateBack, currentPage ->
                                            scope.launch {
                                                val updatedHost = host.copy(
                                                    remoteCommands = remoteCommands,
                                                    commands = commands,
                                                    shareInBackground = shareInBackground,
                                                    smartVolume = smartVolume,
                                                )
                                                hostViewModel.upsert(updatedHost)
                                                if (navigateBack) {
                                                    navController.navigate(
                                                        Screen.RemoteControl.createRoute(
                                                            host.id,
                                                            currentPage,
                                                        ),
                                                    ) {
                                                        popUpTo(Screen.RemoteControl.route) { inclusive = true }
                                                    }
                                                }
                                            }
                                        },
                                        onNavigateBack = { currentPage ->
                                            navController.navigate(
                                                Screen.RemoteControl.createRoute(
                                                    host.id,
                                                    currentPage,
                                                ),
                                            ) {
                                                popUpTo(Screen.RemoteControl.route) { inclusive = true }
                                            }
                                        },
                                        onSetAsDefaultScreen = { startScreen ->
                                            scope.launch {
                                                hostViewModel.updateStartScreen(host.id, startScreen)
                                            }
                                        },
                                        onTestSmartVolumeSettings = {
                                            scope.launch {
                                                val volume = hostViewModel.readVolume()
                                                val message = if (volume == null) {
                                                    getString(R.string.error_reading_volume)
                                                } else {
                                                    getString(R.string.volume_format, volume)
                                                }
                                                Toast.makeText(
                                                    this@MainActivity,
                                                    message,
                                                    Toast.LENGTH_SHORT,
                                                )
                                                    .show()
                                            }
                                        },
                                        onAddCommandShortcut = { shortcutHost, commandId, shortcutLabel, runInBackground ->
                                            createCommandShortcut(
                                                this@MainActivity,
                                                shortcutHost,
                                                commandId,
                                                shortcutLabel,
                                                runInBackground,
                                            )
                                        },
                                        onAddRemoteCommandShortcut = { shortcutHost, key ->
                                            createRemoteCommandShortcut(this@MainActivity, shortcutHost, key)
                                        },
                                        shareTargetEnabled = shareTargetEnabled,
                                        initialPage = initialPage,
                                    )
                                } else {
                                    LaunchedEffect(Unit) {
                                        navController.safePopBackStack()
                                    }
                                }
                            }

                            composable(Screen.AdHocCommand.route) {
                                val adHocCommands by adHocCommandViewModel.adHocCommands.collectAsState()
                                AdHocCommandScreen(
                                    uiState = uiState,
                                    commands = adHocCommands,
                                    onExecuteCommand = { command, popUpToPrevious ->
                                        scope.launch {
                                            adHocCommandViewModel.addAdHocCommand(command)
                                            hostViewModel.runCommand(command, showOutput = true, reuseShell = false)
                                            if (popUpToPrevious) {
                                                navController.safePopBackStack()
                                            }
                                        }
                                    },
                                    onDeleteCommand = { adHocCommandViewModel.deleteAdHocCommand(it) },
                                    onClearHistory = { adHocCommandViewModel.clearAdHocCommands() },
                                    onNavigateUp = { navController.safePopBackStack() },
                                    onClearCommandOutput = { hostViewModel.clearCommandOutput() },
                                )
                            }

                            composable(Screen.Settings.route) {
                                SettingsScreen(
                                    settingsViewModel = settingsViewModel,
                                    onNavigateToIdentityList = { navController.navigate(Screen.IdentityList.route) },
                                    onNavigateToKnownHostList = { navController.navigate(Screen.KnownHostList.route) },
                                    onNavigateUp = {
                                        navController.safePopBackStack()
                                    },
                                )
                            }

                            composable(Screen.IdentityList.route) {
                                IdentityListScreen(
                                    cryptoManager = cryptoManager,
                                    identityViewModel = identityViewModel,
                                    onNavigateToAddIdentity = { openQrScanner ->
                                        navController.navigate(Screen.AddIdentity.createRoute(openQrScanner))
                                    },
                                    onNavigateUp = {
                                        navController.safePopBackStack()
                                    },
                                    onDelete = { identity -> identityViewModel.delete(identity) },
                                    onRename = { identity, newName -> identityViewModel.rename(identity, newName) },
                                    onAttachCertificate = { identity, cert ->
                                        identityViewModel.attachCertificate(
                                            identity,
                                            cert,
                                        )
                                    },
                                    onDeleteCertificate = { identity -> identityViewModel.deleteCertificate(identity) },
                                    onUndoDelete = { identityViewModel.undoDelete() },
                                )
                            }

                            composable(Screen.KnownHostList.route) {
                                KnownHostListScreen(
                                    knownHostViewModel = knownHostViewModel,
                                    onNavigateUp = { navController.safePopBackStack() },
                                )
                            }

                            composable(
                                Screen.AddIdentity.route,
                                arguments = listOf(
                                    navArgument("scan") { type = NavType.BoolType; defaultValue = false },
                                ),
                            ) { backStackEntry ->
                                val scan = backStackEntry.arguments?.getBoolean("scan") ?: false
                                AddIdentityScreen(
                                    onKeysSaved = { keys ->
                                        keys.forEach { key ->
                                            identityViewModel.insert(
                                                name = key.name,
                                                privateKey = key.privateKey,
                                                certificate = key.certificate,
                                            )
                                        }
                                        navController.safePopBackStack()
                                    },
                                    onKeyGenerated = { name, type, size, comment ->
                                        identityViewModel.generateAndInsert(name, type, size, comment)
                                        navController.safePopBackStack()
                                    },
                                    onNavigateUp = { navController.safePopBackStack() },
                                    scanQrCodeOnStart = scan,
                                )
                            }

                            composable(Screen.Help.route) {
                                HelpScreen(
                                    onNavigateUp = { navController.safePopBackStack() },
                                )
                            }
                        }

                        if (isLocked.value) {
                            // A dialog window is used so that it is drawn above any dialogs that are open in the content.
                            Dialog(
                                onDismissRequest = { moveTaskToBack(true) },
                                properties = DialogProperties(
                                    dismissOnClickOutside = false,
                                    usePlatformDefaultWidth = false,
                                    decorFitsSystemWindows = false,
                                ),
                            ) {
                                DeviceAuthOverlay(authError.value) {
                                    resolveAndPromptForAuthIfNeeded()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_VIEW && intent.data?.scheme.equals("ssh", ignoreCase = true)) {
            handleIntent(intent)
            return
        }
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            handleIntent(intent)
            return
        }
        if (intent.hasExtra(EXTRA_HOST_ID)) {
            val hostId = intent.getStringExtra(EXTRA_HOST_ID)
            val uiState = hostViewModel.uiState.value
            val hasCommandPayload = intent.hasExtra(EXTRA_COMMAND_ID) || intent.hasExtra(EXTRA_REMOTE_CONTROL_KEY)
            if (uiState.connectionStatus == ConnectionStatus.CONNECTED && uiState.hostId == hostId && !hasCommandPayload) {
                return
            }
            handleIntent(intent)
        }
    }

    override fun onStart() {
        super.onStart()
        updateLockState()
    }

    override fun onResume() {
        super.onResume()
        deviceAuthGate.cancelExternalActivityBypass()
        NotificationController.cancelLockRefresh(this)
        val app = (application as SshRemoteApplication)
        app.pendingVolumeRefreshTracker.setAppActive(true)
        // Only prompt automatically if the user has not just dismissed or failed a prompt, to avoid nagging.
        // A prompt canceled by the system (e.g. the user pressed Home while it was showing) is not a user decision.
        val error = authError.value
        if (error == null || error.errorCode == BiometricPrompt.ERROR_CANCELED) {
            resolveAndPromptForAuthIfNeeded()
        }
    }

    override fun onPause() {
        authPromptJob?.cancel()
        authPromptJob = null
        val app = (application as SshRemoteApplication)
        app.pendingVolumeRefreshTracker.setAppActive(false)
        super.onPause()
    }

    override fun onStop() {
        if (!isChangingConfigurations) {
            authError.value = null
            deviceAuthGate.onBackgrounded()
            updateLockState()
            NotificationController.refresh(this)
            scheduleAuthNotificationRefreshAtLockTime()
        }
        super.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        authPromptJob?.cancel()
        authPromptJob = null
        if (!isChangingConfigurations) {
            NotificationController.cancelLockRefresh(this)
        }
        NotificationController.stop(this)
        val app = (application as SshRemoteApplication)
        if (!isChangingConfigurations) {
            app.activeConnectionTracker.reset()
        }
    }

    private fun resolveAndPromptForAuthIfNeeded() {
        authPromptJob?.cancel()
        authPromptJob = lifecycleScope.launch {
            val app = application as SshRemoteApplication
            app.settingsRepository.deviceAuthSettings.collectLatest { settings ->
                deviceAuthMethod = settings.method
                app.applyDeviceAuthSettings(settings)
                updateSecureFlag(settings)
                promptForAuthIfNeeded()
            }
        }
    }

    private fun promptForAuthIfNeeded() {
        val method = deviceAuthMethod ?: return
        if (isAuthInProgress) {
            return
        }
        val needsAuth = deviceAuthGate.onForegrounded()
        updateLockState()
        NotificationController.refresh(this)
        if (!needsAuth) {
            return
        }

        // There is intentionally no escape hatch if the chosen method becomes unavailable (e.g. the screen lock is removed).
        // The user has to restore it, otherwise anyone could bypass the lock.
        isAuthInProgress = true
        authError.value = null
        val title = getString(R.string.authentication_request_title)
        val authenticationRequest = method.createAuthenticationRequest(title)
        authLauncher.launch(authenticationRequest)
    }

    // With "immediately" the app locks as soon as it is backgrounded, so also hide it from screenshots and Recents.
    private fun updateSecureFlag(settings: DeviceAuthSettings) {
        if (settings.enabled && settings.lockAfterSeconds == 0) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun updateLockState() {
        isLocked.value = deviceAuthGate.isLocked()
        if (!isLocked.value) {
            // Don't let a stale error suppress the automatic prompt the next time the app locks.
            authError.value = null
        }
    }

    private fun scheduleAuthNotificationRefreshAtLockTime() {
        val delayMs = deviceAuthGate.millisUntilLock()
        if (delayMs == null) {
            NotificationController.cancelLockRefresh(this)
            return
        }
        NotificationController.scheduleLockRefresh(this, delayMs)
    }

    private fun createShortcut(context: Context, host: Host) {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            putExtra(EXTRA_HOST_ID, host.id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val shortcutInfo = ShortcutInfoCompat.Builder(context, "host_${host.id}")
            .setShortLabel(host.displayName)
            .setLongLabel(getString(R.string.connect_to_host, host.displayName))
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(intent)
            .build()

        ShortcutManagerCompat.requestPinShortcut(context, shortcutInfo, null)
    }

    private fun createCommandShortcut(
        context: Context,
        host: Host,
        commandId: String,
        shortcutLabel: String,
        runInBackground: Boolean,
    ) {
        val intent = Intent(context, RouterActivity::class.java).apply {
            action = "com.stefansundin.sshremote.action.RUN_COMMAND_SHORTCUT"
            putExtra(EXTRA_HOST_ID, host.id)
            putExtra(EXTRA_COMMAND_ID, commandId)
            putExtra(EXTRA_RUN_IN_BACKGROUND, runInBackground)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val shortcutInfo = ShortcutInfoCompat.Builder(context, "command_${host.id}_$commandId")
            .setShortLabel(shortcutLabel)
            .setLongLabel(shortcutLabel)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(intent)
            .build()

        ShortcutManagerCompat.requestPinShortcut(context, shortcutInfo, null)
    }

    private fun createRemoteCommandShortcut(context: Context, host: Host, key: RemoteControlKey) {
        val command = host.remoteCommands?.get(key)
        val commandLabel = command?.name ?: getString(key.titleRes)
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            putExtra(EXTRA_HOST_ID, host.id)
            putExtra(EXTRA_REMOTE_CONTROL_KEY, key.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val shortcutInfo = ShortcutInfoCompat.Builder(context, "remote_command_${host.id}_${key.name}")
            .setShortLabel(getString(R.string.run_command_on_host_short, commandLabel, host.displayName))
            .setLongLabel(getString(R.string.run_command_on_host_long, commandLabel, host.displayName))
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(intent)
            .build()

        ShortcutManagerCompat.requestPinShortcut(context, shortcutInfo, null)
    }
}
