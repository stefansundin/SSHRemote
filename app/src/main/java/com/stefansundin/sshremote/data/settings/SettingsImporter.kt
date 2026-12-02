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

package com.stefansundin.sshremote.data.settings

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Log
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.toColorInt
import com.google.gson.JsonSyntaxException
import com.stefansundin.sshremote.DeviceAuthGate
import com.stefansundin.sshremote.DeviceAuthMethod
import com.stefansundin.sshremote.HapticFeedback
import com.stefansundin.sshremote.R
import com.stefansundin.sshremote.Theme
import com.stefansundin.sshremote.data.adhoccommand.AdHocCommand
import com.stefansundin.sshremote.data.adhoccommand.AdHocCommandRepository
import com.stefansundin.sshremote.data.gson
import com.stefansundin.sshremote.data.host.Host
import com.stefansundin.sshremote.data.host.HostRepository
import com.stefansundin.sshremote.data.host.RemoteControlKey
import com.stefansundin.sshremote.data.host.RemoteControlScreen
import com.stefansundin.sshremote.data.knownhost.KnownHost
import com.stefansundin.sshremote.data.knownhost.KnownHostRepository
import kotlinx.coroutines.flow.first
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.UUID
import java.util.zip.GZIPInputStream

enum class ImportStrategy {
    Upsert,
    Duplicate,
    Replace,
}

data class ImportPreview(
    val hostCount: Int,
    val conflictingHostCount: Int,
)

class ImportException(message: String) : Exception(message)

private const val UTF8_BOM = '\uFEFF'
private const val GZIP_MAGIC_BYTE_1: Byte = 0x1f.toByte()
private const val GZIP_MAGIC_BYTE_2: Byte = 0x8b.toByte()

internal fun decodeImportedSettingsPayload(
    data: String,
    base64Decoder: (String) -> ByteArray = { Base64.decode(it, Base64.DEFAULT) },
): String {
    if (data.firstMeaningfulChar() == '{') {
        return data
    }

    val compressed = try {
        base64Decoder(data)
    } catch (_: IllegalArgumentException) {
        return data
    }

    if (!compressed.hasGzipHeader()) {
        return data
    }

    return try {
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gis ->
            val buffer = ByteArray(1024)
            val out = ByteArrayOutputStream()
            var len: Int
            while (gis.read(buffer).also { len = it } != -1) {
                out.write(buffer, 0, len)
            }
            out.toString(Charsets.UTF_8.name())
        }
    } catch (_: IOException) {
        throw ImportException("Invalid file format")
    }
}

internal fun parseImportedSettings(
    data: String,
    base64Decoder: (String) -> ByteArray = { Base64.decode(it, Base64.DEFAULT) },
): ExportedSettings {
    try {
        val decompressedJson = decodeImportedSettingsPayload(data, base64Decoder)
        val settings: ExportedSettings = gson.fromJson(decompressedJson, ExportedSettings::class.java)
            ?: throw ImportException("Not a valid JSON file")

        if (settings.hosts == null) {
            throw ImportException("Invalid file format")
        }

        return settings
    } catch (e: ImportException) {
        throw e
    } catch (_: JsonSyntaxException) {
        throw ImportException("Invalid file format")
    }
}

internal fun parseImportedSettingsPreview(
    data: String,
    existingHostIds: Set<String> = emptySet(),
    base64Decoder: (String) -> ByteArray = { Base64.decode(it, Base64.DEFAULT) },
): ImportPreview {
    val settings = parseImportedSettings(data, base64Decoder)
    val hosts = settings.hosts ?: throw ImportException("Invalid file format")
    val conflictingHostCount = hosts.count { exportedHost ->
        exportedHost.id != null && exportedHost.id in existingHostIds
    }
    return ImportPreview(
        hostCount = hosts.size,
        conflictingHostCount = conflictingHostCount,
    )
}

private fun String.firstMeaningfulChar(): Char? = firstOrNull { !it.isWhitespace() && it != UTF8_BOM }

private fun ByteArray.hasGzipHeader(): Boolean =
    size >= 2 && this[0] == GZIP_MAGIC_BYTE_1 && this[1] == GZIP_MAGIC_BYTE_2

class SettingsImporter(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val hostRepository: HostRepository,
    private val knownHostRepository: KnownHostRepository,
    private val adHocCommandRepository: AdHocCommandRepository,
) {

    suspend fun preview(uri: Uri): ImportPreview {
        val json = context.contentResolver.openInputStream(uri)?.use { inputStream ->
            inputStream.bufferedReader().use { it.readText() }
        } ?: throw ImportException("Could not read file")
        return preview(json)
    }

    suspend fun preview(json: String): ImportPreview {
        val existingHostIds = hostRepository.getAll().first().map { it.id }.toSet()
        return parseImportedSettingsPreview(
            data = json,
            existingHostIds = existingHostIds,
        )
    }

    suspend fun import(uri: Uri, importStrategy: ImportStrategy): Triple<Int, Boolean, Theme?> {
        val json = context.contentResolver.openInputStream(uri)?.use { inputStream ->
            inputStream.bufferedReader().use { it.readText() }
        } ?: throw ImportException("Could not read file")
        return import(json, importStrategy)
    }

    private fun parseColor(hex: String?): Color? {
        if (hex == null) return null
        return try {
            Color(hex.toColorInt())
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    suspend fun import(json: String, importStrategy: ImportStrategy): Triple<Int, Boolean, Theme?> {
        var requestNotificationPermission = false
        var importedTheme: Theme? = null

        try {
            val settings = parseImportedSettings(json)
            val hosts = settings.hosts ?: throw ImportException("Invalid file format")

            if (settings.theme != null) {
                settingsRepository.setTheme(settings.theme)
                importedTheme = settings.theme
            }
            if (settings.useDynamicColors != null) {
                settingsRepository.setUseDynamicColors(settings.useDynamicColors)
            }
            settingsRepository.setBackgroundColor(parseColor(settings.backgroundColor))
            settingsRepository.setPrimaryColor(parseColor(settings.primaryColor))
            settingsRepository.setOnPrimaryColor(parseColor(settings.onPrimaryColor))

            if (settings.hapticFeedbackDuration != null) {
                settingsRepository.setHapticFeedback(HapticFeedback.fromDuration(settings.hapticFeedbackDuration))
            }
            if (settings.keepScreenOn != null) {
                settingsRepository.setKeepScreenOn(settings.keepScreenOn)
            }
            if (settings.showWhenLocked != null) {
                settingsRepository.setShowWhenLocked(settings.showWhenLocked)
            }
            if (settings.notificationsEnabled != null) {
                settingsRepository.setNotificationsEnabled(settings.notificationsEnabled)
                if (settings.notificationsEnabled) {
                    requestNotificationPermission = true
                }
            }
            if (settings.strictHostKeyChecking != null) {
                settingsRepository.setStrictHostKeyChecking(settings.strictHostKeyChecking)
            }
            if (settings.allowPasswordPrompting != null) {
                settingsRepository.setAllowPasswordPrompting(settings.allowPasswordPrompting)
            }
            if (settings.reuseShell != null) {
                settingsRepository.setReuseShell(settings.reuseShell)
            }
            // Only applied while authentication is disabled, so that an import can't silently weaken
            // or disable existing security. Export omits this section when it is disabled.
            if (settings.deviceAuthentication != null && !settingsRepository.deviceAuthEnabled.first()) {
                val method = settings.deviceAuthentication.method ?: DeviceAuthMethod.Default
                if (method.isAvailable(BiometricManager.from(context))) {
                    settingsRepository.setDeviceAuthMethod(method)
                    // Any non-negative value is accepted, so a file can set a more fine-grained
                    // lock delay than the options offered in the settings UI. This is intentional.
                    settings.deviceAuthentication.lockAfterSeconds
                        ?.takeIf { it >= 0 || it == DeviceAuthGate.LOCK_AFTER_NEVER }
                        ?.let { settingsRepository.setDeviceAuthLockAfterSeconds(it) }
                    settingsRepository.setDeviceAuthEnabled(true)
                } else {
                    Toast.makeText(
                        context,
                        context.getString(R.string.authentication_mode_unavailable, method.name),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
            if (settings.shareTargetEnabled != null) {
                settingsRepository.setShareTargetEnabled(settings.shareTargetEnabled)
            }

            if (importStrategy == ImportStrategy.Replace) {
                hostRepository.deleteAll()
                knownHostRepository.deleteAll()
                adHocCommandRepository.deleteAll()
            }

            hosts.forEach { exportedHost ->
                val id =
                    if (importStrategy == ImportStrategy.Duplicate || exportedHost.id == null) UUID.randomUUID()
                        .toString()
                    else exportedHost.id

                @Suppress("UNCHECKED_CAST")
                val host = Host(
                    id = id,
                    name = exportedHost.name.orEmpty(),
                    hostname = exportedHost.hostname!!,
                    port = exportedHost.port ?: 22,
                    user = exportedHost.user!!,
                    passwordId = null,
                    identityIds = if (exportedHost.allowIdentities == true) null else emptyList(),
                    knownHosts = exportedHost.knownHosts ?: emptyList(),
                    shareInBackground = exportedHost.shareInBackground ?: false,
                    commands = exportedHost.commands?.map { it.toCommand() } ?: emptyList(),
                    remoteCommands = (exportedHost.remoteCommands?.filterKeys { it != null } as Map<RemoteControlKey, ExportedCommand>?)?.mapValues { it.value.toCommand() }
                        ?: emptyMap(),
                    startScreen = exportedHost.startScreen ?: RemoteControlScreen.Default,
                    smartVolume = exportedHost.smartVolume,
                    sshConfig = exportedHost.sshConfig,
                    serviceInfo = exportedHost.serviceInfo,
                )
                hostRepository.upsert(host)
            }

            settings.knownHosts?.forEach { exportedKnownHost ->
                try {
                    val knownHost = KnownHost(
                        line = exportedKnownHost.line,
                        createdAt = OffsetDateTime.parse(exportedKnownHost.createdAt),
                    )
                    knownHostRepository.insert(knownHost)
                } catch (_: DateTimeParseException) {
                    // Ignore data with invalid date format
                }
            }

            settings.adHocCommands?.forEach { exportedAdHocCommand ->
                try {
                    val adHocCommand = AdHocCommand(
                        command = exportedAdHocCommand.command,
                        lastUsed = OffsetDateTime.parse(exportedAdHocCommand.lastUsed),
                    )
                    adHocCommandRepository.insert(adHocCommand)
                } catch (_: DateTimeParseException) {
                    // Ignore data with invalid date format
                }
            }

            return Triple(hosts.size, requestNotificationPermission, importedTheme)
        } catch (e: ImportException) {
            throw e
        } catch (e: Exception) {
            Log.e("SettingsImporter", "Error importing settings", e)
            throw ImportException("Something went wrong")
        }
    }
}
