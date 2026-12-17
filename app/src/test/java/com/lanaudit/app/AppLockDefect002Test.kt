package com.lanaudit.app

import com.lanaudit.app.security.AppLockState
import com.lanaudit.app.security.AppLockStateMachine
import com.lanaudit.app.security.AuthAvailability
import com.lanaudit.app.security.AutoLockTimeout
import com.lanaudit.app.security.LockErrorKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockDefect002Test {

    @Test
    fun neverAutoUnlocksWhenAuthUnavailable() {
        var state = AppLockStateMachine.syncSetting(
            current = AppLockState(),
            lockEnabled = true,
            timeout = AutoLockTimeout.ONE_MINUTE,
            initialLaunch = true
        )
        assertTrue(state.isLocked)

        for (avail in listOf(
            AuthAvailability.NONE_ENROLLED,
            AuthAvailability.HARDWARE_UNAVAILABLE,
            AuthAvailability.SECURITY_UPDATE_REQUIRED,
            AuthAvailability.UNSUPPORTED
        )) {
            state = AppLockStateMachine.onAuthAvailabilityChecked(state, avail)
            assertTrue("Must NEVER auto-unlock when $avail", state.isLocked)
            assertEquals(LockErrorKind.AUTH_UNAVAILABLE, state.errorKind)
        }
    }

    @Test
    fun enforcesConfiguredBackgroundAutoLockTimeouts() {
        var state = AppLockStateMachine.syncSetting(
            current = AppLockState(),
            lockEnabled = true,
            timeout = AutoLockTimeout.ONE_MINUTE,
            initialLaunch = true
        )
        state = AppLockStateMachine.onAuthSucceeded(state)
        assertFalse(state.isLocked)

        // Backgrounded for 30s (< 1 minute) -> stays unlocked
        state = AppLockStateMachine.onBackgrounded(state, isChangingConfigurations = false, nowMs = 10_000L)
        state = AppLockStateMachine.onForegrounded(state, nowMs = 40_000L)
        assertFalse(state.isLocked)

        // Backgrounded for 65s (>= 1 minute) -> automatically re-locks!
        state = AppLockStateMachine.onBackgrounded(state, isChangingConfigurations = false, nowMs = 100_000L)
        state = AppLockStateMachine.onForegrounded(state, nowMs = 165_000L)
        assertTrue(state.isLocked)
    }

    @Test
    fun immediateTimeoutLocksOnBackgroundWhileRotationAndSafPickerStayUnlocked() {
        var state = AppLockStateMachine.syncSetting(
            current = AppLockState(),
            lockEnabled = true,
            timeout = AutoLockTimeout.IMMEDIATE,
            initialLaunch = true
        )
        state = AppLockStateMachine.onAuthSucceeded(state)

        // Screen rotation must not trigger lock
        state = AppLockStateMachine.onBackgrounded(state, isChangingConfigurations = true, nowMs = 1_000L)
        state = AppLockStateMachine.onForegrounded(state, nowMs = 1_500L)
        assertFalse(state.isLocked)

        // SAF file picker transition must not lock mid-export
        state = AppLockStateMachine.markLaunchingExternalPicker(state)
        state = AppLockStateMachine.onBackgrounded(state, isChangingConfigurations = false, nowMs = 2_000L)
        state = AppLockStateMachine.onForegrounded(state, nowMs = 8_000L)
        assertFalse(state.isLocked)

        // Real backgrounding with IMMEDIATE locks right away
        state = AppLockStateMachine.onBackgrounded(state, isChangingConfigurations = false, nowMs = 10_000L)
        assertTrue(state.isLocked)
    }

    @Test
    fun lockNowAndBiometricErrorsKeepAppLocked() {
        var state = AppLockStateMachine.syncSetting(AppLockState(), true, AutoLockTimeout.FIVE_MINUTES, true)
        state = AppLockStateMachine.onAuthSucceeded(state)
        state = AppLockStateMachine.lockNow(state)
        assertTrue(state.isLocked)

        state = AppLockStateMachine.onAuthError(state, LockErrorKind.TEMPORARY_LOCKOUT, "Too many attempts")
        assertTrue(state.isLocked)
        assertEquals(LockErrorKind.TEMPORARY_LOCKOUT, state.errorKind)

        state = AppLockStateMachine.onAuthError(state, LockErrorKind.PERMANENT_LOCKOUT, "Biometrics disabled; use PIN")
        assertTrue(state.isLocked)
        assertEquals(LockErrorKind.PERMANENT_LOCKOUT, state.errorKind)
    }
}
