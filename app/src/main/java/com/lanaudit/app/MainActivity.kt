package com.lanaudit.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.lanaudit.app.data.SelectiveBackupOptions
import com.lanaudit.app.inventory.QrCodeEngine
import com.lanaudit.app.security.AuthAvailability
import com.lanaudit.app.security.LockErrorKind
import com.lanaudit.app.shizuku.ShizukuArpBridge
import com.lanaudit.app.ui.ExportKind
import com.lanaudit.app.ui.GuestWifiExportPayload
import com.lanaudit.app.ui.LanAuditNavApp
import com.lanaudit.app.ui.LanAuditViewModel
import com.lanaudit.app.ui.theme.AuditColors
import com.lanaudit.app.ui.theme.LanAuditTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {

    private val viewModel: LanAuditViewModel by viewModels()
    private var hasLocationPermission by mutableStateOf(false)
    private var promptActive = false

    private var pendingExportKind: ExportKind? = null
    private var pendingBackupPassphrase: CharArray? = null
    private var pendingSelectiveBackupOptions: SelectiveBackupOptions = SelectiveBackupOptions()
    private var pendingGuestWifiPayload: GuestWifiExportPayload? = null
    private var pendingImageCallback: ((ByteArray) -> Unit)? = null
    private var pendingImageIsQrScan: Boolean = false

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
        hasLocationPermission = granted
        viewModel.setLocationPermissionGranted(granted)
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.startMonitoring()
    }

    private val createDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri: Uri? ->
        val kind = pendingExportKind
        val pw = pendingBackupPassphrase
        val opts = pendingSelectiveBackupOptions
        val guest = pendingGuestWifiPayload
        pendingExportKind = null
        pendingBackupPassphrase = null
        pendingSelectiveBackupOptions = SelectiveBackupOptions()
        pendingGuestWifiPayload = null

        if (uri == null || kind == null) {
            if (kind == ExportKind.ENCRYPTED_BACKUP) {
                lifecycleScope.launch {
                    viewModel.deliverPortableEncryptedBackup(
                        openOutput = { null },
                        openReadBackInput = { null },
                        passphrase = pw ?: CharArray(0),
                        options = opts
                    )
                }
            } else {
                pw?.fill('\u0000')
            }
            guest?.clear()
            return@registerForActivityResult
        }
        if (kind == ExportKind.ENCRYPTED_BACKUP) {
            val backupPw = pw ?: CharArray(0)
            lifecycleScope.launch {
                viewModel.deliverPortableEncryptedBackup(
                    openOutput = { contentResolver.openOutputStream(uri) },
                    openReadBackInput = { runCatching { contentResolver.openInputStream(uri) }.getOrNull() },
                    passphrase = backupPw,
                    options = opts
                )
            }
            guest?.clear()
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            val result = runCatching {
                contentResolver.openOutputStream(uri)?.use { stream ->
                    viewModel.writeExportToStream(
                        kind = kind,
                        outputStream = stream,
                        passphrase = pw,
                        selectiveOptions = opts,
                        guestWifiPayload = guest
                    ).getOrThrow()
                } ?: error("Unable to open chosen export location.")
            }
            pw?.fill('\u0000')
            guest?.clear()
            if (result.isSuccess) {
                viewModel.showMessage("Export saved successfully.")
            } else {
                viewModel.showMessage("Export failed: ${result.exceptionOrNull()?.message ?: "unknown error"}")
            }
        }
    }

    private val openBackupPreviewLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val pw = pendingBackupPassphrase
        pendingBackupPassphrase = null
        if (uri == null || pw == null) {
            pw?.fill('\u0000')
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            runCatching {
                contentResolver.openInputStream(uri)?.use { stream ->
                    viewModel.previewEncryptedBackupFromStream(stream, pw)
                } ?: viewModel.showMessage("Unable to read selected backup file.")
            }.onFailure {
                viewModel.showMessage("Backup verification failed: ${it.message ?: "unable to read file"}")
            }
            pw.fill('\u0000')
        }
    }

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val cb = pendingImageCallback
        val isQr = pendingImageIsQrScan
        pendingImageCallback = null
        pendingImageIsQrScan = false
        if (uri == null) return@registerForActivityResult

        lifecycleScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }.getOrNull()
            }
            if (bytes == null || bytes.isEmpty()) {
                viewModel.showMessage("Could not read selected image.")
                return@launch
            }
            if (isQr) {
                val decoded = withContext(Dispatchers.Default) {
                    runCatching {
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            ?: error("Unsupported image format.")
                        try {
                            QrCodeEngine.decodeFromBitmap(bmp).getOrThrow()
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
                if (decoded.isSuccess) {
                    viewModel.resolveScannedAssetQrPayload(decoded.getOrThrow())
                } else {
                    viewModel.showMessage("No readable QR code found in the selected image.")
                }
            } else {
                cb?.invoke(bytes)
            }
        }
    }

    /**
     * Delegates QR photograph capture to Android's system camera app — zero CAMERA permission required!
     */
    private val captureQrCameraLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap == null) return@registerForActivityResult
        lifecycleScope.launch {
            val decoded = withContext(Dispatchers.Default) {
                try {
                    QrCodeEngine.decodeFromBitmap(bitmap)
                } finally {
                    bitmap.recycle()
                }
            }
            if (decoded.isSuccess) {
                viewModel.resolveScannedAssetQrPayload(decoded.getOrThrow())
            } else {
                viewModel.showMessage("No readable QR code detected in the captured image. Try holding closer or pick a photo.")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hasLocationPermission = checkLocationPermission()
        viewModel.setLocationPermissionGranted(hasLocationPermission)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val a11y = uiState.privacySettings.accessibilityPrefs
            LanAuditTheme(
                highContrast = a11y.highContrastMode,
                reducedMotion = a11y.reducedMotion,
                largeTargets = a11y.largeTargetsEnabled
            ) {
                val lockState = uiState.appLockState
                val isLocked = !uiState.initialStoreLoaded || (lockState.lockEnabled && lockState.isLocked)

                // Protect recent-apps preview & screenshots whenever Screenshot Protection is enabled OR while locked / booting
                LaunchedEffect(uiState.privacySettings.screenshotProtectionEnabled, isLocked) {
                    if (uiState.privacySettings.screenshotProtectionEnabled || isLocked) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }

                LaunchedEffect(uiState.initialStoreLoaded, isLocked) {
                    if (uiState.initialStoreLoaded && isLocked && !promptActive && lockState.errorKind == LockErrorKind.NONE) {
                        launchBiometricUnlock()
                    }
                }

                if (!uiState.initialStoreLoaded) {
                    // Section 3: Hide sensitive displays until initial encrypted settings & lock state load
                    Surface(modifier = Modifier.fillMaxSize(), color = AuditColors.Background) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = AuditColors.Cyan, modifier = Modifier.size(40.dp))
                            Spacer(Modifier.height(12.dp))
                            Text("Loading encrypted vault...", style = MaterialTheme.typography.bodyMedium, color = AuditColors.TextSecondary)
                        }
                    }
                } else if (isLocked) {
                    Surface(modifier = Modifier.fillMaxSize(), color = AuditColors.Background) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = AuditColors.Cyan, modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(14.dp))
                            Text("LAN Audit Locked", style = MaterialTheme.typography.titleLarge, color = AuditColors.TextPrimary)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = lockState.statusMessage
                                    ?: "Authenticate with biometrics or your device screen lock to access encrypted local audit records.",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (lockState.errorKind != LockErrorKind.NONE) AuditColors.Amber else AuditColors.TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(20.dp))
                            Button(
                                onClick = { launchBiometricUnlock() },
                                colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420))
                            ) { Text("Authenticate") }

                            if (lockState.errorKind == LockErrorKind.AUTH_UNAVAILABLE) {
                                Spacer(Modifier.height(10.dp))
                                OutlinedButton(onClick = { openAndroidSettingsAction(Settings.ACTION_SECURITY_SETTINGS) }) {
                                    Text("Open Android Security Settings")
                                }
                            }
                        }
                    }
                } else {
                    LanAuditNavApp(
                        viewModel = viewModel,
                        hasLocationPermission = hasLocationPermission,
                        canAuthenticateDevice = queryDeviceAuthAvailability() == AuthAvailability.AVAILABLE,
                        onRequestLocationPermission = {
                            viewModel.markLaunchingExternalPicker()
                            locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                        },
                        onOpenUrl = { url -> openExternalUrl(url) },
                        onOpenRtspExternal = { rtspUrl -> openRtspInPlayer(rtspUrl) },
                        onInstallShizuku = { openShizukuPlayStore() },
                        onOpenShizuku = { launchShizukuApp() },
                        onShareSummary = { text -> shareTextSummary(text) },
                        onRequestExport = { kind ->
                            pendingExportKind = kind
                            pendingBackupPassphrase = null
                            pendingGuestWifiPayload = null
                            viewModel.markLaunchingExternalPicker()
                            createDocumentLauncher.launch(viewModel.suggestedExportFilename(kind))
                        },
                        onRequestEncryptedBackupExport = { pw, opts ->
                            pendingExportKind = ExportKind.ENCRYPTED_BACKUP
                            pendingBackupPassphrase = pw
                            pendingSelectiveBackupOptions = opts
                            pendingGuestWifiPayload = null
                            viewModel.markLaunchingExternalPicker()
                            createDocumentLauncher.launch(viewModel.suggestedExportFilename(ExportKind.ENCRYPTED_BACKUP))
                        },
                        onRequestEncryptedBackupRestorePreview = { pw ->
                            pendingBackupPassphrase = pw
                            viewModel.markLaunchingExternalPicker()
                            openBackupPreviewLauncher.launch(arrayOf("*/*"))
                        },
                        onRequestGuestWifiPdfExport = { payload ->
                            pendingExportKind = ExportKind.GUEST_WIFI_QR_PDF
                            pendingGuestWifiPayload = payload
                            pendingBackupPassphrase = null
                            viewModel.markLaunchingExternalPicker()
                            createDocumentLauncher.launch(viewModel.suggestedExportFilename(ExportKind.GUEST_WIFI_QR_PDF))
                        },
                        onPickImageBytes = { callback ->
                            pendingImageIsQrScan = false
                            pendingImageCallback = callback
                            viewModel.markLaunchingExternalPicker()
                            pickImageLauncher.launch(arrayOf("image/*"))
                        },
                        onScanQrFromCamera = {
                            viewModel.markLaunchingExternalPicker()
                            runCatching { captureQrCameraLauncher.launch(null) }
                                .onFailure { viewModel.showMessage("No camera application available; use Pick QR Photo or manual ID entry.") }
                        },
                        onScanQrFromImage = {
                            pendingImageIsQrScan = true
                            pendingImageCallback = null
                            viewModel.markLaunchingExternalPicker()
                            pickImageLauncher.launch(arrayOf("image/*"))
                        },
                        onOpenAndroidSettings = { action -> openAndroidSettingsAction(action) },
                        onStartMonitoringRequest = { startMonitoringWithPermissionCheck() }
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onActivityForegrounded(SystemClock.elapsedRealtime())
    }

    override fun onResume() {
        super.onResume()
        hasLocationPermission = checkLocationPermission()
        viewModel.setLocationPermissionGranted(hasLocationPermission)
    }

    override fun onStop() {
        viewModel.onActivityBackgrounded(
            isChangingConfigurations = isChangingConfigurations,
            elapsedRealtimeMs = SystemClock.elapsedRealtime()
        )
        super.onStop()
    }

    private fun queryDeviceAuthAvailability(): AuthAvailability {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        return when (BiometricManager.from(this).canAuthenticate(authenticators)) {
            BiometricManager.BIOMETRIC_SUCCESS -> AuthAvailability.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> AuthAvailability.NONE_ENROLLED
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> AuthAvailability.HARDWARE_UNAVAILABLE
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> AuthAvailability.SECURITY_UPDATE_REQUIRED
            else -> AuthAvailability.UNSUPPORTED
        }
    }

    private fun launchBiometricUnlock() {
        val availability = queryDeviceAuthAvailability()
        viewModel.onAuthAvailabilityChecked(availability)
        if (availability != AuthAvailability.AVAILABLE) return

        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

        val executor = ContextCompat.getMainExecutor(this)
        promptActive = true
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    promptActive = false
                    viewModel.onAuthSucceeded()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    promptActive = false
                    val kind = when (errorCode) {
                        BiometricPrompt.ERROR_USER_CANCELED,
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                        BiometricPrompt.ERROR_CANCELED -> LockErrorKind.USER_CANCELLED
                        BiometricPrompt.ERROR_LOCKOUT -> LockErrorKind.TEMPORARY_LOCKOUT
                        BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> LockErrorKind.PERMANENT_LOCKOUT
                        BiometricPrompt.ERROR_NO_BIOMETRICS,
                        BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL,
                        BiometricPrompt.ERROR_HW_UNAVAILABLE -> LockErrorKind.AUTH_UNAVAILABLE
                        else -> LockErrorKind.USER_CANCELLED
                    }
                    viewModel.onAuthError(kind, errString.toString())
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock LAN Audit")
            .setSubtitle("Verify your biometrics or device PIN/pattern/password")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    private fun openAndroidSettingsAction(action: String) {
        viewModel.markLaunchingExternalPicker()
        val intent = Intent(action).apply {
            if (action == Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES) {
                data = Uri.parse("package:$packageName")
            }
        }
        runCatching { startActivity(intent) }
            .onFailure {
                runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
                    .onFailure { viewModel.showMessage("Could not open Android Settings on this device.") }
            }
    }

    private fun startMonitoringWithPermissionCheck() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                viewModel.markLaunchingExternalPicker()
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        viewModel.startMonitoring()
    }

    private fun checkLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun openExternalUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { viewModel.showMessage("No browser app found to open $url") }
    }

    private fun openRtspInPlayer(rtspUrl: String) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(rtspUrl), "video/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(Intent.createChooser(intent, "Open RTSP stream in player (e.g. VLC)"))
        } catch (_: ActivityNotFoundException) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rtspUrl))) }
                .onFailure { viewModel.showMessage("Install VLC or an RTSP-capable player to open this stream.") }
        }
    }

    private fun openShizukuPlayStore() {
        val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${ShizukuArpBridge.SHIZUKU_PACKAGE}"))
        runCatching { startActivity(marketIntent) }
            .onFailure { openExternalUrl(ShizukuArpBridge.SHIZUKU_PLAY_STORE_URL) }
    }

    private fun launchShizukuApp() {
        val launchIntent = packageManager.getLaunchIntentForPackage(ShizukuArpBridge.SHIZUKU_PACKAGE)
        if (launchIntent != null) startActivity(launchIntent) else openShizukuPlayStore()
    }

    private fun shareTextSummary(summary: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "LAN Audit Summary")
            putExtra(Intent.EXTRA_TEXT, summary)
        }
        startActivity(Intent.createChooser(intent, "Share LAN Audit Summary"))
    }
}
