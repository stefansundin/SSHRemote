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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceAuthGateTest {
    private var now = 0L

    private fun gate(required: Boolean = true, lockAfterSeconds: Int = 30) =
        DeviceAuthGate { now }.apply { configure(required, lockAfterSeconds) }

    private fun DeviceAuthGate.authenticated() = apply { onAuthenticated() }

    @Test
    fun isLocked_isFalse_whenNotRequired() {
        assertFalse(gate(required = false).isLocked())
    }

    @Test
    fun isLocked_isTrue_whenRequiredAndNeverAuthenticated() {
        assertTrue(gate().isLocked())
    }

    @Test
    fun isLocked_isFalse_afterAuthenticationWithoutBackgrounding() {
        val gate = gate().authenticated()
        now = 1_000_000L
        assertFalse(gate.isLocked())
    }

    @Test
    fun enablingWhileUnlocked_doesNotLock() {
        val gate = gate(required = false)
        gate.configure(enabled = true, lockAfterSeconds = 30)
        assertFalse(gate.isLocked())
    }

    @Test
    fun onBackgrounded_locksOnlyAfterThreshold() {
        val gate = gate().authenticated()
        now = 10_000L
        gate.onBackgrounded()

        now = 39_999L
        assertFalse(gate.isLocked())
        now = 40_000L
        assertTrue(gate.isLocked())
    }

    @Test
    fun onBackgrounded_locksImmediately_whenLockAfterIsZero() {
        val gate = gate(lockAfterSeconds = 0).authenticated()
        now = 10_000L
        gate.onBackgrounded()

        assertTrue(gate.isLocked())
    }

    @Test
    fun neverOption_doesNotLockAfterFirstAuthentication() {
        val gate = gate(lockAfterSeconds = DeviceAuthGate.LOCK_AFTER_NEVER).authenticated()
        now = 10_000L
        gate.onBackgrounded()

        now = 1_000_000L
        assertFalse(gate.isLocked())
        assertNull(gate.millisUntilLock())
    }

    @Test
    fun onBackgrounded_doesNotResetTimestamp_whileLocked() {
        val gate = gate().authenticated()
        now = 10_000L
        gate.onBackgrounded()
        now = 50_000L
        gate.onForegrounded()
        now = 60_000L
        gate.onBackgrounded()

        now = 61_000L
        assertTrue(gate.onForegrounded())
    }

    @Test
    fun onForegrounded_staysUnlocked_beforeThreshold() {
        val gate = gate().authenticated()
        now = 10_000L
        gate.onBackgrounded()

        now = 20_000L
        assertFalse(gate.onForegrounded())
        assertNull(gate.millisUntilLock())
    }

    @Test
    fun bypass_keepsUnlocked_onceAfterExpiry() {
        val gate = gate().authenticated()
        now = 5_000L
        gate.requestExternalActivityBypass()
        now = 10_000L
        gate.onBackgrounded()

        now = 34_000L
        assertFalse(gate.onForegrounded())
    }

    @Test
    fun bypass_isConsumedByFirstReturn() {
        val gate = gate().authenticated()
        now = 5_000L
        gate.requestExternalActivityBypass()
        now = 10_000L
        gate.onBackgrounded()
        now = 34_000L
        gate.onForegrounded()
        now = 35_000L
        gate.onBackgrounded()

        now = 100_000L
        assertTrue(gate.onForegrounded())
    }

    @Test
    fun bypass_expiresAfterTimeout() {
        val gate = gate().authenticated()
        gate.requestExternalActivityBypass(timeoutMs = 1_000L)
        now = 10_000L
        gate.onBackgrounded()

        now = 100_000L
        assertTrue(gate.onForegrounded())
    }

    @Test
    fun bypass_skipsImmediateLock_whenLockAfterIsZero() {
        val gate = gate(lockAfterSeconds = 0).authenticated()
        now = 10_000L
        gate.requestExternalActivityBypass()
        now = 10_001L
        gate.onBackgrounded()

        now = 10_002L
        assertFalse(gate.onForegrounded())
    }

    @Test
    fun millisUntilLock_isRemainingTime() {
        val gate = gate().authenticated()
        now = 10_000L
        gate.onBackgrounded()

        now = 15_000L
        assertEquals(25_000L, gate.millisUntilLock())
    }

    @Test
    fun reset_locksWhileKeepingRequirement() {
        val gate = gate().authenticated()
        gate.reset()

        assertTrue(gate.isLocked())
    }

    @Test
    fun bypass_doesNotLeakIntoLaterBackgrounding() {
        val gate = gate(lockAfterSeconds = 0).authenticated()
        now = 10_000L
        gate.requestExternalActivityBypass()
        now = 11_000L
        gate.onBackgrounded()
        now = 12_000L
        assertFalse(gate.onForegrounded())

        now = 13_000L
        gate.onBackgrounded()
        assertTrue(gate.isLocked())
    }

    @Test
    fun bypass_unusedWhileForegrounded_isNotCarriedOver() {
        val gate = gate(lockAfterSeconds = 0).authenticated()
        now = 10_000L
        gate.requestExternalActivityBypass()
        now = 11_000L
        gate.onBackgrounded()
        now = 12_000L
        gate.onForegrounded()
        now = 13_000L
        gate.onBackgrounded()

        now = 14_000L
        assertTrue(gate.onForegrounded())
    }

    @Test
    fun bypass_coversLongStayInExternalActivity() {
        val gate = gate(lockAfterSeconds = 0).authenticated()
        now = 10_000L
        gate.requestExternalActivityBypass()
        now = 11_000L
        gate.onBackgrounded()

        now = 11_000L + DeviceAuthGate.EXTERNAL_ACTIVITY_MAX_TRIP_MS - 1L
        assertFalse(gate.onForegrounded())
    }

    @Test
    fun bypass_lockedAfterMaxTrip_whenAppStaysInBackground() {
        val gate = gate(lockAfterSeconds = 0).authenticated()
        now = 10_000L
        gate.requestExternalActivityBypass()
        now = 11_000L
        gate.onBackgrounded()

        now = 11_000L + DeviceAuthGate.EXTERNAL_ACTIVITY_MAX_TRIP_MS
        assertTrue(gate.isLocked())
    }

    @Test
    fun cancelExternalActivityBypass_removesPendingBypass() {
        val gate = gate(lockAfterSeconds = 0).authenticated()
        now = 10_000L
        gate.requestExternalActivityBypass()
        gate.cancelExternalActivityBypass()
        now = 11_000L
        gate.onBackgrounded()

        assertTrue(gate.isLocked())
    }
}
