# Sports / recorded workouts — synthesis and v2.2 plan

Date: 2026-12-15
Status: static analysis complete **and first read-only LS18 capture verified**
(count 1 session frame / 4 point frames; one indoor-walk session). Edge cases
(storage/retention, long ranges, pause markers) still pending.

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

The first read-only capture (2026-12-15) confirmed the watch answers categories
07/08 with the expected count/session/point shapes; see section 7.1. Storage
retention, long-range limits and pause markers remain untested.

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
   - Count → sessions → points; skip points when `detailsNum == 0`; merge the
     watch's split HR/pace points by timestamp (`mergePointsByTime`); attach to
     sessions by `startTime <= point.time <= endTime`; ignore orphan points
     outside every session; transactionally upsert sessions and their points.
3. **Storage** (DB v2 with explicit `Migration(1, 2)`, keep `sport_records`):
   - `workouts`: start/end ms, type code, duration, distance, calories, steps,
     avg/min/max bpm, pace/speed raw, cadence, elevation, training/recovery
     fields, syncedAt; primary key `startTimeMillis`.
   - `workout_points`: workout start time, time ms (one merged row per
     timestamp: primary key `(workoutStartTimeMillis, timeMillis)`), bpm, pace,
     speed, steps, calories, distance, duration, action fields; indexed by
     workout; no GPS table. Treat `bpm <= 0`, `pace <= 0`, `speed <= 0` as
     missing samples in charts; prefer the session summary avg/min/max BPM.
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

## 7.1 LS18 capture — 2026-12-15 (read-only)

- Count response: `6F BE 80 08 00 07 02 01 00 08 02 04 00 8F` →
  `sessionFrames=1`, `pointFrames=4`; TLV values were 2 bytes wide.
- Session: start `1,797,291,648,000` ms, end `1,797,291,909,000` ms;
  type `13`; steps `58`; calories `25000` (25.0 kcal); distance `72` m;
  duration `259` s; avg BPM `99`; cadence `13`; pace `3597`; speed `100`;
  warmup `16`; resting `8`; max BPM `114`; min BPM `68`. No elevation or
  training-effect keys were present.
- Units confirmed/inferred from the capture:
  - calories raw / 1000 = kcal; distance metres; duration seconds;
  - speed raw / 100 = km/h (100 → 1.00 km/h; `72 m / 259 s` matches);
  - pace raw = seconds/km (3597 s/km matches 1.00 km/h);
  - cadence = steps/min (13 × 259/60 ≈ 56 steps vs 58 reported);
  - type key 18 appears to carry canonical `WorkoutType` ids
    (`13` = IndoorWalking); confirm against the watch/Haylou Fun UI.
- Points: 4 frames / 64 raw points. The watch sends **HR (key 7) and pace
  (key 8) as separate points at identical timestamps**; merging by timestamp
  gives 32 points. 50 raw points (25 merged timestamps) fall inside the
  session; 14 raw points (7 merged timestamps) are **orphan points from an
  older workout ~2.5 days earlier** and must be ignored by time-window
  attachment. In-session samples are about 10 s apart.
- `bpm=0` and `pace=0` occur as no-sample values; filter them from charts and
  use the session summary's avg/min/max BPM. No GPS keys (`36–41`, `84`) and no
  `-1`/`-2` suspension markers appeared in this capture.
- The protocol layer (`WorkoutProtocol.kt`) now includes the captured frames as
  a regression fixture and `mergePointsByTime`; the current test count is in
  the README.

## 8. Open questions

- Confirm key 18 canonical enum mapping against the watch UI for other workout
  types (only type 13 was captured).
- Raw units for elevation, `actualDuration*`, strike and training-effect fields
  (none were nonzero in this capture).
- How pauses/suspended sections are encoded on LS V1 points, if at all.
- Watch storage/retention/max frames per range; max safe window; whether
  `detailsNum == 0` can occur with sessions.
- Why the watch returned 7 orphan points from an older workout not present in the
  session summary; keep ignoring them by time window and log the count.
- Whether speed/steps/distance can also arrive as separate point frames, and
  whether a workout can span multiple frames (parser already supports multiple
  key-16 records per frame).

## 9. v2.2 implementation status (2026-12-15, verified on device)

Implemented and verified on the LS18 + test phone:

- Room DB v2 with explicit `Migration(1, 2)` and `workouts`/`workout_points`
  entities plus DAO flows.
- `WORKOUTS` sync phase/cursor: 7-day initial window, 1-day overlap incremental
  sync, 30-day forced import split into contiguous 7-day chunks; incomplete
  queries do not advance the cursor. Points are merged by timestamp, attached
  by inclusive session window, filtered for orphan/zero-sample rows, and
  replaced transactionally per session.
- Sports bottom tab (`SportsScreen.kt`) with totals, type filter, date-grouped
  cards, and workout detail (`WorkoutDetailScreen.kt`) with HR/pace/speed charts
  and conditional extra metrics. No GPS/maps/GPX or live controls.
- JSON/CSV exports at schema v2 include workouts and points; EN/TR strings,
  localized labels and sport-type mapping are added.
- Unit tests cover workout window planning, point merge/attachment, type
  mapping, entity mapping, chart sample filtering, and export schema v2.

On-device result (debug APK installed over `2.1.0-dev`): Room migrated
`user_version` 1 → 2 with existing rows preserved (200 sport, 603 heart-rate,
175 stress, 63 SpO2); auto-sync stored 1 workout and 25 merged in-session points
from 4 point frames (32 merged timestamps; 7 orphans filtered). The Sports tab
showed totals 1 workout / 4:19 / 72 m / 25 kcal and the detail screen rendered
HR (24 samples), pace (6 samples), and extra metrics; manual re-sync used
3 point frames (50 raw points → 25 merged) and kept 1 workout / 25 points while
advancing the cursor.

Still to verify on the phone/watch: other sport types, `detailsNum == 0`,
pause markers, and large frame counts.
