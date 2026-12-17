# LAN Audit for Android · 4.9.10 Beta 1

**Offline-first Wi-Fi and home network diagnostics** · Android 8.0 or newer · Free for personal use

Find out which devices appeared on your home network, compare Wi-Fi coverage between rooms and keep a record of connection problems. Start with a local audit, review the devices you recognise and save a baseline to compare with your next audit.

[Download the signed beta](https://github.com/AtomSmasher-design/lan-audit/raw/0165e4310a834f511d3581bf5654d81efba40ebc/LAN-Audit-4.9.10-beta1.apk) · [Verify the download](https://github.com/AtomSmasher-design/lan-audit/tree/0165e4310a834f511d3581bf5654d81efba40ebc) · [Report a bug](https://github.com/AtomSmasher-design/lan-audit/issues/new/choose) · [Personal-use licence](LICENSE)

## What changed in 4.9.10

- See clearer device names and offline adapter vendor matches. A private address can still leave a device unidentified.
- Open **Diagnostics → Wi-Fi Lab** to see nearby networks and use Android’s connection controls. Nearby Wi-Fi names are separate from devices observed on your LAN.
- Test optional Shizuku MAC access before running an audit.
- **Not seen in this audit** shows when a device was last seen. **Identity unconfirmed** flags an uncertain match when an IP address reappears without a MAC address.

### Signed APK verification

SHA-256 · `cf6fa0b61e1a28acac5fde7b1b42640707b75a296f956788358859298d893696`

Signing certificate SHA-256 · `8a96ad41a102c4187ca34b9352fe05eb170d113c2909f1407b898e94b03701d1`

## First run

1. Connect to a network you own or have permission to assess. Select **Start Audit**.
2. Review the gateway and device list. A silent device can be missed. An unfamiliar entry alone does not mean an intruder is present.
3. Save a trusted baseline after reviewing it. Use **History** to compare later audits.

Direct connection is the default. VPN and Private DNS checks are optional in **More → VPN Privacy Centre**. The app reads Android's VPN status. It cannot start a VPN or confirm coverage on a router. A router profile works with any provider and has no preset gateway prefix.

Shizuku is optional. If Android limits hardware addresses, you can still use the main diagnostics or paste a router client list. Never paste account credentials.

## What to try

- Compare two audits and review device history and changes.
- Check connection reliability, Wi-Fi measurements and the estimated effect of moving an access point.
- Review the /24 address planner. Unobserved addresses may already be in use.
- Test encrypted backup and restore using disposable sample data. Keep your passphrase safe.

## Privacy and beta feedback

[Privacy notes](PRIVACY.md) · [Dependencies](THIRD-PARTY-NOTICES.md)

Keep real network names, IP and MAC addresses, QR codes, passwords, backups, account details and unredacted screenshots out of public issues. Include your Android version, phone model, steps, expected behaviour and actual result. A report from a device without Shizuku or a VPN is particularly useful.

## Build from source

Use JDK 17, Android SDK 35 and the included Gradle wrapper. On Windows use gradlew.bat. For example

    ./gradlew testPersonalDebugUnitTest testPublicCandidateDebugUnitTest
    ./gradlew assemblePublicCandidateRelease

Without your own signing configuration the release build is unsigned. The official public package is com.lanaudit.publicapp. Compare the downloaded APK with SHA256SUMS.txt and the signing certificate fingerprint on the download verification page.

## Credits and terms

Created and directed by **AtomSmasher-design** with engineering assistance from **Gemini Neon** and **OpenAI ChatGPT (GPT)**.

The source is available for personal use and review under the [LAN Audit Personal Use Licence](LICENSE). Private modifications are allowed. Please share the official link instead of redistributing builds. Third-party components retain their own licences.
