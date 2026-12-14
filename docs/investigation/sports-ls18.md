# LS18 recorded workout sessions - static protocol analysis

Date: 2026-12-15. Status: **static only**; no watch/phone/ADB/BLE commands. Category 7/8 on the physical LS18 is unverified; safe test plan below.
Scope: recorded workout history (count, session summaries, per-point series). Not live workout control; LS18 has no GPS route data (user-confirmed), so map/route/GPX is out of scope.

## Evidence sources

- APK: `C:\projeler\cse317-project\Haylou+Fun_V4.0.10_APKPure.apk`. Decompiled sources: `...\Temp\opencode\decompiled\haylou-target\sources` (`BluetoothSDK`, `HuaWoWatchControlHelper`); DEX dumps `...\Temp\opencode\dexdump-haylou\classes3.txt` (SDK), `classes4.txt` (app), `classes5.txt` (`WatchConfig`), class list `huawo-classes.txt`.
- JADX 1.5.7 `--single-class` (one class/run, `-Xmx384m -XX:+UseSerialGC`, from extracted `classes3.dex`; default heap failed with `os::commit_memory ... errno=1455`): `GetWorkoutsForLS`, `GetWorkoutNumForLS`, `GetWorkoutPointsForLS`, `DelWorkouts`, `SetWorkoutAction`, `SetWorkoutRealtimeData`, `GetWorkoutState`, `Workout`, `WorkoutPoint`, `WorkoutNumForLS`, `WorkoutAction`, `LSUtils`, `ProtocolDataBuilder`, `BytesUtils`.
- Failure: `GetWorkoutPointsForLS.makePoints` threw `JadxOverflowException`, even with `--type-update-limit 200`; its key map was decoded from `classes3.txt` bytecode + DEX packed-switch payload.
- Project reviewed: `RawProtocol.kt`, `WatchSession.kt`, `WatchRepository.kt`, `HealthEntities.kt`, `OpenSolarDatabase.kt`, `HealthDao.kt`, `SyncPlanner.kt`; prior `protocol-notes.md`, `v2.1-synthesis.md`.

## 1. LS18 support, routing, model flags

**Confidence: high on static routing; medium on physical-watch answer.**

- LS18 selection (prior verified): `HuaWoWatchControlHelper.initBleParams` branches on projectNo; `LS16`/`LS18` use Huawo SDK, `LS20`/`LS23` set Sifli flag. LS18 therefore uses `HuaWoWatchControlHelper`.
- Two distinct sport datasets in the vendor app:
  - Daily buckets: `HuaWoWatchControlHelper.getHealthData` for `HealthDataType.SPORT` (ordinal 2) -> `BluetoothSDK.getActiveForLS` + `BluetoothSDK.getSportsForLS` (category 1; what OpenSolar `sport_records` already imports).
  - Sessions: `getHistorySportData` -> `com.liesheng.haylou.service.watch.huawo.q.a` -> `BluetoothSDK.getWorkoutsForLS(start, end, callback)` (bytecode `1cde74`; no projectNo branch, only in-flight guard `q.e`). `q$c.onSuccess` maps `Workout` -> `SportData` (duration, steps, calories/1000, avg/max HR, distance, pace->speed, VO2max/100, point arrays, GPS if any) and sets cursor `q.c = max(endTime) + 3000 ms`.
- SDK chain (`BluetoothSDK.getWorkoutsForLS`):
  1. `GetWorkoutNumForLS` (single `GetTask`) -> `WorkoutNumForLS{workoutNum, detailsNum}` from TLV types 7 and 8.
  2. `workoutNum == 0` -> empty callback.
  3. `GetWorkoutsForLS` (`MultiGetTask`, frame count `workoutNum`; key/value `Workout` records; sorted by `endTime` asc).
  4. `fillWorkoutPointsForLS` -> `GetWorkoutPointsForLS` (`MultiGetTask`, frame count `detailsNum`; `WorkoutPoint`/`WorkoutGpsPoint`, sorted by time). Points attach to each workout where `startTime <= point.time <= endTime`; min/max BPM and suspended sections are derived from points; callback after points. SDK issues the points task even if `detailsNum == 0` (count-0 `MultiGetTask` would not finish cleanly); OpenSolar should skip it when 0.
- **Not** `GetActivityDataV2`: `BluetoothSDK.getWorkoutV2` uses `GeActivityHead(ActivityDataType.WORKOUTS)` + `GetActivityDataV2` in the `wl`/W1630 stack; legacy `getWorkouts`/`getWorkoutPoints` use non-LS opcodes `0x66`/`0x67`/`0xBC`. None are on the LS18 path.
- Model flags: `HuaWoWatchConfigWarp` sets `isSupportSport` (feature bit 3), `isSupportGps` (bit 0), `isSupportGpsDataUpdate` (bit 2); hardcodes `SupportSportTargetSetting`, `SupportDailySport`, etc. No workout-history flag exists and `q.a` checks no `WatchConfig` flag. LS18's actual feature bits are unobserved.

## 2. Transport and exact frames

**Confidence: high on frames/key maps; count-response TLV shape inferred (medium-high).**

Same raw `0x6006` transport as `GetSportsForLS`: service `00006006-...`, write `00008001-...`, notify `00008002`/`00008004`.
Frame `6F <cmd0> <cmd1> <len LE16> <payload> 8F`; total `len + 6`; requests `cmd1=70`, responses `cmd1=80`; all three workout ops echo `cmd0 = BE`. List/points payloads are alternating **LEB128 key/value varints** (same stream as `GetSportsForLS`).

| Step | SDK op / task | Request frame (`start4`/`end4` = Unix seconds, LE32) |
|---|---|---|
| Count | `GetWorkoutNumForLS` (`GetTask`) | `6F BE 70 15 00 00 07 08 <start4> <end4> 08 08 <start4> <end4> 8F` |
| Sessions | `GetWorkoutsForLS` (`MultiGetTask`, count `workoutNum`) | `6F BE 70 0B 00 07 07 08 <start4> <end4> 8F` |
| Points | `GetWorkoutPointsForLS` (`MultiGetTask`, count `detailsNum`) | `6F BE 70 0B 00 08 08 08 <start4> <end4> 8F` |

Response envelope: `6F BE 80 <len LE16> <payload> 8F`. `GetTask`/`MultiGetTask` require `[0]==6F`, `[1]==cmd0 (BE)`, total `len+6`; payload = bytes `[5 .. len-1]`.

- **Count response** (one frame): payload TLV stream (`ValueUnit.valueUnitsWith`); type `7` -> `workoutNum`, type `8` -> `detailsNum` (`BytesUtils.bytesToInt`, little-endian, length from TLV; observed dataset counts use len 2). Expected: `6F BE 80 08 00 07 02 <workoutFrames LE16> 08 02 <pointFrames LE16> 8F`. Both numbers are **response-frame counts** for the next two queries, not necessarily session/point counts (one frame can hold multiple records).
- **Summary payload** (`GetWorkoutsForLS.makePoints`, decimal keys): `16` starts a `Workout`, `startTime = value*1000`; `17 endTime*1000`; `18 type = WorkoutType.valueOf(value)`; `19 step`; `20 calories` (raw milli-kcal; vendor /1000); `21 distance`; `22 duration`; `23 bpm`; `24 cadence`; `25 pace`; `26 speed`; `27..32` warmup/burning/aerobic/anaerobic/limit/resting durations; `33 maxBpm`; `34 minBpm`; `42 laps`; `43 actionCount`; `44 maxConsecutiveActionCount`; `45 interruptActionCount`; `46 actionRate`; `47 swolf`; `67..69 elevation now/gain/loss`; `70 actionPosture`; `71..73 actualDuration1..3`; `74 strike`; `75/76 aerobic/anaerobic training effect`; `77 recoveryTime`; `78 cadence`; `79 poolLength`; `80 vo2max` (vendor /100); `82 maxPressure`; `83 minPressure`; `87 supportedNav (>0)`. `LSUtils.workoutTypeIntValue(type, projectNo)` maps enum to display code (LS23-only remaps; LS18 uses normal LS mapping).
- **Point payload** (`GetWorkoutPointsForLS.makePoints`, decimal keys): `0` absolute time s, `1` forward delta, `2` backward delta; `3 step`, `4 calories`, `5 distance`, `6 duration`, `7 bpm`, `8 pace`, `9 speed`; `57 actionPosture`, `58 currentSwolf`, `59 actionCount`, `60 currentDuration`, `61 avgActionRate`, `62 maxActionRate`, `63 currentAvgPace`, `64 consecutiveActionCount`. `WorkoutPoint` defaults sentinel `-255`; SDK maps `bpm == -1`/`-2` points to `-1`/`-2` step/duration/distance/calories and treats those as suspend-end/suspend markers when deriving `suspendedSections`; `abs(bpm)==255` is excluded from HR arrays. GPS-only keys (`36` start GPS point, `37..41` lat/lon/speed/altitude/accuracy, `84` currentSteps) are generic SDK support for GPS models; expected absent on LS18.
- Timeouts: SDK `Task.timeout = 10 s` (`BluetoothSDK.init` operate timeout 10 000 ms). OpenSolar currently uses 2 s count, 3 s per frame, max 32 frames (`WatchSession.HISTORY_*`).
- **Current OpenSolar gaps:** `RawProtocol.datasetRequest` matches the `0x0B` family, so `historyData(7,...)`/`historyData(8,...)` happen to match sessions/points frames, but there are no workout builders/parsers/tests. `countRequest(7)` is **wrong** for workouts (single TLV, len `0x0B`; watch needs dual TLV, len `0x15`). `parseCount(payload, 7)` would drop `detailsNum`. `queryHistory` assumes one count then one data query (no list->points flow). No workout parsing in `WatchRepository` or Room support in `HealthEntities`.

## 3. Storage, limits, retention, GPS

- No watch storage capacity, per-range limit, or retention window exists in the SDK workout classes/vendor path; `GetWorkoutsForLS`/`GetWorkoutPointsForLS` only use watch-supplied frame counts. Capacity/retention are **unknown** (probe read-only ranges only; never delete). Vendor cursor uses `max(endTime) + 3000 ms` overlap; no client-side dedup key seen.
- GPS: LS18 has **no GPS route data (user-confirmed)**. `WorkoutGpsPoint` parsing is generic SDK support (`workoutGpsPointList`); on LS18 it should stay empty. Route/map/GPX and live workout start/control are out of scope.

## 4. Safe read-only test sequence (watch connected)

Precondition: OpenSolar connected and idle (live polling paused via `setSyncing(true)`), watch not in an active workout; log raw frames only, do not persist to Room yet. One request at a time, no loops, no writes. Use a range known to contain a recorded workout (e.g. last 7 days, cap 30).

1. **Count only:** send count frame above; wait <=3 s (SDK 10 s) for one complete `6F BE 80 ... 8F`; log hex; parse TLV 7/8. Expected `6F BE 80 08 00 07 02 NN 00 08 02 DD 00 8F` (lengths may differ). **Stop** on timeout, non-`BE`, malformed TLV, count >32, or `workoutFrames == 0` (record "no sessions in range"; send nothing more).
2. **Sessions only if `workoutFrames > 0`:** send sessions frame; expect exactly `workoutFrames` complete `6F BE 80 ... 8F` frames (3-5 s/frame, overall <=15-20 s). Decode LEB128 pairs; key 16 starts a session; check timestamps (`seconds > 1.6e9`). **Stop** on timeout/truncation, unexpected `cmd0`, or oversized frame (>4 KB).
3. **Points only if `pointFrames > 0` and step 2 completed:** send points frame; expect exactly `pointFrames` frames with same timeouts/stop rules. Decode keys `0/1/2`, `3..9`, `57..64`; assert keys `36..41`, `84` absent (if present: log as unexpected GPS payload, ignore). Match points to sessions by `startTime <= point.time <= endTime`.
4. **Rollback:** none needed - three reads only; end test and resume normal polling. On anything unexpected stop sending frames, reconnect normally, keep the raw capture.

**Never send (write/control ops, out of scope):**

- `DelWorkouts` (`0x68` write): `6F 68 71 01 00 00 8F` - deletes watch workouts.
- `SetWorkoutAction` (`0x6E` write via `BluetoothSDK.startWorkout`, `startWorkoutForLS`, `suspendWorkout`, `resumeWorkout`, `stopWorkout`, `setWorkoutAction(SetWorkoutActionParam)`): `6F 6E 71 <len LE16> <TLVs> 8F`; TLV 1 action (`START=1, SUSPEND=2, STOP=3, RESUME=4`), TLV 0 workout type, TLV 7 update interval, TLV 8..14 goals.
- `SetWorkoutRealtimeData` (`0x6E` write): `6F 6E 71 ... 8F`, TLVs `2 time, 3 distance, 4 duration, 5 speed, 6 pace`.
- Settings writes (`setDeviceTime` beyond normal connect init, `setSocialSwitches`, `setFeatureSwitches`, `btSwitch`, language/unit/music, watchface/OTA).
- Read-only but out of scope here: `GetWorkoutRealtimeData` (`6F 6E 70 01 00 00 8F`) and `GetWorkoutState` (`6F 41 70 01 00 00 8F`; live-workout state).

## 5. OpenSolar Room model and UI proposal (no GPS)

Keep `sport_records` (daily buckets from `GetSportsForLS`) untouched. Add tables at DB version 2 (`OpenSolarDatabase` is v1, `exportSchema=false`) with explicit `Migration(1, 2)`; no destructive fallback.

- `workouts`: `startTimeMillis INTEGER PRIMARY KEY` (stable dedup key; watch start = seconds*1000), `endTimeMillis`, `typeCode` (raw key 18; label via small code->name map, fallback "Workout"), `durationSeconds`, `distanceMeters`, `caloriesMilliKcal` (or normalized kcal after verifying units), `steps`, `avgBpm` (23), `minBpm` (34), `maxBpm` (33), `paceRaw`, `speedRaw`, `cadence`, `elevationGain/Loss`, `poolLength`, `vo2maxRaw`, `supportedNav`, `syncedAtMillis`.
- `workout_points`: `workoutStartTimeMillis INTEGER` (indexed), `seq INTEGER`, `timeMillis`, `bpm`, `pace`, `speed`, `step`, `calories`, `distance`, `duration`, `state` (keep raw sentinels for suspend markers). Primary key `(workoutStartTimeMillis, seq)` or unique `(workoutStartTimeMillis, timeMillis, seq)`. No GPS table.
- **Sync/cursor/dedup:** add `SyncMetric.WORKOUTS` + `SyncPhase.WORKOUTS` and `sync_state` key `"workouts"`; use `planSyncWindows` (30-day initial, re-fetch cursor day) or a dedicated range with ~1-day overlap so sessions crossing midnight are not split. Per range: count -> list -> points; attach points to sessions by time window; in one Room transaction upsert sessions (PK `startTimeMillis`) and replace/upsert their points. Overlapping windows then dedup naturally like `@Upsert` on `sport_records`. Skip points if `detailsNum == 0`; ignore malformed/sentinel points and `abs(bpm)==255` in HR stats.
- **UI without GPS:** workout history list grouped by date (type label/icon, time, duration, distance, calories, avg/max HR); detail screen with summary + charts: HR over time, pace/speed over time, per-segment steps/calories/distance, pause/suspended markers; optional weekly totals and JSON/CSV export. No map, route polyline, GPX, GPS fields, or live workout controls.

## 6. Confidence and unknowns

**High (static):** transport/frames/opcodes; SDK count->list->points chain and `MultiGetTask` frame-count semantics; summary/point key maps; vendor routes LS sport history sessions via `getWorkoutsForLS` and daily sport via `getSportsForLS`; legacy/v2 workout APIs are not LS; write/control frames; LS18 projectNo selects HuaWo helper.

**Medium:** physical LS18 answers category 7/8 (vendor path strongly implies it; test pending); exact count TLV lengths (LE-any-length parser; shape inferred from observed sport count); duration/pace/speed units; whether range filters by start or end time; whether points can be 0 frames with sessions.

**Unknown:** watch storage capacity, max sessions/points, retention/auto-delete window; whether LS18 feature bits actually set SupportSport/SupportGps; whether GPS-key frames ever appear; workouts with no points.
