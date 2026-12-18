package com.lanaudit.app.security

import kotlinx.serialization.Serializable

@Serializable
enum class AutoLockTimeout(val displayLabel: String, val durationMs: Long) {
    IMMEDIATE("Immediately", 0L),
    THIRTY_SECONDS("30 seconds", 30_000L),
    ONE_MINUTE("1 minute", 60_000L),
    FIVE_MINUTES("5 minutes", 5 * 60_000L),
    FIFTEEN_MINUTES("15 minutes", 15 * 60_000L)
}

enum class AuthAvailability {
    AVAILABLE,
    NONE_ENROLLED,
    HARDWARE_UNAVAILABLE,
    SECURITY_UPDATE_REQUIRED,
    UNSUPPORTED
}

enum class LockErrorKind {
    NONE,
    USER_CANCELLED,
    TEMPORARY_LOCKOUT,
    PERMANENT_LOCKOUT,
    AUTH_UNAVAILABLE,
    BIOMETRIC_CHANGED
}

data class AppLockState(
    val lockEnabled: Boolean = false,
    val isLocked: Boolean = false,
    val timeout: AutoLockTimeout = AutoLockTimeout.ONE_MINUTE,
    val backgroundedAtMs: Long? = null,
    val awaitingExternalActivityResult: Boolean = false,
    val errorKind: LockErrorKind = LockErrorKind.NONE,
    val statusMessage: String? = null
)

/**
 * Deterministic state machine for LAN Audit application lock (DEFECT 002 fix).
 *
 * Security invariants:
 * - Never auto-unlocks when lock is enabled and authentication is temporarily or permanently unavailable.
 * - Re-locks automatically after background inactivity exceeding the configured AutoLockTimeout.
 * - Preserves unlocked state across screen rotation (configuration changes) and user-initiated
 *   Android SAF file picker transitions, while staying strictly locked across rotation/process death
 *   whenever already locked.
 */
object AppLockStateMachine {

    const val EXTERNAL_SCREEN_GRACE_MS = 5 * 60_000L

    /** Permission dialogs pause the activity without stopping it, so clear the exemption on resume. */
    fun onResumed(current: AppLockState): AppLockState =
        if (current.awaitingExternalActivityResult) current.copy(awaitingExternalActivityResult = false) else current

    fun syncSetting(
        current: AppLockState,
        lockEnabled: Boolean,
        timeout: AutoLockTimeout,
        initialLaunch: Boolean = false
    ): AppLockState {
        if (!lockEnabled) {
            return current.copy(
                lockEnabled = false,
                isLocked = false,
                timeout = timeout,
                backgroundedAtMs = null,
                errorKind = LockErrorKind.NONE,
                statusMessage = null
            )
        }
        val shouldStartLocked = if (initialLaunch) true else current.isLocked
        return current.copy(
            lockEnabled = true,
            isLocked = shouldStartLocked,
            timeout = timeout
        )
    }

    fun lockNow(current: AppLockState): AppLockState {
        if (!current.lockEnabled) return current
        return current.copy(
            isLocked = true,
            backgroundedAtMs = null,
            awaitingExternalActivityResult = false,
            errorKind = LockErrorKind.NONE,
            statusMessage = "Application locked."
        )
    }

    fun markLaunchingExternalPicker(current: AppLockState): AppLockState {
        return current.copy(awaitingExternalActivityResult = true)
    }

    fun onBackgrounded(
        current: AppLockState,
        isChangingConfigurations: Boolean,
        nowMs: Long
    ): AppLockState {
        if (!current.lockEnabled) return current
        // Screen rotation does not count as leaving the app; external pickers get a bounded grace window.
        if (isChangingConfigurations) return current
        if (current.awaitingExternalActivityResult) {
            return current.copy(backgroundedAtMs = nowMs)
        }
        val immediateLock = current.timeout == AutoLockTimeout.IMMEDIATE
        return current.copy(
            isLocked = if (immediateLock) true else current.isLocked,
            backgroundedAtMs = nowMs
        )
    }

    fun onForegrounded(
        current: AppLockState,
        nowMs: Long
    ): AppLockState {
        if (!current.lockEnabled) {
            return current.copy(awaitingExternalActivityResult = false, backgroundedAtMs = null)
        }
        if (current.awaitingExternalActivityResult) {
            // A picker/settings visit gets a bounded grace period, not an unlimited exemption.
            val away = current.backgroundedAtMs?.let { (nowMs - it).coerceAtLeast(0L) } ?: 0L
            val expired = away >= maxOf(current.timeout.durationMs, EXTERNAL_SCREEN_GRACE_MS)
            return current.copy(
                awaitingExternalActivityResult = false,
                backgroundedAtMs = null,
                isLocked = current.isLocked || expired,
                statusMessage = if (expired) "Locked after inactivity." else current.statusMessage
            )
        }
        val bgAt = current.backgroundedAtMs
        val elapsed = if (bgAt != null) (nowMs - bgAt).coerceAtLeast(0L) else 0L
        val timedOut = bgAt != null && elapsed >= current.timeout.durationMs
        return current.copy(
            isLocked = current.isLocked || timedOut,
            backgroundedAtMs = null,
            errorKind = if (timedOut) LockErrorKind.NONE else current.errorKind,
            statusMessage = if (timedOut) "Locked after inactivity." else current.statusMessage
        )
    }

    fun onAuthSucceeded(current: AppLockState): AppLockState {
        return current.copy(
            isLocked = false,
            backgroundedAtMs = null,
            awaitingExternalActivityResult = false,
            errorKind = LockErrorKind.NONE,
            statusMessage = null
        )
    }

    fun onAuthAvailabilityChecked(
        current: AppLockState,
        availability: AuthAvailability
    ): AppLockState {
        if (!current.lockEnabled || !current.isLocked) return current
        return when (availability) {
            AuthAvailability.AVAILABLE -> current.copy(
                errorKind = LockErrorKind.NONE,
                statusMessage = null
            )
            AuthAvailability.NONE_ENROLLED -> current.copy(
                isLocked = true,
                errorKind = LockErrorKind.AUTH_UNAVAILABLE,
                statusMessage = "Device screen lock or biometrics are not currently configured in Android Settings. Re-enable a screen lock (PIN, pattern, or password) in Android Settings to unlock LAN Audit."
            )
            AuthAvailability.HARDWARE_UNAVAILABLE -> current.copy(
                isLocked = true,
                errorKind = LockErrorKind.AUTH_UNAVAILABLE,
                statusMessage = "Biometric hardware is temporarily unavailable. Use device PIN/pattern/password or retry."
            )
            AuthAvailability.SECURITY_UPDATE_REQUIRED -> current.copy(
                isLocked = true,
                errorKind = LockErrorKind.AUTH_UNAVAILABLE,
                statusMessage = "Android security update required for biometrics. Use device credentials to unlock."
            )
            AuthAvailability.UNSUPPORTED -> current.copy(
                isLocked = true,
                errorKind = LockErrorKind.AUTH_UNAVAILABLE,
                statusMessage = "Device authentication is unsupported on this handset."
            )
        }
    }

    fun onAuthError(
        current: AppLockState,
        errorKind: LockErrorKind,
        message: String
    ): AppLockState {
        return current.copy(
            isLocked = true, // NEVER auto-unlock on any authentication error
            errorKind = errorKind,
            statusMessage = message
        )
    }
}
