# Recorded-workout history protocol (HuawO SDK / Haylou Fun 4.0.10)

Date: 2026-12-15. Status: **static only**; no phone/ADB/BLE/watch contacted. Read-only analysis.

## Scope and evidence

- APK: `C:\projeler\cse317-project\Haylou+Fun_V4.0.10_APKPure.apk` (6 dex: classes..classes6).
- DEX dumps: `...\Temp\opencode\dexdump-haylou\classes3.txt` (SDK, UTF-8), `classes4.txt` (app, **UTF-16**), `classes5.txt` (fitcloud SDK, UTF-8); class list `...\huawo-classes.txt`.
- Decompiled: `...\Temp\opencode\decompiled\haylou-target\sources` (63 files), supplemented with JADX 1.5.7 `--single-class` on extracted `classes3.dex` / `classes4.dex` using Android Studio JBR 21 and `-j 1 -Xmx448m -XX:+UseSerialGC` (default heap fails: `commit_memory errno=1455`; free RAM ~12 MB).
- JADX failures: `GetWorkoutPointsForLS.makePoints` and `GetWorkoutPoints.makePoints` (JADX type-inference overflow). Their key tables were decoded from the raw DEX packed-switch payloads (`classes3.dex`) and cross-checked against `classes3.txt` bytecode. `ActivityDataV2Manager$1/$2` are anonymous (DONT_GENERATE; inlined in parent). All other cited classes decompiled.
- Prior context: `docs/protocol-notes.md` (verified 0xBE daily-step protocol), `docs/investigation/watchface-import-huawo.md` (frame/ack conventions), `classes4.txt` call sites.

## 1. Which path Haylou Fun uses (high confidence)

- **Recorded workout sessions: V1 LS commands, op 0xBE.** App chain: `HuaWoWatchControlHelper.getHistorySportData` (`classes4`: sets `HistoryDataRequest.projectNo`) -> `com.liesheng.haylou.service.watch.huawo.q.a` -> `BluetoothSDK.getWorkoutsForLS(startMs, endMs, WorkoutsCallback)` (`classes4` offset `1cde74`).
  - `HuaWoWatchControlHelper.initBleParams` explicitly tests projectNo `LS16`/`LS18` (firmware-version read) and `LS20`/`LS23` (Sifli flag); LS16/LS18 are on this helper. `getHistorySportData` has **no** projectNo branch.
  - `q.a`: start = `request.startTime`; if `dbStartTime>0` use it; if `q.c>0` use `q.c` (= previous batch max `Workout.endTime` + 3000 ms). end = `request.endTime`. `q.e` in-flight guard: a concurrent call returns **empty success** immediately. No retry.
  - `q` callback (`q.c.onSuccess`) makes `SportData` from `Workout`: ms times, duration, steps, `calories/1000`, type via `LSUtils.workoutTypeIntValue(type, projectNo)`, avg/max HR, pace->speed, distance, VO2max/100, pools/swim fields, point/GPS arrays.
- **Daily/sport activity buckets: `HuaWoWatchControlHelper.getHealthData(SPORT)` -> `BluetoothSDK.getSportsForLS`** (also op 0xBE, payload category `01` for records / `00` + TLV type `1` for counts; parsed to `Sport`). This is the `GetSportsForLS`/`GetSportNumForLS` path already implemented in OpenSolar; it is **not** workout sessions.
- **V2 WL workout path (`getWorkoutV2` -> `GeActivityHead` + `GetActivityDataV2` + `ParseWlDataUtils.parseWorkOutData`): not called by Haylou Fun 4.0.10 for workouts.** Exact-string scan of all 6 dex files: workout symbols exist only in `classes3.dex`; `classes4.dex` references only `getWorkoutsForLS` and `getSportsForLS`; no `getWorkoutV2` / `getActivityDataV2` / `GeActivityHead` call sites in classes4/5. (SDK-internal `BluetoothSDK.getWorkoutV2` and `getActivityDataV2` have no callers found in classes3 either.) Generic `ActivityDataV2Manager.parseAndCallback` has no WORKOUTS case either.
- **V1 non-LS legacy (`getWorkoutCount`/`getWorkouts`/`getWorkoutPointCount`/`getWorkoutPoints`, ops 0x66/0x67/0xBC):** defined in SDK, zero call sites in app dex. Not LS18 history.

## 2. Transport, tasks, timeouts, acks (high confidence)

- Frame: `6F <op> <dir> <len LE16> <payload[len]> 8F`; total `len+6`; payload = bytes `[5..5+len)`. Requests `dir=70`; write ops `dir=71`. Task writes/notifies on DATA1 (`0x8001`/`0x8002`); events/other on `0x8004`.
- `GetTask.parse` (`GetWorkoutNumForLS` base): buffers notifications; requires `[0]=6F`, `[1]=request op` (mismatch -> clears buffer, returns UNDONE), total `== LE16[3..5]+6`; DONE at complete frame. Treatment of `<6` bytes -> ERROR. Special case only for op `0xBF` (multi-packet header index@8, count@10); not used by 0xBE ops.
- `MultiGetTask.parse` (`GetWorkoutsForLS`, `GetWorkoutPointsForLS`, legacy, `GetSportsForLS`): buffers partials; requires `[0]=6F`, `[1]=request op`, total `== len+6`; else ERROR. On each complete frame: strips header/trailer, appends payload, calls `refresh()` (restarts timer), returns UNDONE until `recvBytesList.size()==count`, then DONE. `size==count` (not `>=`); a frame when `count==0` never completes.
- **No re-request for V1 multi-frame tasks.** `MultiGetTask` has no next-index in its request; `DataManager.receiveDeviceData` (on `0x8002`) only feeds `currentTask.parse`; for UNDONE non-V2 tasks it just returns. => one request must make the watch stream all `count` frames. Next step starts only when the prior task's callback adds the next task (queue in `DataManager.addTask`, strictly one in-flight).
- **Timeout/retry:** `Task.timeout=10`, `mTimeout=0` -> `TimeoutHandler` 10,000 ms; refreshed on each complete frame (`Task.refresh`). Timeout -> `taskDone(task,403)` -> `onFail(403)`; no automatic retry in `GetTask`/`MultiGetTask`/`BluetoothSDK`/`q`. Other `DataManager` codes: 1000 parse error, 13 no device, 9 BT off, 30 >5 MB, 29 queue full.
- **Acks:** read tasks expect the data frame itself, not `SetTask`'s 8-byte ack (`reply[5]=op`, `reply[6]!=0`). If the watch sends a `01 81`-style ack or another opcode on `0x8002` while a 0xBE task is current, `[1]!=0xBE` -> ERROR 1000 (V2 returns UNDONE on op mismatch only if bytes[0/1] not 6F/BD -> ERROR). Actual LS18 behavior unknown.

## 3. V1 LS workout history (op 0xBE) — frames and semantics

Time inputs are epoch **milliseconds** (`long`); `sendBytes` divides by 1000 (integer truncation) and writes **LE32 seconds** into an 8-byte range buffer `<s4><e4>`. No alignment, clamping or day rounding in SDK. Responses convert seconds -> ms (`*1000`) in parsers.

| Step | Class (SDK) | Request frame (payload shown after header; `len` = payload bytes) | Task / callback |
|---|---|---|---|
| Counts | `GetWorkoutNumForLS` | `6F BE 70 15 00  00  07 08 <s4> <e4>  08 08 <s4> <e4>  8F` (len 21) | `GetTask`; `WorkoutNumForLSCallback.onSuccess(WorkoutNumForLS)` |
| Sessions | `GetWorkoutsForLS` | `6F BE 70 0B 00  07  07 08 <s4> <e4>  8F` (len 11) | `MultiGetTask(count=workoutNum)`; `WorkoutsCallback.onSuccess(List<Workout>)` |
| Points | `GetWorkoutPointsForLS` | `6F BE 70 0B 00  08  08 08 <s4> <e4>  8F` (len 11) | `MultiGetTask(count=detailsNum)`; `WorkoutPointsCallback.onSuccess(List<WorkoutPoint>, List<WorkoutGpsPoint>)` |

- Payload grammar: `<category u8> <TLV...>`, each TLV = `<type u8><len u8><data[len]>` (`ValueUnit.dataFrom`/`valueUnitsWith`). Counts request: category `00` + type `07` len 8 + type `08` len 8, both carrying the same range bytes. Sessions: category `07` + type `07` len 8. Points: category `08` + type `08` len 8. (`GetSportNumForLS`/`GetSportsForLS` use category `00`/`01` + type `01`.)
- Concrete example, UTC 2026-12-12 00:00:00 -> 2026-12-13 00:00:00 (`s4=80 8E 1C 6B`, `e4=00 E0 1D 6B`):
  - counts: `6F BE 70 15 00 00 07 08 80 8E 1C 6B 00 E0 1D 6B 08 08 80 8E 1C 6B 00 E0 1D 6B 8F`
  - sessions: `6F BE 70 0B 00 07 07 08 80 8E 1C 6B 00 E0 1D 6B 8F`
  - points: `6F BE 70 0B 00 08 08 08 80 8E 1C 6B 00 E0 1D 6B 8F`
- **Counts response** (`GetWorkoutNumForLS.parse`): one frame payload parsed as TLV stream; `type 7 -> WorkoutNumForLS.setWorkoutNum`, `type 8 -> setDetailsNum`, value via `BytesUtils.bytesToInt(data)` (little-endian, TLV length from frame; width not fixed in code — likely 2-4 bytes, watch-determined). Other TLVs ignored. No status/error field.
- **Flow** (`BluetoothSDK.getWorkoutsForLS` -> `doGetWorkoutsForLS` -> `fillWorkoutPointsForLS`):
  1. count task; `workoutNum==0` -> `onSuccess(empty)`, no further frames.
  2. else `GetWorkoutsForLS(count=workoutNum)`; on success **unconditionally** `GetWorkoutPointsForLS(count=detailsNum)` — `detailsNum==0` is not guarded (would wait for a frame that completes `size==0`, i.e. timeout 403). App/SDK edge case.
  3. Points assigned to each workout when `workout.startTime <= point.time <= workout.endTime` (inclusive, ms); same filter for GPS points. Suspended sections built by scanning points with `WorkoutPoint.isSuspended()` / `isSuspendedEnd()` (checks any of step/calories/distance/duration/bpm == -2 / -1 or state 2 / 3). `fillWorkoutPointsForLS` does **not** recompute min/max BPM (summary keys 33/34 carry them); min/max BPM recompute exists only in legacy `fillWorkoutPoints`.
- **Multi-frame / termination:** expected frame count = `workoutNum` for sessions and `detailsNum` for points, passed as `MultiGetTask.count`; the SDK sends one request and waits for exactly that many complete 0xBE frames on `0x8002` (partial notifications concatenated; <6-byte fragment -> ERROR). Frame 1..N-1 leave task UNDONE and refresh the 10 s timer; frame N -> DONE -> callback. Fewer frames -> 403. A complete frame with wrong `[1]` -> ERROR 1000. No per-frame index/seq byte is checked for 0xBE V1 (the old `GetTask` 0xBF index/count header does not apply). Whether the watch counts frames vs records is watch-defined (assume frames; unknown).

### LS session summary stream (`GetWorkoutsForLS.makePoints`)

- Frame payload = alternating unsigned LEB128 varints: key, value, key, value ... (`BytesUtils.varintFromBytes`; iteration toggles phase flag). Keys/values above 32 bits not handled (`varintFromBytes` int shifts). No frame length minimum; unknown keys skipped. Key 16 starts a new `Workout` and appends it (multiple sessions per frame possible). All frames concatenated, sorted ascending by `Workout.endTime`.
- Key map (decimal): `16` start -> new Workout, setStartTime(v*1000); `17` end (×1000); `18` WorkoutType.valueOf(v); `19` step; `20` calories (raw; vendor divides by 1000); `21` distance; `22` duration; `23` bpm; `24` cadence; `25` pace; `26` speed; `27` warmup; `28` burning; `29` aerobic; `30` anaerobic; `31` limit; `32` resting; `33` maxBpm; `34` minBpm; `42` laps; `43` actionCount; `44` maxConsecutiveActionCount; `45` interruptActionCount; `46` actionRate; `47` swolf; `67/68/69` elevation now/gain/loss; `70` actionPosture; `71/72/73` actualDuration1/2/3; `74` strike; `75/76` aerobic/anaerobic training effect; `77` recoveryTime; `78` cadence; `79` poolLength; `80` vo2max; `82` maxPressure; `83` minPressure; `87` supportedNav (`(v & 0xFF) > 0`). All other keys ignored (handled keys: 16-34, 42-47, 67-80, 82, 83, 87).

### LS point stream (`GetWorkoutPointsForLS.makePoints`)

- Same LEB128 key/value stream per frame; concatenated across `detailsNum` frames, then sorted ascending by point time. Key map (decimal):
  - `0` absolute time base (seconds -> ×1000), starts a new WorkoutPoint at that time, resets offset; `1` forward delta -> new WorkoutPoint at base + v*1000; `2` backward delta -> new WorkoutPoint at base - v*1000 (sets signed offset to -v*1000).
  - `3` step, `4` calories, `5` distance, `6` duration (cast int->long), `7` bpm, `8` pace, `9` speed -> applied to current WorkoutPoint.
  - `36` GPS marker: removes current WorkoutPoint from list, creates WorkoutGpsPoint at base + signed offset, appends to GPS list; value byte flags: bit0 valid, bit3 suspended, bits1-2 lat/lon sign (exact axis mapping not fully traced).
  - `37` latitude = signed v / 1e6; `38` longitude = signed v / 1e6; `39` speed = v*1000/3600/100 (m/s from 0.01 km/h); `40` altitude = v/100.0; `41` accuracy = v/100.0; `84` currentSteps (pre-switch special case; GPS point only).
  - `57` actionPosture, `58` currentSwolf, `59` actionCount, `60` currentDuration, `61` avgActionRate, `62` maxActionRate, `63` currentAvgPace, `64` consecutiveActionCount.
  - Others ignored. **No 255->-1 / 0->-2 BPM sentinel remap** in `GetWorkoutPointsForLS` (unlike legacy), so LS V1 points never satisfy `isSuspended*` unless the watch uses raw values the code cannot produce with unsigned varints (state never set) — suspended-section synthesis for LS V1 appears ineffective/unverified.

## 4. V1 legacy non-LS workout commands (ops 0x66/0x67/0xBC; not used by app)

| Class | Request frame | Response / parse | Notes |
|---|---|---|---|
| `GetWorkoutCount` | `6F 66 70 01 00 00 8F` | payload `count = data[0]&0xFF` (len>=1 else ERROR) | `GetTask`; IntValueCallback |
| `GetWorkouts(count)` | `6F 67 70 02 00 00 01 8F` | `count` frames; each payload len>=23 else ERROR; `new Workout(byte[])` fixed binary: idx LE16@0, start LE32 s@2, step@6, cal@10, dist@14, dur@18, bpm@22, end LE32 s@26, type u8@30, ... | `MultiGetTask`; callback `onSuccess(List<Workout>)` |
| `GetWorkoutPointCount` | `6F BC 70 01 00 02 8F` | payload LE32 `count` (len>=4 else ERROR) | `GetTask`; IntValueCallback |
| `GetWorkoutPoints(count)` | `6F BC 70 01 00 01 8F` | `count` frames; LEB128 pairs keys 0-28; `dealWithList` resolves offsetTime for time<=0 points, sorts by time | `MultiGetTask`; callback point+GPS lists |

- Legacy point keys: 0/1/2 times (offsetTime model), 3-9 same metrics, 10 GPS marker, 11 lat, 12 lon, 13 speed, 14 altitude, 15 accuracy, 16-23 action fields, 24/25 altitude sign/set, 26 rssi, 27 state, 28 currentSteps. Key 7 maps value 255 -> bpm -1 and 0 -> bpm -2; `fillWorkoutPoints` propagates -1/-2 to step/duration/distance/calories and derives suspended sections + min/max BPM. `BluetoothSDK.getWorkouts`/`getWorkoutPoints` do count -> frames, `<=0` -> empty success. High confidence code; no app call sites.

## 5. V2 WL path (op 0xBD; SDK-only, not called by Haylou Fun for workouts)

- `BluetoothSDK.getWorkoutV2(cb)`: `GeActivityHead(ActivityDataType.WORKOUTS=1)` -> head callback; `packageCount<=0` -> empty; else `doGetWorkOutV2(packageSeq, packageCount)` -> `GetActivityDataV2(WORKOUTS, seq, count)` -> `ActivityDataV2Callback.onSuccess(type, List<byte[]>)` -> `ParseWlDataUtils.parseWorkOutData` (+ suspended sections from points).
- `ActivityDataType`: WORKOUTS=1, SLEEP=3, HEART_RATE=4, STRESS=5, BLOOD_OXYGEN=6, STEP=7, AIRECORD=8, HRV=9, BREATHS=10, SKIN_TEMPERATURE=11. `a.f48275u0 = 0x70` (protocol.a byte field value 112; `a.Q1 = 0xBE = -66`).
- Frames:
  - Head request `GeActivityHead.sendBytes`: `6F BD 70 03 00 01 00 00 8F` (payload `type, 00, 00`).
  - Head response payload (`GeActivityHead.parse`, GetTask base): `packageSeq LE16 @0..2`, `dataLength LE32 @2..6`, `packageCount LE16 @6..8` (`ActivityHead` ctor `(seq,length,count)`). Code guard only checks `len>=6` but reads 8; `bytesToInt` returns 0 if shorter. Requires op echo 0xBD, total len+6.
  - Data request `GetActivityDataV2.sendBytes`: `6F BD 70 03 00 01 <idx> 00 8F`, `idx = currentPackageIndex+1` (starts at 01, increments per complete frame). `packageSeq` from head is stored but unused in requests.
  - Data response (`MultiGetTaskV2.parse`): checks only `[0]=6F`, `[1]=BD`, total==len+6; payload `[5..len)` appended; returns DONE when `recvBytesList.size()==count` (`packageCount`), UNDONE otherwise; partials buffered (len<6 -> ERROR); no dir/index/seq validation.
- **Next-package anomaly (unknown runtime):** in `DataManager.receiveDeviceData`, for UNDONE + `MultiGetTaskV2` with `shouldRequestNextPackage()==true` (recvBytes null, list size < count) it only logs "sending next request" and returns; no send call exists there or elsewhere. Either the watch pushes remaining frames upon the first data request, or this path is broken/unused in 4.0.10. Do not assume from SDK that a next request is sent.
- **WL workout payload (`ParseWlDataUtils.parseWorkOutData`):** input = per-frame payloads (no 6F/len/8F). First packet skips 5 bytes, later packets skip 2 bytes (generic WL layout: seq LE16 + version u8 at first + expectedCount LE16; parser drops them without validating). Stream parsed as back-to-back workout records: `WORKOUT_HEADER_LENGTH=316` = 256-byte fixed header + 60-byte descriptor table at +256 (15 entries × [type u8, len u8, count LE16]); detail bytes follow for descriptor types 1=HR, 2=pace, 3=distance, 4=step; record length = 316 + Σ(type 1..4 len*count). Strict: invalid descriptor, partial/leftover bytes, or parse error -> returns empty list.
  - Fixed header (LE; offsets from `parseWorkoutFromBytes`): startTime s@0, step@4, calories@8 (×1000), distance@12, duration@16, bpm@20, endTime s@24 (×1000), pace@28, speed@32, cadence@36, maxBpm u8@40, minBpm u8@41, strike@42..44, warmup@44, burning@48, aerobic@52, anaerobic@56, limit@60, resting@64, poolLength@80, elevationNow@88, elevationGain@92, elevationLoss@96, laps@100, actionCount@104, actionRate@108, swolf@110, interruptActionCount@124, maxConsecutiveActionCount@132, paceMax@138, vo2max@142, recoveryTime@144, aerobicTE u8@152, anaerobicTE u8@153, actionPosture u8@154, index u8@155, maxPressure (low 24 bits of LE32)@160, minPressure@164, type LE16@168, paceMaxValue@172, paceMinValue@174; 176-255 ignored.
  - Detail parsing (`parseHeartRateAndPaceData`): type 1 entries len 5 optional 4-byte timestamp LE + bpm last byte; type 2 len 6 optional timestamp + u16 pace; type 3 12 bytes: timestamp LE*1000, int at +4, int at +8; type 4 8 bytes: timestamp*1000 + int at +4. Streams merged by timestamp into WorkoutPoint list (`time`, `offsetTime=time-startTime`).
- Generic `BluetoothSDK.getActivityDataV2(ActivityDataType[], ActivityDataCallback)` -> `ActivityDataV2Manager`: head->data per type in array order; `parseAndCallback` switch lacks a WORKOUTS case (falls to "unknown dataType"), so only `getWorkoutV2` would parse workouts. High confidence static; on-wire LS18 support for 0xBD unknown.

## 6. Writes explicitly excluded (never part of the history query path)

- All query frames above use `dir=70`; no `SetTask`/`dir=71` frame occurs in `GetWorkoutNumForLS`, `GetWorkoutsForLS`, `GetWorkoutPointsForLS`, legacy reads, `GeActivityHead`, or `GetActivityDataV2`.
- `DelWorkouts` (`SetTask`): `6F 68 71 01 00 00 8F` — deletes workouts on watch.
- `SetWorkoutAction` (`SetTask`, op `0x6E`, dir `0x71`): TLV units `1` action, `0` type, `7` interval, `8` distance, `9` duration, `10` calories, `11` HR, `12` laps, `14` pool via `ProtocolDataBuilder`; write ack.
- `SetWorkoutRealtimeData` (`SetTask`, op `0x6E`, dir `0x71`): `6F 6E 71 <len LE16> <TLVs: 02 time,03 distance,05 speed,06 pace,04 duration (each 4B LE)> 8F`; live workout only.
- All settings/control writes (`SetDeviceTime`, unit/language/social/feature switches, watchface/OTA, `ControlDevice` clear/reset, `SetWorkout*`) are excluded. Read-only live queries `GetWorkoutRealtimeData` (`6F 6E 70 01 00 00 8F`) and `GetWorkoutState` (`6F 41 70 01 00 00 8F`) are not history either.

## 7. Confidence and unknowns

- **High (static):** app chain `getHistorySportData -> q.a -> getWorkoutsForLS`; LS16/LS18 use `HuaWoWatchControlHelper`; V2 0xBD and legacy 0x66/0x67/0xBC have no app call sites; exact request bytes for all history ops; 0xBE payload TLV layout; LEB128 key maps (raw switch tables); `MultiGetTask` count==frame-count semantics; 10 s timeout/403, 1000 parse error, no retry; write-op exclusion.
- **Medium:** watch actually answers 0xBE categories 07/08 on LS18 (vendor path strongly implies); response dir byte and count TLV width; `detailsNum`==0 behavior; V2 header offsets (decompiled only, no sample); lat/lon sign-bit axis; exact units for distance/pace/speed fields.
- **Unknown:** on-wire response/ack frames on LS18 (0xBE/0xBD unverified); whether watch auto-streams all frames after one request and how it reacts to a second request; why DataManager does not resend for MultiGetTaskV2; watch range/count limits/storage/retention; behavior on partial frames, out-of-range timestamps, or empty ranges; whether LS18 emits GPS keys 36..41/84; whether LS V1 points encode paused markers at all.

## 8. Safe read-only test plan (future; not executed here)

Preconditions: OpenSolar connected via its BLE harness, live polling paused, watch idle (no active workout/OTA), official app disconnected, raw notify logging on `0x8002`/`0x8004` enabled. One request in flight; never send `dir=71`. Use an existing recorded workout window (e.g. last 48 h) plus a future/empty window. Cap frames at 32; abort on malformed/short frame, unexpected op, timeout, or >20 s.

1. **Empty range (counts only):** send `6F BE 70 15 00 00 07 08 <s4><e4> 08 08 <s4><e4> 8F` for a short future window; log any frame for 12 s (discover empty response: TLV 0s vs error vs silence). This is read-only.
2. **Counts (known window):** send same counts frame for the 48 h window; expect one `6F BE 80 ..` frame; decode TLVs 7/8; confirm lengths/values; if `workoutNum==0` stop and record.
3. **Sessions:** if `workoutNum>0`, send sessions frame; wait for `workoutNum` complete 0xBE frames (no follow-up request); decode LEB128 pairs key 16+; verify start/end/type/duration/HR vs watch UI; check whether extra frames arrive.
4. **Points:** if `detailsNum>0` and step 3 succeeded, send points frame; collect `detailsNum` frames; decode keys 0/1/2, 3-9, 57-64, and check for 36-41/84; match points to sessions by `start<=time<=end`; compare chart against vendor app.
5. **Edge observations (optional, read-only):** reversed range (`end<start`) and 1-second range on counts only; log response vs silence. Rollback: none needed (all `dir=70`); disconnect, resume normal polling, confirm official Haylou Fun still syncs and recorded workouts are intact. Never send DelWorkouts, SetWorkoutAction/RealtimeData, clock sync, or any settings write.

## 9. Open questions

- Does LS18 accept 0xBE op with categories 00/07/08 (`GetWorkoutNumForLS`/`GetWorkoutsForLS`/`GetWorkoutPointsForLS`) and reply on 0x8002? Exact response op/dir and count TLV widths?
- Are type 7/8 counts frames or records? How does watch behave when `detailsNum==0` with `workoutNum>0`?
- Does the watch stream all `MultiGetTask` frames after one request, and all V2 frames after one `GetActivityDataV2` request? What does it do with `idx` in data requests?
- Does LS18 use the 0xBD WL workout path at all (other firmware/app versions), and why does DataManager not send the next V2 package?
- Are there any acks/status frames for read requests, and how should a client handle unsolicited events while a 0xBE task is active?
- How are pauses/suspended sections represented in LS V1 point streams (if at all)? Are GPS keys 36-41/84 ever present on LS18 (no GPS per user)?
- Watch-side limits: max range, max workouts/frames, storage retention, behavior for future or reversed ranges, and idempotency of repeated queries.
