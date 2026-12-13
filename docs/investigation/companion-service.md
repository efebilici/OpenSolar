# Companion service investigation

Date: 2026-12-13
Status: draft (static analysis; nothing verified on phone or watch)

## Scope
Haylou Fun 4.0.10's always-on BLE link, its notification/call/music dispatch,
and what OpenSolar v2.1 needs for an equivalent service with **no INTERNET**.

## Evidence sources
- APK `C:\projeler\cse317-project\Haylou+Fun_V4.0.10_APKPure.apk`; manifest via
  `aapt2 dump xmltree` (read-only, `%TEMP%\opencode\haylou-manifest-tree.txt`).
- Decompiled: `WatchComService`, `MsgNotifyService`, `AppCompanionService`,
  `com.huawo.sdk.bluetoothsdk.*`, `WatchControlHelper`, `PushMessage`,
  `SocialMessage`, `SetDeviceMusicInfo`, `SetMusicState`.
- DEX: `classes4.dex` via `dexdump -d` for `com.liesheng.haylou.service.c`,
  `c$a`, `a` (absent from the extracted tree). Not decompiled: `HyApplication`,
  `WatchBleControl` (`control.e`), `control.a.sendMsg`, `rd.d`,
  `AppCompanionManage` result, UI; inferences are marked.

## Findings

### Service topology (manifest)
| Component | Process | Declared as | Notes |
|---|---|---|---|
| `WatchComService` | main | Service, `foregroundServiceType=connectedDevice` (0x10) | `exported=false`, `priority=1000`, filter `do.task`/`stop.task` |
| `MsgNotifyService` | main | `NotificationListenerService` | `BIND_NOTIFICATION_LISTENER_SERVICE`, `exported=true` |
| `AppCompanionService` | main | `CompanionDeviceService` | `BIND_COMPANION_DEVICE_SERVICE`, action `android.companion.CompanionDeviceService`, `exported=true` |
| `com.liesheng.daemonlib.*` | `:watch` (most) | `WatchDogService`, `JobSchedulerService`, `AbsWorkService$WorkNotificationService` | boot/`USER_PRESENT`/power receivers; keeps the process warm, does **not** own BLE |

### How the BLE session stays alive
- `WatchComService.onCreate()` calls `_startForeground(buildNotification(state))`
  (`startForeground(19, …)`), registers EventBus and the ACL receiver via
  `com.liesheng.haylou.service.c.d(this)`, stores itself in
  `HyApplication.setWatchBleComService(this)`, and parses the device after 2 s.
- `onStartCommand()` re-calls `_startForeground`, re-parses `last_connect_mac`
  (MMKV + Room), and connects when not up. There is no `stopSelf`/`stopForeground`
  path; `onDestroy` only unregisters EventBus and ACL.
- Notification: id `19`, channel id = package name, "Device connection service",
  importance `2` (LOW), ongoing + onlyAlertOnce, content intent = launcher.
  Text is rebuilt per state: connected / connecting / disconnected / failed /
  unbound / "reading data".
- Watchdog: `AlarmManager.setExactAndAllowWhileIdle` (RTC_WAKEUP) for `now + 10 s`
  with an explicit `do.task` intent; each `do.task` re-arms it, `stop.task`
  cancels. `INTERVAL = 10000`.
- UI access is **not** via binding: `onBind()` returns an empty `Binder`, and
  callers use `HyApplication.getWatchBleComService()`; binding may exist only
  for keep-alive (UI callers not decompiled — inference).

### Reconnect strategy (four layers)
1. `control.e.setAutoConnect(true, …)` while the companion device is present;
   `false` on `onDeviceDisappeared` (delayed 1 s).
2. `connectBoundedDevice()` on service start, Bluetooth on
   (`eventBluetoothStateEvent`), ACL_CONNECTED, device appeared, and 3 s after
   an explicit `disconnectDevice()`.
3. SDK: connect timeout 20 s, `ConnectionDog`, `ReconnectHandler.reconnect(mac,
   timeout, cb)`.
4. Process-level: 10 s exact alarm re-entry plus the `:watch` daemon
   (watchdog + JobScheduler + boot receiver). Aggressive and battery-costly.

### Notification, call and music dispatch
- `MsgNotifyService.onNotificationPosted` runs in the main process and calls
  the service by reference:
  - First checks the `rd.d` service locator; if present, forwards the raw
    `StatusBarNotification` (`dVar.b(now, sbn)`) and returns (v4 path,
    not decompiled).
  - Fallback requires `isWatchConnected()` and a control helper; drops its own
    package, an app blocklist (`R.string.watch_msg_notify03`), empty content,
    and repeats of (package, title, content). Xiaomi/Redmi SMS posts without
    `android.bigText` are dropped (MIUI duplicates).
  - Per-app switch from Room (`MsgNotifyTable.getEnable`); text GBK-normalised;
    then `getControlHelper().sendMsg(pkg, content, title)`.
  - `onNotificationRemoved` only calls `rd.d.d(sbn)`; the fallback sends no
    removal frame.
- Wire format (`PushMessage`): `6F 79 71` + length + 4-byte id + TLVs
  `1=type, 2=title, 3=content, 4=time, 5=phone`, trailer `8F`. Title ≤ 90 UTF-8
  bytes, content ~357 bytes legacy; call types (`IncomingCall`,
  `NEW_INCOMINGCALL`) add the phone TLV (≤ 64 bytes).
- Calls: `WatchControlHelper.updateMobCallStatus(isIncome, name)` and
  `updateMobCallStatusPhone(isIncome, name, phone)`. No `InCallService` /
  `ConnectionService`; call audio stays system HFP/SCO (earlier evidence).
- Music: `updateMusic(MusicInfo, VolumeInfo)`, `updateMusicInfo`,
  `updateVolumeInfo`; `SetDeviceMusicInfo` sends `6F D0 80` with TLVs
  `0=state, 1=name (≤252 B), 2=volume, 3=duration, 4=position`;
  `SetMusicState` sends play/pause. Watch→phone transport events arrive as SDK
  `MusicOperation` (`Enter/Play/Pause/Prev/Next/SetVolumn/…`) through
  `DataManager.addMusicEventCallback`; the app-side `MediaController` bridge was
  not extracted.
- Watch→phone app events generally arrive through `cj.c` watch-data receivers
  (`ej.a.addWatchDataReceiver`) and `DeviceEventCallback`; phone→watch goes
  through the `ej.a` command queue to the SDK writer.

### Companion device linkage
- `AppCompanionService.onCreate` sets a global "CDM alive" flag; MACs come from
  `AssociationInfo.getDeviceMacAddress()` (API 33+) or the legacy `String`
  overload, uppercased.
- `onDeviceAppeared`: MAC equals `last_connect_mac` → `c.c(mac)`; otherwise
  `c.e(mac)`, which stops presence observation and
  `CompanionDeviceManager.disassociate(mac)` for stale associations.
- `c.c(mac)`: skips if MMKV `stop_sync_flag`; calls
  `HyApplication.startWatchService()` when the service is missing; sets
  `setAutoConnect(true)`; calls `connectBoundedDevice("tryOnesConnectDevice:…")`;
  removes the pending disappear callback.
- `onDeviceDisappeared` (same MAC): posts a 1 s runnable that sets
  `setAutoConnect(false, "onDeviceDisappeared")` if a bound device exists.
- `c$a` (registered by `WatchComService`) receives `ACL_CONNECTED` /
  `ACL_DISCONNECTED`, filters by current device/SPP MAC, and on
  **ACL_CONNECTED only** calls `connectBoundedDevice()`.
- Association is requested at bind time from an Activity
  (`requestCompanionAssociationRequest` → `CompanionDeviceManager.associate`,
  2 s guard). Opt-in UX, not a BLE requirement.

### Android components/permissions OpenSolar needs
| Need | Component / permission | Notes |
|---|---|---|
| Keep BLE alive | FGS, `connectedDevice`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Runtime prerequisite: granted `BLUETOOTH_CONNECT` (or SCAN/ADVERTISE). Start from visible UI; CDM/boot can start it from background |
| Visible status | `POST_NOTIFICATIONS` (API 33+) | Denial does not stop the FGS but hides its notification from the drawer |
| Notification relay | `NotificationListenerService` + `BIND_NOTIFICATION_LISTENER_SERVICE` | User grants "Notification access"; `requestRebind()` on create helps after re-grant |
| Call alerts | `READ_PHONE_STATE` + `TelephonyCallback.CallStateListener` (31+) | `READ_CONTACTS` optional for names; `READ_CALL_LOG` not required |
| Music relay | `MediaSessionManager.getActiveSessions(ourNlsComponent)` | Requires the enabled notification-listener component; no extra permission |
| Presence/boot auto-start | `CompanionDeviceService` + `REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND` (preferred) / `REQUEST_COMPANION_RUN_IN_BACKGROUND`; or `RECEIVE_BOOT_COMPLETED` | CDM is **not** required for BLE, only for presence triggers and the background-start exemption |
| Answer/reject calls | `ANSWER_PHONE_CALLS` (+ Telecom APIs) | Out of v2.1 minimal scope |

### MIUI / background risks
- Android 12+ blocks background FGS starts; Android 14+ requires the type and
  its runtime permission; Android 15 blocks `dataSync`/`microphone`/etc. from
  `BOOT_COMPLETED` but **not** `connectedDevice`.
- MIUI/HyperOS adds non-AOSP killers: autostart off, battery saver, task-swipe
  kills, lock-screen/notification limits. Vendor workarounds are evidence:
  `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `SCHEDULE_EXACT_ALARM`, the `:watch`
  daemon, and the Xiaomi SMS filter.
- Guidance: enable Autostart, set Battery saver to "No restrictions", lock the
  app in Recents, keep notifications on, disable "Pause app activity if unused";
  on Android 13+ sideloaded builds may also need "Allow restricted settings"
  before Notification access can be granted. Never ask users to disable core
  security.

## Proposed OpenSolar v2.1 architecture (minimal)
One process, one `WatchSession`; the service is a host, not a second BLE owner.

1. `ble/WatchSession.kt`: `ensureConnected()`, `isReady`, `dispatch(RelayEvent)`;
   indefinite backoff (5 s → 60 s) replaces the 5-try cap. All GATT I/O stays here.
2. `service/WatchLinkService.kt` (`connectedDevice`, `exported=false`, no
   `android:process`): `startForeground` within 5 s; app `AppContainer`;
   `ensureConnected()`; mirror `session.status`; stop relays in `onDestroy`.
3. `service/LinkNotification.kt`: low-importance channel, stable id, ongoing.
4. `service/SolarNotificationListener.kt`: drops own package/own FGS id,
   ongoing and group summaries, empty text; dedupes by (package, title, text,
   time bucket); rate-limits; calls `session.dispatch(...)` only when READY.
5. `relay/CallRelay.kt`: `TelephonyCallback` on 31+, `PhoneStateListener`
   below; emits ringing/off-hook/idle and an optional local contact name.
6. `relay/MusicRelay.kt`: `MediaSessionManager` active-session listener plus
   `MediaController` transport; metadata/state out, play/pause/next/prev in.
7. `receiver/BootReceiver.kt` (optional, opt-in): start the FGS on
   `BOOT_COMPLETED` only when the user enabled "reconnect at boot".
8. `companion/SolarCompanionService.kt` + associations (optional phase 2):
   `onDeviceAppeared/Disappeared` and the legal background FGS start; Android 16
   needs `ObservingDevicePresenceRequest`.

Manifest: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`,
`POST_NOTIFICATIONS`, `READ_PHONE_STATE`, optional `READ_CONTACTS`,
`RECEIVE_BOOT_COMPLETED`, `REQUEST_COMPANION_*`; **no INTERNET**. Start from a
user action in v2.1; add boot/CDM triggers after the foreground path is stable.

Alternatives: a bound service dies with the UI, and WorkManager's 15-minute
minimum cannot hold a live link. `CompanionDeviceService` as sole host can
unbind when the watch leaves range. The vendor daemon / 10 s exact alarms are
battery- and policy-hostile. A separate `:ble` process would create a second
`WatchSession` and GATT connection, so `AppContainer` stays process-wide.

## Confidence and unknowns
- High: manifest facts; `WatchComService` lifecycle/notification/alarm/reconnect;
  `MsgNotifyService` filtering and `sendMsg`; companion appeared/disappeared;
  ACL receiver.
- Medium: the `rd.d` v4 path; `HyApplication.startWatchService` body;
  `control.e.setAutoConnect` internals; the app-side music bridge.
- Unknown: exact service-start API; whether the UI binds; whether
  `stop_sync_flag` is user-visible; MIUI behavior on the real device; LS18
  notification/music opcodes (not implemented yet).

## Safe test plan
1. Build a debug APK with the service behind a settings toggle; user installs.
2. Start from the UI; confirm one FGS notification, one GATT connection, and
   polling continues with the screen off for 10 minutes (in-app logs).
3. Swipe the app from Recents; confirm the FGS survives; note OEM kills without
   retry storms.
4. Toggle Bluetooth, walk out/back into range; expect one reconnect and no
   duplicate relays. Reboot (user-initiated) and confirm boot start only when
   opted in.
5. Send a test notification; confirm exactly one relay; revoke Notification
   access and confirm no crash.
6. On MIUI apply the documented settings and repeat 2–4; record before coding.
Rollback: force-stop OpenSolar, revoke Notification access, uninstall.

## Open questions
- v4 `rd.d` pipeline vs. simple fallback; are notification relays opt-in per
  app (privacy default)?
- Is CDM needed in v2.1, or is UI-start + boot enough? What are the LS18 opcodes
  for social/music frames?
