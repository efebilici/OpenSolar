# LS18 protocol discovery notes

Status: **verified on the physical watch on 2026-12-12.** Every command listed
under "Verified protocol" was observed on the wire, and the displayed values
were checked against the watch. The earlier Realtek/protobuf analysis is kept
at the end as historical context; that protocol is **not** used by this unit.

## Device

| Item | Value |
|---|---|
| Model | `LS18`, marketed as **HAYLOU Solar Pro** |
| Advertised name | `HAYLOU Solar Pro` |
| Official app | `com.yingsheng.hayloufun` v4.0.10 |
| Third-party reference | Hello Haylou v3.7.19 (`c8.v3` = LS18) |

## GATT

The watch exposes the `0x6006` vendor service and does **not** expose the
Realtek `0x01FF` service.

| Purpose | UUID |
|---|---|
| Service | `00006006-0000-1000-8000-00805f9b34fb` |
| Write characteristic | `00008001-0000-1000-8000-00805f9b34fb` |
| Notify characteristic | `00008002-0000-1000-8000-00805f9b34fb` |
| Notify characteristic | `00008004-0000-1000-8000-00805f9b34fb` |

Responses for the commands below arrived on `00008002`. The app subscribes to
both notify characteristics.

## Frame format

```
6F <cmd0> <cmd1> <payload_len LE16> <payload...> 8F
```

- `6F` = header, `8F` = trailer.
- Payload starts at index 5, total frame size is `6 + payloadLen`.
- Requests use `cmd1 = 0x70`; most responses use `cmd1 = 0x80`.
- A generic acknowledgement is:

```
6F 01 81 02 00 <cmd0> <status> 8F      status 00 = accepted
```

Multi-frame responses (step records) are separate complete `6F ... 8F` frames
that share `cmd0`; the app buffers partial BLE notifications until each frame is
complete and then parses the payload.

## Connection initialization

The official SDK performs these read-only (except the clock sync) queries after
connecting. The LS18 accepts them without a bind operation.

| Step | Request | Observed response |
|---|---|---|
| Clock sync | `6F 04 71 0C 00 07 EA 0C 0C 0F 10 2F 01 00 01 03 00 8F` | ack `6F 01 81 02 00 04 00 8F` |
| Device info | `6F 03 70 01 00 08 8F` | `6F 03 80 45 00 ... 8F` |
| User info | `6F 30 70 01 00 00 8F` | `6F 30 80 05 00 00 15 B9 28 05 8F` |
| Bind state | `6F 94 71 01 00 00 8F` | ack `6F 01 81 02 00 94 00 8F` |

### Clock sync payload

`6F 04 71 0C 00` followed by 12 payload bytes:

```
year_hi year_lo month day hour minute second 24h(01) 00 tzSign tzHours tzMinutes
```

`tzSign = 01` for UTC+ offsets. The payload above is
`2026-12-12 14:59:08`, UTC+3, 24-hour format.

### Device info payload

The response payload is `08` + TLV units + `00`, where each unit is
`<type> <len> <data>`. Decoding the observed payload using the SDK's field
types (`ValueUnit`):

| Type | Data | Meaning |
|---|---|---|
| 1 | `01 00 00` | firmware V=1.0.0 |
| 2 | `00 08` | firmware R=0.8 |
| 3 | `00 05` | firmware T=0.5 |
| 4 | `00 00` | firmware H=0.0 |
| 5 | `02` | firmware B=02 |
| 7, 10–14 | 4 bytes each | feature/version values |
| 8, 9 | 4 bytes each | feature values |

So the watch reported firmware **V1.0.0R0.8T0.5H0.0B02**.

### User info payload

`00 15 B9 28 05` — first byte `00`, then a 32-bit value `0x0528B915`; the exact
field meaning was not needed for this project. The app only logs it.

## Verified metrics

### Battery

Request:

```
6F 08 70 01 00 00 8F
```

Responses observed:

```
6F 08 80 01 00 51 8F      -> 0x51 = 81 %
6F 08 80 01 00 52 8F      -> 0x52 = 82 %
```

The single payload byte is the battery percentage directly; no scaling.

### Heart rate

Request (`GetNewestHeartrate`):

```
6F 62 70 01 00 01 8F
```

Response:

```
6F 62 80 07 00 01 05 19 3B 1D 6B 65 8F
```

Payload: `01 05 <timestamp LE32> <bpm>`. The last byte (`0x65`) is the heart
rate: **101 bpm**. The app reads payload byte 6 and accepts values in 30–220.

### Daily steps (LS sport records)

The LS-series firmware uses command `0xBE` (the older `0xBD` step commands from
other Haylou firmware families are ignored). Two requests share one format:

```
6F BE 70 0B 00 <category> 01 08 <start LE32> <end LE32> 8F
```

| Category | Meaning | SDK class |
|---|---|---|
| `00` | record counts for the range | `GetSportNumForLS` |
| `01` | sport/step records for the range | `GetSportsForLS` |

`start`/`end` are Unix time **in seconds**, little-endian. Verified requests
(today 00:00 → now):

```
6F BE 70 0B 00 00 01 08 50 64 1C 6B 31 3B 1D 6B 8F   (counts)
6F BE 70 0B 00 01 01 08 50 64 1C 6B 31 3B 1D 6B 8F   (records)
```

Count response observed:

```
6F BE 80 04 00 01 02 01 00 8F
```

Payload `01 02 01 00` is a TLV unit: type 1 (sport count), length 2, value 1.
The count is only used as a trigger; the app requests the records directly and
also falls back after 500 ms if the count response is missed.

Record response observed (one complete frame):

```
6F BE 80 1D 00 00 84 EE F4 D8 06 03 32 04 C0 3E 05 2C 06 00
01 AC 08 03 F0 01 04 C0 3E 05 9F 01 06 02 8F
```

Payload (29 bytes):

```
00 84 EE F4 D8 06 03 32 04 C0 3E 05 2C 06 00
01 AC 08 03 F0 01 04 C0 3E 05 9F 01 06 02
```

The payload is a stream of **alternating LEB128 key/value varints** (the SDK's
`BytesUtils.varintFromBytes`):

| Key | Meaning |
|---|---|
| 0 | absolute record time (seconds) |
| 1 | time delta forward (seconds) |
| 2 | time delta backward (seconds) |
| 3 | **steps in this record** |
| 4 | calories |
| 5 | distance (metres) |
| 6 | duration (seconds) |
| 12 | activity state (used by the `active` dataset, not steps) |

Decoding the frame above:

| Record | Key 3 (steps) | Key 4 | Key 5 | Key 6 |
|---|---|---|---|---|
| 1 | **50** | 8000 | 44 | 0 |
| 2 | **240** | 8000 | 159 | 2 |
| 3 | **33** | 1000 | 21 | 1 |

**Total = 50 + 240 + 33 = 323 steps**, which matched the watch's daily total and
the app's dashboard (see `docs/screenshots/on-device-dashboard.png`).

Later polls return the same records plus newer ones; the app recomputes the sum
from scratch on every step poll, so the value never double-counts.

## LS history datasets (sleep, heart rate, stress, SpO2)

The LS-series SDK has one history query per dataset. All use the same frame:

```
6F BE 70 0B 00 <category> <unitType> 08 <start LE32> <end LE32> 8F
```

| Category | Dataset | Unit type | Field keys |
|---|---|---|---|
| 1 | sport / steps | 1 | 3 steps, 4 calories, 5 distance, 6 duration |
| 2 | activity state | 1 | 12 state (0 off-hand, 1 active, 2 inactive) |
| 3 | sleep | 3 | 13 sleep state |
| 4 | heart rate | 4 | 7 bpm, 88 resting flag |
| 5 | stress | 5 | 10 stress score |
| 6 | SpO2 | 6 | 11 oxygen percentage |

Record counts use category `0` and the same unit type, for example the sleep
count request is:

```
6F BE 70 0B 00 00 03 08 <start LE32> <end LE32> 8F
```

The count response is a TLV unit. Observed sport count response:

```
6F BE 80 04 00 01 02 01 00 8F      type 1, len 2, value 1
```

The value is the number of response frames the watch will send for the range
(the SDK's `MultiGetTask` waits for exactly that many complete frames).

History frames use the same alternating LEB128 key/value stream as the sport
dataset:

| Key | Meaning |
|---|---|
| 0 | absolute record time (seconds) |
| 1 | time delta forward (seconds) |
| 2 | time delta backward (seconds) |
| 3–13, 88 | dataset fields listed above |

Every response frame is length-delimited and can be parsed independently; the
app reassembles BLE notifications first, then parses each complete frame.

Status: request bytes and field mappings were extracted from the official SDK
classes `GetSleepPointsForLS`, `GetHeartratesForLS`, `GetStressForLS` and
`GetSpo2ForLS`. The read-only capture below confirms the request shapes.

### Sleep stage encoding

A sleep record's key `13` value is one of the SDK's `SleepPointState` values:

| Value | State | Meaning |
|---|---|---|
| 0 | `Deep` | deep sleep |
| 1 | `Light` | light sleep |
| 2 | `Awake` | awake |
| 3 | `PRE` | pre-sleep |
| 5 | `REM` | REM sleep |
| 16 | `Enter` | sleep session start |
| 17 | `Exit` | sleep session end |
| 18, 31, 32, 255 | other | preset / summary / activity / unknown |

Sessions are delimited by `Enter`/`Exit` points. For each consecutive pair of
points inside a session, the elapsed time belongs to the earlier point's stage.
The app computes: deep + light + REM = asleep time, exit − enter = time in bed,
and counts awake intervals for the awakening count. This mirrors the official
SDK's `Sleep.addUp`; the test watch had no sleep records during discovery, so
the first real overnight capture is still pending.

### On-device capture (2026-12-12)

| Dataset | Count response | Data frames | Samples |
|---|---|---|---|
| Sleep (3) | `03 02 00 00` → 0 | 0 | 0 |
| Heart rate (4) | `04 02 02 00` → 2 | 2 | 24 |
| Stress (5) | `05 02 01 00` → 1 | 1 | 6 |
| SpO2 (6) | `06 02 00 00` → 0 | 0 | 0 |

The count value equals the number of response frames the watch sends for that
dataset (heart rate = 2 frames, stress = 1 frame). Sleep and SpO2 had no stored
records in their windows, so the watch answered with a zero count and sent no
data frames. SpO2 auto-monitoring is probably disabled on the watch, and sleep
data requires wearing the watch overnight.

Heart-rate history (first frame, 103-byte payload) begins:

```
00 89 DA F4 D8 06 07 60 01 CE 02 07 66 ...
```

Decoded: `(key 0, absolute time)`, `(7, 96 bpm)`, `(1, +334 s)`, `(7, 102 bpm)`, …
The app grouped 24 samples with min 80 / max 110 bpm.

Stress history (35-byte payload):

```
00 C4 9A F0 D8 06 0A 35 01 CD 0E 0A 36 01 9A 1D 0A 2E ...
```

Decoded: `(10, 53)`, `(1, +1869 s)`, `(10, 54)`, … → 6 samples, min 31, max 54.

Observed caveat: right after the clock sync, historical heart-rate samples still
carried timestamps about two hours behind the phone. The watch was probably
running with a slow clock before the sync and keeps the old timestamps on
stored samples. New samples after the sync should use the corrected clock;
re-verify on a later capture.

![History probe run](screenshots/history-probe.png)

## Application notes

- GATT writes must be paced: the watch rejects a write while the previous one
  is still in flight (`writeCharacteristic` returns false). The app queues one
  frame at a time, waits for `onCharacteristicWrite` (or a fixed delay for
  write-without-response), and retries a busy write up to three times.
- Step responses arrive as multiple notifications; the frame length field makes
  reassembly deterministic.
- The watch keeps a single BLE connection. Another app (e.g. Haylou Fun) must be
  disconnected for this app to connect.

## Historical analysis: Realtek/protobuf protocol

Haylou Fun 4.0.10 also contains a Realtek/protobuf path (`ij.c`, frame
`7E 6D ...`), which the project initially assumed was the LS18 protocol. The
tested LS18 does not expose that service, so `Protocol.kt` and `ProtocolTest`
are kept only as a reference codec. Details:

### Frames

```
7E 6D <hint> <payload_len LE16> <crc16 LE16> <header_sum LE16> <protobuf>
```

- `hint` = 3 for payloads below 2048 bytes.
- `crc16` = CRC-16/CCITT-FALSE of the protobuf payload.
- `header_sum` = sum of the first 7 bytes, little-endian.

### Protobuf

Payload is `PbApi.hl_cmds`. Relevant fields/commands:

| Function | `cmd` | Request fields | Response fields |
|---|---|---|---|
| Battery | 21 (`CMD_GET_POWER_VALUE`) | — | `r_get_power_t.m_power` |
| Heart rate | 35 (`CMD_GET_REALTIME_HR`) | `m_hr_duration = 10` | `r_get_ui_hrs_t` |
| Steps | 40 (`CMD_SYNC_STEP_COUNT`) | — | `r_get_step_count_t` |

Golden request payloads (with `seconds = 1700000000`, `timezone = 3`):

```
battery: 08 15 10 00 18 80 E2 CF AA 06 E8 02 03
steps:   08 28 10 00 18 80 E2 CF AA 06 E8 02 03
hr:      08 23 10 00 18 80 E2 CF AA 06 A2 02 02 08 0A E8 02 03
```

## Lessons from the investigation

1. The watch family is selected at runtime: try the Realtek `0x01FF` service,
   else use the `0x6006` raw protocol. This LS18 only exposes `0x6006`.
2. Command bytes must be taken from the correct protocol generation. `0xBD`
   (older activity records) is silent on this firmware; `0xBE` is the LS-series
   activity command.
3. The LS step data is not fixed-size records; it is a varint key/value stream.
4. Multi-frame responses must be reassembled by the frame length, not by BLE
   notification boundaries.

## Companion frames (v2.1)

Verified against the Huawo SDK and, where noted, on the watch on 2026-12-14.

### Notifications and calls

`PushMessage` builds one logical frame:

```
6F 79 71 <payloadLen LE16> <bodyLen LE16> <id LE32> 00 <TLVs> 8F
```

`bodyLen = 5 + TLV bytes`; TLVs are `[valueLen+1 LE16][tag][value]`. Tags:
`01` type, `02` title (90 UTF-8 bytes max), `05` phone (type 5/126 only),
`03` content (237 bytes safe on LS18), `04` time (`yyyyMMddTHHmmss`). Order:
type, title, phone, content, time.

- Incoming call: type `5` (`SocialType.IncomingCall`), title = caller name,
  content/phone = number. This exact frame was accepted on the watch with
  `6F 01 81 02 00 79 00 8F`.
- Ended/rejected: type `6` (`OffCall`), title = name, content = number.
- Missed call: type `0` (`MissedCall`).
- Watch reject/hang-up: inbound `6F DC 80 01 00 01 8F` → the vendor app calls
  `TelecomManager.endCall()`. The frame is interpreted, not written by us.
- The vendor SDK splits the logical frame into 20-byte BLE writes; wait for the
  `0x79` ack before sending the next message.

### Music

```
6F D0 80 <payloadLen LE16> 03 <TLVs> 8F
```

Music TLVs are `[type][len][value]`: `00` state (0 playing, 1 paused),
`01` title (≤252 bytes; OpenSolar caps at 200), `02` volume 0..255, `03`
duration LE32, `04` position LE32. Duration/position are milliseconds. No
album art or artist field. `03 FF 00` clears the display.

Watch keys: `6F D0 80 01 00 <op> 8F` with 0 play, 1 pause, 2 previous, 3 next;
`6F D0 70 00 00 8F` means the music screen opened. Volume ops 4–6 are ignored.
Music frames are `VoidTask`s: no `0x79` ack.

### Watch settings

| Read | Frame |
|---|---|
| Social 256-bit bitmap | `6F 9E 70 01 00 00 8F` |
| Supported social types | `6F 9E 70 01 00 01 8F` |
| Feature bitmap | `6F 90 70 01 00 00 8F` |

Observed on the test LS18: social bitmap
`BB FF 37 04 28 00 00 02 00 00 81 08 00 C4 03 00 ...`; feature bitmap
`F8 D3 20 20`. `CallsRemind=4`, `MissedCallsRemind=5`, `MessageRemind=6`,
`SocialRemind=7`. No settings write is performed by OpenSolar by default.

## References

- Local decompilation of Haylou Fun 4.0.10 (`com.huawo.sdk.bluetoothsdk`) and
  Hello Haylou 3.7.19 (`c8.v3`, LS18) for interoperability.
- Gadgetbridge GloryFit driver (different protocol family).
- `eralpozcan/haylou-ls05` (Youcy/LS05-1, different family).
- No vendor code is copied into this project.
