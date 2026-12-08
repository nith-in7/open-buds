# Privacy Policy for OpenBuds

**Effective Date:** December 7, 2026  
**Repository:** <https://github.com/nith-in7/open-buds>  
**License:** GNU General Public License v3.0 or later

OpenBuds is a **100% offline** open-source Android application for managing Bluetooth earbuds and headsets.

## 1. Data Collection & Network Access

- **Zero Data Collection:** OpenBuds does **not** collect, store remotely, share, or sell any personal data, usage analytics, crash telemetry, or device identifiers.
- **Google Play Flavor (`play`):** Declares **no `INTERNET` permission** in `AndroidManifest.xml` and contains zero networking code. It cannot transmit any data over the internet.
- **GitHub Releases Flavor (`github`):** Declares `INTERNET` permission **solely** for the manual `"Check for Updates"` button in Preferences, which performs a single read-only HTTPS GET request to `https://api.github.com/repos/nith-in7/open-buds/releases/latest` only when tapped by you. No background requests or telemetry occur.

## 2. On-Device Data

All app state stays strictly on your device in private app storage (`SharedPreferences` and internal files):

- User preferences (OLED Dark / Crisp Light theme, On-Call Auto ANC settings, auto-connect behavior).
- Per-device driver overrides and cached last-known battery/mode state for home-screen widgets.
- Optional user-imported custom `device_catalog.json` files loaded locally via Android's Storage Access Framework (`OpenDocument`).

You can clear all stored app data at any time through Android **App Info → Storage → Clear data** or by uninstalling the app.

## 3. Permissions & Why They Are Requested

- **Nearby Devices (`BLUETOOTH_SCAN` with `neverForLocation`, `BLUETOOTH_CONNECT`, and legacy `BLUETOOTH` / `BLUETOOTH_ADMIN` on Android 9–11):** Used solely to discover, pair with, and communicate directly with your Bluetooth audio devices over RFCOMM and BLE GATT. OpenBuds does **not** request location permissions and does **not** infer your physical location.
- **Companion Device & Connected Device Foreground Service (`FOREGROUND_SERVICE_CONNECTED_DEVICE`, `REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE`, `REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND`, `POST_NOTIFICATIONS`):** Keeps earbud telemetry, Quick Settings Tile, widgets, and On-Call ANC automation active while your earbuds are connected.
- **Audio Settings (`MODIFY_AUDIO_SETTINGS`):** Used for the phone-side 5-band Equalizer (`DynamicsProcessing`) and Find My Earbuds audio tone routing.
- **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`, optional):** Disabled by default; only used if you explicitly opt in to auto-launching OpenBuds when supported earbuds connect.
- **Installed Companion Package Visibility (`<queries>`):** Checks only whether specific official earbud companion apps are installed on your phone so OpenBuds can warn you if another app is holding the Bluetooth socket. OpenBuds does **not** request `QUERY_ALL_PACKAGES` and does not collect app lists.

## 4. External Links

When you explicitly tap a link to view the OpenBuds source code on GitHub, Android opens that URL in your default web browser. OpenBuds itself makes no network requests.

## 5. Contact

Questions or privacy concerns can be reported via GitHub Issues or Security Advisories at <https://github.com/nith-in7/open-buds>.
