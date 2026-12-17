# LAN Audit for Android

**4.9.4 Beta 1** · Android 8.0 or newer · Free for personal use

Find out which devices appeared on your home network, compare Wi-Fi coverage between rooms and keep a record of connection problems. Start with a local audit, review the devices you recognise and save a baseline to compare with your next audit.

[Download the signed beta](https://github.com/AtomSmasher-design/lan-audit/raw/e2092b28093a0628c5ef2b4993b4b7f19f1dddb3/LAN-Audit-4.9.4-beta1.apk) · [Verify the download](https://github.com/AtomSmasher-design/lan-audit/tree/e2092b28093a0628c5ef2b4993b4b7f19f1dddb3) · [Report a bug](https://github.com/AtomSmasher-design/lan-audit/issues/new/choose) · [Personal-use licence](LICENSE)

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
