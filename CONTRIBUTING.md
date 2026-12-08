# Contributing to OpenBuds

Thank you for contributing to **OpenBuds**! Whether you are adding a new headset model to the offline catalog, building a protocol driver, or fixing a UI bug, please read these guidelines before opening a pull request.

## Architecture Rules (Must Follow)

1. **Pure-Kotlin `:protocol` Module:**
   - Everything under `protocol/src/main/kotlin/` MUST remain **pure Kotlin/JVM** with **zero Android imports** (`android.*`, `androidx.*`).
   - Use `org.openbuds.protocol.catalog.JsonLite` for JSON parsing inside `:protocol` so host JVM tests run without Android framework stubs.
2. **Hardware Safety (`WriteGuard`):**
   - Every protocol driver MUST gate all outbound commands through `WriteGuard` with an explicit opcode allow-list.
   - **NEVER** implement or emit OTA/DFU firmware flashing, factory reset, bootloader, or unverified raw memory commands.
3. **No Fake Toggles:**
   - Only expose UI capabilities backed by verified protocol support (`DeviceCapabilities`) or `DemoDriver`.
4. **No Proprietary Secrets or Assets:**
   - Do **not** include vendor API keys, auth tokens, proprietary binaries, or copyrighted vendor images/icons.
5. **License Compatibility (`GPL-3.0-or-later`):**
   - All Kotlin source files must carry `// SPDX-License-Identifier: GPL-3.0-or-later` at the top.
   - By submitting a pull request, you agree that your contributions are licensed under the **GNU General Public License v3.0 or later** (`LICENSE`).

## Development Setup

- **JDK:** Java 17
- **Android SDK:** Compile/Target SDK 36, Min SDK 28
- **Run all checks locally before pushing:**

```bash
./gradlew :protocol:test :app:testPlayDebugUnitTest :app:testGithubDebugUnitTest :app:lintPlayDebug :app:lintGithubDebug :app:assemblePlayDebug :app:assembleGithubDebug --no-daemon
```

## Adding a New Model to `device_catalog.json`

If your earbuds already use a supported protocol (for example `bes_tota_v2`, `nothing_spp`, `oneplus_opo`, `jabra_gnp`, `soundcore_rfcomm`, `sony_tandem`, `bose_bmap`, `samsung_buds`, `sennheiser_gaia`, `jbl_haa`, `apple_aap`, `bluetrum_abmate`, or `jieli_rcsp`):

1. Add a model entry to `protocol/src/main/resources/device_catalog.json` with `id`, `brand`, `modelName`, `protocolId`, `driverFamily`, `features`, and `ui.formFactor` (`TWS_STEM_CASE`, `TWS_COMPACT`, `NECKBAND`, `OVER_EAR`, or `OPEN_EAR`).
2. Run `./gradlew :protocol:test --no-daemon` to verify the catalog parses cleanly.

## Adding a New Protocol Driver

1. Create a pure-Kotlin driver under `protocol/src/main/kotlin/org/openbuds/protocol/<vendor>/` implementing `EarbudDriver` and a strict `WriteGuard` allow-list.
2. Register a `ProtocolDriverFactory` in `ProtocolRegistry.factories` (`protocol/src/main/kotlin/org/openbuds/protocol/ProtocolRegistry.kt`).
3. Add corresponding model entries to `protocol/src/main/resources/device_catalog.json`.
4. Add JUnit 5 host tests under `protocol/src/test/kotlin/org/openbuds/protocol/` covering packet framing, parsing, `WriteGuard` rejections, and `ProtocolRegistry.resolve(...)`.

## Signing Release Builds

Contributor and CI builds compile debug APKs without any keystore. To build a signed GitHub release APK (`:app:assembleGithubRelease`) or Play App Bundle (`:app:bundlePlayRelease`) locally, copy `keystore.properties.example` to `keystore.properties` (both `keystore.properties` and `*.jks`/`*.keystore` are gitignored) and fill in your keystore path and passwords. GitHub Releases are automated via `.github/workflows/release.yml` when pushing `v*` tags.
