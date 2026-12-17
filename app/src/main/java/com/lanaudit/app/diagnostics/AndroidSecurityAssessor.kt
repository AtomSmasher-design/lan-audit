package com.lanaudit.app.diagnostics

import android.Manifest
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.core.content.ContextCompat
import com.lanaudit.app.model.HandsetGuidedCheck
import com.lanaudit.app.model.HandsetSecurityAssessment
import com.lanaudit.app.model.NetworkContextInfo
import kotlin.math.roundToInt

/**
 * Pure scoring core + Android read-only inspector for Personal Android Security Assessment (Section 09).
 *
 * Uses strictly standard supported Android APIs — never requests invasive permissions
 * and never inspects private data belonging to other applications.
 * Deliberately does NOT penalise the owner for intentionally enabling Developer Options,
 * USB debugging, or Shizuku, instead explaining the security trade-offs clearly.
 */
object AndroidSecurityAssessor {

    val defaultGuidedChecks: List<HandsetGuidedCheck> = listOf(
        HandsetGuidedCheck(
            id = "unknown_sources",
            title = "Install Unknown Apps Permissions",
            guidance = "Review which applications are permitted to sideload APKs. Disable install permission for browsers and messaging apps after use.",
            settingsAction = Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
        ),
        HandsetGuidedCheck(
            id = "accessibility_services",
            title = "Accessibility Services",
            guidance = "Accessibility services can read screen content and perform taps. Confirm only trusted, essential services are enabled.",
            settingsAction = Settings.ACTION_ACCESSIBILITY_SETTINGS
        ),
        HandsetGuidedCheck(
            id = "device_admins",
            title = "Device Administrator Applications",
            guidance = "Check which apps hold Device Admin rights (such as Find My Device). Remove any unrecognised administrators.",
            settingsAction = Settings.ACTION_SECURITY_SETTINGS
        ),
        HandsetGuidedCheck(
            id = "notification_access",
            title = "Notification Listener Access",
            guidance = "Notification access allows an app to read incoming messages and 2FA codes. Keep this list minimal.",
            settingsAction = Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
        ),
        HandsetGuidedCheck(
            id = "vpn_configuration",
            title = "VPN Configuration & Always-On VPN",
            guidance = "Confirm your preferred VPN is configured and review Always-on VPN / Block connections without VPN settings.",
            settingsAction = Settings.ACTION_VPN_SETTINGS
        ),
        HandsetGuidedCheck(
            id = "app_permissions",
            title = "Sensitive App Permissions (Location, Camera, Mic)",
            guidance = "Audit apps granted All-the-time Location, Camera, Microphone, or Contacts access via Android's Privacy Dashboard.",
            settingsAction = Settings.ACTION_PRIVACY_SETTINGS
        ),
        HandsetGuidedCheck(
            id = "screen_lock_timeout",
            title = "Screen Lock & Auto-Lock Timeout",
            guidance = "Use a strong PIN (6+ digits) or passphrase, keep auto-lock short (30s–1m), and hide sensitive notification contents on the lock screen.",
            settingsAction = Settings.ACTION_SECURITY_SETTINGS
        ),
        HandsetGuidedCheck(
            id = "find_my_device",
            title = "Find My Device / Remote Wipe Readiness",
            guidance = "Verify Find My Device is enabled so the handset can be located or remotely erased if lost or stolen.",
            settingsAction = Settings.ACTION_SECURITY_SETTINGS
        ),
        HandsetGuidedCheck(
            id = "system_updates",
            title = "Android & Google Play System Updates",
            guidance = "Check both Android OS security updates and Google Play system updates (especially important on older handsets).",
            settingsAction = Settings.ACTION_DEVICE_INFO_SETTINGS
        ),
        HandsetGuidedCheck(
            id = "google_account_security",
            title = "Account 2FA & Passkeys Review",
            guidance = "Verify hardware passkeys or authenticator-app 2FA and review signed-in devices on your primary accounts.",
            settingsAction = Settings.ACTION_SYNC_SETTINGS
        ),
        HandsetGuidedCheck(
            id = "bluetooth_exposure",
            title = "Bluetooth Exposure & Paired Devices",
            guidance = "Turn off Bluetooth when unused in public spaces and prune old paired accessories you no longer own.",
            settingsAction = Settings.ACTION_BLUETOOTH_SETTINGS
        ),
        HandsetGuidedCheck(
            id = "nfc_exposure",
            title = "NFC Payment & Tap-to-Pay Protection",
            guidance = "Ensure NFC payments require device unlock and disable NFC if you do not regularly use contactless features.",
            settingsAction = Settings.ACTION_NFC_SETTINGS
        )
    )

    fun assess(
        context: Context,
        network: NetworkContextInfo,
        verifiedGuidedIds: Set<String>
    ): HandsetSecurityAssessment {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val screenLock = runCatching { km?.isDeviceSecure }.getOrNull()

        val bioAuth = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
        val bioLabel = runCatching {
            when (BiometricManager.from(context).canAuthenticate(bioAuth)) {
                BiometricManager.BIOMETRIC_SUCCESS -> "Available & enrolled"
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "Hardware present, none enrolled"
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> "No biometric hardware"
                BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "Hardware temporarily unavailable"
                else -> "Unavailable"
            }
        }.getOrDefault("Unavailable")

        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        @Suppress("DEPRECATION")
        val encryptionLabel = runCatching {
            when (dpm?.storageEncryptionStatus) {
                DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE -> "Encrypted (Active)"
                DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER -> "File-Based Encryption (Active)"
                DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_DEFAULT_KEY -> "Encrypted (Default key — set a screen lock)"
                DevicePolicyManager.ENCRYPTION_STATUS_INACTIVE -> "Inactive"
                DevicePolicyManager.ENCRYPTION_STATUS_UNSUPPORTED -> "Unsupported"
                else -> "Unknown"
            }
        }.getOrDefault("Unknown")

        val devOptions = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrNull()

        val usbDebug = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        }.getOrNull()

        val installSource = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val info = context.packageManager.getInstallSourceInfo(context.packageName)
                info.installingPackageName ?: info.initiatingPackageName ?: "Direct local APK install"
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getInstallerPackageName(context.packageName) ?: "Direct local APK install"
            }
        }.getOrDefault("Unavailable")

        val perms = buildList {
            add("Fine Location (SSID / Channel scan)" to (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add("Notifications (Optional monitoring)" to (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED))
            }
        }

        return computeScoreAndReport(
            manufacturer = Build.MANUFACTURER ?: "Unknown",
            model = Build.MODEL ?: "Unknown",
            androidVersion = Build.VERSION.RELEASE ?: "Unknown",
            apiLevel = Build.VERSION.SDK_INT,
            securityPatchDate = Build.VERSION.SECURITY_PATCH ?: "Unknown",
            screenLockConfigured = screenLock,
            biometricStatusLabel = bioLabel,
            encryptionStatusLabel = encryptionLabel,
            vpnActive = network.vpnActive,
            privateDnsMode = network.privateDnsMode,
            privateDnsHost = network.privateDnsHost,
            developerOptionsEnabled = devOptions,
            usbDebuggingEnabled = usbDebug,
            installSourceLabel = installSource,
            permissionsSummary = perms,
            verifiedGuidedIds = verifiedGuidedIds
        )
    }

    /**
     * Pure deterministic scorer (unit-testable without Android framework).
     */
    fun computeScoreAndReport(
        manufacturer: String,
        model: String,
        androidVersion: String,
        apiLevel: Int,
        securityPatchDate: String,
        screenLockConfigured: Boolean?,
        biometricStatusLabel: String,
        encryptionStatusLabel: String,
        vpnActive: Boolean,
        privateDnsMode: String,
        privateDnsHost: String?,
        developerOptionsEnabled: Boolean?,
        usbDebuggingEnabled: Boolean?,
        installSourceLabel: String,
        permissionsSummary: List<Pair<String, Boolean>>,
        verifiedGuidedIds: Set<String>
    ): HandsetSecurityAssessment {
        val observations = mutableListOf<String>()
        var earned = 0.0
        var assessedWeight = 0.0
        val totalPossible = 100.0

        // 1. Screen lock (25 pts)
        if (screenLockConfigured != null) {
            assessedWeight += 25.0
            if (screenLockConfigured) {
                earned += 25.0
                observations += "Confirmed: Device screen lock (PIN/pattern/password) is configured."
            } else {
                observations += "Attention: No device screen lock detected — configure a PIN or passphrase immediately."
            }
        }

        // 2. Storage encryption (20 pts)
        if (encryptionStatusLabel != "Unknown") {
            assessedWeight += 20.0
            if (encryptionStatusLabel.contains("Active", ignoreCase = true) && !encryptionStatusLabel.contains("Default key", ignoreCase = true)) {
                earned += 20.0
                observations += "Confirmed: Android storage encryption is active ($encryptionStatusLabel)."
            } else if (encryptionStatusLabel.contains("Default key", ignoreCase = true)) {
                earned += 10.0
                observations += "Advisory: Storage uses default key; configuring a screen lock binds encryption to your credential."
            } else {
                observations += "Attention: Device storage encryption appears inactive."
            }
        }

        // 3. Private DNS / Network privacy (15 pts)
        if (!privateDnsMode.equals("Unknown", ignoreCase = true)) {
            assessedWeight += 15.0
            val strictOrAuto = privateDnsMode.contains("Strict", ignoreCase = true) ||
                privateDnsMode.contains("Automatic", ignoreCase = true) ||
                !privateDnsHost.isNullOrBlank()
            if (strictOrAuto) {
                earned += 15.0
                observations += "Observed: Android Private DNS is enabled ($privateDnsMode${privateDnsHost?.let { ": $it" }.orEmpty()})."
            } else {
                earned += 5.0
                observations += "Advisory: Android Private DNS is turned off. Consider Automatic or a trusted DoT hostname."
            }
        }

        // 4. Guided manual checks (40 pts total across 12 checks)
        val checks = defaultGuidedChecks.map { it.copy(verifiedByOwner = it.id in verifiedGuidedIds) }
        val verifiedCount = checks.count { it.verifiedByOwner }
        if (verifiedCount > 0) {
            val weightPerCheck = 40.0 / checks.size.toDouble()
            assessedWeight += verifiedCount * weightPerCheck
            earned += verifiedCount * weightPerCheck
        }

        // Informational trade-off notes ONLY — ZERO score penalty for intentional power-user features!
        if (developerOptionsEnabled == true) {
            observations += "Informational (no penalty): Developer Options is enabled. Trade-off: convenient for Shizuku/ADB diagnostics, but ensure USB debugging is only trusted on your own computer."
        }
        if (usbDebuggingEnabled == true) {
            observations += "Informational (no penalty): USB Debugging (ADB) is enabled. Trade-off: keep 'Revoke USB debugging authorisations' tidy and avoid connecting to untrusted public USB ports."
        }
        if (!vpnActive) {
            observations += "Informational: No handset VPN transport currently active (router-level VPN may still be active upstream)."
        }

        val coveragePercent = ((assessedWeight / totalPossible) * 100.0).roundToInt().coerceIn(0, 100)
        val score = if (assessedWeight > 0.0) {
            ((earned / assessedWeight) * 100.0).roundToInt().coerceIn(0, 100)
        } else 0

        return HandsetSecurityAssessment(
            manufacturer = manufacturer,
            model = model,
            androidVersion = androidVersion,
            apiLevel = apiLevel,
            securityPatchDate = securityPatchDate,
            screenLockConfigured = screenLockConfigured,
            biometricStatusLabel = biometricStatusLabel,
            encryptionStatusLabel = encryptionStatusLabel,
            vpnActive = vpnActive,
            privateDnsLabel = if (!privateDnsHost.isNullOrBlank()) "$privateDnsMode ($privateDnsHost)" else privateDnsMode,
            developerOptionsEnabled = developerOptionsEnabled,
            usbDebuggingEnabled = usbDebuggingEnabled,
            installSourceLabel = installSourceLabel,
            lanAuditPermissionsSummary = permissionsSummary,
            score = score,
            coveragePercent = coveragePercent,
            observations = observations,
            guidedChecks = checks
        )
    }
}
