# OpenSolar

An open-source, local-first Android companion for the **Haylou Solar Pro
(LS18)** smartwatch.

OpenSolar connects directly to the watch over Bluetooth Low Energy, reads its
health data, keeps it **on the phone**, and shows it in a modern Compose UI.
There are no accounts, no cloud, no analytics, and the app has **no internet
permission**.

> Unofficial project. Not affiliated with or endorsed by Haylou.
> Not a medical device.

<p align="center">
  <img src="docs/screenshots/v2-today.png" width="220" alt="Today screen" />
  <img src="docs/screenshots/v2-trends.png" width="220" alt="Trends screen" />
  <img src="docs/screenshots/v2-device.png" width="220" alt="Device screen" />
  <img src="docs/screenshots/v2-heart-rate.png" width="220" alt="Heart-rate detail" />
  <img src="docs/screenshots/v2-trends-30d.png" width="220" alt="30-day trends" />
</p>

Screenshots are in Turkish with the dark theme; English and light mode are
included too.

> Download the debug-signed **v2.0.0** APK from
> [GitHub Releases](https://github.com/efebilici/cse317-haylou-ls18/releases/tag/v2.0.0).

## Features (v2.0.0)

- **Pairing**: scan for nearby devices and connect explicitly; no hidden
  auto-connect to the first device found.
- **Live dashboard**: battery, steps, calories, distance, heart rate.
- **History sync**: the first sync imports up to **30 days** of steps,
  heart-rate history, stress, sleep and SpO2 into a local Room database. Later
  syncs are incremental per dataset: each one resumes at its cursor's calendar
  day, so today's records are refreshed, with de-duplication by timestamp.
  **Import 30 days** on the Device screen forces a full re-import.
- **Metric detail pages**: tap Steps, heart rate, SpO2 or stress to open a
  full-screen chart with 1-day / 7-day / 30-day ranges and summary statistics.
- **Interactive charts**: tap any chart point (or drag across the line/bar) to
  pin a tooltip with the exact value and time/bucket; tap the same point again
  or the × to dismiss. Bar charts highlight the selected bar.
- **Sleep screen**: sessions are aggregated from the watch's `Enter`/`Exit`
  markers with Deep / Light / REM / Awake stages, a colour stage timeline,
  stage totals and awakening count. Tapping a stage segment pins its stage,
  duration and time range. Shows a friendly empty state until the watch
  records a night.
- **Trends**: 1-day / 7-day / 30-day charts for steps, heart rate, SpO2, sleep
  and stress with totals and min/avg/max summaries.
- **Device screen**: firmware version, battery, last sync, manual sync,
  disconnect.
- **Bilingual**: English and Turkish, with an in-app language selector
  (System default / English / Türkçe). Adding a language requires only a new
  `values-xx/strings.xml` and one `locales_config.xml` entry — see
  [`TRANSLATING.md`](TRANSLATING.md).
- **Themes**: system, light and dark, with a custom solar amber / teal palette.
- **Privacy controls**: export all local health data to **JSON** or a **CSV
  ZIP** through the system file picker, or delete all local data.
- **No internet permission**, no telemetry, no accounts, no cloud.
- **Debug log** for protocol verification and issue reports.
- **Auto-reconnect** and paced GATT writes for the watch's single-connection
  firmware.

## Architecture

```
MainActivity / Compose UI
        │  StateFlow
MainViewModel ── WatchRepository ── Room (health history + sync cursors)
        │                │
        │                └── WatchSession (BLE scan/connect/GATT queue,
        │                                 live metrics, history queries)
        │                              │
        │                              └── RawProtocol (0x6006 frames,
        │                                                dataset parsers)
        └── OpenSolarTheme / screens / charts
```

- **UI**: Jetpack Compose + Material 3, single activity, bottom navigation.
  Charts are drawn with a small custom Canvas component (no chart library).
  Metric cards open dedicated detail routes; the bottom bar hides on detail and
  sleep screens.
- **State**: MVVM with `StateFlow`; manual dependency wiring through
  `AppContainer` (kept deliberately simple).
- **Storage**: Room for samples (`sport_records`, `heart_rate_records`,
  `sleep_records`, `stress_records`, `spo2_records`, `sync_state`) and
  DataStore for the theme.
- **Sleep**: `domain/SleepAggregator.kt` mirrors the official SDK's
  `Sleep.addUp` (sessions between `Enter`/`Exit`, interval durations by stage)
  and is unit-tested.
- **BLE**: `WatchSession` owns the GATT connection, serializes writes, retries
  busy writes, exposes scan results and live metrics as flows, and provides a
  `suspend queryHistory(type, start, end)` primitive used by the sync loop.
- **Sync**: the first sync plans 30 date-aligned 24-hour windows per dataset.
  Incremental syncs start at each dataset's cursor day and refresh today's
  records; per-dataset cursors mean a failed dataset does not block the others.
  Live polling pauses while history is downloading.
- **Language**: Android resources + AppCompat per-app locales; date, time and
  number formatting follow the selected locale.
- **Export**: JSON (complete document) or a ZIP of CSVs written through the
  Storage Access Framework; no storage permission or internet needed.
- **Privacy**: the manifest requests only Bluetooth permissions (plus location
  on Android 11 and below, which BLE scanning requires). No `INTERNET`.
  [`PRIVACY.md`](PRIVACY.md) documents all stored data and permissions.

| File | Purpose |
|---|---|
| `android/app/src/main/java/.../MainActivity.kt` | Compose host, theme, ViewModel |
| `.../MainViewModel.kt` | UI state, auto-sync trigger, trend flows |
| `.../ble/WatchSession.kt` | BLE session, live metrics, history queries |
| `.../ble/RawProtocol.kt` | `0x6006` frame codec, firmware and dataset parsers |
| `.../data/WatchRepository.kt` | sync engine, DB queries, settings |
| `.../data/OpenSolarDatabase.kt`, `HealthDao.kt` | Room schema and DAO |
| `.../ui/` | theme, reusable components, Today/Trends/Device screens |
| `.../ble/Protocol.kt` | legacy Realtek codec kept for reference only |

## Protocol

The LS18 exposes the `0x6006` vendor service:

| Purpose | UUID |
|---|---|
| Service | `00006006-0000-1000-8000-00805f9b34fb` |
| Write characteristic | `00008001-0000-1000-8000-00805f9b34fb` |
| Notify characteristics | `00008002-...`, `00008004-...` |

Frame format: `6F <cmd0> <cmd1> <payload_len LE16> <payload> 8F`.
Requests use `cmd1 = 0x70`; responses use `0x80`.

| Data | Request |
|---|---|
| Battery | `6F 08 70 01 00 00 8F` |
| Latest heart rate | `6F 62 70 01 00 01 8F` |
| Activity count | `6F BE 70 0B 00 00 <type> 08 <start> <end> 8F` |
| Activity data | `6F BE 70 0B 00 <type> <type> 08 <start> <end> 8F` |

Dataset types: `1` steps, `2` activity state, `3` sleep, `4` heart rate,
`5` stress, `6` SpO2. History payloads are alternating LEB128 key/value pairs;
key `3` is steps, `7` bpm, `10` stress, `11` SpO2 and `13` sleep state.
Full byte-level evidence and decoded captures are in
[`docs/protocol-notes.md`](docs/protocol-notes.md).

## Build and install

Requirements: Android Studio / Android SDK, JDK 17+, Android 8.0+ (API 26+).

```powershell
cd android
.\gradlew.bat test assembleDebug
```

APK: `android/app/build/outputs/apk/debug/app-debug.apk`

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n io.github.efebilici.opensolar/.MainActivity
```

The first scan asks for Bluetooth permissions. On Android 11 and below, BLE
scanning also requires location permission.

### Using the app

1. Keep the watch nearby and awake.
2. If another app (Haylou Fun) is connected, disconnect it; the watch accepts
   only one BLE connection.
3. Tap **Find my watch**, then tap **HAYLOU Solar Pro** in the list.
4. The app connects, imports up to 30 days of history on the first sync, and
   shows live data. Later connections sync incrementally.
5. Use **Sync now** to refresh; use **Import 30 days** on the Device tab to
   force a full re-import.

## Tests

```powershell
cd android
.\gradlew.bat test
```

Current result: **45 tests, 0 failures**:

- `RawProtocolTest` (15): golden request bytes, frame extraction from split
  notifications, battery/firmware decoding, and step/sleep/heart-rate/stress/
  SpO2 varint parsing.
- `ProtocolTest` (9): the legacy Realtek frame checksum/CRC and protobuf codec.
- `SleepAggregatorTest` (4): Enter/Exit session splitting, stage durations,
  fallback without markers, and empty input.
- `ChartMathTest` (7): line/bar point positions, nearest-point hit testing,
  sleep interval hit testing and interval-centre fractions.
- `SyncPlannerTest` (6): 30-day initial windows, cursor-day incremental
  windows, 30-day capping, forced imports and future-clock clamping.
- `ExportDataTest` (4): JSON metadata/records, CSV ZIP entries, CSV escaping
  and empty exports.

Real-device test status on the LS18:

- [x] Scan, explicit pairing, connect, notifications.
- [x] Battery, live heart rate, live steps/calories/distance.
- [x] Firmware decode: `V1.0.0R0.8T0.5H0.0B02`.
- [x] History sync and de-duplication (the earlier 7-day implementation was
      verified on the watch).
- [x] 30-day initial import verified on-device: **145 sport, 541 heart-rate,
      158 stress and 33 SpO2 records** in the test database; all five
      per-dataset cursors created.
- [x] Incremental sync re-fetched today only, updated the cursors and added no
      duplicate rows.
- [x] Manual **Import 30 days** re-import completed without duplicating rows
      (only new watch records were added).
- [x] 30-day Trends view populated from the local database.
- [x] Auto-sync on connect; manual sync; de-duplication.
- [x] Trends charts from local history (including SpO2 and stress).
- [x] Metric detail pages for steps, heart rate, SpO2 and stress.
- [x] Interactive chart tooltips: tap to pin, drag to scrub, tap again/× to
      dismiss; bar charts highlight the selected bar.
- [x] Sleep aggregation and stage-timeline screen (verified with controlled
      test data; the local database was restored afterwards).
- [x] Sleep stage-segment tooltips (stage, duration and time range).
- [x] English/Turkish switch and light/dark themes.
- [ ] Real overnight sleep records from the watch (the test watch has not been
      worn for a full night yet).
- [x] Local JSON export and CSV/ZIP export verified on-device (145 sport,
      544 heart-rate, 159 stress and 33 SpO2 records; files written to
      Downloads through the system picker).
- [ ] Optional background sync (planned).

## Data export

All local health data can be exported as a complete JSON document or a ZIP of
CSVs. Files are written through the system file picker; the app uploads nothing.

<p align="center"><img src="docs/screenshots/v2-export.png" width="320" alt="Export screen" /></p>

## Repository layout

```
android/                 Android app (the deliverable)
docs/protocol-notes.md   byte-level protocol notes and evidence
docs/screenshots/        v2 UI screenshots
src/haylou/              Python reference codec used during discovery
scripts/                 Python BLE/GATT research helpers
tests/                   Python protocol tests
```

The Python code documents the reverse-engineering methodology; the Android app
is the product.

## Privacy and safety

- Health data stays in the app's private Room database on the phone.
  `allowBackup=false`; no cloud, accounts or telemetry.
- The app requests no `INTERNET` permission. See
  [`PRIVACY.md`](PRIVACY.md) for the full policy.
- JSON/CSV exports are written only to the location you choose in the system
  file picker; the app does not upload them.
- The only write sent to the watch is a clock sync. History queries are
  read-only. No bind, factory-reset, firmware-update or OTA commands.
- The app automatically **replaces** duplicate timestamps during sync; deleting
  local data does not touch the watch.

## License

OpenSolar is free software: you can redistribute it and/or modify it under the
terms of the **GNU General Public License v3.0 or later**. See
[`LICENSE`](LICENSE).

Copyright (C) 2026 Mehmet Efe Bilici.

Haylou and Haylou Solar Pro are trademarks of their respective owners. This
project is unofficial and not affiliated with Haylou.
