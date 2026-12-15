# OpenSolar Privacy Policy

Last updated: 2026-12-15

OpenSolar is an unofficial, open-source companion app for the Haylou Solar Pro
(LS18) smartwatch. This document describes exactly what the app stores and what
it does **not** do.

## The short version

- Your health data is stored **only on your phone**, in the app's private
  storage.
- The app has **no internet permission**. There are no accounts, ads, analytics,
  telemetry or crash-reporting services.
- You can export your data to a file of your choice and delete your health
  history at any time.
- Companion features (notifications, call alerts, music) are **off by default**
  and require explicit permissions. Notification text, caller details and media
  metadata are never written to disk.
- The app only sends a clock sync, read-only queries, and the companion frames
  you enable. It never sends firmware updates, factory resets, OTA commands or
  watchface writes.

## Data stored on the phone

| Data | Purpose |
|---|---|
| Steps, calories, distance, active duration | Activity history |
| Heart-rate samples (timestamp, bpm, resting flag) | Heart-rate history and charts |
| Sleep stage samples | Sleep session aggregation |
| Stress samples | Stress history and charts |
| SpO2 samples | Blood-oxygen history and charts |
| Recorded workout sessions (sport type, start/end times, duration, distance, calories, steps, heart rate, cadence, pace/speed, elevation and training metrics) | Sports history and workout detail |
| Workout point samples (timestamp, heart rate, pace/speed, steps, calories, distance, duration and action metrics) | Workout charts and detail. No GPS or route points are stored |
| Device name, address, firmware version | Device screen |
| App settings: theme, language, companion toggles, allowed package names | Appearance and companion features |
| Sync cursors and timestamps | Incremental history sync |

Storage locations:

- Health samples and sync cursors: a Room/SQLite database in the app's private
  data directory.
- Theme, language and companion settings: Android DataStore in private storage.
- Last device name/address/firmware: app-private SharedPreferences.

The following are **not** stored: notification titles or text, notification
history, caller names or numbers, call history, media titles/artists, playback
history, or a list of your notifications. They exist only in memory while a
companion frame is being built and sent.

Android backups are disabled (`android:allowBackup="false"`), so the app does not
copy this data to Google backups.

## Permissions

| Permission / access | Why |
|---|---|
| `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT` (Android 12+) | Find and connect to the watch |
| `ACCESS_FINE_LOCATION` + `ACCESS_COARSE_LOCATION` (Android 11 and below, max SDK 30) | Android requires location permission for BLE scanning on older versions |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Keep the watch link alive while the app is in the background |
| `POST_NOTIFICATIONS` (Android 13+) | Show the persistent background-connection notification |
| `READ_PHONE_STATE` | Detect incoming calls so the watch can alert you |
| `ANSWER_PHONE_CALLS` (optional) | Let the watch's reject/hang-up button end the phone call |
| Notification listener access (special access) | Read notifications for the allowlist and find the active media session |
| No `INTERNET` permission | The app cannot upload your data |

Bluetooth permission is requested when you scan. Notification listener access is
requested only from the Companion settings card. Phone permissions are requested
only when you enable Calls or use the call-control action.

## Notification access

Notification access is powerful, so the app is deliberately restrictive:

- Forwarding is **off by default**, and the per-app allowlist starts empty.
- Only notifications from allowlisted packages are forwarded.
- The app never forwards its own notifications, ongoing/progress notifications,
  group summaries, media/transport notifications, or call notifications (calls
  use the separate call relay).
- The OTP/2FA filter is **on by default**; it skips notifications that contain a
  verification keyword and a code-like number.
- Notification text is held in memory only for the duration of the send. It is
  never stored in Room, DataStore, SharedPreferences or a file.
- The debug log records event type/size and protocol frames, not notification
  text. Debug builds also mirror the in-app log to Android logcat under the
  `OpenSolar` tag.

You can revoke notification access at any time in Android Settings. Notifications
and music stop immediately; the BLE connection is unaffected.

## Watch communication

- The app performs a clock sync and read-only queries for battery, heart rate,
  steps, sleep, stress, SpO2, recorded workout history (count, sessions and
  points; 7-day initial window and up to 30 days in 7-day chunks), device info,
  user info, and the watch's social and feature bitmaps.
- It never deletes workouts on the watch (no `DelWorkouts`) and never starts,
  pauses, resumes or stops a live workout (no `SetWorkoutAction` or
  `SetWorkoutRealtimeData`).
- When you enable Notifications, the app sends message frames for allowlisted
  notifications. The watch does not send notification history back.
- When you enable Calls, the app reads the phone's call state and sends
  "Incoming call", "Missed call" and "Call ended" alerts. If the watch sends its
  reject/hang-up event and you granted call control, the app calls the public
  `TelecomManager.endCall()` API. OpenSolar does not answer calls, access call
  audio, route audio or record calls. Call audio, when available, is the phone's
  standard Bluetooth HFP/SCO link to the watch.
- When you enable Music, the app sends the active track title and playback
  position and handles play/pause/previous/next from the watch. It reads the
  phone's media volume only to fill the watch's display field; it does not change
  the volume.
- It does **not** send bind, unbind, factory reset, firmware update, OTA,
  watchface or contact writes.

## Exports

Exports use Android's system file picker. OpenSolar writes the JSON or CSV/ZIP
file (including recorded workouts and point samples) only to the location you
choose. It does not upload the file. Once a file
is exported, it is outside the app's private storage and you are responsible
for it.

## Debug log

The in-app debug log is kept in memory only. It is cleared when the app process
ends and is never written to disk or uploaded. It may contain device identifiers
and protocol frames, but no notification content, caller numbers or media
metadata. Debug builds mirror the same lines to Android logcat.

## Deleting your data

**Device → Privacy → Delete all local data** removes all synced health samples,
recorded workouts, workout points and sync cursors from the phone. The watch is
not modified. Companion settings
and the saved device address remain until you uninstall the app or clear its
storage; uninstalling removes the app's private storage as well.

## Medical disclaimer

OpenSolar is not a medical device. Readings are for general wellness only.

## Contact

Open an issue at
https://github.com/efebilici/OpenSolar/issues

Source code and license: GPL-3.0-or-later.
