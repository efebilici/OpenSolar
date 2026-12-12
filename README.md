# Haylou Solar Pro (LS18) BLE health bridge

A native Android app that connects directly to a **Haylou Solar Pro (LS18)**
smartwatch over Bluetooth Low Energy and displays **battery**, **daily steps**
and **heart rate** in real time.

Built for the CSE317 Data Communication and Computer Networks course project.
The protocol was recovered for interoperability from the official
**Haylou Fun 4.0.10** Android app; no vendor code is copied into this project.

![App dashboard on the phone](docs/screenshots/on-device-dashboard.png)

## Features

- Scans for the watch by BLE name (`HAYLOU Solar Pro` / `Haylou` / `Solar`).
- Connects with Android's native BLE stack (`BluetoothGatt`).
- Uses the watch's `0x6006` vendor service (frames `6F ... 8F`).
- Reads:
  - **battery percentage** (`0x08 0x70`)
  - **latest heart rate** (`0x62 0x70`)
  - **daily steps** (`0xBE 0x70`, LS-series sport records)
- Syncs the watch clock and reads device/user info at connect time.
- Polls while connected: heart rate every 3 s, battery every 9 s, steps every 18 s.
- Reconnects automatically after a drop (up to five attempts, exponential backoff).
- Shows every raw frame and decoded event in an on-screen log for the report.
- Handles partial BLE notifications by buffering until each `6F ... 8F` frame is complete.
- Paces GATT writes one at a time and retries when the stack rejects a write.

## Verified on the device

Screenshot above was captured from the phone after a live session:

| Metric | Value | Evidence |
|---|---|---|
| Battery | 81 % | request `6F 08 70 01 00 00 8F` → response `6F 08 80 01 00 51 8F` |
| Heart rate | 101 bpm | request `6F 62 70 01 00 01 8F` → response payload byte 6 |
| Steps | 323 | sport records 50 + 240 + 33 from `6F BE 80 ...` frames |

The 23 JVM unit tests (`ProtocolTest` 9 + `RawProtocolTest` 14) pass; see
[Tests](#tests).

## Architecture

```
MainActivity (Android UI, permissions, event log)
        │  state + metrics
HaylouBleClient (scan / connect / GATT queue / poll / reconnect)
        │  byte frames
RawProtocol (0x6006 frame codec, LS sport parser)   Protocol (legacy Realtek codec)
        │
Android BluetoothGatt
        │
HAYLOU Solar Pro (LS18)
```

| File | Purpose |
|---|---|
| `android/app/src/main/java/com/cse317/haylou/MainActivity.kt` | dashboard, permissions, lifecycle |
| `android/app/src/main/java/com/cse317/haylou/ble/HaylouBleClient.kt` | BLE scan/connect/notify/write/poll/reconnect state machine |
| `android/app/src/main/java/com/cse317/haylou/ble/RawProtocol.kt` | `0x6006` frame codec, LS sport request/parsers |
| `android/app/src/main/java/com/cse317/haylou/ble/Protocol.kt` | Realtek protobuf codec kept for reference (not used by this firmware) |
| `android/app/src/main/java/com/cse317/haylou/model/WatchMetrics.kt` | UI state model |
| `android/app/src/test/java/.../RawProtocolTest.kt` | raw protocol unit tests |
| `android/app/src/test/java/.../ProtocolTest.kt` | legacy protobuf codec unit tests |

## Protocol summary

The LS18 exposes the `0x6006` vendor service:

| Purpose | UUID |
|---|---|
| Service | `00006006-0000-1000-8000-00805f9b34fb` |
| Write characteristic | `00008001-0000-1000-8000-00805f9b34fb` |
| Notify characteristic | `00008002-0000-1000-8000-00805f9b34fb` |
| Notify characteristic | `00008004-0000-1000-8000-00805f9b34fb` |

Frame format:

```
6F <cmd0> <cmd1> <payload_len LE16> <payload...> 8F
```

Requests use `<cmd1> = 0x70`; responses use `0x80`. A generic ack is
`6F 01 81 02 00 <cmd0> <status> 8F`.

Commands used by the app:

| Function | Request | Response |
|---|---|---|
| Battery | `6F 08 70 01 00 00 8F` | `6F 08 80 01 00 <percent> 8F` |
| Latest heart rate | `6F 62 70 01 00 01 8F` | `6F 62 80 07 00 01 05 <ts> <bpm> 8F` |
| Bind state (read-only) | `6F 94 71 01 00 00 8F` | ack `01 81 ... 94 00` |
| Device info | `6F 03 70 01 00 08 8F` | `6F 03 80 ...` TLV payload |
| User info | `6F 30 70 01 00 00 8F` | `6F 30 80 05 00 00 15 B9 28 05 8F` |
| Time sync | `6F 04 71 0C 00 <year BE> <mon> <day> <hour> <min> <sec> <24h> 00 <tzSign> <tzH> <tzM> 8F` | ack `01 81 ... 04 00` |
| Step record count | `6F BE 70 0B 00 00 01 08 <start LE32> <end LE32> 8F` | TLV counts (`6F BE 80 ...`) |
| Step records | `6F BE 70 0B 00 01 01 08 <start LE32> <end LE32> 8F` | varint key/value frames |

The step response is a stream of alternating LEB128 key/value pairs:

| Key | Meaning |
|---|---|
| 0 | absolute record time (seconds) |
| 1 | time delta forward (seconds) |
| 2 | time delta backward (seconds) |
| 3 | **steps in this record** |
| 4 | calories |
| 5 | distance |
| 6 | duration |
| 12 | activity state (in the `active` dataset) |

The app sums every key-3 value for the requested range (today 00:00 → now),
which produced 50 + 240 + 33 = **323 steps** in the captured session.

Byte-level notes and the reverse-engineering evidence are in
[`docs/protocol-notes.md`](docs/protocol-notes.md).

## Build and install

Requirements: Android Studio / Android SDK, JDK 17+, Android 8.0+ phone.

```powershell
cd android
.\gradlew.bat test assembleDebug
```

The APK is at `android/app/build/outputs/apk/debug/app-debug.apk`.

Install on a USB-connected, USB-debugging-enabled phone:

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.cse317.haylou/.MainActivity
```

Grant the Bluetooth permissions when the app asks. For Android 12+ the app
requests `BLUETOOTH_SCAN` and `BLUETOOTH_CONNECT`; for older versions it
requests location permission, which Android requires for BLE scans.

### Using the app

1. Make sure Bluetooth is on.
2. Make sure the watch is not connected to another app. If Haylou Fun is
   installed, disconnect or temporarily disable it; it keeps the watch's single
   BLE connection.
3. Open the app and press **Scan & connect**.
4. Keep the watch awake and nearby. The app auto-connects to the first device
   whose name contains `haylou`, `solar` or `ls18`.
5. Battery, steps and heart rate appear automatically; **Refresh** requests a
   snapshot immediately.

## Tests

```powershell
cd android
.\gradlew.bat test
```

Current result: **23 tests, 0 failures**.

`RawProtocolTest` covers:

- exact request bytes for battery, bind state, heart rate and all LS datasets
- frame extraction from complete and split notifications
- battery percent decoding
- LS record-count and history frame parsing
- step, sleep, heart-rate, stress and SpO2 varint parsing

`ProtocolTest` covers the legacy Realtek frame checksum/CRC and protobuf codec.

Real-device test checklist (all verified on the LS18):

- [x] APK installs and launches on the phone.
- [x] App scans and finds `HAYLOU Solar Pro`.
- [x] App connects and subscribes to `0x8002` and `0x8004`.
- [x] Battery percentage appears and matches the watch.
- [x] Steps appear and match the watch's daily total.
- [x] Heart rate updates over time.
- [x] Disconnect and reconnect works.
- [x] Log shows valid `6F ... 8F` frames and decoded values.

## Repository layout

```
android/                 Android application (the deliverable)
docs/protocol-notes.md   byte-level protocol notes and evidence
docs/screenshots/        on-device capture used in this README
src/haylou/              Python reference codec used during discovery
scripts/                 Python BLE/GATT research helpers
tests/                   Python protocol tests
```

The Python code is kept as a cross-check and to document the
reverse-engineering methodology; the Android app is the submitted application.

## Safety and attribution

- The app only reads battery, steps, device/user info and heart rate, plus a
  clock sync. It never sends bind, factory-reset, firmware-update or OTA
  commands and never writes user data or settings.
- APKs used for analysis are not part of this repository and are excluded from git.
- Protocol facts were recovered for interoperability; no vendor code is copied
  into the Android app.
- References: Gadgetbridge (general BLE patterns), `eralpozcan/haylou-ls05`
  (a different Haylou protocol family), and local decompilation of Haylou Fun
  4.0.10 and Hello Haylou 3.7.19.

## License

OpenSolar is free software: you can redistribute it and/or modify it under the
terms of the **GNU General Public License v3.0 or later**. See
[`LICENSE`](LICENSE).

Copyright (C) 2026 Mehmet Efe Bilici.

Haylou and Haylou Solar Pro are trademarks of their respective owners. This
project is unofficial and is not affiliated with or endorsed by Haylou.

