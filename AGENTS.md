# AGENTS.md — OpenBuds Engineering & Agent Guide

Welcome to **OpenBuds** (`GPL-3.0-or-later`), an open-source Universal Earbuds & Bluetooth Audio Management app for Android built with **Kotlin + Jetpack Compose** and a **Nothing OS–inspired** dot-matrix UI.

This document gives AI agents and contributors an accurate architectural map, safety rules, protocol specs, and extension recipes before editing any file.

---

## 1. Core Architectural Rules & Constraints

1. **Pure-Kotlin `:protocol` Boundary:**
   - Everything under `protocol/src/main/kotlin/` MUST remain **pure Kotlin/JVM** with **zero Android imports** (`android.*`, `androidx.*`).
   - JSON parsing inside `:protocol` uses the zero-dependency `org.openbuds.protocol.catalog.JsonLite` so tests run cleanly on host JVM without Android `org.json` stub differences.
2. **Safety First (`WriteGuard`):**
   - Every vendor protocol driver (`NothingDriver`, `JabraGnpDriver`, `JabraGaiaDriver`, `BoatBesDriver`, `JieliRcspDriver`) MUST gate all outbound commands through `WriteGuard` using an explicit allow-list.
   - **NEVER** emit OTA/DFU firmware flashing, factory reset, bootloader, or unverified raw memory commands.
3. **Privacy, Licensing & Offline Boundaries:**
   - License: **GNU GPL-3.0-or-later** (`LICENSE`).
   - Do **not** embed proprietary companion-app API keys, vendor auth tokens, obfuscated secrets, or credential-bypass logic.
   - The `play` flavor is **100% offline** with **no `INTERNET` permission** (`app/src/main/AndroidManifest.xml`); the `github` flavor (`app/src/github/AndroidManifest.xml`) adds `INTERNET` strictly for the manual user-triggered GitHub Releases version check in `PlatformAppUpdateChecker`. Custom catalog overrides are imported locally from a user-selected JSON file via `DeviceCatalogSyncRepository`.
4. **Live Hardware & UI Rules:**
   - Only expose UI controls backed by an active hardware protocol (`DeviceCapabilities`) or `DemoDriver` — never show fake toggles that do nothing on real earbuds.
   - Disconnect cleanly (`EarbudsConnectionManager.disconnect()`) if Bluetooth ACL / A2DP+HFP drops, and never catch-and-swallow `CancellationException` inside transport loops.
   - Inside Compose `@Preview` functions, avoid reading `StateFlow.value` directly inside `@Composable` bodies (wrap initial state in `remember { ... }`) to satisfy `StateFlowValueCalledInComposition`.
   - Maintain `minSdk = 28` compatibility (`@RequiresApi(31)` / `Build.VERSION.SDK_INT >= 31` guards for Android 12+ APIs like `AudioManager.OnModeChangedListener` and `CompanionDeviceService`).

---

## 2. Repository Structure

```text
protocol/                              # Pure Kotlin/JVM module
├── src/main/resources/
│   └── device_catalog.json            # Multi-brand v2 offline JSON catalog (326 entries across 17 brands)
├── src/main/kotlin/org/openbuds/protocol/
│   ├── EarbudState.kt                 # Unified state, BatteryStatus, Capabilities, UiFormFactor
│   ├── EarbudDriver.kt                # EarbudDriver contract, ProtocolAction, WriteGuard
│   ├── LinkTransport.kt               # LinkTransport, TransportSpec (Rfcomm / BleGatt), DeviceFingerprint
│   ├── ProtocolRegistry.kt            # Self-registering ProtocolDriverFactory plugin registry
│   ├── DeviceIdentifier.kt            # Legacy/direct UUID & OUI fingerprinting helpers
│   ├── catalog/
│   │   ├── JsonLite.kt                # Pure-Kotlin RFC-8259 JSON parser & formatter
│   │   └── DeviceCatalog.kt           # ModelSpec, ModelUiSpec, DeviceCatalog, DeviceCatalogParser
│   ├── boat/
│   │   ├── Aes128Cbc.kt               # Pure-Kotlin AES-128-CBC (IV 00..0F, zero-padded)
│   │   ├── BesTotaFrame.kt            # 0x9F + HEAD/TAIL + CRC32 framing & ECDH-style seed mix
│   │   ├── BoatBesDriver.kt           # BES TOTA v2 driver (boAt Supreme/Prime/Nirvana/Rockerz)
│   │   └── BoatCatalog.kt             # Backward-compatible typealiases -> org.openbuds.protocol.catalog
│   ├── jieli/
│   │   └── JieliRcspDriver.kt         # Read-only allow-listed JieLi RCSP BLE GATT plugin (0xAE00)
│   ├── nothing/
│   │   ├── NothingFrame.kt
│   │   └── NothingDriver.kt           # Nothing / CMF RFCOMM driver (55 60 01 + CRC16/MODBUS)
│   ├── jabra/
│   │   ├── JabraGnpPacket.kt
│   │   ├── JabraGaiaPacket.kt
│   │   └── JabraDriver.kt             # Jabra GNP + Qualcomm GAIA v3 drivers
│   ├── oneplus/
│   │   ├── OpoFrame.kt                # 0xAA + LEB128 OPOv1 framing & WriteGuard allow-list
│   │   └── OnePlusDriver.kt           # OnePlus / OPPO / realme / DIZO HeyMelody driver (Neckbands & TWS)
│   ├── soundcore/
│   │   └── SoundcoreDriver.kt         # Anker Soundcore RFCOMM driver (08 EE / 09 FF + sum8)
│   ├── sony/
│   │   └── SonyTandemDriver.kt        # Sony Tandem MDR v2 RFCOMM driver (0x3E..0x3C + ACK)
│   ├── bose/
│   │   └── BoseBmapDriver.kt          # Bose BMAP RFCOMM driver (QC / NC / Ultra)
│   ├── samsung/
│   │   └── SamsungBudsDriver.kt       # Samsung Galaxy Buds RFCOMM driver (0xFD..CRC16..0xDD)
│   ├── sennheiser/
│   │   └── SennheiserGaiaDriver.kt    # Sennheiser GAIA v3 RFCOMM driver (vendor 0x0495)
│   ├── jbl/
│   │   └── JblDriver.kt               # JBL Harman-AA BLE GATT driver (0xAA TLV + listening modes)
│   ├── apple/
│   │   ├── AppleContinuityParser.kt   # Apple BLE Continuity Proximity parser (0x004C / 0x07)
│   │   └── AppleAapDriver.kt          # Apple AirPods & Beats AAP driver (L2CAP 0x1001 + Continuity)
│   ├── bluetrum/
│   │   └── BluetrumAbMateDriver.kt    # Noise / Bluetrum AB-Mate (0xAB 0x23 TLV + SPP CRC16 / BLE 0xFF01)
│   ├── fastpair/
│   │   └── FastPairStream.kt          # Google Fast Pair RFCOMM battery/model parser
│   └── demo/
│       └── DemoDriver.kt              # EarbudDriver implementation for Virtual Demo & Catalog Previews
└── src/test/kotlin/org/openbuds/protocol/
    └── ...                            # JUnit 5 host JVM tests (43 tests)

app/                                   # Android Jetpack Compose application (minSdk 28, targetSdk 36)
├── src/main/kotlin/org/openbuds/app/
│   ├── OpenBudsApp.kt                 # Application manual DI container
│   ├── MainActivity.kt                # Single Activity host collecting MainViewModel state
│   ├── data/
│   │   ├── DeviceCatalogSyncRepository.kt # Offline JSON catalog + local import disk cache
│   │   └── UserPreferencesStore.kt    # Persisted darkTheme & CallAncSettings (KTX prefs)
│   ├── bluetooth/
│   │   ├── RfcommTransport.kt         # LinkTransport over BluetoothSocket (secure/insecure + ch fallback)
│   │   ├── BleGattTransport.kt        # LinkTransport over BluetoothGatt (Write + CCCD Notify)
│   │   ├── BluetoothDeviceMonitor.kt  # Paired/A2DP/HFP/ACL monitor + manual overrides
│   │   ├── EarbudsConnectionManager.kt# Active session lifecycle & DemoDriver launcher
│   │   ├── HeadsetProbe.kt            # Read-only SDP + BLE GATT + BAS + RFCOMM prober
│   │   └── FastPairBatteryMonitor.kt
│   ├── audio/
│   │   ├── SoftwareEqEngine.kt        # Phone-side 5-band DynamicsProcessing EQ
│   │   └── FindMyEarbudsPlayer.kt     # One-sided stereo tone generator
│   ├── service/
│   │   ├── EarbudsService.kt          # Foreground service, CompanionDeviceService, AncTileService
│   │   └── CallAncAutomator.kt        # Cellular/VoIP call detection + A2DP->HFP debounce
│   └── ui/
│       ├── MainViewModel.kt           # AndroidViewModel UDF state/intent coordinator (DeviceTab)
│       ├── motion/EarbudMotion.kt     # FormFactorHeroScene, AncAtmosphereWave, ScanningRadarIndicator
│       ├── components/DotMatrixComponents.kt
│       ├── theme/OpenBudsTheme.kt     # OLED Dark & Crisp Light themes + SIL OFL fonts
│       └── screens/                   # ConnectScreen, HomeScreen, SoundScreen, AutomationsScreen,
│                                      # DeviceScreen, CatalogJsonSyncCard
└── src/test/kotlin/org/openbuds/app/  # JUnit 5 unit tests (CatalogSyncRepositoryTest, CallAncAutomatorTest)
```

---

## 3. Protocol Summary

### A. BES TOTA v2 (`boAt`, `BoatBesDriver`)
- **Transport:** Classic RFCOMM SPP (`66666666-6666-6666-6666-666666666666`), insecure socket preferred.
- **Wire Frame:** `0x9F + frameLen(u32LE) + "HEAD" + len(u32LE) + payload + crc32(u32LE) + "TAIL"`.
- **Handshake:** `0x01 0x10` host random -> `0x02 0x10` bud random -> SHA256/key mix (`Aes128Cbc`, IV `00..0F` zero-padded) -> `0x03 0x10` confirm -> `0x00 0x10 ... suc`.
- **Encrypted Inner Frame:** `[0x08, 0x63, lenLo, lenHi, cmd, ...args]` -> AES-128-CBC.
- **Verified Allow-Listed Commands (`WriteGuard`):**
  - `0x04` Battery: `[0x01]` Left, `[0x02]` Right, `[0x03]` Case (`1 = Left`, `2 = Right`, `3 = Case`).
  - `0x07` In-Ear Detection: `[0x00]` read / `[0x00, 0x01/0x00]` toggle; subTypes `0` (state + L/R), `1` (Left push), `2` (Right push).
  - `0x10` / `0x01` Touch Read & Write: 8 slots (`SINGLE`/`DOUBLE`/`TRIPLE`/`LONG_PRESS` x L/R).
  - `0x12` ANC / Ambient: `[0x01]` read; `[0x02, mode]` write (`1=ANC`, `2=Ambient`, `5=ANC_LOW`, `6=ANC_MID`, `7=ANC_HIGH`, `4=OFF` or `3=OFF` on `Nirvana Zenith`/`Nebula`).
  - `0x13` 7-Band EQ: `[0x04, b0..b6]` for `60, 120, 250, 750, 2000, 5000, 15000 Hz` (`-5..+5 dB` encoded as `(gain + 5)` bytes `0..10`).
  - `0x15` Spatial Audio: `[0x01]` read, `[0x02, 0x01/0x02]` write.
  - `0x1A` Low Latency / Beast Mode: `[0x00]` read, `[0x00, 0x01/0x00]` write.

### B. OnePlus / OPPO / realme OPOv1 (`OnePlusDriver`) & Verified Quirks
- **Transport:** Classic RFCOMM SPP (`00001101-...` or HeyMelody `079A770E-...`), seqless frames supported on older realme/OPPO firmware (byte[2] `0x04`).
- **Capability Gating (`0x8100` bitmap & `0x810D` snapshot):**
  - Bitmap bits: `3=KeyFn`, `4=WearDetection`, `5=FindBuds`, `8=ANC`, `10=EQ`, `29=DualConnection`, `34=CustomEQ`, `38=BassWaveLevel`.
  - **realme TechLife Buds T100 (`060020`, JieLi silicon running OPOv1):** bitmap `00 8f 0c` (bits 4, 29, 34, 38 all `0`). `0x810D` echoes queried IDs (`04 01`, `11 00`, `1B 00`, `1D 00`), so `hasWearDetection` (bit 4), `hasDualConnection` (bit 29), and `hasBassWave` (bit 38) are gated by `0x8100` bitmap bits + write-back rejection (`pending*Verify`) and `NO_SPATIAL_PIDS` (`060020`, `061412`, `062812`). Closed/unwired case byte `03 00` (`lvl=0, chg=false`) maps to `null` (`N/A`).
  - **Game Mode IDs (`0x06` vs `0x28`):** Some buds (`T100`) return `06 01` and `28 00` in the same `0x810D` packet; track `activeGameFeatureId` so the inactive sibling does not overwrite `lowLatency`.
  - **EQ Presets:** realme uses `0=Nature Balance`, `1=Bass Boost+`, `2=Clear Vocals`, `3=Clear Bass`; `066814` (Nord Buds 4 Pro) uses `0=Balanced`, `1=Serenade`, `2=Bass` + 10-band custom EQ (`31..16kHz`) and ANC bit slots `4=HIGH`, `5=MID`, `6=LOW`, `7=ADAPTIVE`.
  - **Touch Gestures (`0x0401`):** OnePlus/HeyMelody writes the full `0x8108` table, whereas realme (`realme Link` `TLHeadsetConnectionImp.N5`) writes only the single modified entry (`count=1`, `[01, dev, 01, act, fn]`), avoiding the `04 01 04 00` both-buds slot in full-table writes.
  - **BassWave & Dual Connection:** `FEAT_BASSWAVE` (`0x1D`) + `0x0124`/`0x041B` (`FB 05 <s8 -5..+5>`); `FEAT_DUAL_DEVICE` (`0x11`).

### C. Noise / Bluetrum AB-Mate (`BluetrumAbMateDriver`) & System Battery Fallbacks
- **Noise Chipset Split:** Classic Noise buds (e.g., `NOISE EARBUDS`, Bluetrum `0x0642`) use HFP battery or Bluetrum AB-Mate (`0xAB 0x23`); `Noise Master Buds` / `Noise Buds 1` run BES TOTA v2 (`BOAT_BES`). `BluetrumAbMateProtocolFactory` yields (`0`) whenever `catalogMatch` specifies a non-Bluetrum `driverFamily`.
- **No-Fake-Toggles Watchdog:** Unverified `BluetrumAbMateDriver` controls start hidden until TLV responses (`0x27` handshake/TLV) confirm them, and `EarbudsConnectionManager` runs a 4-second `hasReceivedVendorRx` watchdog invoking `driver.onHandshakeTimeout()` when hardware stays silent.
- **System Battery Fallback:** `BluetoothDeviceMonitor.readSystemBatterySnapshot()` combines HFP `getBatteryLevel()` with Android Fast Pair metadata (`getMetadata(10..15)` L/R/Case + charging) via reflection (`minSdk = 28`) for any battery fields left `null` by the vendor driver.

### D. Other Supported Drivers
- **Nothing / CMF (`NothingDriver`)**: RFCOMM (`AEAC4A03-...`, ch `15`), `55 60 01` + CRC-16/MODBUS.
- **Jabra (`JabraGnpDriver` / `JabraGaiaDriver`)**: Classic SPP (`ch 3`) for GNP; `00001107-...` for GAIA v3.
- **JieLi RCSP (`JieliRcspDriver`)**: BLE GATT (`0xAE00`/`0xAE01`/`0xAE02`), `FE DC BA ... EF` framing (battery/sys-info read-only).

---

## 4. Offline JSON Catalog (`device_catalog.json`)

OpenBuds reads `protocol/src/main/resources/device_catalog.json` offline and supports optional local JSON file imports via `DeviceCatalogSyncRepository`. Supported payloads:
- OpenBuds **v2** (`schemaVersion: 2`, `models: [...]` with `brand`, `protocolId`, `features`, `quirks.ancOffByte`, `ui.formFactor`, `ui.accentColor`)
- OpenBuds **v1** (`models: [...]`)
- Vendor-shaped envelopes (`{ "data": [{ "hearableName": ..., "featureList": [...] }] }`)

`UiFormFactor` values (`TWS_STEM_CASE`, `TWS_COMPACT`, `NECKBAND`, `OVER_EAR`, `OPEN_EAR`) drive `FormFactorHeroScene` animations automatically per model.

---

## 5. How to Add a New Headset / Chipset Plugin

1. **Create the pure-Kotlin driver** under `protocol/src/main/kotlin/org/openbuds/protocol/<vendor>/` implementing `EarbudDriver` + strict `WriteGuard`.
2. **Add a `ProtocolDriverFactory` entry** in `ProtocolRegistry.factories` returning `matchScore(...)`, `transportSpec(...)` (`TransportSpec.Rfcomm` or `TransportSpec.BleGatt`), and `createDriver(...)`.
3. **Add model metadata** to `protocol/src/main/resources/device_catalog.json` (capabilities, quirks, `protocolId`, `ui.formFactor`).
4. **Add host JVM unit tests** in `protocol/src/test/kotlin/org/openbuds/protocol/` verifying packet framing, `WriteGuard`, and `ProtocolRegistry.resolve(...)`.

No UI screen or `EarbudsConnectionManager` edits are needed for standard capabilities.

---

## 6. Build, Lint & Test Commands

Run all checks cleanly from the repository root:

```bash
# Run pure-Kotlin protocol unit tests + Android app unit tests + Android Lint + Debug APKs
./gradlew :protocol:test :app:testPlayDebugUnitTest :app:testGithubDebugUnitTest :app:lintPlayDebug :app:lintGithubDebug :app:assemblePlayDebug :app:assembleGithubDebug --no-daemon

# Install GitHub debug build over ADB
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk
```
