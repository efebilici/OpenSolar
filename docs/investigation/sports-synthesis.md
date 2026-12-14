# Sports / recorded workouts — synthesis and v2.2 plan

Date: 2026-12-15
Status: static analysis complete; **no watch/phone/BLE commands run**; read-only
on-watch verification pending.

Sources: `sports-protocol.md`, `sports-models.md`, `sports-app-flow.md`,
`sports-ls18.md` (all in this folder) and the verified daily-activity protocol
in `../protocol-notes.md`.

## 1. Verdict

**Yes — the LS18 supports recorded workout sessions**, and they are a separate
dataset from the daily activity buckets already stored in `sport_records`.

- Daily activity (already implemented): `GetSportsForLS`, `0xBE` category `01`,
  TLV type `1`; produces step/calorie/distance/duration buckets.
- Recorded workouts: `GetWorkoutNumForLS` → `GetWorkoutsForLS` →
  `GetWorkoutPointsForLS`, `0xBE` categories `00/07/08`; produces workout
  sessions with sport type, duration, distance, calories, heart rate, pace/speed
  and time-series points.
- LS18 routes through `HuaWoWatchControlHelper` → `getHistorySportData` →
  `q.a` → `BluetoothSDK.getWorkoutsForLS`. No LS18-specific gating was found in
  the workout path (only LS23 has display-code remaps).
- The V2 `0xBD` WL path and the legacy `0x66/0x67/0xBC` ops are not called by
  Haylou Fun for LS workouts.
- GPS keys/streams exist in the generic SDK but are absent on the LS18
  (user-confirmed); routes/maps/GPX and live workout control are out of scope.

The only unverified part is the watch's actual response to categories 07/08.
The vendor path strongly implies it works; the read-only test plan in section 7
is the gate before UI work.

## 2. Protocol matrix (static, bytecode-derived)

Envelope: `6F <op> <dir> <len LE16> <payload> 8F`; requests `dir=70`, responses
`dir=80`; same `0x6006` service/characteristics as the health queries. Times are
Unix seconds, LE32, with inputs truncated from milliseconds.

| Step | Request frame (`s4`/`e4` = start/end seconds) | Response | Expected frames |
|---|---|---|---|
| Count | `6F BE 70 15 00 00 07 08 <s4><e4> 08 08 <s4><e4> 8F` | `6F BE 80 ...`, TLVs `07` → `workoutNum`, `08` → `detailsNum` | 1 |
| Sessions | `6F BE 70 0B 00 07 07 08 <s4><e4> 8F` | `6F BE 80 ...`, LEB128 key/value stream | `workoutNum` |
| Points | `6F BE 70 0B 00 08 08 08 <s4><e4> 8F` | `6F BE 80 ...`, LEB128 key/value stream | `detailsNum` |

- Count values are **response-frame counts** for the next two queries, not
  necessarily session/point record counts; one frame can contain multiple
  records.
- One request must make the watch stream all frames. There is no per-frame
  re-request. `MultiGetTask` completes only at exactly `count` frames; timeout is
  10 s and is refreshed on each complete frame; failure is code 403, no retry.
- `workoutNum == 0` → stop; empty result. `detailsNum == 0` → **skip the points
  query** (the vendor SDK does not guard this and would time out waiting for a
  frame).
- Points attach to sessions by `startTime <= point.time <= endTime` (inclusive).
- Writes/controls are **not** in this path: `DelWorkouts` (`6F 68 71 ...`),
  `SetWorkoutAction`/`SetWorkoutRealtimeData` (`6F 6E 71 ...`), `GetWorkoutState`,
  `GetWorkoutRealtimeData`, and all settings/watchface commands remain excluded.

### Existing OpenSolar gap

`RawProtocol.datasetRequest` already produces the `0x0B` sessions/points shape,
so `historyData(7/8)` happens to match, but:

- `countRequest(7)` is wrong (single TLV, `0x0B`); workouts need the dual-TLV
  `0x15` frame above.
- `parseCount` returns one integer; it must expose both `workoutNum` and
  `detailsNum` for the workout flow.
- There is no workout list→points flow, parser, Room entity, or UI.

## 3. Payload keys and units

Both streams are alternating unsigned LEB128 key/value varints.

### Session summary keys

| Keys | Field / unit |
|---|---|
| 16, 17 | start, end: raw seconds ×1000 → ms |
| 18 | sport type (`WorkoutType`); LS display-code mapping still needs on-watch confirmation |
| 19, 20, 21, 22 | steps; calories (raw ×1000 milli-kcal, app divides by 1000); distance (m); duration (s) |
| 23, 24, 33, 34 | avg bpm, cadence, max bpm, min bpm |
| 25, 26 | pace, speed (raw scale unverified) |
| 27–32 | warmup/burning/aerobic/anaerobic/limit/resting durations |
| 42–47 | laps, action count, max/interrupt actions, action rate, swolf |
| 67–69 | elevation now/gain/loss |
| 70–74 | action posture, actual duration 1–3, strike |
| 75–80, 82, 83, 87 | training effects, recovery, cadence, pool length, VO2max (÷100), pressures, supportedNav |

### Point keys

- `0`/`1`/`2`: absolute time, forward delta, backward delta → points (ms).
- `3–9`: steps, calories, distance, duration, bpm, pace, speed.
- `57–64`: action posture, swolf, action counts/rates, current duration/avg pace.
- `36–41`, `84`: GPS-only (start/lat/lon/speed/altitude/accuracy/current steps);
  expect absent on LS18 and ignore.
- Point defaults to `-255` sentinels; `-1`/`-2`/state markers are used by the
  vendor for suspended sections, but `GetWorkoutPointsForLS` never sets
  `state`; pause encoding on LS18 is unverified. Filter `abs(bpm)==255` from HR
  charts (as the vendor does).

Open units/type questions to settle on the watch: key 18 canonical enum id vs
LS display code; raw pace/speed/cadence/elevation scales; calories/VO2max
scaling; suspend markers; whether one workout can span frames.

## 4. Haylou Fun behavior

- Triggers: Home refresh/connect while connected, and after an app-tracked
  workout ends (`getSportDataOnSportEnd`). No dedicated connect service; the
  detail screen never queries the watch.
- First sync: **7 days**; later syncs start from the newest stored workout
  (one-record overlap) to now. The app saves sessions and points locally and
  sets a watermark to the last `endTime`.
- Storage: Room `SportTable`/`SportBasicTable`; rejects ≤60 s records; merges
  same-type sessions within `start-10 s .. end+30 s`; separate cloud upload.
- UI: list grouped by date with sport icon/name, distance, duration, calories,
  start time; detail shows header metrics, HR chart/zones, speed/pace chart and
  synthesized lap split, swim/SWOLF/training-effect/recovery sections. The map
  card is hidden when GPS points are empty (LS18). No GPX/CSV export; sharing
  is image/poster/video and is not needed for v2.2.
- No live workout control, no start/stop from phone in OpenSolar.

## 5. Proposed OpenSolar v2.2 scope (read-only)

1. **Protocol layer** (`RawProtocol` + `WatchSession`):
   - Add `workoutCount(start, end)`, `workoutSessions(start, end)`,
     `workoutPoints(start, end)` with the exact frames above.
   - Add `parseWorkoutCount(payload) -> (workoutNum, detailsNum)`, LEB128
     session/point parsers mirroring the key maps, golden fixtures and tests.
   - Keep the existing daily `GetSportsForLS` path untouched.
2. **Sync**:
   - Add `SyncMetric.WORKOUTS` / `SyncPhase.WORKOUTS` and a `"workouts"` cursor.
   - Start with a **7-day initial window** (vendor-safe); offer a manual
     **Import 30 days** in 7-day chunks only after read-only verification.
   - Incremental sync from the newest stored workout start with overlap; dedupe
     by workout start time; cap expected frames (e.g. 32) and stop cleanly on
     timeout/malformed data; never retry blindly.
   - Count → sessions → points; skip points when `detailsNum == 0`; attach by
     time window; transactionally upsert sessions and their points.
3. **Storage** (DB v2 with explicit `Migration(1, 2)`, keep `sport_records`):
   - `workouts`: start/end ms, type code, duration, distance, calories, steps,
     avg/min/max bpm, pace/speed raw, cadence, elevation, training/recovery
     fields, syncedAt; primary key `startTimeMillis`.
   - `workout_points`: workout start time, seq, time ms, bpm, pace, speed,
     steps, calories, distance, duration, action fields; indexed by workout; no
     GPS table.
4. **UI**:
   - Add a **Sports** tab (4th bottom-nav item) with date-grouped workout list,
     sport-type filter, and totals (distance, time, count, calories).
   - Workout detail: summary header + HR chart/zones, pace/speed chart, lap/
     segment/metrics when present, training-effect/recovery when nonzero; no
     map, route, GPX, or live controls.
   - Bilingual EN/TR strings, theme support, friendly empty state.
5. **Export**: add workouts and points to the existing JSON and CSV/ZIP export;
   still local-only, no internet.
6. **Tests**: golden frame bytes, count TLV parser, LEB128 session/point
   fixtures, type mapping, sync window/cursor tests, Room migration/DAO tests,
   export tests. Lint/build/CI remain green.

## 6. Version / release

Keep this as **v2.2** after the v2.1 companion feature set is verified/released.
Mixing it into v2.1 would delay the already-implemented companion milestone and
add a DB schema change to the same release.

## 7. Read-only on-watch verification (gate before UI)

No writes; live polling paused; watch idle; one request at a time; log raw
frames only; stop on unexpected opcode/timeout/frame count.

1. Send the count frame for a short **future/empty** range; record the empty
   response. Stop if silent.
2. Send the count frame for a known 48-hour window with a recorded workout;
   decode TLVs 7/8. Stop if `workoutNum == 0` (record "no sessions").
3. If `workoutNum > 0`, send the sessions frame; collect exactly `workoutNum`
   frames; decode keys 16/17/18/19–26/33/34; compare with the watch UI.
4. If `detailsNum > 0`, send the points frame; collect `detailsNum` frames;
   decode keys 0–9/57–64; verify GPS keys 36–41/84 are absent; compare HR/pace
   with the vendor app.
5. Confirm key 18 type mapping, raw units, `detailsNum == 0` behavior, frame
   sizes, and any suspend markers. Rollback: none needed (read-only); resume
   normal polling and verify Haylou Fun still syncs/calls work.

## 8. Open questions

- Does the LS18 answer `0xBE` categories 07/08, and with which count TLV widths
  and response dir byte?
- Does key 18 carry canonical `WorkoutType` ids or `LSUtils` LS codes?
- Raw units for pace/speed/cadence/elevation and `actualDuration*`.
- How are pauses/suspended sections encoded on LS V1 points, if at all?
- Watch storage/retention/max frames per range; max safe window.
- Whether a workout can span multiple frames (parser supports multiple key-16
  records per frame).
