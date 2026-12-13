# OpenSolar Privacy Policy

Last updated: 2026-12-13

OpenSolar is an unofficial, open-source companion app for the Haylou Solar Pro
(LS18) smartwatch. This document describes exactly what the app stores and what
it does **not** do.

## The short version

- Your health data is stored **only on your phone**, in the app's private
  storage.
- The app has **no internet permission**. There are no accounts, ads, analytics,
  telemetry or crash-reporting services.
- You can export your data to a file of your choice and delete all local data at
  any time.
- The app only sends a clock sync and read-only health queries to the watch.
  It never sends firmware updates, factory resets or OTA commands.

## Data stored on the phone

| Data | Purpose |
|---|---|
| Steps, calories, distance, active duration | Activity history |
| Heart-rate samples (timestamp, bpm, resting flag) | Heart-rate history and charts |
| Sleep stage samples | Sleep session aggregation |
| Stress samples | Stress history and charts |
| SpO2 samples | Blood-oxygen history and charts |
| Device name, address, firmware version | Device screen |
| App settings (theme) | Appearance |
| Sync cursors and timestamps | Incremental history sync |

Storage locations:

- Health samples and sync cursors: a Room/SQLite database in the app's private
  data directory.
- Theme preference: Android DataStore in private storage.
- Last device name/address/firmware: app-private SharedPreferences.

Android backups are disabled (`android:allowBackup="false"`), so this data is
not copied to Google backups by the app.

## Permissions

| Permission | Why |
|---|---|
| `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT` (Android 12+) | Find and connect to the watch |
| `ACCESS_FINE_LOCATION` + `ACCESS_COARSE_LOCATION` (Android 11 and below, max SDK 30) | Android requires location permission for BLE scanning on older versions |
| No `INTERNET` permission | The app cannot upload your data |

The app asks for Bluetooth permission only when you start a scan. Location is
never used to determine your position.

## Watch communication

- The app performs a clock sync and read-only queries for battery, heart rate,
  steps, sleep, stress, SpO2, device info and user info.
- It does **not** send bind, unbind, factory reset, firmware update, OTA,
  watchface or contact writes.
- Watch data is stored locally as described above.

## Exports

Exports use Android's system file picker. OpenSolar writes the JSON or CSV/ZIP
file only to the location you choose. It does not upload the file. Once a file
is exported, it is outside the app's private storage and you are responsible
for it.

## Debug log

The in-app debug log is kept in memory only. It is cleared when the app process
ends and is never written to disk or uploaded. It may contain device
identifiers and protocol frames, but no notification content or call details
(the app does not have those features yet).

## Deleting your data

**Device → Privacy → Delete all local data** removes all health samples, sync
cursors and derived state from the phone. The watch is not modified. Uninstalling
the app removes its private storage as well.

## Future companion features

Notification forwarding, call alerts and music controls are planned for a later
version. They will require additional permissions (notification access,
phone state, optional call actions). Before those features ship, this document
will be updated with exactly what is read, what is forwarded and what is stored.
The design intent is:

- notification content and caller/media details are not persisted;
- notification forwarding is opt-in, with a per-app allowlist;
- no internet permission is added.

## Medical disclaimer

OpenSolar is not a medical device. Readings are for general wellness only.

## Contact

Open an issue at
https://github.com/efebilici/cse317-haylou-ls18/issues

Source code and license: GPL-3.0-or-later.
