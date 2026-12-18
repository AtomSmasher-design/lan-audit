# LAN Audit - Privacy Statement (v4.9.20 Beta 1)

LAN Audit is designed from the ground up as an **offline-first, zero-telemetry** personal diagnostic tool.

## What LAN Audit Does NOT Collect or Transmit
- Zero analytics SDKs, advertising SDKs, crash reporters, tracking pixels, or cloud accounts.
- LAN Audit does not save router or Wi-Fi passwords. Android handles saving a network when you choose to connect. Connected network names can appear in local audit history. Guest Wi-Fi QR credentials stay transient in memory and are cleared immediately on request or exit.
- Zero Android cloud backup or device-to-device transfer (`android:allowBackup="false"`, explicit legacy and Android 12+ exclusion rules verified in the final merged manifest).

## What Can Leave Your Phone
- **Manufacturer search.** The public edition asks before using it and you can switch it off in Settings. Enabling it lifts the master block on external checks. The Personal edition enables manufacturer lookup automatically when the preference is unset. While it is on, the first 6 characters of each new MAC address (9 for address ranges that several makers share) are sent over HTTPS to [maclookup.app](https://maclookup.app) to find the maker. For devices in your inventory, makers missing from the built-in offline list are searched first and every device MAC is checked; for nearby Wi-Fi access points, only makers missing from the built-in offline list are searched. That service also sees your internet address, as any website does. Full MAC addresses, local IP addresses, device names and Wi-Fi names are never sent. Answers are saved in the encrypted store, so the same prefix is normally sent once every six months. Private (randomised) device addresses are not sent. For a nearby access point with a private address, the likely original maker prefix is used.
- **Reverse DNS.** During an audit the app looks up names for local IP addresses. These queries go to the DNS resolver used by your phone, so an external resolver can receive the local IP address being looked up.
- **Optional internet checks** (connectivity, public IP, speed test) are disabled by default and show their destination before you start them.
- The **master switch** in Settings blocks the manufacturer search and all optional internet checks.

## How Local Data Is Protected
- All persistent audit stores, baselines, floor plans, receipts, and photos are encrypted on-device with **AES-256-GCM** using keys protected by **Android Keystore** (`EncryptedStoreCipher` and `EncryptedAttachmentStore`).
- Automatic plaintext persistence fallback is prohibited. If Keystore is unavailable or invalidated, existing encrypted files remain preserved and temporary memory-only operation is strictly opt-in.
- Optional Biometric / Device Credential App Lock with configurable auto-lock timeout (`Immediate`, `30s`, `1m`, `5m`, `15m`) and optional `FLAG_SECURE` screenshot/recents protection.
- Allow-listed Redaction Engine consistently pseudonymises SSIDs, BSSIDs, IPs, MACs, hostnames, notes, and nested before/after diff structures across Redacted PDF, CSV, JSON, and IPAM exports.
