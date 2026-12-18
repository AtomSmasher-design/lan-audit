# LAN Audit for Android · 4.9.20 Beta 1

Find out what changed on your home network, which rooms have weak Wi-Fi and when your connection dropped. LAN Audit runs on **Android 8.0 or newer** and is free for personal, non-commercial use.

[Download the signed beta](https://github.com/AtomSmasher-design/lan-audit/releases/tag/v4.9.20-beta.1) · [Privacy](PRIVACY.md) · [Personal-use licence](LICENSE)

## Getting started

Install the public APK from the release page. If you already use the signed public beta, install over it to keep local data. An encrypted backup is a useful precaution. The Personal edition has its own data store.

1. Connect to your Wi-Fi and choose **Start Audit**.
2. Review the devices and label the ones you recognise. A router client list can help fill gaps. Leave out credentials.
3. Save a baseline once you are happy with the list. Open **History** to compare it with future audits.

Android may require precise location permission and Location switched on for Wi-Fi names and nearby networks. The main audit can run without Shizuku. VPN and Private DNS expectations are optional. The app cannot establish whether your router sends all traffic through a VPN.

## Features

- **Device inventory** — Identify devices from local discovery, advertised services, web page titles, router client lists and manufacturer clues. Add names, notes and trust labels. See last-seen times, shared addresses and devices that need confirmation. Optional Shizuku support can improve MAC visibility on compatible phones.
- **Router and security review** — Inspect gateway details, reported hardware models, visible services and possible camera devices. Review the security score, its coverage and the checks behind it. Keep track of router maintenance and checklist items.
- **Network history** — Save a baseline, compare later audits, inspect changes on the network map and revisit earlier snapshots. Keep separate profiles for different networks.
- **Wi-Fi Lab** — See nearby Wi-Fi networks, signal strength, band and channel information where Android allows. Log signal changes, compare rooms, build a coverage heatmap and explore estimated access-point placement.
- **Connection diagnostics** — Use the fault finder, check broadband connectivity, review VPN and Private DNS expectations, and run optional public IP and speed checks. Start passive monitoring to record outages, recoveries and observed uptime.
- **Home network tools** — Plan addresses on a /24 subnet, maintain an asset register, create guest Wi-Fi QR codes, record incidents and follow troubleshooting, travel and power-cut checklists.
- **Privacy and reports** — Use encrypted local storage, optional app lock and screenshot protection, encrypted backups and restore, and PDF, CSV or JSON reports with redacted sharing options.

## What changed since the 4.9.10 public beta

- Improved device names, manufacturer lookup and identification of routers that report a model. Devices sharing a MAC address are tracked separately by IP.
- Router imports flag conflicting hardware addresses, including lists that mix single-line and multi-line entries.
- Historical audits keep their recorded devices and scores. Late device checks and live imports are kept separate from past snapshots.
- Improved outage tracking during Wi-Fi and mobile handovers, timed Wi-Fi logs and recovery after a restart.
- Fixed reopening crashes, checklist persistence, incomplete deletion and storage recovery. Retry Encryption checks for existing encrypted records before saving a temporary fallback.
- Improved backup handling, export replacement and redacted labels for devices that share an address.

## Privacy and limits

Core audits work locally without an account, advertising or telemetry. Android and your network can limit what is visible. A missing device may be asleep or isolated. A manufacturer match alone cannot establish an exact model, and a score cannot guarantee network security.

The public edition asks before enabling manufacturer searches. These searches send an address prefix to maclookup.app. Reverse DNS can expose local IPs to your configured DNS resolver. Optional internet checks contact external services. The master switch blocks manufacturer lookups and optional internet checks. See the [privacy notes](PRIVACY.md) for details.

## Beta feedback

Try whichever features interest you on a network you own or have permission to assess. [Share feedback or report a bug](https://github.com/AtomSmasher-design/lan-audit/issues/new/choose). A short description of what you noticed is welcome. Please leave out network names, addresses, credentials, QR codes, backups and unredacted screenshots.

## Verify your download

Compare the APK SHA-256 with `SHA256SUMS.txt` on the release page. Use Android SDK Build Tools to verify the signing certificate.

```sh
apksigner verify --print-certs LAN-Audit-4.9.20-beta1.apk
```

Official signing certificate SHA-256

```text
8a96ad41a102c4187ca34b9352fe05eb170d113c2909f1407b898e94b03701d1
```

## Build from source

Use JDK 17, Android SDK 35 and the included Gradle wrapper. On Windows use `gradlew.bat`.

```sh
./gradlew testPersonalDebugUnitTest testPublicCandidateDebugUnitTest
./gradlew assemblePublicCandidateRelease
```

The public package is `com.lanaudit.publicapp`, version code 26. A local release build is unsigned unless you supply a signing configuration.

## Credits and terms

Created and directed by **AtomSmasher-design** with engineering assistance from Gemini Neon, OpenAI ChatGPT and Claude.

The [LAN Audit Personal Use Licence](LICENSE) permits personal testing and private modifications. Please share the official link instead of redistributing builds. [Third-party components](THIRD-PARTY-NOTICES.md) retain their own licences.
