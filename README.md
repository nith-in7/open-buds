<div align="center">

# OpenBuds

**One open-source, privacy-first Android app for all your Bluetooth earbuds & headsets.**

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3--or--later-D71920?style=flat-square)](LICENSE)
[![Android](https://img.shields.io/badge/Android-9%2B%20(API%2028)-18181C?style=flat-square&logo=android&logoColor=white)](app/build.gradle.kts)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-18181C?style=flat-square&logo=kotlin&logoColor=white)](build.gradle.kts)
[![CI](https://img.shields.io/github/actions/workflow/status/nith-in7/open-buds/ci.yml?style=flat-square&label=CI)](https://github.com/nith-in7/open-buds/actions/workflows/ci.yml)
[![Models](https://img.shields.io/badge/Catalog-326%20Models%20%C2%B7%2017%20Brands-18181C?style=flat-square)](protocol/src/main/resources/device_catalog.json)

<br />

[Why OpenBuds?](#why-openbuds) • [Screenshots](#screenshots) • [Features](#features) • [Supported Brands](#supported-brands--protocols) • [Tested Hardware](#real-devices-tested) • [Install](#installation) • [Privacy & Safety](#privacy-safety--permissions) • [Contributing](#contributing)

</div>

---

## Why OpenBuds?

Most wireless earbuds lock essential controls—ANC/Transparency switching, hardware EQ, touch remapping, in-ear detection, and accurate L/R/Case battery levels—behind **brand-specific companion apps**.

If you own earbuds or headphones from more than one brand (or use AirPods on Android), you are forced to install multiple heavy proprietary apps that often:
- Demand account sign-ins, cloud sync, and analytics/telemetry
- Run persistent background services that drain battery and fight over Bluetooth sockets
- Abandon older models or clutter simple controls with ads and upsells

**OpenBuds replaces all of them with a single, fast, open-source Android app:**
- **One unified cockpit** across **17 brands & 326 cataloged models**—plus universal support for *any* standard Bluetooth headset
- **Zero accounts, zero telemetry, zero ads** (the Google Play build has **zero `INTERNET` permission**)
- **Hardware-safe by design:** every vendor driver is gated by a strict `WriteGuard` opcode allow-list that **never** sends risky OTA/DFU firmware-flashing or factory-reset commands
- **Crisp dot-matrix UI** built in Jetpack Compose with OLED Dark & Crisp Light themes, live 3D hardware renders, and 4 home-screen widgets

---

## Screenshots

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/connect-hub.png" width="240" alt="OpenBuds Device Hub" /><br />
      <sub><b>Multi-Brand Device Hub</b><br />Auto-detects connected headsets & nearby devices</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/device-telemetry.png" width="240" alt="Live Hardware Telemetry & Noise Control" /><br />
      <sub><b>Telemetry & Noise Control</b><br />Live L/C/R battery gauges, ANC & Transparency levels</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/sound-eq.png" width="240" alt="Spatial Audio & Equalizer" /><br />
      <sub><b>Sound & Equalizer</b><br />Spatial Audio, 5-band EQ curve & on-bud DSP presets</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/controls-call-automation.png" width="240" alt="Touch Remapping & Call Automation" /><br />
      <sub><b>Touch Map & Call Rules</b><br />Remap L/R gestures & auto-switch ANC on calls</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/widgets.png" width="240" alt="Home Screen Widgets" /><br />
      <sub><b>4 Home-Screen Widgets</b><br />Studio Cockpit, 3D Tile, Quick Pill & Control Deck</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/sensors-find-buds.png" width="240" alt="In-Ear Detection & Find My Earbuds" /><br />
      <sub><b>Sensors & Find My Earbuds</b><br />In-ear detection toggle & L/R locator tone</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/device-management.png" width="240" alt="Device Management Sheet" /><br />
      <sub><b>Device Management</b><br />Rename, firmware/driver info, quick disconnect & unpair</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/preferences-appearance.png" width="240" alt="Preferences & Themes" /><br />
      <sub><b>Themes & Connection UX</b><br />OLED Dark / Crisp Light, auto-open & background service</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/preferences-updates.png" width="240" alt="Sleep Timer & Open Source Info" /><br />
      <sub><b>Sleep Timer & Updates</b><br />Auto-pause countdown & opt-in GitHub update check</sub>
    </td>
  </tr>
</table>

---

## Features

### Works with *Any* Bluetooth Earbuds / Headset
- **Universal Battery Monitoring:** Android system HFP battery, BLE Battery Service (`0x180F`), and Google Fast Pair split L/R/Case battery
- **Phone-Side Pro EQ:** 5-band `DynamicsProcessing` equalizer even when earbuds lack hardware EQ
- **Find My Earbuds:** Routed left/right high-frequency stereo locator tone (or native hardware chime where supported)
- **On-Call Auto ANC Automation:** Detects cellular & VoIP calls with configurable delay and restores your previous noise mode when the call ends
- **Playback Sleep Timer:** Automatically pauses media after a preset or custom countdown
- **4 Home-Screen Widgets & Quick Settings Tile:** Toggle ANC / Transparency / Off directly from your launcher or notification shade
- **Read-Only Chipset & GATT Probe:** Inspect SDP UUIDs, BLE GATT services, and RFCOMM channels to help add new headsets

### Deep Native Protocol Control (Supported Devices)
- Real-time **L / R / Case battery & charging status**
- **ANC / Transparency / Adaptive / Off** modes and intensity levels
- **Hardware EQ presets & custom multi-band EQ**
- **Spatial Audio**, **Low-Latency / Game Mode**, **In-Ear Detection**, **Dual Connection**, and **Touch Gesture Remapping**
- **Offline v2 JSON Device Catalog** (`326` models) with optional local JSON file import and interactive Demo Mode

---

## Supported Brands & Protocols

OpenBuds uses a modular, pure-Kotlin `ProtocolRegistry` plugin architecture. Only controls actually supported by your hardware are shown—no fake toggles.

| Brand(s) | Driver / Protocol | Transport | Key Capabilities |
|---|---|---|---|
| **Nothing / CMF** | `NothingDriver` | RFCOMM SPP | L/R/Case battery, ANC/Transparency/Adaptive, EQ presets & 3-band custom EQ, Low-Lag, In-Ear Detection, Find Buds |
| **Jabra** | `JabraGnpDriver` & `JabraGaiaDriver` | RFCOMM SPP / GAIA v3 | PID model ID, ANC/HearThrough levels, 5-band Music EQ, Spatial Sound & Head Tracking, In-Ear Detection, MyControls remapping |
| **OnePlus / OPPO / realme / DIZO** | `OnePlusDriver` (OPOv1) | RFCOMM SPP | Neckbands & TWS, split/single battery, ANC/Transparency, Sound Master EQ + custom EQ, Spatial Audio, Game Mode, Touch, Find Buds |
| **boAt** | `BoatBesDriver` (BES TOTA v2) | RFCOMM SPP (AES-128-CBC) | L/R/Case battery, ANC/Ambient/Levels, 7-band EQ, Spatial Audio, 8-gesture Touch Map, In-Ear Detection, Beast Mode |
| **Apple AirPods & Beats** | `AppleAapDriver` + `AppleContinuityParser` | BLE Continuity + AAP | Rootless L/R/Case battery & charging, Ear Detection, ANC/Transparency/Adaptive/Off |
| **Sony** | `SonyTandemDriver` (Tandem MDR v2) | RFCOMM SPP | Single/dual/case battery, NC/ASM modes, EQ presets |
| **Samsung Galaxy Buds** | `SamsungBudsDriver` | RFCOMM SPP | L/R/Case battery, ANC/Ambient, 6 EQ presets, Game Mode, Find My Earbuds |
| **Bose** | `BoseBmapDriver` (BMAP) | RFCOMM SPP | QC35 / QC45 / NC700 / QC Ultra battery, firmware, ANC/Aware modes |
| **Anker Soundcore** | `SoundcoreDriver` | RFCOMM SPP | Battery, ANC/Transparency/Normal, EQ presets, Game Mode |
| **Sennheiser** | `SennheiserGaiaDriver` (GAIA v3) | RFCOMM GAIA | Momentum / Accentum battery, firmware, ANC/Transparency, On-Head Detection |
| **JBL** | `JblDriver` (Harman-AA) | BLE GATT (`0xAA` TLV) | Tour / Live / Tune / Wave battery, ANC/Ambient/TalkThru, Spatial Audio, Find My Buds |
| **Noise / Bluetrum** | `BluetrumAbMateDriver` (AB-Mate) | RFCOMM SPP / BLE GATT | Battery, ANC/Transparency, 10-band EQ, Game Mode, In-Ear Detection, Spatial Audio, Find Buds |
| **JieLi ODM Chipsets** | `JieliRcspDriver` | BLE GATT (`0xAE00`) | Allow-listed read-only battery & status transport |

### Real Devices Tested

The following physical headsets have been tested directly with OpenBuds on a **Nothing Phone (2a)** (`A142` / `PacmanIND`):

| Device | Brand / Form Factor | Driver / Protocol | Verified On Hardware |
|---|---|---|---|
| **Jabra Elite 10** (`PID 11846`, FW `4.6.0`) | Jabra (TWS) | `JabraGnpDriver` (RFCOMM SPP + Fast Pair BLE) | L/R/Case battery & dock/charging state, ANC / HearThrough levels, 5-band custom Music EQ & presets, Spatial Sound & Head Tracking, In-Ear Detection, MyControls remapping, real-time sync with bud gestures & Jabra Sound+ |
| **OnePlus Nord Buds 4 Pro** (`PID 066814`, FW `158`) | OnePlus (TWS) | `OnePlusDriver` (OPOv1 RFCOMM SPP) | L/R/Case battery & wear state, ANC (`HIGH` / `MID` / `LOW` / `ADAPTIVE`) & Transparency, EQ presets (`BALANCED` / `SERENADE` / `BASS`) + 10-band EQ (`31Hz–16kHz`), 8 touch gestures, Spatial Audio, Game Mode, In-Ear Detection |
| **OnePlus Bullets Wireless Z3** | OnePlus (Neckband) | `OnePlusDriver` (OPOv1 RFCOMM SPP) | Connected Neckband detection, Neckband UI form factor, single battery, 3D Spatial Audio, Sound Master EQ + Custom EQ, Game Mode (hides unsupported TWS ANC / wear / case controls) |
| **boAt Airdopes Supreme** (FW `0.0.4.2`) | boAt (TWS) | `BoatBesDriver` (BES TOTA v2 · RFCOMM SPP + AES-128-CBC) | `0x9F` BES handshake, L/R/Case battery (`0x04`), live L/R In-Ear Detection (`0x07`), Spatial Audio (`0x15`), 8-gesture Touch Map (`0x10` / `0x01`), 7-band EQ (`0x13`), Beast Mode (`0x1A`) |
| **realme TechLife Buds T100** (`PID 060020`, FW `1.1.0.65`) | realme (TWS) | `OnePlusDriver` (OPOv1 RFCOMM SPP) | Split L/R battery (`N/A` case gating), Sound Master EQ presets, Game Mode, single-slot touch remapping (`0x8108` / `0x0401`), and `0x8100` hardware capability gating (hides unsupported ANC, Wear Detection, Dual Connection, Spatial Audio & BassWave) |
| **CMF Buds** (FW `1.0.5.049`) | CMF by Nothing (TWS) | `NothingDriver` (RFCOMM SPP) | Device identification, battery telemetry polling, and `0xE002` real-time docking & in-ear placement state preservation |
| **Sony WH-CH720N** (FW `1.1.4`) | Sony (Over-Ear) | `SonyTandemDriver` (MDR v2 · RFCOMM) | 1% battery telemetry (`0x22`/`0x23`), `0x06`/`0x07` handshake & capability gating, ANC / Off / Transparency (`0x66`–`0x69`) + 1–20 level slider, hardware EQ presets (`0x10`–`0x17`, `0xA0`–`0xA2`), 5-band custom EQ (`400Hz–16kHz`) & Clear Bass |
| **NOISE EARBUDS** (Bluetrum `0x0642`) | Noise (TWS) | Universal / `BluetrumAbMateDriver` (RFCOMM SPP) | Live HFP battery telemetry, Phone-side 5-band Pro EQ (`DynamicsProcessing`), Find My Earbuds locator tone, and safe hiding of unverified toggles when vendor TLVs aren't returned |

> **Note:** Beyond the physical devices verified above, OpenBuds ships an offline catalog of **326 models across 17 brands** (`device_catalog.json`) backed by host JVM protocol tests and safe `WriteGuard` command allow-lists. If you test OpenBuds on another supported headset, feel free to report what works via GitHub Issues or a Pull Request!

---

## Installation

OpenBuds is distributed in **two flavors** built from the exact same codebase:

| Flavor | Where to Get It | Network Permission | Updates |
|---|---|---|---|
| **`github`** | [GitHub Releases](https://github.com/nith-in7/open-buds/releases) / [Obtainium](https://github.com/ImranR98/Obtainium) | `INTERNET` *(used **only** when you tap "Check for Updates")* | Manual in-app check or automatic via Obtainium |
| **`play`** | Google Play *(coming soon)* | **None (100% offline)** | Automatic via Google Play |

> **Tip for GitHub APK users:** Add `https://github.com/nith-in7/open-buds` to **Obtainium** for automatic signed APK updates.

---

## Privacy, Safety & Permissions

OpenBuds collects **zero personal data, zero analytics, and zero telemetry**. See the full [Privacy Policy](PRIVACY_POLICY.md) and [Security & Hardware Safety Policy](SECURITY.md).

- **`WriteGuard` Hardware Safety:** Every protocol driver enforces an explicit opcode allow-list. Dangerous commands (OTA/DFU firmware flashing, bootloader, factory reset) are strictly prohibited.
- **`BLUETOOTH_SCAN` (`neverForLocation`) & `BLUETOOTH_CONNECT`:** Discover, pair, and communicate with your Bluetooth audio devices without requesting location access.
- **`FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS`, & Companion Device:** Keep live battery telemetry, widgets, Quick Settings Tile, and On-Call ANC responsive while connected.
- **`MODIFY_AUDIO_SETTINGS`:** Powers the phone-side 5-band Pro EQ and Find My Earbuds locator tone.
- **`SYSTEM_ALERT_WINDOW` (optional):** Off by default; enables auto-opening OpenBuds when earbuds connect.

---

## Architecture & Building from Source

OpenBuds is split into two Gradle modules:
- **`:protocol`** — Pure Kotlin/JVM module with **zero Android dependencies** (`LinkTransport`, `ProtocolRegistry`, `DeviceCatalog` v2 JSON parser, `DemoDriver`, `WriteGuard`, and all protocol codecs).
- **`:app`** — Android Jetpack Compose app (`minSdk = 28`, `targetSdk = 36`, JDK 17) with `MainViewModel`, Compose UI screens, RFCOMM/BLE transports, software EQ, widgets, and background services.

```bash
git clone https://github.com/nith-in7/open-buds.git
cd open-buds
./gradlew :protocol:test :app:testPlayDebugUnitTest :app:testGithubDebugUnitTest :app:lintPlayDebug :app:lintGithubDebug :app:assembleGithubDebug --no-daemon
```

---

## Contributing

Contributions are welcome—whether you want to add a new earbud model to [`device_catalog.json`](protocol/src/main/resources/device_catalog.json), contribute a new chipset driver, or submit `HeadsetProbe` UUIDs for an unsupported device!

- [Contributing Guide](CONTRIBUTING.md)
- [Engineering & AI Agent Guide](AGENTS.md)
- [Security & Hardware Safety](SECURITY.md)
- [Code of Conduct](CODE_OF_CONDUCT.md)

---

## License, Credits & Disclaimer

Licensed under the **GNU General Public License v3.0 or later** ([LICENSE](LICENSE)).

Bundled fonts under **SIL Open Font License 1.1** (`app/src/main/assets/licenses/`):
- **Doto** (Google Fonts)
- **IBM Plex Mono & IBM Plex Sans** (IBM)

Protocol research and clean-room/GPL-3.0 interoperability knowledge informed by [PairFree](https://github.com/Omega-Destroyer/PairFree), [QuickBuds](https://github.com/spizganed/QuickBuds), and [Earshot](https://github.com/HellzYeahh/earshot).

> **Trademark Disclaimer:** OpenBuds is an independent open-source project and is not affiliated with, endorsed by, or sponsored by Apple, Beats, boAt, Bose, CMF, DIZO, Google, Jabra, JBL, Noise, Nothing, OnePlus, OPPO, realme, Samsung, Sennheiser, Sony, or Soundcore. All product names, model numbers, and trademarks belong to their respective owners and are used strictly for hardware identification and interoperability.
