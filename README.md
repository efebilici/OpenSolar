# OpenSolar

An open-source, local-first Android companion for the **Haylou Solar Pro
(LS18)** smartwatch.

OpenSolar connects directly to the watch over Bluetooth Low Energy, reads its
health data, keeps it **on the phone**, and shows it in a modern Compose UI.
OpenSolar 2.2.0 adds read-only recorded-workout history and an optional
foreground companion for notifications, call alerts and music controls. There
are no accounts, no cloud, no analytics, and the app has **no internet
permission**.

> Unofficial project. Not affiliated with or endorsed by Haylou.
> Not a medical device.

<p align="center">
  <img src="docs/screenshots/v2-today.png" width="220" alt="Today screen" />
  <img src="docs/screenshots/v2-sports.png" width="220" alt="Sports screen" />
  <img src="docs/screenshots/v2-workout.png" width="220" alt="Workout detail" />
  <img src="docs/screenshots/v2-trends.png" width="220" alt="Trends screen" />
  <img src="docs/screenshots/v2-device.png" width="220" alt="Device screen" />
</p>
<p align="center">
  <img src="docs/screenshots/v2-heart-rate.png" width="220" alt="Heart-rate detail" />
  <img src="docs/screenshots/v2-trends-30d.png" width="220" alt="30-day trends" />
</p>

Screenshots are in English with the dark theme; Turkish and light mode are
included too.

> Download the debug-signed **v2.2.0** stable APK from
> [GitHub Releases](https://github.com/efebilici/OpenSolar/releases/tag/v2.2.0).

## Features

### Recorded workouts (v2.2.0, read-only)

- **Sports tab**: recorded workout sessions grouped by date, with a
  sport-type filter, totals (count, time, distance, calories) and a friendly
  empty state.
- **Workout detail**: summary metrics plus heart-rate, pace and speed charts,
  and extra metrics (min/max BPM, laps, warm-up/rest, elevation, training
  effect, recovery, VO₂max, swim fields) when the watch reports them. There is
  no GPS, map, route, GPX or live workout control.
- **Read-only import**: 7-day initial workout sync and incremental sync around
  the cursor; **Import 30 days** fetches up to 30 days in 7-day chunks. The
  count → sessions → points flow merges split HR/pace points by timestamp,
  attaches points by session time window, ignores orphan points, and stores
  sessions without points when `detailsNum == 0`. No delete, start/stop or
  suspend writes are ever sent to the watch.
- **Storage**: Room DB v2 adds explicit migration `1 → 2` with `workouts` and
  `workout_points` tables; no GPS points are stored.
- **Export**: workouts and points are included in JSON and CSV/ZIP exports
  (export schema v2).

### Companion features (v2.1.0, included in v2.2.0)

- **Background connection**: an optional foreground service keeps the BLE link
  alive while the app is closed, with a low-importance persistent notification
  and Pause/Disconnect actions. It reconnects with a 5–60 s backoff.
- **Notifications**: opt-in per-app allowlist, off by default. Own, ongoing,
  group-summary, progress and media notifications are skipped; an OTP/2FA
  filter is on by default. Text is sent to the watch in memory only.
- **Calls**: incoming, missed and ended alerts over BLE. If the watch sends its
  reject/hang-up event and call control is granted, OpenSolar ends the phone
  call with the public `TelecomManager.endCall()` API. Answering/talking remains
  the system Bluetooth HFP link; OpenSolar does not carry call audio.
- **Music**: current title/artist and play state to the watch, plus
  play/pause/previous/next from the watch. Volume is displayed but not changed.
- **Protocol tests**: read-only watch bitmap queries and one-tap transient test
  frames for notification, call and music verification.
- **Privacy defaults**: no internet, no notification history, no caller/media
  storage, and the companion relays are off until you enable them.

### Health and history (v2.0.0)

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
        │                                 chunked writes, watch events)
        │                              │
        │                              └── RawProtocol (0x6006 frames,
        │                                                parsers/builders)
        └── CompanionController
                 ├── WatchLinkService (foreground connectedDevice)
                 ├── SolarNotificationListener (allowlist + OTP filter)
                 ├── CallRelay (TelephonyCallback/PhoneStateListener)
                 └── MusicRelay (MediaSessionManager/MediaController)
```

- **UI**: Jetpack Compose + Material 3, single activity, bottom navigation.
  Charts are drawn with a small custom Canvas component (no chart library).
  Metric cards open dedicated detail routes; the bottom bar hides on detail and
  sleep screens.
- **State**: MVVM with `StateFlow`; manual dependency wiring through
  `AppContainer` (kept deliberately simple).
- **Storage**: Room for samples (`sport_records`, `heart_rate_records`,
  `sleep_records`, `stress_records`, `spo2_records`, `workouts`,
  `workout_points`, `sync_state`) and DataStore for the theme, language and
  companion settings.
- **Sleep**: `domain/SleepAggregator.kt` mirrors the official SDK's
  `Sleep.addUp` (sessions between `Enter`/`Exit`, interval durations by stage)
  and is unit-tested.
- **BLE**: `WatchSession` owns the single GATT connection, serializes writes,
  retries busy writes, exposes scan results and live metrics as flows, provides
  a `suspend queryHistory(type, start, end)` primitive, and a 20-byte chunked
  send path with the `0x79` ack for notification/call frames. Inbound music
  keys and the watch's `0xDC` reject event are exposed as a `SharedFlow`.
- **Companion**: `AppContainer` owns one `WatchSession`, one
  `CompanionController` and the notification/call/music relays.
  `WatchLinkService` is a foreground host: it starts the connection, mirrors its
  status in the notification, and never creates a second BLE owner.
- **Sync**: the first sync plans 30 date-aligned 24-hour windows per dataset.
  Incremental syncs start at each dataset's cursor day and refresh today's
  records; per-dataset cursors mean a failed dataset does not block the others.
  Recorded workouts use a dedicated cursor and continuous 7-day chunks (7-day
  initial window, 1-day overlap, 30-day cap); an incomplete workout query does
  not advance its cursor. Live polling pauses while history is downloading.
- **Workouts**: `WorkoutProtocol` builds the read-only `0xBE` count/sessions/
  points frames and parses LEB128 payloads; `domain/WorkoutSync.kt` merges
  split HR/pace points by timestamp and attaches them to sessions by time
  window. The detail screen charts HR/pace/speed samples with `bpm=0`/`pace=0`
  and sentinel values filtered out.
- **Language**: Android resources + AppCompat per-app locales; date, time and
  number formatting follow the selected locale.
- **Export**: JSON (complete document) or a ZIP of CSVs written through the
  Storage Access Framework; no storage permission or internet needed.
- **Privacy**: the manifest requests Bluetooth, foreground-service,
  notification, phone-state and optional call-control permissions, plus
  notification-listener access. No `INTERNET`. Notification text, caller
  details and media metadata are never persisted.
  [`PRIVACY.md`](PRIVACY.md) documents all stored data and permissions.

| File | Purpose |
|---|---|
| `android/app/src/main/java/.../MainActivity.kt` | Compose host, theme, ViewModel |
| `.../MainViewModel.kt` | UI state, auto-sync trigger, trend flows, companion state |
| `.../ble/WatchSession.kt` | BLE session, live metrics, history/workout queries, message writes, watch events |
| `.../ble/RawProtocol.kt` | `0x6006` frame codec, dataset/notification/call/music builders |
| `.../ble/WorkoutProtocol.kt` | read-only workout count/sessions/points frames and LEB128 parsers |
| `.../data/WatchRepository.kt` | sync engine, DB queries, settings |
| `.../data/OpenSolarDatabase.kt`, `HealthDao.kt`, `WorkoutEntities.kt` | Room schema (v2 migration), workout entities and DAO |
| `.../domain/WorkoutSync.kt`, `WorkoutType.kt` | point merge/attachment and sport-type labels |
| `.../companion/CompanionController.kt` | service start/stop, permissions, settings, protocol tests |
| `.../companion/NotificationRelay.kt` | allowlist/OTP filtering and notification frames |
| `.../companion/CallRelay.kt` | call-state alerts and watch reject → `endCall()` |
| `.../companion/MusicRelay.kt` | media-session metadata and transport keys |
| `.../service/WatchLinkService.kt` | foreground connected-device host and notification |
| `.../service/SolarNotificationListener.kt` | system notification-listener bridge |
| `.../ui/` | theme, reusable components, Today/Sports/Trends/Device and detail screens |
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

Recorded workouts use the read-only `0xBE` categories `00` (dual-TLV count),
`07` (sessions) and `08` (points); the exact frames and payload keys are in
[`docs/investigation/sports-synthesis.md`](docs/investigation/sports-synthesis.md).
Workout writes and live controls (`DelWorkouts`, `SetWorkoutAction`,
`SetWorkoutRealtimeData`) are out of scope and never sent.

Companion writes use the same envelope: notifications/calls are
`6F 79 71 ...` (20-byte BLE chunks, `0x79` ack), music is `6F D0 80 ...`, and
the watch's music keys (`0xD0`) and reject event (`0xDC`) arrive on the notify
characteristics. The exact TLVs, limits and observed watch bitmaps are in
[`docs/protocol-notes.md`](docs/protocol-notes.md); the vendor investigation is
in [`docs/investigation/`](docs/investigation/).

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
4. The app connects, imports up to 30 days of health history and the last
   7 days of recorded workouts on the first sync, and shows live data. Later
   connections sync incrementally.
5. Use **Sync now** to refresh; use **Import 30 days** on the Device tab to
   force a full re-import (workouts in 7-day chunks). Open **Sports** to browse
   recorded sessions and their charts.

### Using the companion features

1. Open **Device → Companion** and enable **Background connection**. Grant the
   notification permission when asked; the persistent notification shows the
   connection state and has Pause/Disconnect actions.
2. For notifications, grant **Notification access** in Android Settings, enable
   **Notifications**, and choose apps in **Choose apps**. Forwarding starts
   empty and the OTP filter is on by default.
3. For calls, enable **Calls** and grant **Phone state**. Grant **Call control**
   as well if you want the watch's reject/hang-up button to end the call.
   Answering/talking is the system Bluetooth HFP link, not an OpenSolar audio
   feature.
4. For music, grant notification access and enable **Music**. Open a media app
   and play something; the watch shows the track and its transport keys control
   the phone. Volume is not changed.
5. On Xiaomi/Redmi, enable Autostart and set Battery saver to **No restrictions**
   for reliable background connections. The app does not start itself after a
   reboot; open it once to re-arm the service.
6. **Protocol tests** on the Device tab can read the watch's social/feature
   bitmaps (read-only) or send transient notification, call and music test
   frames. They do not write persistent watch settings.

## Tests

```powershell
cd android
.\gradlew.bat test
```

Current result: **82 tests, 0 failures**:

- `RawProtocolTest` (22): golden request bytes, frame extraction from split
  notifications, battery/firmware decoding, step/sleep/heart-rate/stress/SpO2
  varint parsing, exact notification/call/music builders, settings frames,
  UTF-8 truncation and inbound music/ring-off parsers.
- `WorkoutProtocolTest` (10): recorded-workout count/sessions/points request
  frames, count TLV parser, LEB128 summary/point parsers, delta timing,
  defaults/sentinels, GPS-marker handling and a real LS18 capture fixture
  (HR/pace merge and orphan-point handling).
- `WorkoutSyncTest` (4): split HR/pace merge, session-window attachment,
  orphan/zero-sample filtering, duration fallback, sentinel handling and
  sport-type code mapping.
- `WorkoutDataTest` (1): workout record/point entity mapping.
- `NotificationFilterTest` (7): own/unknown packages, allowlist, empty and
  non-clearable notifications, ongoing/group/service flags, call/media/progress
  categories, the conservative OTP heuristic, and dedupe keys.
- `ProtocolTest` (9): the legacy Realtek frame checksum/CRC and protobuf codec.
- `SleepAggregatorTest` (4): Enter/Exit session splitting, stage durations,
  fallback without markers, and empty input.
- `ChartMathTest` (7): line/bar point positions, nearest-point hit testing,
  sleep interval hit testing and interval-centre fractions.
- `WorkoutChartsTest` (3): HR/pace/speed chart filtering of no-sample and
  sentinel values, downsampling, and empty series.
- `SyncPlannerTest` (11): 30-day initial windows, cursor-day incremental
  windows, 30-day capping, forced imports, future-clock clamping, and workout
  windows (7-day initial, 1-day overlap, 7-day chunks, 30-day cap).
- `ExportDataTest` (4): JSON schema v2 metadata/records including workouts and
  points, CSV ZIP entries, CSV escaping and empty exports.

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
- [x] Foreground `connectedDevice` service, persistent notification and
      reconnect path (v2.1).
- [x] Read-only social/feature bitmap queries captured from the watch
      (`social = BB FF 37 04 ...`, `features = F8 D3 20 20`).
- [x] Test notification accepted with `6F 01 81 02 00 79 00 8F` (v2.1).
- [x] Incoming call frame accepted with the same `0x79 00` ack (v2.1).
- [ ] Visual verification of notification, call and music frames on the watch
      (the user must confirm the display).
- [ ] Real incoming call + watch reject/hang-up.
- [ ] Music metadata and transport-key round trip.
- [ ] Background survival, battery drain and MIUI kill matrix.
- [x] `v2.2.0` release (includes the v2.1 companion features; the unchecked
      companion QA items above remain to be verified on-device).
- [x] Read-only LS18 workout capture: 1 session frame, 4 point frames, one
      IndoorWalking session; 25 in-session timestamps and 7 orphan timestamps
      from an older workout. The user confirmed the decoded session matches
      the watch / Haylou Fun display.
- [x] On-device verification of v2.2 workout sync, Sports UI and the Room
      database `1 → 2` migration (installed over `2.1.0-dev`): existing 200
      sport, 603 heart-rate, 175 stress and 63 SpO2 rows were preserved; the
      captured session synced as 1 workout and 25 merged in-session points
      (7 orphan timestamps filtered); the Sports list/detail rendered correctly
      and a manual re-sync kept 1 workout / 25 points while updating the
      cursor. The initial query saw 4 point frames; the 1-day-overlap re-sync
      saw 3 frames (50 raw points → 25 merged) because the older orphan points
      fell outside the range.
- [ ] Workout edge cases: other sport types, `detailsNum == 0`, pause/suspend
      markers, watch storage retention and large frame counts.

## Data export

All local health data can be exported as a complete JSON document or a ZIP of
CSVs, including recorded workouts and their point series. Export schema v2
adds the `workouts`/`workoutPoints` JSON arrays and `workouts.csv`/
`workout_points.csv` entries. Files are written through the system file picker;
the app uploads nothing.

<p align="center"><img src="docs/screenshots/v2-export.png" width="320" alt="Export screen" /></p>

## Repository layout

```
android/                 Android app (the deliverable)
docs/protocol-notes.md   byte-level protocol notes and evidence
docs/investigation/     v2.1 notifications/calls/music/service research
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
- Watch writes are limited to a clock sync and the companion frames you enable
  (notification/call alerts, music info). History and bitmap queries are
  read-only. No bind, factory-reset, firmware-update, OTA or watchface writes.
- Notification text, caller details and media metadata are held in memory only
  for the send and are never persisted. Companion relays are off by default.
- The app automatically **replaces** duplicate timestamps during sync; deleting
  local data does not touch the watch.

## License

OpenSolar is free software: you can redistribute it and/or modify it under the
terms of the **GNU General Public License v3.0 or later**. See
[`LICENSE`](LICENSE).

Copyright (C) 2026 Mehmet Efe Bilici.

Haylou and Haylou Solar Pro are trademarks of their respective owners. This
project is unofficial and not affiliated with Haylou.
