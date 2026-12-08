# OpenBuds

An open-source (**GPL-3.0-or-later**), **100% offline** Universal Earbuds & Headset Management Application for Android built with **Kotlin + Jetpack Compose** and a dot-matrix UI.

## Features

- **Universal Baseline (Any Bluetooth Earbuds/Headset):**
  - System, BLE Battery Service (`0x180F`), and Google Fast Pair battery monitoring
  - Phone-side 5-band Parametric / Graphic EQ (`DynamicsProcessing`)
  - Find My Earbuds (routed one-sided stereo tone)
  - Companion Device Manager (`CDM`) presence wakeups
  - **On-Call Auto ANC** automation (`AudioManager` call-mode detection with persisted debounce & restore)
  - Quick Settings Tile (`AncTileService`) to cycle Off / ANC / Transparency
  - Read-only **Chipset & GATT Probe** (`HeadsetProbe`) for fingerprinting SDP UUIDs, BLE GATT services, and RFCOMM channels
- **Supported Protocol Drivers (`ProtocolRegistry` Plugins):**
  - **boAt / BES TOTA v2 (`BoatBesDriver`):** Classic RFCOMM (`66666666-6666-6666-6666-666666666666`, insecure preferred), `0x9F` + `HEAD..TAIL` + AES-128-CBC framing. Supports L/R/Case battery, In-Ear Detection + live L/R wear status, Spatial Audio, 8-gesture Touch Customization, ANC / Ambient / Low-Mid-High levels, 7-band Hardware EQ + presets, Low Latency / Beast Mode, and strict `WriteGuard`.
  - **CMF / Nothing (`NothingDriver`):** Classic RFCOMM (`AEAC4A03-DFF5-498F-843A-34487CF133EB`, ch 15 fallback), `55 60 01` + CRC-16/MODBUS framing, L/R/Case battery, ANC/Transparency/Adaptive modes, EQ presets & 3-band custom EQ, low-lag game mode, in-ear detection, find earbuds.
  - **Jabra (`JabraGnpDriver` & `JabraGaiaDriver`):** SPP (`00001101-...`, ch 3 fallback) for GNP devices (Elite 10 / 10 Gen 2 / 8 Active / 7 Pro / 85t / 75t, Evolve2) with PID-to-model identification, ANC/HearThrough levels, 5-band Music EQ (`0x13/0x7D` + `0x13/0x7E`), Spatial Sound (`0x13/0xE4`), In-Ear Detection (`0x13/0x92` + `0x13/0x8E`), and MyControls button remapping (`0x13/0x9A`); GAIA v3 (`00001107-...`) for Elite 2/3/4/5 & Connect 5t.
  - **OnePlus / OPPO / realme / DIZO (`OnePlusDriver`):** Classic RFCOMM (`00001107-...` / `0000079A-...` / SPP, ch 15 fallback), `0xAA` + LEB128 OPOv1 framing supporting neckbands (OnePlus Bullets Wireless Z3 / Z2 ANC / Z2, OPPO Enco M31–M33, realme Buds Wireless) and TWS buds with single/dual battery, Sound Master EQ + 6-band custom EQ, 3D Spatial Audio, Game Mode, ANC/Transparency, Find My Earbuds, and `WriteGuard`.
  - **Anker Soundcore (`SoundcoreDriver`):** Classic RFCOMM (`011CF5DA-...` / `0CF12D31-...` / SPP), `08 EE` / `09 FF` + sum8 framing for battery, ANC/Transparency/Normal, EQ presets, and Game Mode.
  - **Sony (`SonyTandemDriver`):** Classic RFCOMM (`956C7B26-...` / `96CC203E-...`), Tandem MDR v2 (`0x3E..0x3C` + stop-and-wait ACK) for single/dual/case battery, NC/ASM, and EQ presets.
  - **Bose (`BoseBmapDriver`):** Classic RFCOMM SPP, BMAP framing (`[block, func, flags, len]`) for QC35 / QC45 / NC700 / QC Ultra battery, firmware, and ANC/Aware modes.
  - **Samsung Galaxy Buds (`SamsungBudsDriver`):** Classic RFCOMM (`2E73A4AD-...` / `A23D00BC-...`), `0xFD..CRC-16/XMODEM..0xDD` framing for L/R/Case battery, ANC/Ambient, 6 EQ presets, Game Mode, and Find My Earbuds.
  - **Sennheiser (`SennheiserGaiaDriver`):** Classic RFCOMM GAIA v3 (`00001107-...`, vendor `0x0495`) for Momentum / Accentum battery, firmware, ANC/Transparency, and On-Head Detection.
  - **JBL (`JblDriver`):** BLE GATT Harman-AA (`65786365-...`, `0xAA` TLV) for Tour / Live / Tune / Wave battery, spatial audio, ANC/Ambient/TalkThru, and Find My Buds.
  - **Apple AirPods & Beats (`AppleAapDriver` + `AppleContinuityParser`):** BLE Continuity Proximity (`0x004C`/`0x07`) battery/charging/model parser + AAP/AACP (`74EC2172-...`, `04 00 04 00`) for battery, ear detection, and ANC/Transparency/Adaptive/Off with strict `WriteGuard`.
  - **JieLi RCSP (`JieliRcspDriver`):** BLE GATT (`0xAE00`/`0xAE01`/`0xAE02`, `FE DC BA .. EF`) allow-listed battery/status transport plugin over `BleGattTransport`.
  - **Noise / Bluetrum AB-Mate (`BluetrumAbMateDriver`):** Classic RFCOMM SPP (`00001101-...` ch 1 fallback with 2-byte `app_crc16`) and BLE GATT (`0xFF01`/`0xFDB3`), `0xAB 0x23` TLV framing for Noise Earbuds / Bluetrum-chipset earbuds (`0x0642`), ANC/Transparency/Normal, 10-band EQ + presets, Low-Latency Game Mode, In-Ear Detection, Spatial Audio, Find My Earbuds, and strict `WriteGuard`.
- **Multi-Brand Offline JSON Catalog:**
  - Bundled offline v2 `device_catalog.json` (`326` model entries across `17` brands: `Apple`, `Beats`, `boAt`, `Bose`, `CMF by Nothing`, `DIZO`, `Jabra`, `JBL`, `Noise`, `Nothing`, `OnePlus`, `OPPO`, `realme`, `Samsung`, `Sennheiser`, `Sony`, and `Soundcore`) driving protocol capabilities, hardware quirks, and adaptive form-factor animations (`FormFactorHeroScene`).
  - Optional local JSON file import (`DeviceCatalogSyncRepository`) with atomic disk caching and interactive model/demo browsing.

## Privacy, Flavors & Permissions

OpenBuds ships in two distribution flavors from the same codebase:
- **`play` (Google Play):** **100% offline** with **zero `INTERNET` permission** and zero networking code. Updates are delivered via Google Play.
- **`github` (GitHub Releases / Obtainium):** Adds `INTERNET` permission **solely** for the manual **Check for Updates** button in Preferences (queries `api.github.com/repos/nith-in7/open-buds/releases/latest` only when tapped and opens the verified release page in your browser).

OpenBuds collects **zero telemetry, analytics, or personal data** in either flavor.

- `BLUETOOTH_SCAN` (`neverForLocation`) & `BLUETOOTH_CONNECT`: Discover, pair, and communicate with your Bluetooth earbuds/headsets.
- `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS`, & Companion Device permissions: Keep active earbud telemetry, widgets, and Quick Settings Tile responsive while connected.
- `MODIFY_AUDIO_SETTINGS`: Power the phone-side 5-band EQ and Find My Earbuds audio tone.
- `SYSTEM_ALERT_WINDOW` (optional): Enables auto-opening the app when earbuds connect.

## Modules & Documentation

- `:protocol` — Pure Kotlin/JVM module (zero Android dependencies) containing `LinkTransport`, `ProtocolRegistry`, `DeviceCatalog` v2 JSON schema/parser, `DemoDriver`, `WriteGuard` allow-lists, and protocol codecs.
- `:app` — Android app with `MainViewModel` (UDF), Compose screens (`Connect`, `Home`, `Sound`, `Controls`, `Device`, `Preferences`) with `@Preview`s and `EarbudMotion` animations, `RfcommTransport`, `BleGattTransport`, `BluetoothDeviceMonitor`, `DeviceCatalogSyncRepository`, `UserPreferencesStore`, `CallAncAutomator`, and background services.
- **Developer / AI Agent Guide:** See [AGENTS.md](AGENTS.md)
- **Contributing Guide:** See [CONTRIBUTING.md](CONTRIBUTING.md)
- **Privacy Policy:** See [PRIVACY_POLICY.md](PRIVACY_POLICY.md)
- **Security & Hardware Safety:** See [SECURITY.md](SECURITY.md)
- **Code of Conduct:** See [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)

## Build, Lint & Test

```bash
git clone https://github.com/nith-in7/open-buds.git
cd open-buds
./gradlew :protocol:test :app:testPlayDebugUnitTest :app:testGithubDebugUnitTest :app:lintPlayDebug :app:lintGithubDebug :app:assembleGithubDebug --no-daemon
```

## License, Credits & Disclaimer

Licensed under the **GNU General Public License v3.0 or later** ([LICENSE](LICENSE)).  
Fonts bundled under **SIL Open Font License 1.1** (`app/src/main/assets/licenses/`):
- **Doto** (Google Fonts)
- **IBM Plex Mono & IBM Plex Sans** (IBM)

Protocol research and clean-room/GPL-3.0 interoperability knowledge informed by [PairFree](https://github.com/Omega-Destroyer/PairFree), [QuickBuds](https://github.com/spizganed/QuickBuds), and [Earshot](https://github.com/HellzYeahh/earshot).

**Trademark Disclaimer:** OpenBuds is an independent open-source project and is not affiliated with, endorsed by, or sponsored by Apple, Beats, boAt, Bose, CMF, DIZO, Google, Jabra, JBL, Noise, Nothing, OnePlus, OPPO, realme, Samsung, Sennheiser, Sony, or Soundcore. All product names, model numbers, and trademarks belong to their respective owners and are used strictly for hardware identification and interoperability.
