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

package com.stefansundin.sshremote.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.SoundEffectConstants
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.stefansundin.sshremote.BuildConfig
import com.stefansundin.sshremote.DeviceAuthGate
import com.stefansundin.sshremote.DeviceAuthMethod
import com.stefansundin.sshremote.HapticFeedback
import com.stefansundin.sshremote.R
import com.stefansundin.sshremote.SshRemoteApplication
import com.stefansundin.sshremote.Theme
import com.stefansundin.sshremote.data.settings.AppearanceSettings
import com.stefansundin.sshremote.data.settings.ISettingsViewModel
import com.stefansundin.sshremote.data.settings.ImportException
import com.stefansundin.sshremote.data.settings.ImportPreview
import com.stefansundin.sshremote.data.settings.ImportStrategy
import com.stefansundin.sshremote.data.settings.SettingsEvent
import com.stefansundin.sshremote.ui.components.ColorSettingDialog
import com.stefansundin.sshremote.ui.components.DeviceAuthLockAfterDialog
import com.stefansundin.sshremote.ui.components.DeviceAuthMethodDialog
import com.stefansundin.sshremote.ui.components.HapticFeedbackSettingDialog
import com.stefansundin.sshremote.ui.components.QrCodeDialog
import com.stefansundin.sshremote.ui.components.ScrollbarContainer
import com.stefansundin.sshremote.ui.components.ThemeSettingDialog
import com.stefansundin.sshremote.ui.components.label
import com.stefansundin.sshremote.ui.theme.AppDimens
import com.stefansundin.sshremote.ui.theme.SSHRemoteTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 24.dp, bottom = 8.dp),
    )
    content()
}

@Composable
private fun SettingsItem(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val view = LocalView.current
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    val subtitleColor = if (enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    }

    Row(
        modifier = modifier
            .then(
                if (onClick != null && enabled) {
                    Modifier.clickable(
                        onClick = {
                            view.playSoundEffect(SoundEffectConstants.CLICK)
                            onClick()
                        },
                    )
                } else {
                    Modifier
                },
            )
            .padding(vertical = 12.dp, horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = contentColor,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = subtitleColor,
            )
        }
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = subtitleColor,
                modifier = Modifier.padding(start = 16.dp),
            )
        }
    }
}

@Composable
private fun SettingsSwitchItem(
    title: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    val view = LocalView.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable {
                view.playSoundEffect(SoundEffectConstants.CLICK)
                onCheckedChange(!checked)
            }
            .padding(vertical = 12.dp, horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 16.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun ImportSettingsDialog(
    hostCount: Int,
    conflictingHostCount: Int,
    canReplaceExistingHosts: Boolean,
    onDismissRequest: () -> Unit,
    onImport: (ImportStrategy) -> Unit,
) {
    val resources = LocalResources.current
    val view = LocalView.current
    val showConflictOptions = conflictingHostCount > 0

    AlertDialog(
        title = { Text(stringResource(R.string.import_settings_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (hostCount > 0) {
                    Text(
                        resources.getQuantityString(
                            R.plurals.import_settings_hosts_to_import,
                            hostCount,
                            hostCount,
                        ),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
                when {
                    hostCount == 0 -> {
                        Text(stringResource(R.string.import_settings_no_hosts_text))
                    }

                    showConflictOptions -> {
                        Text(
                            resources.getQuantityString(
                                R.plurals.import_settings_conflicting_hosts,
                                conflictingHostCount,
                                conflictingHostCount,
                            ),
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(stringResource(R.string.import_settings_merge_explanation))
                    }

                    canReplaceExistingHosts -> {
                        Text(stringResource(R.string.import_settings_no_conflicts_text))
                    }
                }

                if (canReplaceExistingHosts) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(stringResource(R.string.import_settings_replace_text))
                }
            }
        },
        properties = DialogProperties(dismissOnClickOutside = false),
        onDismissRequest = onDismissRequest,
        confirmButton = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showConflictOptions) {
                    TextButton(
                        onClick = {
                            view.playSoundEffect(SoundEffectConstants.CLICK)
                            onImport(ImportStrategy.Upsert)
                        },
                    ) {
                        Text(stringResource(R.string.merge))
                    }
                    TextButton(
                        onClick = {
                            view.playSoundEffect(SoundEffectConstants.CLICK)
                            onImport(ImportStrategy.Duplicate)
                        },
                    ) {
                        Text(stringResource(R.string.duplicate))
                    }
                    TextButton(
                        onClick = {
                            view.playSoundEffect(SoundEffectConstants.CLICK)
                            onImport(ImportStrategy.Replace)
                        },
                    ) {
                        Text(stringResource(R.string.replace))
                    }
                } else {
                    TextButton(
                        onClick = {
                            view.playSoundEffect(SoundEffectConstants.CLICK)
                            onImport(ImportStrategy.Upsert)
                        },
                    ) {
                        Text(stringResource(R.string.tab_import))
                    }
                    if (canReplaceExistingHosts) {
                        TextButton(
                            onClick = {
                                view.playSoundEffect(SoundEffectConstants.CLICK)
                                onImport(ImportStrategy.Replace)
                            },
                        ) {
                            Text(stringResource(R.string.replace))
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    view.playSoundEffect(SoundEffectConstants.CLICK)
                    onDismissRequest()
                },
            ) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

val ColorSaver = Saver<Color?, Int>(
    save = { it?.toArgb() ?: 0 },
    restore = { if (it != 0) Color(it) else null },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settingsViewModel: ISettingsViewModel,
    onNavigateUp: () -> Unit,
    onNavigateToIdentityList: () -> Unit,
    onNavigateToKnownHostList: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as? SshRemoteApplication
    val resources = LocalResources.current
    val view = LocalView.current
    val coroutineScope = rememberCoroutineScope()

    val savedTheme by settingsViewModel.theme.collectAsState()
    var previewTheme by rememberSaveable { mutableStateOf(savedTheme) }
    val useDynamicColors by settingsViewModel.useDynamicColors.collectAsState()
    var previewUseDynamicColors by rememberSaveable { mutableStateOf(useDynamicColors) }
    val backgroundColor by settingsViewModel.backgroundColor.collectAsState()
    var previewBackgroundColor by rememberSaveable(stateSaver = ColorSaver) { mutableStateOf(backgroundColor) }
    val primaryColor by settingsViewModel.primaryColor.collectAsState()
    var previewPrimaryColor by rememberSaveable(stateSaver = ColorSaver) { mutableStateOf(primaryColor) }
    val onPrimaryColor by settingsViewModel.onPrimaryColor.collectAsState()
    var previewOnPrimaryColor by rememberSaveable(stateSaver = ColorSaver) { mutableStateOf(onPrimaryColor) }
    val verticalScrollState = rememberScrollState()

    var showThemeDialog by rememberSaveable { mutableStateOf(false) }
    var showColorDialog by rememberSaveable { mutableStateOf(false) }
    val hapticFeedback by settingsViewModel.hapticFeedback.collectAsState()
    var showHapticFeedbackDialog by rememberSaveable { mutableStateOf(false) }
    var showDeviceAuthMethodDialog by rememberSaveable { mutableStateOf(false) }
    var showDeviceAuthLockAfterDialog by rememberSaveable { mutableStateOf(false) }
    var showDeviceAuthNotConfiguredDialog by rememberSaveable { mutableStateOf(false) }
    var importUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var importJson by rememberSaveable { mutableStateOf<String?>(null) }
    var importHostCount by rememberSaveable { mutableStateOf<Int?>(null) }
    var importConflictingHostCount by rememberSaveable { mutableStateOf<Int?>(null) }
    var exportJson by rememberSaveable { mutableStateOf<String?>(null) }
    val keepScreenOn by settingsViewModel.keepScreenOn.collectAsState()
    val showWhenLocked by settingsViewModel.showWhenLocked.collectAsState()
    val notificationsEnabled by settingsViewModel.notificationsEnabled.collectAsState()
    val strictHostKeyChecking by settingsViewModel.strictHostKeyChecking.collectAsState()
    val allowPasswordPrompting by settingsViewModel.allowPasswordPrompting.collectAsState()
    val reuseShell by settingsViewModel.reuseShell.collectAsState()
    val deviceAuthEnabled by settingsViewModel.deviceAuthEnabled.collectAsState()
    val deviceAuthMethod by settingsViewModel.deviceAuthMethod.collectAsState()
    val deviceAuthLockAfterSeconds by settingsViewModel.deviceAuthLockAfterSeconds.collectAsState()
    val shareTargetEnabled by settingsViewModel.shareTargetEnabled.collectAsState()
    val hasHosts by settingsViewModel.hasHosts.collectAsState()
    val requestPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { isGranted: Boolean ->
        if (isGranted) {
            settingsViewModel.setNotificationsEnabled(true)
        } else {
            Toast.makeText(context, R.string.permission_denied, Toast.LENGTH_SHORT).show()
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
        onResult = { uri ->
            uri?.let {
                settingsViewModel.exportSettings(context, uri)
            }
        },
    )

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            uri?.let {
                coroutineScope.launch {
                    try {
                        val preview = settingsViewModel.previewImport(context, it)
                        importUri = it
                        importJson = null
                        importHostCount = preview.hostCount
                        importConflictingHostCount = preview.conflictingHostCount
                    } catch (e: ImportException) {
                        Toast.makeText(context, e.message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        },
    )

    val qrScanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        if (result.contents != null) {
            coroutineScope.launch {
                try {
                    val preview = settingsViewModel.previewImport(context, result.contents)
                    importUri = null
                    importJson = result.contents
                    importHostCount = preview.hostCount
                    importConflictingHostCount = preview.conflictingHostCount
                } catch (e: ImportException) {
                    Toast.makeText(context, e.message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val uriHandler = LocalUriHandler.current

    // Required to react to theme changes when importing settings
    LaunchedEffect(savedTheme, useDynamicColors, backgroundColor, primaryColor, onPrimaryColor) {
        previewTheme = savedTheme
        previewUseDynamicColors = useDynamicColors
        previewBackgroundColor = backgroundColor
        previewPrimaryColor = primaryColor
        previewOnPrimaryColor = onPrimaryColor
    }

    LaunchedEffect(Unit) {
        settingsViewModel.eventFlow.collectLatest { event ->
            when (event) {
                is SettingsEvent.ImportSuccess -> {
                    val message = resources.getQuantityString(
                        R.plurals.successfully_imported_hosts,
                        event.count,
                        event.count,
                    )
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }

                is SettingsEvent.ImportError -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                }

                is SettingsEvent.RequestPostNotificationsPermission -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
        }
    }

    val pendingImportHostCount = importHostCount
    val pendingImportConflictingHostCount = importConflictingHostCount
    if (pendingImportHostCount != null && pendingImportConflictingHostCount != null) {
        val dismissPendingImport = {
            importUri = null
            importJson = null
            importHostCount = null
            importConflictingHostCount = null
        }

        importUri?.let { uri ->
            ImportSettingsDialog(
                hostCount = pendingImportHostCount,
                conflictingHostCount = pendingImportConflictingHostCount,
                canReplaceExistingHosts = hasHosts,
                onDismissRequest = dismissPendingImport,
                onImport = { strategy ->
                    settingsViewModel.importSettings(context, uri, strategy)
                    dismissPendingImport()
                },
            )
        }

        importJson?.let { json ->
            ImportSettingsDialog(
                hostCount = pendingImportHostCount,
                conflictingHostCount = pendingImportConflictingHostCount,
                canReplaceExistingHosts = hasHosts,
                onDismissRequest = dismissPendingImport,
                onImport = { strategy ->
                    settingsViewModel.importSettings(context, json, strategy)
                    dismissPendingImport()
                },
            )
        }
    }

    val exportSettingsTooLargeForQrMsg = stringResource(R.string.export_settings_too_large_for_qr)
    exportJson?.let { json ->
        QrCodeDialog(
            qrCodeString = json,
            title = stringResource(R.string.scan_qr_code_to_import_settings),
            onDismissRequest = { exportJson = null },
            onError = {
                exportJson = null
                Toast.makeText(
                    context,
                    exportSettingsTooLargeForQrMsg,
                    Toast.LENGTH_LONG,
                ).show()
            },
        )
    }

    SSHRemoteTheme(
        previewTheme,
        previewUseDynamicColors,
        {
            var scheme = this
            if (previewBackgroundColor != null) {
                scheme = scheme.copy(
                    background = previewBackgroundColor!!,
                    surface = previewBackgroundColor!!,
                )
            }
            if (previewPrimaryColor != null) {
                scheme = scheme.copy(primary = previewPrimaryColor!!)
            }
            if (previewOnPrimaryColor != null) {
                scheme = scheme.copy(onPrimary = previewOnPrimaryColor!!)
            }
            scheme
        },
    ) {
        if (showThemeDialog) {
            ThemeSettingDialog(
                currentTheme = previewTheme,
                onThemeSelected = { newTheme ->
                    previewTheme = newTheme
                },
                onConfirm = {
                    settingsViewModel.setTheme(previewTheme)
                    showThemeDialog = false
                },
                onDismiss = {
                    previewTheme = savedTheme
                    showThemeDialog = false
                },
            )
        }

        if (showColorDialog) {
            ColorSettingDialog(
                useDynamicColors = previewUseDynamicColors,
                onUseDynamicColorsChange = { previewUseDynamicColors = it },
                backgroundColor = previewBackgroundColor,
                onBackgroundColorChange = { previewBackgroundColor = it },
                primaryColor = previewPrimaryColor,
                onPrimaryColorChange = { previewPrimaryColor = it },
                onPrimaryColorColor = previewOnPrimaryColor,
                onOnPrimaryColorChange = { previewOnPrimaryColor = it },
                onConfirm = {
                    settingsViewModel.setUseDynamicColors(previewUseDynamicColors)
                    settingsViewModel.setBackgroundColor(previewBackgroundColor)
                    settingsViewModel.setPrimaryColor(previewPrimaryColor)
                    settingsViewModel.setOnPrimaryColor(previewOnPrimaryColor)
                    showColorDialog = false
                },
                onDismiss = {
                    previewUseDynamicColors = useDynamicColors
                    previewBackgroundColor = backgroundColor
                    previewPrimaryColor = primaryColor
                    previewOnPrimaryColor = onPrimaryColor
                    showColorDialog = false
                },
            )
        }

        if (showHapticFeedbackDialog) {
            HapticFeedbackSettingDialog(
                currentValue = hapticFeedback,
                onConfirm = {
                    settingsViewModel.setHapticFeedback(it)
                    showHapticFeedbackDialog = false
                },
                onDismiss = {
                    showHapticFeedbackDialog = false
                },
            )
        }

        if (showDeviceAuthNotConfiguredDialog) {
            AlertDialog(
                title = { Text(stringResource(R.string.require_device_authentication)) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(stringResource(R.string.authentication_not_configured))
                    }
                },
                onDismissRequest = { showDeviceAuthNotConfiguredDialog = false },
                confirmButton = {
                    Button(
                        onClick = {
                            view.playSoundEffect(SoundEffectConstants.CLICK)
                            showDeviceAuthNotConfiguredDialog = false
                            val action = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                Settings.ACTION_BIOMETRIC_ENROLL
                            } else {
                                Settings.ACTION_SECURITY_SETTINGS
                            }
                            try {
                                context.startActivity(Intent(action))
                            } catch (err: ActivityNotFoundException) {
                                val message = err.message ?: "Error: Activity not found"
                                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                            }
                        },
                    ) {
                        Text(stringResource(R.string.open_settings))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            view.playSoundEffect(SoundEffectConstants.CLICK)
                            showDeviceAuthNotConfiguredDialog = false
                        },
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }

        if (showDeviceAuthMethodDialog) {
            DeviceAuthMethodDialog(
                currentValue = deviceAuthMethod,
                onConfirm = {
                    settingsViewModel.setDeviceAuthMethod(it)
                    showDeviceAuthMethodDialog = false
                },
                onDismiss = {
                    showDeviceAuthMethodDialog = false
                },
            )
        }

        if (showDeviceAuthLockAfterDialog) {
            DeviceAuthLockAfterDialog(
                currentValue = deviceAuthLockAfterSeconds,
                onConfirm = {
                    settingsViewModel.setDeviceAuthLockAfterSeconds(it)
                    showDeviceAuthLockAfterDialog = false
                },
                onDismiss = {
                    showDeviceAuthLockAfterDialog = false
                },
            )
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.settings)) },
                    navigationIcon = {
                        TooltipBox(
                            state = rememberTooltipState(),
                            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                TooltipAnchorPosition.Below,
                                AppDimens.tooltipAnchorOffset,
                            ),
                            tooltip = {
                                PlainTooltip {
                                    Text(stringResource(R.string.go_back))
                                }
                            },
                        ) {
                            IconButton(
                                onClick = {
                                    view.playSoundEffect(SoundEffectConstants.CLICK)
                                    if (previewTheme != savedTheme) {
                                        settingsViewModel.setTheme(savedTheme)
                                    }
                                    onNavigateUp()
                                },
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.go_back))
                            }
                        }
                    },
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
            ) {
                ScrollbarContainer(
                    modifier = Modifier.fillMaxSize(),
                    verticalScrollState = verticalScrollState,
                ) { contentModifier ->
                    Column(
                        modifier = contentModifier
                            .verticalScroll(verticalScrollState),
                    ) {
                        SettingsGroup(stringResource(R.string.appearance)) {
                            SettingsItem(
                                title = stringResource(R.string.theme),
                                subtitle = stringResource(savedTheme.labelRes),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    previewTheme = savedTheme
                                    showThemeDialog = true
                                },
                            )
                            SettingsItem(
                                title = stringResource(R.string.colors),
                                subtitle = stringResource(R.string.customize_colors),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    previewUseDynamicColors = useDynamicColors
                                    previewBackgroundColor = backgroundColor
                                    previewPrimaryColor = primaryColor
                                    previewOnPrimaryColor = onPrimaryColor
                                    showColorDialog = true
                                },
                            )
                        }

                        HorizontalDivider()

                        SettingsGroup(stringResource(R.string.remote_control_group)) {
                            SettingsItem(
                                title = stringResource(R.string.haptic_feedback),
                                subtitle = stringResource(hapticFeedback.labelRes, hapticFeedback.duration),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { showHapticFeedbackDialog = true },
                            )
                            SettingsSwitchItem(
                                title = stringResource(R.string.keep_screen_on),
                                checked = keepScreenOn,
                                onCheckedChange = { settingsViewModel.setKeepScreenOn(it) },
                            )
                            SettingsSwitchItem(
                                title = stringResource(R.string.show_when_locked),
                                checked = showWhenLocked,
                                onCheckedChange = { settingsViewModel.setShowWhenLocked(it) },
                            )
                            SettingsSwitchItem(
                                title = stringResource(R.string.show_notification),
                                checked = notificationsEnabled,
                                onCheckedChange = {
                                    if (it) {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            settingsViewModel.setNotificationsEnabled(true)
                                        }
                                    } else {
                                        settingsViewModel.setNotificationsEnabled(false)
                                    }
                                },
                            )
                        }

                        HorizontalDivider()

                        SettingsGroup(stringResource(R.string.ssh)) {
                            SettingsItem(
                                title = stringResource(R.string.ssh_keys),
                                subtitle = stringResource(R.string.ssh_keys_subtitle),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = onNavigateToIdentityList,
                            )
                            SettingsItem(
                                title = stringResource(R.string.known_hosts),
                                subtitle = stringResource(R.string.known_hosts_subtitle),
                                modifier = Modifier.fillMaxWidth(),
                                enabled = strictHostKeyChecking,
                                onClick = onNavigateToKnownHostList,
                            )
                            SettingsSwitchItem(
                                title = stringResource(R.string.strict_host_key_checking),
                                checked = strictHostKeyChecking,
                                onCheckedChange = { settingsViewModel.setStrictHostKeyChecking(it) },
                            )
                            SettingsSwitchItem(
                                title = stringResource(R.string.allow_password_prompting),
                                checked = allowPasswordPrompting,
                                onCheckedChange = { settingsViewModel.setAllowPasswordPrompting(it) },
                            )
                            SettingsSwitchItem(
                                title = stringResource(R.string.reuse_shell_channel),
                                subtitle = stringResource(R.string.reuse_shell_channel_subtitle),
                                checked = reuseShell,
                                onCheckedChange = { settingsViewModel.setReuseShell(it) },
                            )
                        }

                        HorizontalDivider()

                        SettingsGroup(stringResource(R.string.security)) {
                            SettingsSwitchItem(
                                title = stringResource(R.string.require_device_authentication),
                                subtitle = stringResource(R.string.require_device_authentication_subtitle),
                                checked = deviceAuthEnabled,
                                onCheckedChange = {
                                    if (it) {
                                        // Ensure the method is working
                                        val biometricManager = BiometricManager.from(context)
                                        val currentMethodIsAvailable = deviceAuthMethod.isAvailable(biometricManager)
                                        if (!currentMethodIsAvailable) {
                                            val anotherMethod = DeviceAuthMethod.firstWorking(biometricManager)
                                            if (anotherMethod != null) {
                                                settingsViewModel.setDeviceAuthMethod(anotherMethod)
                                            } else {
                                                showDeviceAuthNotConfiguredDialog = true
                                                return@SettingsSwitchItem
                                            }
                                        }
                                    }
                                    settingsViewModel.setDeviceAuthEnabled(it)
                                },
                            )
                            SettingsItem(
                                title = stringResource(R.string.authentication_method),
                                subtitle = stringResource(deviceAuthMethod.labelRes),
                                modifier = Modifier.fillMaxWidth(),
                                enabled = deviceAuthEnabled,
                                onClick = { showDeviceAuthMethodDialog = true },
                            )
                            SettingsItem(
                                title = stringResource(R.string.lock_after),
                                subtitle = label(deviceAuthLockAfterSeconds),
                                modifier = Modifier.fillMaxWidth(),
                                enabled = deviceAuthEnabled,
                                onClick = { showDeviceAuthLockAfterDialog = true },
                            )
                        }

                        HorizontalDivider()

                        SettingsGroup(stringResource(R.string.sharing)) {
                            SettingsSwitchItem(
                                title = stringResource(R.string.share_target_enabled),
                                checked = shareTargetEnabled,
                                onCheckedChange = { settingsViewModel.setShareTargetEnabled(it) },
                            )
                            if (shareTargetEnabled) {
                                Text(
                                    stringResource(R.string.share_target_enabled_subtitle),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(horizontal = 16.dp)
                                        .padding(bottom = 16.dp),
                                )
                            }
                        }

                        HorizontalDivider()

                        SettingsGroup(stringResource(R.string.data)) {
                            SettingsItem(
                                title = stringResource(R.string.export_to_file),
                                subtitle = stringResource(R.string.export_to_file_subtitle),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    val dateFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault())
                                    val filename = "ssh-remote-settings-${dateFormat.format(Date())}.json"
                                    app?.requestDeviceAuthExternalActivityBypass()
                                    exportLauncher.launch(filename)
                                },
                            )
                            SettingsItem(
                                title = stringResource(R.string.import_from_file),
                                subtitle = stringResource(R.string.import_from_file_subtitle),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    app?.requestDeviceAuthExternalActivityBypass()
                                    importLauncher.launch(arrayOf("application/json"))
                                },
                            )
                            SettingsItem(
                                title = stringResource(R.string.export_to_qr_code),
                                subtitle = stringResource(R.string.export_to_qr_code_subtitle),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    coroutineScope.launch {
                                        exportJson = settingsViewModel.exportSettingsToString(context)
                                    }
                                },
                            )
                            val scanPrompt = stringResource(R.string.scan_qr_code_settings_prompt)
                            SettingsItem(
                                title = stringResource(R.string.import_from_qr_code),
                                subtitle = stringResource(R.string.import_from_qr_code_subtitle),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    val options = ScanOptions()
                                    options.setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                    options.setPrompt(scanPrompt)
                                    options.setBeepEnabled(false)
                                    options.setOrientationLocked(false)
                                    app?.requestDeviceAuthExternalActivityBypass()
                                    qrScanLauncher.launch(options)
                                },
                            )
                        }

                        HorizontalDivider()

                        SettingsGroup(stringResource(R.string.about_app)) {
                            SettingsItem(
                                title = stringResource(R.string.app_version),
                                subtitle = BuildConfig.VERSION_NAME,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            SettingsItem(
                                title = stringResource(R.string.author),
                                subtitle = stringResource(R.string.author_name),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            SettingsItem(
                                title = stringResource(R.string.donate),
                                subtitle = stringResource(R.string.support_developer),
                                modifier = Modifier.fillMaxWidth(),
                                icon = Icons.AutoMirrored.Filled.OpenInNew,
                                onClick = { uriHandler.openUri("https://stefansundin.github.io/donate") },
                            )
                            SettingsItem(
                                title = stringResource(R.string.license),
                                subtitle = stringResource(R.string.license_name),
                                modifier = Modifier.fillMaxWidth(),
                                icon = Icons.AutoMirrored.Filled.OpenInNew,
                                onClick = { uriHandler.openUri("https://www.gnu.org/licenses/gpl-3.0.html") },
                            )
                            SettingsItem(
                                title = stringResource(R.string.source_code),
                                subtitle = stringResource(R.string.view_on_github),
                                modifier = Modifier.fillMaxWidth(),
                                icon = Icons.AutoMirrored.Filled.OpenInNew,
                                onClick = { uriHandler.openUri("https://github.com/stefansundin/SSHRemote") },
                            )
                            SettingsItem(
                                title = stringResource(R.string.ssh_library),
                                subtitle = stringResource(
                                    R.string.ssh_library_subtitle,
                                    BuildConfig.SSH_LIBRARY_NAME,
                                    BuildConfig.SSH_LIBRARY_VERSION,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                                icon = Icons.AutoMirrored.Filled.OpenInNew,
                                onClick = { uriHandler.openUri(BuildConfig.SSH_LIBRARY_URL) },
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}


val fakeSettingsViewModel = object : ISettingsViewModel {
    override val appearance = MutableStateFlow(
        AppearanceSettings(
            theme = Theme.SYSTEM,
            useDynamicColors = true,
            backgroundColor = null,
            primaryColor = null,
            onPrimaryColor = null,
        ),
    )
    override val theme = MutableStateFlow(Theme.SYSTEM)
    override val useDynamicColors = MutableStateFlow(true)
    override val backgroundColor = MutableStateFlow<Color?>(null)
    override val primaryColor = MutableStateFlow<Color?>(null)
    override val onPrimaryColor = MutableStateFlow<Color?>(null)
    override val hapticFeedback = MutableStateFlow<HapticFeedback>(HapticFeedback.Medium)
    override val keepScreenOn = MutableStateFlow(true)
    override val showWhenLocked = MutableStateFlow(false)
    override val notificationsEnabled = MutableStateFlow(false)
    override val strictHostKeyChecking = MutableStateFlow(true)
    override val allowPasswordPrompting = MutableStateFlow(true)
    override val reuseShell = MutableStateFlow(true)
    override val deviceAuthEnabled = MutableStateFlow(false)
    override val deviceAuthMethod = MutableStateFlow(DeviceAuthMethod.Default)
    override val deviceAuthLockAfterSeconds = MutableStateFlow(DeviceAuthGate.DEFAULT_LOCK_AFTER_SECONDS)
    override val shareTargetEnabled = MutableStateFlow(false)
    override val hasHosts: StateFlow<Boolean> = MutableStateFlow(true)
    override val eventFlow: SharedFlow<SettingsEvent> = MutableSharedFlow()

    private fun updateAppearance(
        theme: Theme = this.theme.value,
        useDynamicColors: Boolean = this.useDynamicColors.value,
        backgroundColor: Color? = this.backgroundColor.value,
        primaryColor: Color? = this.primaryColor.value,
        onPrimaryColor: Color? = this.onPrimaryColor.value,
    ) {
        appearance.value = AppearanceSettings(
            theme = theme,
            useDynamicColors = useDynamicColors,
            backgroundColor = backgroundColor,
            primaryColor = primaryColor,
            onPrimaryColor = onPrimaryColor,
        )
    }

    override fun setTheme(theme: Theme) {
        this.theme.value = theme
        updateAppearance(theme = theme)
    }

    override fun setUseDynamicColors(useDynamicColors: Boolean) {
        this.useDynamicColors.value = useDynamicColors
        updateAppearance(useDynamicColors = useDynamicColors)
    }

    override fun setBackgroundColor(color: Color?) {
        this.backgroundColor.value = color
        updateAppearance(backgroundColor = color)
    }

    override fun setPrimaryColor(color: Color?) {
        this.primaryColor.value = color
        updateAppearance(primaryColor = color)
    }

    override fun setOnPrimaryColor(color: Color?) {
        this.onPrimaryColor.value = color
        updateAppearance(onPrimaryColor = color)
    }

    override fun setHapticFeedback(hapticFeedback: HapticFeedback) {
        this.hapticFeedback.value = hapticFeedback
    }

    override fun setKeepScreenOn(keepScreenOn: Boolean) {
        this.keepScreenOn.value = keepScreenOn
    }

    override fun setShowWhenLocked(showWhenLocked: Boolean) {
        this.showWhenLocked.value = showWhenLocked
    }

    override fun setNotificationsEnabled(notificationsEnabled: Boolean) {
        this.notificationsEnabled.value = notificationsEnabled
    }

    override fun setStrictHostKeyChecking(strictHostKeyChecking: Boolean) {
        this.strictHostKeyChecking.value = strictHostKeyChecking
    }

    override fun setAllowPasswordPrompting(allowPasswordPrompting: Boolean) {
        this.allowPasswordPrompting.value = allowPasswordPrompting
    }

    override fun setReuseShell(reuseShell: Boolean) {
        this.reuseShell.value = reuseShell
    }

    override fun setDeviceAuthEnabled(deviceAuthEnabled: Boolean) {
        this.deviceAuthEnabled.value = deviceAuthEnabled
    }

    override fun setDeviceAuthMethod(deviceAuthMethod: DeviceAuthMethod) {
        this.deviceAuthMethod.value = deviceAuthMethod
    }

    override fun setDeviceAuthLockAfterSeconds(deviceAuthLockAfterSeconds: Int) {
        this.deviceAuthLockAfterSeconds.value = deviceAuthLockAfterSeconds
    }

    override fun setShareTargetEnabled(shareTargetEnabled: Boolean) {
        this.shareTargetEnabled.value = shareTargetEnabled
    }

    override fun exportSettings(context: Context, uri: Uri) {}
    override suspend fun exportSettingsToString(context: Context): String = ""
    override suspend fun previewImport(context: Context, uri: Uri): ImportPreview =
        ImportPreview(hostCount = 2, conflictingHostCount = 1)

    override suspend fun previewImport(context: Context, json: String): ImportPreview =
        ImportPreview(hostCount = 2, conflictingHostCount = 1)

    override fun importSettings(
        context: Context,
        uri: Uri,
        importStrategy: ImportStrategy,
    ) {
    }

    override fun importSettings(
        context: Context,
        json: String,
        importStrategy: ImportStrategy,
    ) {
    }
}

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, fontScale = 2.0f)
@Composable
fun SettingsScreenPreview() {
    SSHRemoteTheme {
        Surface {
            SettingsScreen(
                settingsViewModel = fakeSettingsViewModel,
                onNavigateUp = {},
                onNavigateToIdentityList = {},
                onNavigateToKnownHostList = {},
            )
        }
    }
}

@Composable
private fun ImportSettingsDialogPreviewContent(
    hostCount: Int,
    conflictingHostCount: Int,
    canReplaceExistingHosts: Boolean,
) {
    SSHRemoteTheme {
        Surface {
            ImportSettingsDialog(
                hostCount = hostCount,
                conflictingHostCount = conflictingHostCount,
                canReplaceExistingHosts = canReplaceExistingHosts,
                onDismissRequest = {},
                onImport = {},
            )
        }
    }
}

@Preview(name = "Import dialog - conflicts", showBackground = true, widthDp = 400, heightDp = 600)
@Preview(
    name = "Import dialog - conflicts dark large text",
    showBackground = true,
    widthDp = 400,
    heightDp = 600,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    fontScale = 2.0f,
)
@Composable
fun ImportSettingsDialogConflictsPreview() {
    ImportSettingsDialogPreviewContent(
        hostCount = 2,
        conflictingHostCount = 1,
        canReplaceExistingHosts = true,
    )
}

@Preview(name = "Import dialog - no conflicts", showBackground = true, widthDp = 400, heightDp = 600)
@Composable
fun ImportSettingsDialogNoConflictsPreview() {
    ImportSettingsDialogPreviewContent(
        hostCount = 2,
        conflictingHostCount = 0,
        canReplaceExistingHosts = true,
    )
}

@Preview(name = "Import dialog - new hosts only", showBackground = true, widthDp = 400, heightDp = 600)
@Composable
fun ImportSettingsDialogNoExistingHostsPreview() {
    ImportSettingsDialogPreviewContent(
        hostCount = 2,
        conflictingHostCount = 0,
        canReplaceExistingHosts = false,
    )
}

@Preview(name = "Import dialog - settings only", showBackground = true, widthDp = 400, heightDp = 600)
@Composable
fun ImportSettingsDialogNoImportedHostsPreview() {
    ImportSettingsDialogPreviewContent(
        hostCount = 0,
        conflictingHostCount = 0,
        canReplaceExistingHosts = true,
    )
}

@Preview(name = "Import dialog - settings only no existing hosts", showBackground = true, widthDp = 400, heightDp = 600)
@Composable
fun ImportSettingsDialogNoImportedHostsNoExistingHostsPreview() {
    ImportSettingsDialogPreviewContent(
        hostCount = 0,
        conflictingHostCount = 0,
        canReplaceExistingHosts = false,
    )
}
