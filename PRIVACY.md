# LAN Audit — Privacy Statement (v4.9.10 Beta 1)

LAN Audit is designed from the ground up as an **offline-first, zero-telemetry** personal diagnostic tool.

## What LAN Audit Does NOT Collect or Transmit
- Zero analytics SDKs, advertising SDKs, crash reporters, tracking pixels, or cloud accounts.
- Zero automatic external network requests. Optional internet checks (connectivity, public IP, optional speed test) are **disabled by default**, guarded by a Master External Diagnostic Kill-Switch, and display destination/disclosure details before explicit user initiation.
- LAN Audit does not save router or Wi-Fi passwords. Android handles saving a network when you choose to connect. Connected network names can appear in local audit history. Guest Wi-Fi QR credentials stay transient in memory and are cleared immediately on request or exit.
- Zero Android cloud backup or device-to-device transfer (`android:allowBackup="false"`, explicit legacy and Android 12+ exclusion rules verified in the final merged manifest).

## How Local Data Is Protected
- All persistent audit stores, baselines, floor plans, receipts, and photos are encrypted on-device with **AES-256-GCM** using keys protected by **Android Keystore** (`EncryptedStoreCipher` and `EncryptedAttachmentStore`).
- Automatic plaintext persistence fallback is prohibited. If Keystore is unavailable or invalidated, existing encrypted files remain preserved and temporary memory-only operation is strictly opt-in.
- Optional Biometric / Device Credential App Lock with configurable auto-lock timeout (`Immediate`, `30s`, `1m`, `5m`, `15m`) and optional `FLAG_SECURE` screenshot/recents protection.
- Allow-listed Redaction Engine consistently pseudonymises SSIDs, BSSIDs, IPs, MACs, hostnames, notes, and nested before/after diff structures across Redacted PDF, CSV, JSON, and IPAM exports.

