package com.lanaudit.app.diagnostics

import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.BaselineComparisonEngine
import com.lanaudit.app.data.ExportFormatter
import com.lanaudit.app.data.SecurityScoringEngine
import com.lanaudit.app.inventory.AssetQrScanValidation
import com.lanaudit.app.inventory.QrCodeEngine
import com.lanaudit.app.model.BatterySourceItem
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.MonitoringSessionSpan
import com.lanaudit.app.model.NetworkBaseline
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.OutageCategory
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.OutageOutcome
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.model.PowerEquipmentItem
import com.lanaudit.app.model.ProposedApNode
import com.lanaudit.app.model.SelfTestCheckResult
import com.lanaudit.app.model.SelfTestReport
import com.lanaudit.app.model.ShizukuState
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.model.VirtualFloorWall
import com.lanaudit.app.model.WallMaterial
import com.lanaudit.app.network.SignalDiagnosticsMath
import com.lanaudit.app.security.BackupAttachmentManifestEntry
import com.lanaudit.app.security.EncryptedAttachmentStore
import com.lanaudit.app.security.EncryptedStoreCipher
import com.lanaudit.app.security.PortableBackupContainer
import com.lanaudit.app.security.PortableBackupManifest
import com.lanaudit.app.security.StoreCryptoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Isolated internal Application Health & Self-Test Runner (Section 4J).
 *
 * Uses strictly an EPHEMERAL in-memory AES-256-GCM key and a temporary subdirectory inside
 * cacheDir with synthetic fixtures — NEVER touches production Android Keystore keys or live
 * user audit records!
 */
object AppSelfTestRunner {
    const val CHECK_COUNT = 12

    /**
     * Generates a fresh ephemeral AES-256-GCM [StoreCryptoEngine] held strictly in RAM
     * for the duration of a single self-test run.
     */
    fun createEphemeralSelfTestCrypto(): StoreCryptoEngine = object : StoreCryptoEngine {
        private val magic = byteArrayOf('L'.code.toByte(), 'A'.code.toByte(), 'E'.code.toByte(), '2'.code.toByte())
        private val random = SecureRandom()
        private var key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256, random) }.generateKey()

        override fun isKeystoreAvailable(): Boolean = true

        override fun encrypt(plaintext: ByteArray): EncryptedStoreCipher.CryptoWriteResult {
            return try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key)
                val iv = cipher.iv
                val ct = cipher.doFinal(plaintext)
                val out = ByteArrayOutputStream(magic.size + 8 + iv.size + ct.size)
                DataOutputStream(out).use { dos ->
                    dos.write(magic)
                    dos.writeInt(iv.size)
                    dos.write(iv)
                    dos.writeInt(ct.size)
                    dos.write(ct)
                }
                EncryptedStoreCipher.CryptoWriteResult.Success(out.toByteArray())
            } catch (t: Throwable) {
                EncryptedStoreCipher.CryptoWriteResult.TemporaryFailure(t.message ?: "Ephemeral encrypt failed")
            }
        }

        override fun decrypt(envelope: ByteArray): EncryptedStoreCipher.DecryptionOutcome {
            if (envelope.size < 16) return EncryptedStoreCipher.DecryptionOutcome.FormatError("Too short")
            return try {
                DataInputStream(ByteArrayInputStream(envelope)).use { dis ->
                    val m = ByteArray(4).also { dis.readFully(it) }
                    require(m.contentEquals(magic)) { "Invalid envelope header" }
                    val iv = ByteArray(dis.readInt()).also { dis.readFully(it) }
                    val ct = ByteArray(dis.readInt()).also { dis.readFully(it) }
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                    EncryptedStoreCipher.DecryptionOutcome.Success(cipher.doFinal(ct))
                }
            } catch (t: Throwable) {
                EncryptedStoreCipher.DecryptionOutcome.FormatError(t.message ?: "Ephemeral decrypt failed")
            }
        }

        override fun resetKey(): Boolean {
            key = KeyGenerator.getInstance("AES").apply { init(256, random) }.generateKey()
            return true
        }
    }

    suspend fun runAll(
        tempParentDir: File,
        cryptoEngine: StoreCryptoEngine = createEphemeralSelfTestCrypto()
    ): SelfTestReport = withContext(Dispatchers.IO) {
        val sandboxDir = File(tempParentDir, "selftest_${UUID.randomUUID().toString().take(8)}")
        sandboxDir.mkdirs()
        val checks = mutableListOf<SelfTestCheckResult>()

        try {
            // 1. Isolated Ephemeral AES-256-GCM Encryption / Decryption
            checks += runTimedCheck("1. Isolated Encryption / Decryption") {
                val sample = "LAN-AUDIT-SELFTEST-${UUID.randomUUID()}".toByteArray(Charsets.UTF_8)
                val enc = cryptoEngine.encrypt(sample)
                when (enc) {
                    is EncryptedStoreCipher.CryptoWriteResult.Success -> {
                        val dec = cryptoEngine.decrypt(enc.envelope)
                        if (dec is EncryptedStoreCipher.DecryptionOutcome.Success && dec.plaintext.contentEquals(sample)) {
                            true to "Ephemeral AES-256-GCM envelope verified (${enc.envelope.size} bytes); production keys untouched."
                        } else {
                            false to "Decryption returned unexpected result: $dec"
                        }
                    }
                    else -> false to "Encryption unavailable: $enc"
                }
            }

            // 2. Atomic Database Read / Write round-trip in isolated sandbox
            checks += runTimedCheck("2. Isolated Persistence Read / Write") {
                val repo = AuditRepository(sandboxDir, crypto = cryptoEngine)
                val profile = NetworkProfile("st_prof", "SelfTest Network", 1000L, 1000L)
                val saveRes = repo.saveNetworkProfile(profile)
                if (saveRes !is PersistenceResult.Success) {
                    false to "Save returned failure: $saveRes"
                } else {
                    val repoReload = AuditRepository(sandboxDir, crypto = cryptoEngine)
                    val reloaded = repoReload.loadStore()
                    val ok = reloaded.networkProfiles.any { it.id == "st_prof" && it.name == "SelfTest Network" }
                    ok to if (ok) "Atomic write and fresh-instance reload matched cleanly." else "Reloaded profile missing."
                }
            }

            // 3. Portable LAB4 Backup + Fresh Key Restore + Wrong Passphrase Rejection
            checks += runTimedCheck("3. Portable Backup (LAB4) & Fresh-Key Integrity") {
                val payload = "{\"selftest\":true}".toByteArray(Charsets.UTF_8)
                val attId = "att_${UUID.randomUUID().toString().replace("-", "").lowercase()}"
                val attBytes = "SYNTHETIC-ATTACHMENT-PAYLOAD".toByteArray(Charsets.UTF_8)
                val attSha = EncryptedAttachmentStore.sha256Hex(attBytes)
                val storeSha = EncryptedAttachmentStore.sha256Hex(payload)
                val pwGood = "SelfTest-Passphrase-99!".toCharArray()
                val pwBad = "Wrong-Passphrase-00!".toCharArray()
                val out = ByteArrayOutputStream()
                val manifest = PortableBackupManifest(
                    formatVersion = 4,
                    schemaVersion = 5,
                    createdAtEpochMs = 1000L,
                    appVersionName = "4.0.0-selftest",
                    storeJsonSha256 = storeSha,
                    storeJsonByteLength = payload.size,
                    attachments = listOf(BackupAttachmentManifestEntry(attId, attSha, attBytes.size))
                )
                val writeRes = PortableBackupContainer.writeLab4BackupStream(
                    outputStream = out,
                    passphrase = pwGood.copyOf(),
                    manifest = manifest,
                    storeJsonBytes = payload,
                    attachmentProvider = { id ->
                        if (id == attId) Result.success(attBytes)
                        else Result.failure(IllegalArgumentException("Unknown attachment"))
                    }
                )
                val blob = out.toByteArray()
                val goodDec = PortableBackupContainer.readAndVerifyBackupStream(ByteArrayInputStream(blob), pwGood.copyOf())
                val badDec = PortableBackupContainer.readAndVerifyBackupStream(ByteArrayInputStream(blob), pwBad.copyOf())
                val ok = writeRes.isSuccess &&
                    goodDec.isSuccess &&
                    goodDec.getOrThrow().storeJsonBytes.contentEquals(payload) &&
                    goodDec.getOrThrow().attachmentsById[attId]?.contentEquals(attBytes) == true &&
                    badDec.isFailure
                ok to if (ok) "LAB4 container + attachment SHA-256 verified; wrong passphrase rejected." else "Portable backup check failed."
            }

            // 4. Attachment Stage / Verify / Rollback Recovery (F2 invariant)
            checks += runTimedCheck("4. Attachment Stage / Verify / Rollback") {
                val attDir = File(sandboxDir, "att_check").apply { mkdirs() }
                val attStore = EncryptedAttachmentStore(attDir, crypto = cryptoEngine)
                val original = "ORIGINAL-FLOOR-PLAN-BYTES".toByteArray()
                val replacement = "REPLACEMENT-FLOOR-PLAN-BYTES".toByteArray()
                val staged1 = attStore.stageAndVerifyEncryptedAttachment(original).getOrThrow()
                attStore.promoteStagedAttachment(staged1).getOrThrow()
                val staged2 = attStore.stageAndVerifyEncryptedAttachment(replacement).getOrThrow()
                // Simulate aborted commit -> rollback staged2, original must stay readable!
                attStore.abortStaged(staged2)
                val readOrig = attStore.loadDecryptedAttachment(staged1.attachmentId).getOrNull()
                val readAborted = attStore.loadDecryptedAttachment(staged2.attachmentId)
                val ok = readOrig != null && readOrig.contentEquals(original) && readAborted.isFailure
                ok to if (ok) "Original attachment preserved intact after staged replacement rollback." else "Attachment rollback check failed."
            }

            // 5. Baseline Comparison & Identity Matching
            checks += runTimedCheck("5. Baseline Comparison & Identity Matching") {
                val baseDev = DeviceInfo(id = "AA:BB:CC:11:22:33", ip = "192.168.1.10", mac = "AA:BB:CC:11:22:33", trust = TrustClassification.TRUSTED)
                val newDev = DeviceInfo(id = "DD:EE:FF:44:55:66", ip = "192.168.1.99", mac = "DD:EE:FF:44:55:66", trust = TrustClassification.UNKNOWN)
                val baseline = NetworkBaseline(savedAtEpochMs = 1000L, gatewayIp = "192.168.1.1", devices = listOf(baseDev))
                val prof = NetworkProfile("p1", "Test", 1000L, 1000L, baseline = baseline)
                val net = NetworkContextInfo(gatewayIp = "192.168.1.1", isWifiConnected = true)
                val diff = BaselineComparisonEngine.compare(
                    profile = prof,
                    currentNetwork = net,
                    currentDevices = listOf(baseDev, newDev),
                    shizukuAvailable = true,
                    locationPermissionGranted = true
                )
                val ok = diff != null && diff.unchangedTrustedCount == 1 && diff.newlyObserved.size == 1 && diff.notCurrentlyVisible.isEmpty()
                ok to if (ok) "Detected 1 unchanged trusted + 1 newly observed device accurately." else "Unexpected diff result."
            }

            // 6. Security Scoring & Coverage calculation
            checks += runTimedCheck("6. Security Scoring & Coverage") {
                val net = NetworkContextInfo(gatewayIp = "192.168.1.1", wifiSecurityLabel = "WPA3", isWifiConnected = true, dnsServers = listOf("1.1.1.1"), privateDnsMode = "Strict", privateDnsHost = "dns.quad9.net")
                val gw = DeviceInfo(id = "192.168.1.1", ip = "192.168.1.1", isGateway = true, category = DeviceCategory.ROUTER, trust = TrustClassification.TRUSTED)
                val assess = SecurityScoringEngine.evaluate(
                    network = net,
                    devices = listOf(gw),
                    routerChecklistCheckedIds = setOf("unique_admin_pw", "wpa2_wpa3"),
                    baselineExists = false,
                    baselineComparison = null
                )
                val ok = assess.score in 0..100 && assess.coveragePercent in 1..100 && assess.findings.isNotEmpty()
                ok to "Score ${assess.score}/100 with ${assess.coveragePercent}% coverage and ${assess.findings.size} findings."
            }

            // 7. Allow-listed Export Redaction Canary Check
            checks += runTimedCheck("7. Export Redaction Canary Check") {
                val secretSsid = "CANARY-SSID-9988"
                val secretIp = "192.168.77.88"
                val secretMac = "DE:AD:BE:EF:12:34"
                val secretOwner = "CANARY-OWNER-XYZ"
                val dev = DeviceInfo(id = secretMac, ip = secretIp, mac = secretMac, customLabel = "CANARY-CAM", ownerLabel = secretOwner)
                val net = NetworkContextInfo(wifiSsid = secretSsid, gatewayIp = "192.168.77.1", isWifiConnected = true)
                val csv = ExportFormatter.toRedactedCsv(net, listOf(dev), assessment = null, comparison = null)
                val json = ExportFormatter.toJsonExport(
                    network = net,
                    devices = listOf(dev),
                    assessment = null,
                    comparison = null,
                    wifiMetrics = null,
                    surveys = emptyList(),
                    redacted = true
                )
                val leaked = listOf(secretSsid, secretIp, secretMac, secretOwner, "CANARY-CAM").any {
                    csv.contains(it, ignoreCase = true) || json.contains(it, ignoreCase = true)
                }
                (!leaked) to if (!leaked) "Zero canary identifiers present in redacted CSV & JSON." else "Redaction leaked canary identifier!"
            }

            // 8. QR Inventory Round-Trip & Safety Gate
            checks += runTimedCheck("8. QR Inventory Round-Trip & Safety") {
                val opaqueId = QrCodeEngine.generateOpaqueAssetId()
                val matrix = QrCodeEngine.encodeMatrix(opaqueId, 240)
                val pixels = QrCodeEngine.matrixToRgbPixels(matrix)
                val decoded = QrCodeEngine.decodeFromRgbPixels(matrix.width, matrix.height, pixels).getOrNull()
                val validPass = QrCodeEngine.validateAssetQrPayload(decoded) is AssetQrScanValidation.ValidOpaqueAssetId
                val urlBlocked = QrCodeEngine.validateAssetQrPayload("https://example.com/evil") is AssetQrScanValidation.Rejected
                val ok = decoded == opaqueId && validPass && urlBlocked
                ok to if (ok) "Opaque ID '$opaqueId' verified and external URL payload rejected." else "QR round-trip mismatch."
            }

            // 9. Honest Outage Availability & Coverage Math (F6 invariant)
            checks += runTimedCheck("9. Honest Outage Availability Maths") {
                val t0 = 1_700_000_000_000L
                val min = 60_000L
                val span = MonitoringSessionSpan("st_s1", startedAtEpochMs = t0, endedAtEpochMs = t0 + 10 * min)
                val outage = OutageEvent(
                    id = "st_o1",
                    startedAtEpochMs = t0 + 2 * min,
                    confirmedRecoveredAtEpochMs = t0 + 4 * min,
                    restoredAtEpochMs = t0 + 4 * min,
                    outcome = OutageOutcome.CONFIRMED_RECOVERY,
                    category = OutageCategory.WIFI_INTERRUPTION
                )
                val summary = OutageAnalyticsEngine.summarise(
                    events = listOf(outage),
                    spans = listOf(span),
                    nowEpochMs = t0 + 70 * min,
                    windowStartMs = t0,
                    windowEndMs = t0 + 70 * min
                )
                val ok = summary.reliabilityPercent == 80.0 && summary.observationCoveragePercent == 14.3
                ok to if (ok) "10m observed (8m up, 2m down) + 60m unmonitored -> 80.0% availability, 14.3% coverage." else "Outage maths mismatch: ${summary.reliabilityPercent}% / ${summary.observationCoveragePercent}%"
            }

            // 10. Diagnostic & Power Resilience Mathematics (Jitter, Channel, Wh/Health/Reserve)
            checks += runTimedCheck("10. Diagnostic & Power Resilience Maths") {
                val jitter = SignalDiagnosticsMath.calculateJitterMs(listOf(10.0, 14.0, 12.0))
                val ch = SignalDiagnosticsMath.frequencyToChannel(5180)
                val pwr = PowerResilienceCalculator.calculateRuntime(
                    equipment = listOf(PowerEquipmentItem("e1", "Router", 10.0, essential = true)),
                    batteries = listOf(
                        BatterySourceItem(
                            id = "b1",
                            name = "Bank",
                            ratedMah = 20_000,
                            cellVoltageV = 3.7,
                            typicalEfficiencyPercent = 80.0,
                            batteryHealthPercent = 100.0,
                            reservePercent = 0.0
                        )
                    )
                )
                val ok = jitter == 3.0 && ch == 36 && pwr.totalBatteryEnergyWh == 74.0 && pwr.typicalHours == 5.92
                ok to if (ok) "Jitter (3.0 ms), 5 GHz Ch 36, and Wh/runtime (74.0 Wh -> 5.92 h) verified." else "Math check mismatch."
            }

            // 11. Subnet IPAM & Multi-MAC Collision Analysis (v4.9.2)
            checks += runTimedCheck("11. Subnet IPAM & Collision Analysis") {
                val net = NetworkContextInfo(localIp = "192.168.50.10", gatewayIp = "192.168.50.1", subnetCidr = "192.168.50.0/24", isWifiConnected = true)
                val d1 = DeviceInfo(id = "d1", ip = "192.168.50.25", mac = "AA:BB:CC:00:00:01")
                val d2 = DeviceInfo(id = "d2", ip = "192.168.50.25", mac = "AA:BB:CC:00:00:02")
                val hist = listOf(com.lanaudit.app.model.ScanHistoryEntry("h1", 1000L, "192.168.50.0/24", devices = listOf(d2)))
                val rep = SubnetIpamEngine.buildReport(net, listOf(d1), hist, emptyList())
                val ok = rep.slots.size == 254 && rep.collisionAlerts.any { it.ipAddress == "192.168.50.25" }
                ok to if (ok) "254 host slots mapped and multi-MAC overlap on .25 flagged accurately." else "IPAM verification mismatch."
            }

            // 12. RF Path-Loss & Wall Attenuation Simulation Math (v4.9.2)
            checks += runTimedCheck("12. RF Path-Loss & Wall Attenuation Math") {
                val ap = ProposedApNode("ap1", "p1", "f1", "AP-1", 0.2f, 0.5f, -34f, "5 GHz")
                val wall = VirtualFloorWall("w1", "p1", "f1", 0.5f, 0.1f, 0.5f, 0.9f, WallMaterial.REINFORCED_CONCRETE)
                val clear = RfCoverageSimulator.predictBestRssiAt(0.8f, 0.5f, listOf(ap), emptyList(), 12f, 8f, 2.8)
                val walled = RfCoverageSimulator.predictBestRssiAt(0.8f, 0.5f, listOf(ap), listOf(wall), 12f, 8f, 2.8)
                val diff = clear.first - walled.first
                val ok = walled.second == 1 && diff in 13.5f..14.5f
                ok to if (ok) "Exact 2D wall intersection and -14 dB concrete attenuation verified (delta ${"%.1f".format(diff)} dB)." else "RF attenuation delta unexpected ($diff dB)."
            }
        } finally {
            runCatching { sandboxDir.deleteRecursively() }
        }

        SelfTestReport(
            executedAtEpochMs = System.currentTimeMillis(),
            allPassed = checks.all { it.passed },
            results = checks
        )
    }

    fun formatPrivacySafeDiagnosticReport(
        appVersion: String,
        buildType: String,
        apiLevel: Int,
        schemaVersion: Int,
        storageHealth: String,
        shizukuState: String,
        monitoringActive: Boolean,
        selfTestReport: SelfTestReport?
    ): String {
        val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK)
        return buildString {
            appendLine("=== LAN AUDIT PRIVACY-SAFE DIAGNOSTIC REPORT ===")
            appendLine("Generated: ${fmt.format(Date())}")
            appendLine("Version: $appVersion ($buildType) • Android API $apiLevel • Schema v$schemaVersion")
            appendLine("Storage Health: $storageHealth")
            appendLine("Shizuku State: $shizukuState • Passive Monitoring: ${if (monitoringActive) "Active" else "Off"}")
            appendLine("Note: Contains zero file paths, account details, SSIDs, MACs, IP addresses, device names, or personal assets.")
            if (selfTestReport != null) {
                appendLine()
                appendLine("Self-Test Summary: ${if (selfTestReport.allPassed) "ALL PASSED" else "ATTENTION REQUIRED"} (${selfTestReport.results.count { it.passed }}/${selfTestReport.results.size})")
                selfTestReport.results.forEach { r ->
                    appendLine(" [${if (r.passed) "PASS" else "FAIL"}] ${r.name} (${r.durationMs} ms) — ${r.detail}")
                }
            }
        }
    }

    private suspend fun runTimedCheck(
        name: String,
        block: suspend () -> Pair<Boolean, String>
    ): SelfTestCheckResult {
        val start = System.currentTimeMillis()
        val (ok, detail) = try {
            block()
        } catch (t: Throwable) {
            false to "Exception: ${t.javaClass.simpleName}: ${t.message}"
        }
        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(0L)
        return SelfTestCheckResult(name = name, passed = ok, detail = detail, durationMs = elapsed)
    }
}
