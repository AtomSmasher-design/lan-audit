# Third-Party Notices & Attributions — LAN Audit v4.9.10 Beta 1

LAN Audit compiles strictly against maintained open-source Android/Kotlin dependencies with zero analytics or proprietary telemetry SDKs.

| Component | Version | Licence | Purpose |
|---|---|---|---|
| Android Gradle Plugin | `8.7.3` | Apache-2.0 | Build toolchain |
| Kotlin / Kotlinx Coroutines / Serialization | `2.0.21` / `1.9.0` / `1.7.3` | Apache-2.0 | Language, async execution, JSON serialisation |
| AndroidX Compose BOM (UI `1.7.5`, Material 3 `1.3.1`) | `2024.10.01` | Apache-2.0 | Declarative UI & Material 3 |
| AndroidX Core KTX / Lifecycle / Activity / Biometric | `1.15.0` / `2.8.7` / `1.9.3` / `1.1.0` | Apache-2.0 | Android framework & authentication |
| ZXing Core (`com.google.zxing:core`) | `3.5.3` | Apache-2.0 | 100% offline QR matrix generation & image decoding |
| Shizuku API & Provider (`dev.rikka.shizuku`) | `13.1.5` | MIT | Optional narrowly scoped ARP neighbour lookup |
| JUnit 4 | `4.13.2` | EPL-1.0 | Automated JVM unit testing (test scope only) |
| Offline OUI Manufacturer Database (`OuiDatabase.kt`) | Curated local dataset | Public IEEE OUI registry metadata | 100% offline MAC vendor lookup (zero remote queries) |


## Shizuku API

MIT License

Copyright (c) 2021 RikkaW

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## Offline MAC assignments

Source: IEEE Registration Authority public MA-L, MA-M, MA-S and IAB listings (https://standards.ieee.org/products-programs/regauth/), retrieved 17 December 2026. The app includes 58,683 prefix/organisation pairs, omitting postal addresses, private and ambiguous assignments. Matches use the longest available prefix. A match identifies a registered organisation, not a guarantee of a specific product. The app does not query IEEE at runtime. No IEEE endorsement is implied.
