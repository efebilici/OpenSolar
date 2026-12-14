# Recorded workout models and parsers investigation

Date: 2026-12-15 · Status: read-only source analysis; LS18 workout frames not yet captured

## Scope
Recorded workouts in Haylou Fun 4.0.10 / Huawo SDK: LS-series
`GetWorkoutNumForLS` → `GetWorkoutsForLS` → `GetWorkoutPointsForLS`, models,
and the separate WL binary parser `ParseWlDataUtils`. No phone/adb/BLE used.

## Evidence sources
- APK `Haylou+Fun_V4.0.10_APKPure.apk`; `classes3.dex` (SDK + some app), `classes4.dex` (app services).
- `com.huawo.sdk.bluetoothsdk.interfaces.ops`: `GetWorkoutNumForLS`, `GetWorkoutsForLS`, `GetWorkoutPointsForLS`, `GetSportsForLS`; dexdump `classes3.txt` + single-class jadx.
- `ops.models`: `Workout`, `WorkoutPoint`, `WorkoutGpsPoint`, `WorkoutSuspendedSection`, `WorkoutType`, `WorkoutNumForLS`, `WorkoutState`, `WorkoutStatus`, `WorkoutAction`, `WorkoutRealtimeData`, `Sport`, `inners.ValueUnit`.
- `BluetoothSDK` (`getWorkoutsForLS`, `fillWorkoutPointsForLS`, `fillWorkoutPoints`, `doGetWorkOutV2`), `LSUtils`, `BytesUtils`, `MultiGetTask`, `GetTask`, `wl.ParseWlDataUtils`.
- App mapping evidence: classes4 `service.watch.huawo.q$c.onSuccess` (`Workout` → `SportData`); watch 0xBE daily-sport facts in `docs/protocol-notes.md`.
- `WorkoutType.<clinit>` (289 entries) fully decoded below.

## LS18 workout protocol (0xBE)
Frame: `6F BE 70 <len LE16> <body> 8F`; `start`/`end` Unix seconds LE32. `MultiGetTask` strips 5 header bytes + `8F`, requires length field == received bytes − 6, and completes after the requested number of frames.
- Count: `GetWorkoutNumForLS(startMs,endMs,cb)` → `6F BE 70 15 00 00 07 08 <start> <end> 08 08 <start> <end> 8F` (body `00` + TLV(7,8,range) + TLV(8,8,range)). `parse` uses `ValueUnit.valueUnitsWith(body)`: type 7 → `WorkoutNumForLS.workoutNum`, type 8 → `detailsNum` (`BytesUtils.bytesToInt(data)` LE). No LS18 response captured yet.
- Summaries: `GetWorkoutsForLS` → `6F BE 70 0B 00 07 07 08 <start> <end> 8F`; waits `workoutNum` frames; `makePoints` per frame, sorted ascending by `Workout.endTime`; SDK returns `[]` if `workoutNum==0`.
- Points: `GetWorkoutPointsForLS` → `6F BE 70 0B 00 08 08 08 <start> <end> 8F`; waits `detailsNum` frames; sorts `WorkoutPoint` ascending by `time`; fills `workoutGpsPointList` as a side effect. `BluetoothSDK.fillWorkoutPointsForLS` then splits both flat lists per workout by `startTime <= time <= endTime`.
- Daily activity (different dataset): `GetSportsForLS` → `... 01 01 08 <start> <end> 8F`.

## Stream parsing (LEB128 key/value)
`BytesUtils.varintFromBytes`: unsigned LEB128 (7 bits/byte, 0x80 continuation), returns `(Long value, Integer nextOffset)`; values non-negative, no explicit length cap; truncated tail returns offset==length. Both LS parsers alternate varint key then value, starting key-flag=true; unknown keys ignored.

### GetWorkoutsForLS summary keys → Workout
| Keys | Field(s) and decode / unit |
|---|---|
| 16,17 | `startTime`,`endTime`: raw×1000 → ms epoch; key 16 creates a new `Workout` and adds it |
| 18 | `type = WorkoutType.valueOf(rawInt)`; `setType` sets `typeForLS = LSUtils.workoutTypeIntValue(type,null)` |
| 19,20,21,22 | `step` (steps), `calories` (stored ×1000 = milli-kcal; app divides by 1000), `distance` (metres), `duration` (seconds) |
| 23,24,33,34 | `bpm` (avg), `cadence` (app: avgStepFreq), `maxBpm`, `minBpm` |
| 25,26 | `pace` (long; app maps summary `pace` into `SportData.speed`), `speed` (long; raw unit unconfirmed) |
| 27–32 | `warmupDuration`, `burningDuration`, `aerobicDuration`, `anaerobicDuration`, `limitDuration`, `restingDuration` (long; durations likely seconds) |
| 42–47 | `laps`, `actionCount`, `maxConsecutiveActionCount`, `interruptActionCount`, `actionRate`, `swolf` (app: tripTimes/paddleCount/maxConsecutiveJumps/ropeTripsCounts/paddleSpeed/swolf) |
| 67–69 | `elevationNow`, `elevationGain`, `elevationLoss` (app: ascent/descend; metres likely) |
| 70–74 | `actionPosture` (app: swimStyle), `actualDuration1/2/3`, `strike` (app: avgStepStride) |
| 75–80 | `aerobicTrainingEffect`, `anaerobicTrainingEffect`, `recoveryTime`, `cadence` (again, key 78), `poolLength`, `vo2max` (stored ×100; app divides by 100 → maxMet) |
| 82,83,87 | `maxPressure`, `minPressure`; `supportedNav = (raw & 255) > 0` |
| never set by LS | `index`, `lapDuration`, `paceMax`, `paceMaxValue`, `paceMinValue`, `restDuration` remain 0; `type` null if key 18 absent |

### GetWorkoutPointsForLS keys → WorkoutPoint / WorkoutGpsPoint
Defaults on `new WorkoutPoint()`: `step/calories/distance/duration/bpm/pace/speed = -255`, `state=-1`, action/swim ints 0. Keys 0–2 create a new point; keys 3–9, 57–64 mutate it.
| Keys | Effect |
|---|---|
| 0 | new `WorkoutPoint`, `time = raw×1000` ms; base := raw×1000 |
| 1,2 | new point, `time = base + raw×1000` / `base − raw×1000` ms; delta := ±raw×1000 |
| 3–9 | `step`, `calories`, `distance`, `duration` (all long from raw), `bpm`, `pace`, `speed` (int) |
| 36 | `WorkoutPointList.remove(currentPoint)`; new `WorkoutGpsPoint`, `time = base + delta`; flags = low byte of raw: bit0 `valid`, bit1 lat sign (+ if set else −), bit2 lon sign (+ if set else −), bit3 `suspended` |
| 37,38 | GPS `latitude`/`longitude` = ±raw / 1,000,000.0 degrees |
| 39,40,41 | GPS `speed = raw×1000/3600/100` m/s (=raw/360); `altitude = raw/100` m; `accuracy = raw/100` m |
| 57–64 | `actionPosture`, `currentSwolf`, `actionCount`, `currentDuration`, `avgActionRate`, `maxActionRate`, `currentAvgPace`, `consecutiveActionCount` |
| 84 | `WorkoutGpsPoint.currentSteps = raw` (only if a GPS point exists) |

## Models, fields, units
- `Workout` (51 fields): longs `startTime`,`endTime` (ms epoch), `step`, `calories` (×1000 kcal), `distance` (m), `duration` (s), `pace`, `speed`, `lapDuration`, `warmupDuration`, `burningDuration`, `aerobicDuration`, `anaerobicDuration`, `limitDuration`, `restDuration`, `restingDuration`; ints `bpm`, `maxBpm`, `minBpm`, `cadence`, `elevationNow/Gain/Loss`, `actionCount`, `actionPosture`, `actionRate`, `actualDuration1/2/3`, `interruptActionCount`, `maxConsecutiveActionCount`, `laps`, `maxPressure`, `minPressure`, `paceMax`, `paceMaxValue`, `paceMinValue`, `poolLength`, `recoveryTime`, `strike`, `swolf`, `vo2max` (×100), `aerobicTrainingEffect`, `anaerobicTrainingEffect`, `index`, `typeForLS`; `WorkoutType type`; `boolean supportedNav`; lists `suspendedSections`, `workoutPointList`, `workoutGpsPointList`. No-arg ctor zeroes 9 ints + supportedNav. Also has legacy fixed-length `Workout(byte[])` ctor (non-LS path).
- `WorkoutPoint` (18 fields): longs `time` (ms epoch), `offsetTime` (ms from start; 0 in LS parser, `time − workout.startTime` in legacy `ParseWlDataUtils`), `step`, `calories`, `distance`, `duration`; ints `bpm`, `pace`, `speed`, `state`, `actionPosture`, `currentSwolf`, `actionCount`, `currentDuration`, `avgActionRate`, `maxActionRate`, `currentAvgPace`, `consecutiveActionCount`. `isSuspended()` = any of step/calories/distance/duration/bpm == −2 or state==2; `isSuspendedEnd()` = any == −1 or state==3.
- `WorkoutGpsPoint` (12 fields): longs `time`,`offsetTime` (ms; offsetTime 0 in LS); booleans `valid`,`suspended`,`turnBack`; doubles `latitude`,`longitude` (degrees), `speed` (m/s), `altitude` (m); float `accuracy` (m); ints `rssi`, `currentSteps`. LS parser never sets `offsetTime`, `rssi`, `turnBack`.
- `WorkoutSuspendedSection`: `startTime`,`endTime` long ms epoch; built by `BluetoothSDK` from `isSuspended()`/`isSuspendedEnd()` point pairs.
- `WorkoutNumForLS`: `workoutNum`, `detailsNum` int = expected response frame counts (MultiGetTask completion counts).
- `Sport`: `index` int, `time` long (ms epoch), `step`/`calorie`/`staticCalorie`/`distance`/`duration` long, `heartAvg` int, `WorkoutType sportType`. `GetSportsForLS` fills time/step/calorie/distance/duration (type stays null). `ParseWlDataUtils.parseStepData` reads 28-byte records after 4-byte count in 5/2-byte framed packets: time(sec)×1000, step, calorie×1000, distance, duration, staticCalorie×1000, heartAvg byte, `WorkoutType.valueOf(byte)`.
- Enums: `WorkoutState` NONE=0, STARTED=1, SUSPENDED=2, STOPPED=3, RESUMED=4, DATAUPDATED=5, Unknown=255 (unmatched→Unknown). `WorkoutStatus` Stopped=0, Working=1 (any non-zero→Working). `WorkoutAction` NONE=0, START=1, SUSPEND=2, STOP=3, RESUME=4, Unknown=255.
- `WorkoutRealtimeData` (live model, separate TLV `[type][len][LE value]`): time(ms), state, type, typeForLS, step, calories, distance, duration, pace, speed, lapDuration, bpm, heartRateCaution, longitude/latitude/altitude/accuracy/gpsSpeed/suspended, latDir/lonDir, laps, actionCount/consecutiveActionCount/interruptActionCount/actionRate, actionPosture, swolf, actualDuration1–3, elevation/elevationGain/elevationLoss, strike, cadence, pressure. Key 2 time×1000 ms; 13/14 lat/lon=dir×raw/1e6; 15 gpsSpeed=raw/360 m/s; 16 altitude/100; 17 accuracy/100; 12 flags byte: requires bit0, `suspended=(flags&8)==0`, latDir/lonDir invert on bits 2/4 (opposite of point flags). Ctor `(int duration,int distance,int speed)`.

## WorkoutType enum (289 values; valueOf(int), unmatched→Unknown=255)
Full `int=Constant` table from `<clinit>`:
```text
0=Default, 1=OutdoorWalking, 2=OutdoorRuning, 3=SettingupExercise, 4=Swimming, 5=OutdoorCycling, 7=Mountainerring, 10=IndoorCycling
11=WeightTraining, 13=IndoorWalking, 14=IndoorRunning, 15=Yoga, 16=StrengthTraining, 17=EllipticalTraining, 18=Stepper, 19=Dance
20=Badminton, 21=Basketball, 22=FreeExercise, 23=Hiking, 24=CrossCountry, 25=RowingMachine, 26=Climbing, 27=Football
28=PingPong, 29=Rugby, 30=Tennis, 31=Volleyball, 32=Wrestling, 33=Boxing, 34=Pilates, 35=HipHop
36=Golf, 37=Surfing, 38=Canoeing, 39=IceSkating, 40=Treadmill, 41=Hunting, 42=Fishing, 43=Skateboarding
44=Karate, 45=RopeSkipping, 46=Cricket, 47=Stretching, 48=Judo, 49=MartialArts, 50=Gymnastic, 51=SitupExercise
52=RaceWalking, 53=Marathon, 54=Unicycle, 55=BMX, 56=Rollerskating, 57=ABRoller, 58=WalkingMachine, 59=HulaHoop
60=Darts, 61=BaseBall, 62=Billiard, 63=Shuttlecock, 64=Polo, 65=Squash, 66=Bowling, 67=GymBall
68=Hockey, 69=Ballet, 70=QuickStep, 71=Jive, 72=BellyDance, 73=Tango, 74=Shaping, 75=PoleDance
76=ChaCha, 77=Rumba, 78=Jazz, 79=Samba, 80=PasoDoble, 81=Waltz, 82=MuayThai, 83=TaekWondo
84=FreeFight, 85=Sanda, 86=JeetKuneDo, 87=MMA, 88=KickBoxing, 89=TaiChi, 90=Sambo, 91=MulanQuan
92=Sumo, 93=Aikido, 94=Frisbee, 95=Gliding, 96=TugOfWar, 97=HotAirBalloon, 98=Parkour, 99=CarRace
100=Sailing, 101=MotorCycleRace, 102=Explore, 103=MotorBoat, 104=Drift, 105=Rowing, 106=Bungee, 107=Parachuting
108=HorseRace, 109=HIIT, 110=CoreTraining, 111=AerobicTraining, 112=AnaerobicTraining, 113=MixedTraining, 114=FlexibilityTraining, 115=Meditation
116=IndoorFitness, 117=Stepping, 118=BoatRacing, 119=DogWalking, 120=Curling, 121=OutdoorIceSkating, 122=IndoorIceSkating, 123=Skting
124=Biathlon, 125=HandBall, 126=SoftBall, 127=Croquet, 128=BeachVolleyBall, 129=DodgeBall, 130=AmericanFootball, 131=SquareDance
132=BallRoomDance, 133=ZumBa, 134=Disco, 135=Latin, 136=TapDance, 137=Fencing, 138=Horseriding, 139=Archery
140=SteepLechase, 141=KiteFlying, 142=HorizontalBar, 143=ParallelBars, 144=StairsClimbing, 145=IndoorSwimming, 146=OutdoorSwimming, 147=SEPAK_TAKRAW
148=KENDO, 149=SAVATE, 150=KABADDI, 151=TRAMPOLINE, 152=ATV, 154=DRAGON_BOAT_RACING, 155=PARASAILING, 156=PLANK
157=KAYAKING, 158=WATER_SPORTS, 159=WATER_ACTIVITIES, 160=SNOW_MOBILING, 161=SLED, 162=CROSSCOUNTRY_SKING, 163=SNOWBOARDING, 164=SNOWSHOEING
165=SNOW_SPORT, 166=EXTREME_SPORTS, 167=TRIATHLONS, 168=HANDCYCLING, 169=TRACK_FIELD, 170=STEEPLESCHASE, 172=RESISTANCE_TRAINING, 173=CROSSFIT
174=GROUP_CALISTHENICS, 175=YOGA_CAT_POSE, 176=YOGA_COW_POSE, 177=YOGA_COBRA_POSE, 178=YOGA_HERO_1, 179=YOGA_HERO_2, 180=YOGA_HERO_3, 181=YOGA_ROLLING
182=CROSS_FIT, 183=FUNCTIONAL_TRAINING, 184=PHYSICAL_TRAINING, 185=BODY_COMBAT, 186=CIRCUIT_TRAINING, 187=AEROBICS, 188=CALISTHENICS, 189=P90X
190=KETTLEBELL_TRAINING, 191=STAIR_CLIMBING_MACHINE, 193=BARRE, 194=MIND_BODY, 195=FLEXIBILITY, 196=MIXED_CARDIO, 197=CROSS_TRAINING, 198=STEP_TRAINING
199=GENERAL_EXERCISE, 200=DIVING, 201=WATER_FITNESS, 202=FREESTYLE_SWIMMING, 203=BREASTSTROKE_SWIMMING, 204=BACKSTROKE_SWIMMING, 205=BUTTERFLY_SWIMMING, 206=ICE_SPORTS
208=BEACH_SOCCER, 209=BEACH_VOLLEYBALL, 211=RACQUETBALL, 212=GATEBALL, 213=PICKLEBALL, 214=LACROSSE, 215=WATER_POLO, 216=ICE_HOCKEY
217=BALL_GAMES, 218=GENERAL_DANCE, 219=BATTLE_GAME, 220=SWING, 221=STAIR_CLIMBING, 222=SCOOTER_RIDING, 224=TEAM_SPORTS, 225=FITNESS_GAMING
226=EQUESTRIAN_SPORTS, 227=PLAY, 228=WHITEWATER_RAFTING, 229=SUP, 230=SCUBA_DIVING, 231=KITESURFING, 232=WAKEBOARDING, 233=WINDSURFING
234=ORIENTEERING, 235=RECREATIONAL_SPORTS, 236=ELEVATOR, 237=ESCALATOR, 238=GARDENING, 239=HOUSE_WORK, 240=IN_VEHICLE, 241=STILL
242=TILTING, 243=WHEELCHAIR, 244=PlateTennis, 255=Unknown, 256=Freestyle, 257=IntegratedTraining, 258=CrossCountryRun, 259=AerobicTraining2
260=SwimmingInAPool, 261=BackstrokeSwimming, 262=SnowSports, 263=Sledge, 264=LeisureSports, 265=Breaststroke, 266=EllipticalMachine, 267=Triathlon
268=JumpRope, 269=Parachute, 270=Athletics, 271=IndoorCycle, 272=IndoorRun, 273=IndoorWalk, 274=IndoorFitness2, 275=Racing
276=FlexibilityTraining2, 277=TRX, 278=TableTennis, 279=Rafting2, 280=Kayak, 281=StairClimber, 282=JetSkiing, 283=Equestrian
284=StrengthTraining2, 285=Latin2, 286=SwimmingInOpenWaters, 287=Jazz2, 288=BallroomDance, 289=MixedTraining2, 290=Paraglider, 291=WaterSkiing
292=SpeedSkating, 293=Scooter, 294=OutdoorCycle, 295=OutdoorRun, 296=OutdoorIceSkating2, 297=OutdoorWalk, 298=SquareDance2, 299=ButterflyStroke
300=Climbing2, 301=Bungee2, 302=Ballet2, 911=GPS_Walk, 912=GPS_Run, 913=GPS_Cycling, 914=GPS_CrossCountry, 915=GPS_Hiking
916=FIN_SWIMMING
```
Separate `LSUtils.workoutTypeFromIntValue(lsCode,model)` maps LS sport codes 1..335 (1=OutdoorRuning for non-LS23, 2=OutdoorCycling, 3=RopeSkipping, 4=IndoorSwimming, 5=Badminton, 6=PingPong, 7=Tennis, 8=Mountainerring, 9=OutdoorWalking, 10=Basketball, 28=Swimming, 34=Bungee…; LS23 differs); `workoutTypeIntValue` is the inverse. `GetWorkoutsForLS` key 18 calls `WorkoutType.valueOf(rawInt)`, then `setType` computes `typeForLS`; whether LS18 sends canonical enum ids or LS codes in key 18 is unverified.

## Legacy WL binary parser (`ParseWlDataUtils`, not LS18 0xBE)
Used by `BluetoothSDK.doGetWorkOutV2` (`ActivityDataType.WORKOUTS` / `GeActivityHead`).
- `parseWorkOutData`: first packet drops 5 bytes (byte2 version, bytes3–5 LE frame count), later packets drop 2; carries leftovers. Each workout = 316-byte header + descriptor-selected data. Header offsets: startTime 0–4 (s→ms), step 4–8, calories 8–12 (×1000), distance 12–16, duration 16–20, bpm 20–24, endTime 24–28 (s→ms), pace 28–32, speed 32–36, cadence 36–40, maxBpm 40, minBpm 41, strike 42–44, warmup 44–48, burning 48–52, aerobic 52–56, anaerobic 56–60, limit 60–64, resting 64–68, poolLength 80–84, elevationNow/Gain/Loss 88–100, laps 100–104, actionCount 104–108, actionRate 108–110, swolf 110–112, interruptActionCount 124–128, maxConsecutiveActionCount 132–136, paceMax 138–140, vo2max 142–144, recoveryTime 144–148, aerobicTE 152, anaerobicTE 153, actionPosture 154, index 155, max/minPressure 160–168 (&0xFFFFFF), type 168–170 (`WorkoutType.valueOf`), paceMaxValue 172–174, paceMinValue 174–176; 176–256 unused.
- Header 256–316: 15 × 4-byte `SportDataVar` descriptors `[varType u8][varLength u8][varCount LE16]`; only types 1–4 must be valid. Data records: type 1 HR `[ts u32][bpm]` (5 bytes gives timestamp; 6 bytes only bpm); type 2 pace (6 bytes gives `[ts][pace u16]`; else last 2 bytes); type 3 `[ts][distance u32][step u32]` (12 bytes); type 4 `[ts][step u32]` (8 bytes). `parseHeartRateAndPaceData` merges streams by timestamp (TreeMap) or synthesizes times (`duration/30` if duration<1800 s else 60 s); bpm outside 40–220 → 0; missing values → −255.

## Optional data, sentinels, limits, GPS-only fields
- Missing fields: unset LS summary fields stay 0 (type null, lists null until `fillWorkoutPoints*`); unset point measurements stay −255, state −1, action/swim fields 0. Legacy parser writes invalid bpm as 0. `BluetoothSDK.fillWorkoutPoints*` converts points with bpm==−1/−2 into suspended markers on step/cal/distance/duration. `GetWorkoutPointsForLS` never assigns `state` and has no explicit pause key observed, so LS18 pause encoding is unknown.
- Limits: `WorkoutNumForLS` counts are 4-byte ints from TLVs, no documented max (frame count gates MultiGetTask). `ParseWlDataUtils` constants: 15 descriptors, 316-byte header, `MISSING_DATA_SENTINEL=-255`, `MAX_HR_COUNT=350`, `MAX_PACE_COUNT=350` (last two unused). No explicit LS max points/workouts per frame; bounded by 16-bit frame length and 2-byte descriptor `varCount` ≤65535 (legacy).
- GPS-only fields safe to omit on LS18: all `WorkoutGpsPoint` data (keys 36–41, 84), `workoutGpsPointList`, app GPS file write (`q.b` writes `_gps.gps`), and usually `elevationNow/Gain/Loss`, `maxPressure`, `minPressure`, `supportedNav`. `fillWorkoutPointsForLS` always sets `workoutGpsPointList` to a list (possibly empty); app `q$c` guards null/empty and sorts only if size>1. Do not design GPS features; omit maps.

## Confidence and unknowns
- High: fields/types/defaults/sentinels, request frames, count TLV ids 7/8, LEB128 key maps, GPS flag bits, sort orders, all 289 WorkoutType values, app conversions (calories ÷1000, vo2max ÷100, point sentinel ±255 filtering).
- Medium/inferred: LS summary units not yet observed on watch (calories milli-kcal, distance m, duration s, pace/speed raw scales, elevation m); `workoutNum`/`detailsNum` as frame counts.
- Unknowns: real LS18 count/summary/point payloads; whether key 18 uses canonical enum ids or LS codes; exact raw scale of pace/speed/cadence/elevationNow/actualDuration*; pause/suspension encoding for LS; whether a workout can span frames; exact GetWorkoutNumForLS response bytes (expected TLV `07 04 <u32> 08 04 <u32>`).

## Safe read-only test plan
1. Next watch session: send `GetWorkoutNumForLS` for a range known to contain a recorded workout; capture raw `8002` responses, decode TLVs 7/8, compare counts. No writes.
2. If `workoutNum > 0`, send `GetWorkoutsForLS` frame; reassemble `workoutNum` length-delimited frames; log every LEB128 key/value, time/type/calorie magnitudes; compare with watch UI.
3. Send `GetWorkoutPointsForLS` for same range; capture `detailsNum` frames; decode keys 0–9/36–41/57–64/84; confirm GPS keys absent on LS18 and check for −1/−2 pause markers.
4. Rollback: none required (queries only); never call `DelWorkouts`, `SetWorkoutAction`, `SetWorkoutRealtimeData`, bind/pair or settings writes.

## Open questions
- Does LS18 key 18 carry canonical `WorkoutType` ids or `LSUtils` LS codes?
- Raw units for summary pace (25), speed (26), cadence (24/78), elevation (67–69), actualDuration1–3; is calories always ×1000, vo2max ×100?
- How are suspended sections encoded for LS workouts if point `state` and −1/−2 markers are never generated by `GetWorkoutPointsForLS`?
