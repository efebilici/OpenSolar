# Recorded workout sessions — Haylou Fun 4.0.10 app flow and LS SDK usage

Date: 2026-12-15
Status: draft (static analysis only; no watch/phone interaction)
Scope: how Haylou Fun 4.0.10 fetches, stores, lists and displays recorded workout sessions, focused on the LS-series (`GetWorkoutsForLS` / `GetWorkoutPointsForLS`) path relevant to the LS18.

## Evidence sources

- APK: `C:\projeler\cse317-project\Haylou+Fun_V4.0.10_APKPure.apk`
- SDK decompiled: `...\decompiled\haylou-target\sources\com\huawo\sdk\bluetoothsdk\interfaces\ops\**` (`GetSportNumForLS`, `GetSportsForLS`, `WorkoutRealtimeData`, `inners\ValueUnit`).
- App decompiled: `...\sources\com\liesheng\haylou\service\watch\huawo\HuaWoWatchControlHelper.java`, `...\service\watch\WatchComService.java`.
- Dex dumps (main evidence for non-decompiled classes): `...\dexdump-haylou\classes3.txt` (Huawo SDK), `classes4.txt`, `classes5.txt` (app). JADX `--single-class` failed with OOM on this host; facts below come from dexdump bytecode (packed-switch payloads decoded from `classes3.dex`).
- Existing context: `docs/protocol-notes.md` (LS `0xBE` history frame format).

## TL;DR (confidence in brackets)

- Workout sync is **not** a dedicated connect service: it runs when Home refreshes while connected (pull-to-refresh/connect-state change) and, after an app-tracked workout ends, via `getSportDataOnSportEnd` [high].
- App requests `HealthDataType.SPORT` for 7 days on first sync, then from the **start time of the newest stored workout** to now (one-record overlap), using a 3-step SDK chain: count → summaries → point details [high].
- LS-family watches use `0xBE` category **7 (summary)** and **8 (points)** plus a TLV count query (`GetWorkoutNumForLS`, types 7/8). Frames below are decoded from bytecode, **not yet observed on the LS18** [medium].
- List and detail are backed by local Room tables (`SportTable` / `SportBasicTable`, `SportDao`); detail never queries the watch on demand [high].
- LS18 without GPS: map card hidden when `SportRunningData.points` is empty; sharing skips the map snapshot [high]. Heart/pace/speed charts need the corresponding point arrays [high].
- No LS18-vs-LS16 gating in the workout path; only LS23 gets `projectNo` special cases [high]. Model→helper selection happens earlier (`WatchComService`/BleControl factory, not decompiled) [unknown].
- No GPX/CSV export found: sharing = long image / poster / track video via `SportShareMainActivity`, plus cloud upload via `uploadSportTableData` [high].

## 1. End-to-end app flow

1. **Triggers**: `HomeViewModel$startRefresh$1` and `module_home/view/fragment/p.b(ch/e)` call `rd.e.d()` → `SportServiceImpl.d()` → `SportDataManager.updateLocalSportData()` → `SportDataLocalUpdateHelper.syncAndUpdateLocalSportData()` [high]. `SportRunningManager$sportFinishAndSave$1` builds a `HistoryDataRequest` (start = workout start, end = now) and calls `WatchControlHelper.getSportDataOnSportEnd()` → same helper [high]. `SportFragment`/`SportNewFragment` call `SportDataManager.initSportManager()`, which only triggers `checkAndUploadSportData` (cloud upload) [high].
2. **Request**: `syncAndUpdateLocalSportData` reads MMKV `key_watch_sport_query_time` (long, default 0), takes `now` and `now - 604800000 ms` (7 d), loads the newest local `SportTable` for the device (`SportDao.loadOneStartTimeDescByDevice`, fallback `loadOneStartTimeDesc`), then computes `startTime = max(watermark > 0 ? newest.startTime : 0, now - 7d)`, `dbStartTime = newest.endTime ?: 0`, `endTime = now`. It builds `HistoryDataRequest(HealthDataType.SPORT, start, end, tz, dbStartTime, projectNo, model)` and calls `WatchControlHelper.getHistorySportData` [high].
3. **Huawo bridge**: `HuaWoWatchControlHelper.getHistorySportData` sets `projectNo` from `InitBleRequest` and calls `q.a(request, success, error)`. `q.a` calls `BluetoothSDK.getWorkoutsForLS(request.startTime, request.endTime, callback)`; `dbStartTime` is only logged/carried (not sent to the SDK) [high]. Guard flag `q.e` drops concurrent calls. `getLatestWatchSportData` wraps the call in a coroutine timeout constant `0x7A120` (500,000 in the `DurationUnit` passed; unit likely ms, unverified) [medium].
4. **Convert**: `q$c.onSuccess` converts each SDK `Workout` to `SportData` (mapping in §3) and invokes the app callback [high].
5. **Save**: success callback joins GPS only when `WatchConfig.isSupportGps`, then calls `saveSportData(list)`. The coroutine iterates items with `startTime > 0`: `SportNetBean.Companion.toSportTable(sportData, deviceId)` → `CommonUtil.r(table, true, "saveSportData")`. After a non-empty batch it writes MMKV `key_watch_sport_query_time = last.endTime`, sleeps 2000 ms, then calls `checkAndUploadSportData(tag)` [high].
6. **UI**: v4 list/detail. `jc/a.b()` picks `sport/v2/*` when `HyApplication.isV4()`; older `sport/ui/activity/*` + `sport/viewmodel/*` stay for non-V4 [high].

## 2. LS/Huawo workout protocol as implemented by the SDK

All three are `0xBE` frames `6F BE 70 <len LE16> 00 <payload> 8F`, decoded from `sendBytes()` bytecode; **not yet seen on an LS18** [medium].

| Step | SDK op | Payload (after `00`) | Response parsed by |
|---|---|---|---|
| count | `GetWorkoutNumForLS(start,end)` | TLV `07 08 <start LE32><end LE32>` + TLV `08 08 <start LE32><end LE32>` (both repeat start+end) | TLV type 7 → `workoutNum`, type 8 → `detailsNum` (`BytesUtils.bytesToInt`) |
| summaries | `GetWorkoutsForLS(start,end,workoutNum)` | `07 07 08 <start LE32><end LE32>` (category 7) | `makePoints` per frame |
| points | `GetWorkoutPointsForLS(start,end,detailsNum)` | `08 08 08 <start LE32><end LE32>` (category 8) | `makePoints` → workout + GPS point lists |

- Times are divided by 1000 → Unix seconds, LE32. Counts are the number of BLE frames expected (`MultiGetTask(count)`); there is no page offset.
- Chain: `BluetoothSDK.getWorkoutsForLS` → `getWorkoutsNumForLS` → `BluetoothSDK$58`; if `workoutNum == 0` it immediately returns an **empty list** (no more frames) [high]. Otherwise `BluetoothSDK$59` passes the count into `GetWorkoutsForLS`; on success `BluetoothSDK$60` runs `GetWorkoutPointsForLS(detailsNum)`. `detailsNum == 0` is not special-cased before the detail request [high; edge behaviour unknown].
- `BluetoothSDK$60.onSuccess(points, gpsPoints)` matches samples to each `Workout` by timestamp within `[workout.startTime, workout.endTime]`, sets both lists, derives `WorkoutSuspendedSection` entries from point sentinels, then calls the app callback [high].
- `GetWorkoutsForLS.parse` calls `makePoints` per received frame, concatenates and sorts the list (`GetWorkoutsForLS$1`) [high].

### 2.1 Summary stream (`GetWorkoutsForLS.makePoints`, alternating varint key/value)

Decoded from the three packed-switch tables [medium-high]:

- `16` start time (s→new `Workout`, ms), `17` end time (s→ms), `18` type (`WorkoutType.valueOf(int)`), `19` steps, `20` calories, `21` distance, `22` duration, `23` avg bpm, `24` cadence.
- `25` pace, `26` speed, `27` warmup, `28` burning, `29` aerobic, `30` anaerobic, `31` limit, `32` resting durations, `33` max bpm, `34` min bpm.
- `42` laps, `43` action count, `44` max consecutive actions, `45` interrupt actions, `46` action rate, `47` swolf.
- `67` elevation now, `68` gain, `69` loss, `70` action posture, `71–73` actual durations 1–3, `74` strike, `75/76` aerobic/anaerobic training effect, `77` recovery time, `78` cadence (2nd field), `79` pool length, `80` VO2max.
- `82/83` max/min pressure, `87` supported-nav flag (low byte != 0). Unknown keys are ignored.

### 2.2 Point stream (`GetWorkoutPointsForLS.makePoints`)

One varint stream per frame carries both workout samples and optional GPS track points [medium-high]:

- `0` absolute time (s→new current `WorkoutPoint`, ms); `1` forward delta (adds s, new point); `2` backward delta (subtracts s, new point) — mirrors the daily-step keys 0/1/2.
- `3` steps, `4` calories, `5` distance, `6` duration, `7` bpm, `8` pace, `9` speed.
- `36` starts a GPS point (removes current workout point from the list, adds `WorkoutGpsPoint` at base+offset time); `37` latitude, `38` longitude, `39` speed, `40` altitude, `41` accuracy; `84` current steps on the GPS point.
- `57` action posture, `58` current swolf, `59` action count, `60` current duration, `61` avg action rate, `62` max action rate, `63` current avg pace, `64` consecutive action count.
- Key 36's low byte supplies `WorkoutGpsPoint` valid/suspended/sign flags [medium]. `GetWorkoutPointsForLS.parse` keeps `workoutPointList` sorted by time (`GetWorkoutPointsForLS$1`) [high].
- `WorkoutPoint.isSuspended()` / `isSuspendedEnd()` treat sentinels (`-2` / `-1` in step/calories/distance/duration/bpm, or `state == 2`) as suspend markers [high]. The SDK derives suspended sections; the app neither stores nor shows them (§4).

## 3. Storage, dedupe and cloud upload

- Room (`AppDatabase.J()` → `SportDao`): `SportTable` (full row: times, duration, steps, distance, cal, type, speed/pace, `heartrate[]`, `speedArray[]`, `spaceArray[]` = pace, `swolfList[]`, `points` = GPS LatLng list, `paceLapList`, `effectInfo`, `sportsLoad`, `recoveryTime`, `trainingFeel`, `maxMet`, `bleAddress`, `dataSource`, `isUpdate`, `isDelete`, `isNoAllData`, ...) and `SportBasicTable` (list projection, no point arrays) [high].
- `q$c.onSuccess` (SDK `Workout` → `SportData`) [high]: start/end/duration; `LSUtils.workoutTypeIntValue(type, projectNo)` → `type`; steps; calories; `maxBpm`→`hrMax`; `bpm`→`hrAvg`; **`pace`→`speed`** (summary pace is stored in the "speed" column; `toSportRunningData` later sets `pace = table.speed`); distance; `vo2max`→`maxMet`; `poolLength`→`swimmingPoolLength`. Point loop builds `heartArray` (bpm where `abs(bpm) != 255`), `speedArray` (`abs(speed) != 255`), `spaceArray` (`abs(pace) != 255`), `swolfList` (non-zero), `latlngPoints` from sorted GPS points. `unionSportKey` and `dataSource` are not set on this path.
- `SportNetBean.toSportTable(SportData)` copies fields into `SportTable` and packs `heartArray`→`heartrate`, `speedArray`, `spaceArray`, etc. [high].
- Dedupe/merge — `CommonUtil.r(table, checkExisting=true, tag)` [high]: (1) rejects `(end - start) <= 60 s` or `duration > wall + 10 s`; (2) queries `SportDao.getSportDataRangeStartEndDate(type, start-10 s, end+30 s)`; if a row exists, `CommonUtil.u(new, old)` merges larger point list, non-empty HR array, cal, steps, pace laps and updates; else `SportDao.insert` (and writes `Vo2MaxTable` when `maxMet > 0`). `SportDao` also has `insertIgnore`, `softDeleteByRecordTime`, `findSportDataByUnionSportKey` (other protocols use the key; not LS/Huawo).
- Cloud: `uploadSportTableData` is separate (triggered after save and by `initSportManager`), not a watch fetch [high].
- MMKV `key_watch_sport_query_time` is set to the last saved workout's `endTime`; `DeviceConfigViewModel.i()` also references it (reset path not fully traced) [medium].

## 4. UI: list, detail, derived stats, GPS-less behaviour, sharing

### List (v4: `sport/v2/SportRecordActivity` + `SportRecordViewModel`)
- ViewModel combines selected date + sport-type filter and queries Room via `SportDao.getSportDataByDateBasicFields` and `getSportDataByDateAndTypeLatest(year-range, typeList)`; maps `SportBasicTable` → `SportRecordDetail` (month-header flag, `YearMonth`, type bean/icon, distance, start/end, duration, cal, data source) and totals the list into `SportRecordHeaderTotal(totalDistance, totalTime, sportCount, totalCalorie)` [high for mechanism; exact year-vs-month UI range medium].
- Adapter `ad/b` binds: start time (`HH:mm`), sport icon/name, distance (unit from MMKV `key_unit_distance`), duration, calorie, date, data-source badge; month headers; time/sport filter popups. Item click opens v2 `SportDetailActivity` (extras `sport_open_type`, `sport_id`, `sport_type`) [high].

### Detail (v4: `sport/v2/SportDetailActivity`, VM `sport/v2/o`)
- Detail reads only local DB (`SportDao.getSportForRecordTime` → `toSportRunningData` → `parseUi`); no watch request from detail [high]. Older `SportDetailViewModel` can fetch cloud detail when `isNoAllData` (cloud-only summary), not used for synced LS rows [medium].
- Header/data panel (`setDataPanel`): sport title, start time, duration, icon/color, user photo/name, and metric table from `sport/v2/o.g(context, data)` using `SportDetailItemBean` keys: `distance`, `calorie`, `time`, `pace`, `speed`, `ascent`, `descend`, `step`, `heart`, `target`, `step_freq`, `step_stride`, plus swim/rope fields (paddle count, swolf, pool length, ...) where applicable [high].
- Map card shows only if the map feature flag is true **and** `SportRunningData.points` is non-empty; otherwise the card is hidden (`ItemSportDetailsDataPanelBinding.cardView`) [high]. LS18 points have no GPS stream → `latlngPoints` empty → **map card hidden**.
- Recycler sections (`SportDetailActivity$setupObserver$2$a.emit`):
  - Heart (`$d`): if `hrs` non-empty → line chart, avg HR (`getCalAvrHeartRate`), max/min HR, 6 HR-zone percentages (`SportHeartrateState.setHeartrateState`).
  - Speed/Pace (`$b`): gated by sport type via `qd.b.b(sportType, SportDataItem.*)` and non-empty `speedList`/`paceList`; the pace section includes laps, **synthesised from pace array + total distance + duration when `paceLapList` is empty** [high].
  - SWOLF (swim types) when `swolfList` non-empty.
  - Training effect (`$e`) when `effectInfo` parses as two floats; max-MET card via `buildMaxMetTable`; sports load (`sportsLoad > 0`); recovery time (`recoveryTime > 0`); training feel (`trainingFeel > 0`) [high].
  - Delete via `SportDetailViewModel.deleteSportRecord` (soft delete) [high].
- Derived stats (`SportRunningData`): `getCalAvrHeartRate` (avg of `hrs` if summary missing), `getMaxSportHeartRate`/`getMinSportHeartRate` (from `hrs` if missing), `getFastPace`/`getFastSpeed`/`getAvgSwolf`/`getFastSwolf`/`getAveSpeed` (min/max/mean over point arrays), `buildDouglasPoint` (Douglas-Peucker-style simplification via `com.liesheng.haylou.utils.g.a`) [high]. Note: suspended sections never reach `SportData` [high].
- Share (`SportDetailActivity.share` / `openShareWithSnapshot`): bitmap of the detail RecyclerView + optional map snapshot → `SportShareMainActivity` with tabs `TAB_LONG`, `TAB_POSTER`, `TAB_TRACK` (`SportShareEditActivity` edits background/watermark/aspect). If `mapView` is null or the map card is hidden, `share()` calls `openShareWithSnapshot(token, null)` — no map needed [high]. No GPX/CSV export found; track video applies only when GPS exists.

## 5. Model gating, sync policy, empty/unsupported handling

- `q$c.onSuccess` special-cases only `projectNo`: if it starts with `"LS23"` and mapped type `!= 97`, it sets type `200`. SDK `LSUtils.workoutTypeIntValue(WorkoutType, projectNo)` also has LS23-only overrides (`equalsIgnoreCase("LS23")`) over the generic mapping. **No LS18-specific branch exists in the workout path** [high].
- Helper class (Huawo vs Crp/Dongxin/Haylou/Fitcloud/Nadal) is chosen before this path in `WatchComService`'s BleControl object; LS18 uses the `0x6006`/Huawo stack (`docs/protocol-notes.md`). The model→helper factory was not located in the dumps, so LS16 vs LS18 helper choice is unverified [unknown].
- Sync policy: app-triggered sync on Home refresh/connect (and after an app-tracked workout ends). Detail/list screens never trigger a watch read; there is no single-workout fetch API, only range queries [high].
- Empty/unsupported: `workoutNum == 0` → SDK empty list → app saves nothing [high]. `q$c.onFail` logs `"HuaWo getHistorySportData onFail"` and returns `Exception("fail")`; app keeps existing DB [high]. No capability check/fallback for category 7/8; unsupported firmware should fail/timeout in the SDK [medium].
- Risk: `q$c` filters only `abs(value) == 255`; sentinel `-1/-2` markers in HR/pace/speed fields would leak into arrays and skew derived stats if LS firmware emits them [medium].

## 6. Confidence and unknowns

- High: triggers, 7-day/overlap window, count→summary→points chain, empty-count handling, Room schema/merge rules, local-only list/detail, GPS-less map hiding, share flow, LS23-only special cases.
- Medium: exact protocol frames/payloads and key maps (bytecode-derived, not wire-verified), list range, timeout unit, watermark reset.
- Unknown: real LS18 answers for categories 7/8; `detailsNum == 0` behaviour; whether LS18 emits GPS/suspension sentinels; LS16 vs LS18 helper mapping; max range/frame count tolerated by LS18.

## Safe read-only test plan (for the OpenSolar session; no watch writes)

1. **Official-app capture first (read-only).** Enable Developer options → "Bluetooth HCI snoop log"; open Haylou Fun Home with the LS18 connected and at least one recorded workout visible; pull to refresh; open history and one detail; stop logging and pull `btsnoop_hci.log` via `adb bugreport`. Rollback: turn snoop-log off; no watch state changes.
2. **Inspect only writes/notifications** with `6F BE 70` / `6F BE 80`. Confirm or refute §2's three frames, the TLV count response (`07 02 .. 08 02 ..`), frame counts, and whether point frames carry keys 36–41/84 (GPS) or suspension sentinels on LS18. One pass; no retries against the watch.
3. **Narrow read-only probe (only if step 2 confirms shapes).** With Haylou Fun disconnected, send one count frame for a ±1-day window around a known workout; verify ack/TLV; then one summary frame using the reported count; then one points frame using `detailsNum`. Never send `DelWorkouts` or any write op. If ignored or count 0, stop and record (no loop).
4. **Cross-check** decoded values against the Haylou Fun list/detail UI for the same workout (type, start/end, duration, distance, cal, steps, avg/max HR, point count). Rollback: disconnect; all three ops are read queries, so no watch rollback is required.

## Open questions for OpenSolar

1. Does the LS18 answer the category 7/8 count/data frames, and with what `workoutNum`/`detailsNum` and frame sizes?
2. Are LS18 keys and scaling identical to the decoded tables (pace/speed units, duration seconds, max/min bpm present)?
3. Does LS18 emit only workout points (no GPS keys 36–41/84)? What is `detailsNum` when points are unavailable?
4. How many frames / how long a window can the LS18 serve before dropping frames; is the 500,000 timeout constant sufficient?
5. Do HR samples appear at a fixed interval in point frames; do suspension sentinels (-1/-2) ever appear and should OpenSolar filter them?
6. Should OpenSolar mirror the app's 7-day/overlap sync and ±10 s/±30 s merge window, or key workouts by start time?
7. Which helper/model mapping does Haylou Fun use for LS16 vs LS18 (factory class missing from dumps)?
