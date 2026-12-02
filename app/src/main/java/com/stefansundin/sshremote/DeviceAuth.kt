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
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.biometric.AuthenticationRequest
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators

sealed class BiometricResultCode(val code: Int) {
    data object Success : BiometricResultCode(BiometricManager.BIOMETRIC_SUCCESS)

    sealed class Error(
        code: Int,
        @StringRes val errorRes: Int,
    ) : BiometricResultCode(code) {
        open fun getErrorMessage(context: Context): String =
            context.getString(errorRes)

        data object NoneEnrolled : Error(
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED,
            R.string.biometric_error_none_enrolled,
        )

        data object NoHardware : Error(
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            R.string.biometric_error_no_hardware,
        )

        class Unknown(code: Int) : Error(
            code = code,
            errorRes = R.string.error_code_format,
        ) {
            override fun getErrorMessage(context: Context): String =
                context.getString(errorRes, code)
        }
    }

    companion object {
        fun fromCode(code: Int): BiometricResultCode = when (code) {
            BiometricManager.BIOMETRIC_SUCCESS -> Success
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> Error.NoneEnrolled
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> Error.NoHardware
            else -> Error.Unknown(code)
        }
    }
}

enum class DeviceAuthMethod(val authenticators: Int, @StringRes val labelRes: Int) {
    BIOMETRIC_PREFERRED(
        Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL,
        R.string.authentication_method_biometric_preferred,
    ) {
        override fun createAuthenticationRequest(title: String): AuthenticationRequest {
            return AuthenticationRequest.biometricRequest(
                title,
                AuthenticationRequest.Biometric.Fallback.DeviceCredential,
            ) {
                setMinStrength(AuthenticationRequest.Biometric.Strength.Class2)
            }
        }
    },

    BIOMETRIC_ONLY(
        Authenticators.BIOMETRIC_WEAK,
        R.string.authentication_method_biometric_only,
    ) {
        override fun createAuthenticationRequest(title: String): AuthenticationRequest {
            return AuthenticationRequest.biometricRequest(title) {
                setMinStrength(AuthenticationRequest.Biometric.Strength.Class2)
            }
        }
    },

    BIOMETRIC_CLASS3_ONLY(Authenticators.BIOMETRIC_STRONG, R.string.authentication_method_biometric_class3_only) {
        override fun createAuthenticationRequest(title: String): AuthenticationRequest {
            return AuthenticationRequest.biometricRequest(title) {
                setMinStrength(AuthenticationRequest.Biometric.Strength.Class3())
            }
        }
    },

    DEVICE_CREDENTIAL_ONLY(Authenticators.DEVICE_CREDENTIAL, R.string.authentication_method_device_credential_only) {
        override fun createAuthenticationRequest(title: String): AuthenticationRequest {
            return AuthenticationRequest.credentialRequest(title) {}
        }
    },
    ;

    fun canAuthenticate(biometricManager: BiometricManager): BiometricResultCode {
        return BiometricResultCode.fromCode(biometricManager.canAuthenticate(authenticators))
    }

    fun isAvailable(biometricManager: BiometricManager): Boolean {
        return biometricManager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    abstract fun createAuthenticationRequest(title: String): AuthenticationRequest

    companion object {
        val Default = BIOMETRIC_PREFERRED

        fun fromNameOrDefault(value: String?): DeviceAuthMethod {
            return entries.firstOrNull { it.name == value } ?: Default
        }

        fun firstWorking(biometricManager: BiometricManager): DeviceAuthMethod? {
            return entries.firstOrNull { it.isAvailable(biometricManager) }
        }
    }
}

/**
 * Tracks whether the app is locked behind device authentication.
 *
 * The app is locked when authentication is enabled and either the user has not authenticated
 * in this session, or the app has been in the background for at least [lockAfterSeconds].
 * While disabled, the gate stays unlocked so enabling the setting in the foreground
 * does not interrupt the current session.
 */
class DeviceAuthGate(private val clock: () -> Long = SystemClock::elapsedRealtime) {
    private var enabled = false
    private var lockAfterSeconds = LOCK_AFTER_NEVER
    private var unlocked = false
    private var backgroundedAt: Long? = null
    private var externalActivityBypassUntil: Long? = null
    private var bypassedBackgrounding = false

    @Synchronized
    fun configure(enabled: Boolean, lockAfterSeconds: Int) {
        this.enabled = enabled
        this.lockAfterSeconds = lockAfterSeconds
        if (!enabled) {
            unlocked = true
            backgroundedAt = null
        }
    }

    @Synchronized
    fun reset() {
        unlocked = false
        backgroundedAt = null
        externalActivityBypassUntil = null
        bypassedBackgrounding = false
    }

    @Synchronized
    fun isLocked(): Boolean = enabled && (!unlocked || isExpired(clock()))

    @Synchronized
    fun onAuthenticated() {
        unlocked = true
        backgroundedAt = null
        bypassedBackgrounding = false
    }

    /**
     * Allows the app to stay unlocked for one return from a trusted external activity
     * (such as a file picker) that is opened shortly after this call.
     */
    @Synchronized
    fun requestExternalActivityBypass(timeoutMs: Long = EXTERNAL_ACTIVITY_BYPASS_TIMEOUT_MS) {
        val requested = clock() + timeoutMs
        externalActivityBypassUntil = maxOf(externalActivityBypassUntil ?: requested, requested)
    }

    /** Drops a pending bypass, for when the external activity turned out not to be launched. */
    @Synchronized
    fun cancelExternalActivityBypass() {
        externalActivityBypassUntil = null
    }

    /**
     * Records that the app left the foreground and locks it if the timeout has already elapsed.
     * The timestamp is kept while locked so the original deadline is preserved.
     */
    @Synchronized
    fun onBackgrounded() {
        if (!enabled || !unlocked) return
        val now = clock()
        if (isExpired(now)) {
            unlocked = false
            return
        }
        backgroundedAt = now
        // The bypass is consumed here so that it only covers this one trip to the external activity.
        bypassedBackgrounding = isBypassActive(now)
        externalActivityBypassUntil = null
        if (isExpired(now)) {
            unlocked = false
        }
    }

    /** Called when the app returns to the foreground. Returns true if authentication is needed. */
    @Synchronized
    fun onForegrounded(): Boolean {
        if (!enabled) return false
        val now = clock()
        if (unlocked && isExpired(now)) {
            unlocked = false
        }
        bypassedBackgrounding = false
        if (unlocked) {
            backgroundedAt = null
        }
        return !unlocked
    }

    /** Milliseconds until a backgrounded, unlocked app becomes locked, or null if it never will. */
    @Synchronized
    fun millisUntilLock(): Long? {
        val at = backgroundedAt ?: return null
        if (!enabled || !unlocked || lockAfterSeconds < 0) return null
        val delayMs = lockAfterSeconds * 1000L
        val lockAt = at + if (bypassedBackgrounding) maxOf(delayMs, EXTERNAL_ACTIVITY_MAX_TRIP_MS) else delayMs
        return (lockAt - clock()).coerceAtLeast(0L)
    }

    private fun isExpired(now: Long): Boolean {
        val at = backgroundedAt ?: return false
        if (lockAfterSeconds < 0) return false
        // We cannot tell if the user left the external activity for somewhere else (e.g. pressed Home),
        // so the bypass only postpones the lock for a bounded time.
        val delayMs = lockAfterSeconds * 1000L
        val effectiveDelayMs = if (bypassedBackgrounding) maxOf(delayMs, EXTERNAL_ACTIVITY_MAX_TRIP_MS) else delayMs
        return now - at >= effectiveDelayMs
    }

    private fun isBypassActive(now: Long): Boolean {
        val until = externalActivityBypassUntil ?: return false
        return now <= until
    }

    companion object {
        const val LOCK_AFTER_NEVER = -1
        const val DEFAULT_LOCK_AFTER_SECONDS = 300
        const val EXTERNAL_ACTIVITY_BYPASS_TIMEOUT_MS = 10_000L
        const val EXTERNAL_ACTIVITY_MAX_TRIP_MS = 60_000L
    }
}
