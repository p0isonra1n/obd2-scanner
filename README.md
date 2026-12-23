# OBD2 Scanner (Android • Kotlin & Jetpack Compose)

A lightweight, modular Android OBD2 & manufacturer-specific diagnostic scanner built with **Kotlin** and **Jetpack Compose**, supporting **Bluetooth Classic (SPP)**, **Bluetooth Low Energy (BLE)**, **Wi-Fi (TCP)** ELM327 adapters, and a **pluggable special-protocol engine** with built-in **Suzuki (SZ Viewer-style) CAN & K-Line** support.

## Install & Auto-Update with Obtainium

1. Open **Obtainium** on your Android device and tap **Add App**.
2. Enter this repository URL: `https://github.com/p0isonra1n/obd2-scanner`
3. Tap **Add** — Obtainium automatically detects the GitHub Releases source and downloads the attached `obd2-scanner-v*.apk` file.

### Publishing New Releases

Every tag matching `v*` (e.g. `v1.0.1`) automatically triggers [`.github/workflows/release.yml`](.github/workflows/release.yml), which:
1. Runs `./gradlew testDebugUnitTest`.
2. Builds a signed release APK (`obd2-scanner-<tag>.apk`) with `versionName` and `versionCode` derived from the tag.
3. Publishes a GitHub Release with the `.apk` and `.sha256` checksum attached so Obtainium immediately sees the update.

You can also trigger a release manually from the **Actions → Build & Release APK (Obtainium) → Run workflow** button.

#### Optional: Custom Release Keystore (Recommended for Seamless Updates)
By default, if no keystore secrets are configured, the workflow signs the APK with Android's debug key so it installs right away. Note that GitHub's hosted runners generate a fresh debug key per run, so for in-place updates via Obtainium without uninstalling first, add a persistent keystore under **Repository Settings → Secrets and variables → Actions**:
- `KEYSTORE_BASE64` — `base64 -w0 release.keystore`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

## Features

- **Multi-Transport Adapter Support**
  - **Bluetooth Classic (SPP / RFCOMM)**: Standard ELM327, OBDLink MX/LX, vLinker FD adapters (with insecure & reflection fallback for clones).
  - **Bluetooth Low Energy (BLE GATT)**: Auto-discovers Veepeak/Vgate (`FFF0`), OBDLink CX/vLinker (`18F0`), HM-10 (`FFE0`), Nordic UART, or custom serial services.
  - **Wi-Fi TCP**: Connects to ELM327 Wi-Fi adapters (default `192.168.0.10:35000`) and binds to the Wi-Fi network even when the adapter AP has no internet.
  - **Built-in ELM327 Simulator**: Test live gauges, DTC reading/clearing, and Suzuki multi-ECU scans immediately without hardware.

- **Read & Reset Diagnostic Trouble Codes (DTCs)**
  - Standard OBD2 Mode `03` (Stored), Mode `07` (Pending), Mode `0A` (Permanent), and Mode `04` (Reset/Clear MIL).
  - **SZ Viewer-style Multi-ECU Scan**: Sequentially scans all ECUs in Suzuki CAN or Suzuki K-Line mode, plus single-ECU or all-ECU DTC clearing with ignition-on safety prompt.
  - Offline SAE J2012 + Suzuki-specific (`P1xxx`, `C1xxx`, `B1xxx`, `U1xxx`) code lookup.

- **Live Data Dashboard**
  - Real-time polling with live Hz rate indicator, Min/Max tracking, and per-sensor sparklines.
  - Configurable PID picker and quick ECU switcher.
  - Batched command polling (`readBatchPids`) for high refresh rates on K-Line Mode `21` data blocks.

- **Special Protocol Engine (Suzuki, Tesla & Custom OEM Protocols)**
  - **Standard OBD2 (`ATSP0`)**: SAE J1979 auto-detect.
  - **Suzuki CAN (`ATSP6`, ISO 15765-4 11-bit 500 kbps)**: ECM (`7E0/7E8`), TCM (`7E1/7E9`), ABS/ESP (`7D0/7D8`), BCM (`750/758`), SRS (`740/748`), EPS (`742/74A`) with UDS `19 02 FF` / `14 FF FF FF` and Mode `21/22` PIDs.
  - **Suzuki K-Line / SDL (`ATSP5` Fast Init & `ATSP4` 5-Baud Init, ISO 14230-4 KWP2000)**: Physical headers `81 <ADDR> F1`, TesterPresent wakeup (`ATWM`), Mode `21 01`/`21 02` blocks, and KWP2000 `18 00 FF 00` / `14 FF 00` for ECM (`12`), TCM (`18`), ABS (`28`), BCM (`40`), SRS (`58`).
  - **Tesla UDS (`ATSP6`, Model 3 / Y / S / X)**: Multi-ECU UDS (`BMS 732/73A`, `Drive Inverter 733/73B`, `Thermal/Heat Pump 734/73C`, `PCS/Charger 752/75A`, `Gateway/VCFRONT 736/73E`) with HV battery telemetry, cell min/max/imbalance, inverter/thermal data, and UDS DTC read/clear.
  - **Tesla CAN Bus Broadcast (Scan My Tesla mode)**: Passive 500 kbps CAN frame monitoring (`ATCAF0`, `ATH1`, `ATCRA`, `ATMA`) for `0x132` (HV Volt/Amps/Power), `0x292` (UI SOC), `0x352` (Full/Remaining kWh), `0x332` (Cell Min/Max), `0x257` (Speed), `0x266`/`0x2E5` (Rear/Front Inverter kW), and `0x3B6` (Odometer).
  - **Custom Protocol Builder & Raw AT/Hex Terminal**: Add new special protocols in-app or inspect/send raw ELM327 commands.

## Build & Install Locally

```bash
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
