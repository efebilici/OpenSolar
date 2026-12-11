# LS18 protocol discovery notes

Status: **static analysis complete for the official app; on-watch verification
pending.** Every wire-level claim below still needs one successful exchange
with the real watch.

## Device / apps

| Item | Value |
|---|---|
| Model | `LS18`, marketed as **HAYLOU Solar Pro** |
| Official app | `com.yingsheng.hayloufun` v4.0.10 |
| Third-party app | `hu.tiborsosdevs.haylou.hello` v3.7.19 |
| Chipset family | Realtek (`librtbt828.so`, `libRtkAesJni.so` in the APK) |

## Official app protocol (Haylou Fun)

The LS18 handler in Haylou Fun is `ij.c`. It is a protobuf protocol over the
Realtek vendor GATT service.

### GATT

| Purpose | UUID |
|---|---|
| Write service | `000001ff-3c17-d293-8e48-14fe2e4da212` |
| Write characteristic | `000002ff-3c17-d293-8e48-14fe2e4da212` |
| Notify characteristic | `000003ff-3c17-d293-8e48-14fe2e4da212` |
| Notify characteristic | `000005ff-3c17-d293-8e48-14fe2e4da212` |

Do **not** use the `00001530` / `1531` / `1532` OTA service.

### Frame

From `kj.v.D` and `ij.b.a`:

```
7E 6D <hint> <payload_len LE16> <crc16 LE16> <header_sum LE16> <protobuf>
```

- `hint` = 3 for payloads below 2048 bytes.
- `crc16` = CRC-16/CCITT-FALSE of the protobuf payload.
- `header_sum` = sum of the first 7 bytes, little-endian.
- The parser rejects a frame if the header bytes are not `7E 6D`, the sum does
  not match, or the CRC does not match.

### Protobuf message

The payload is `PbApi.hl_cmds`. Relevant fields:

| Field | Number | Type | Meaning |
|---|---|---|---|
| `cmd` | 1 | enum | command |
| `response` | 2 | bool | request = false, response = true |
| `seconds` | 3 | int32 | phone time |
| `r_get_power_value` | 25 | message | battery response |
| `set_hr_dur` | 36 | message | heart-rate request duration |
| `r_get_step_count` | 40 | message | steps response |
| `timezone` | 45 | int32 | UTC offset hours |
| `r_get_ui_hrs` | 47 | message | heart-rate response |

Command enum values:

| Command | Value |
|---|---|
| `CMD_GET_DEVICE_INFO` | 2 |
| `CMD_SYNC_SWITCH` | 5 |
| `CMD_GET_POWER_VALUE` | 21 |
| `CMD_GET_REALTIME_HR` | 35 |
| `CMD_SYNC_STEP_COUNT` | 40 |
| `CMD_GET_ACTIVE_RECORD_DATA` | 45 |
| `CMD_GET_ACTIVE_CONNECTION_CHANNEL` | 102 |

Exact request payloads produced by the official app's generated protobuf
classes (with `seconds = 1700000000`, `timezone = 3`):

```
battery: 08 15 10 00 18 80 E2 CF AA 06 E8 02 03
steps:   08 28 10 00 18 80 E2 CF AA 06 E8 02 03
hr:      08 23 10 00 18 80 E2 CF AA 06 A2 02 02 08 0A E8 02 03
```

Example battery frame:

```
7E 6D 03 0D 00 EB DF C5 02 08 15 10 00 18 80 E2 CF AA 06 E8 02 03
```

### Response layouts

- Battery `r_get_power_t`: field 1 `m_err_code`, field 2 `m_power` (percent).
- Steps `r_get_step_count_t`: 1 count, 2 time, 3 calories, 4 distance,
  5 active duration, 6 active count.
- Heart rate `r_get_ui_hrs_t`: 1 active, 2 max, 3 min, 4 last, 5 last
  timestamp, 6 detect type, 7 active timestamp.

The app's `syncRealHeartData()` sends one `CMD_GET_REALTIME_HR` request with
`m_hr_duration = 10` and waits for the response, so polling once per second or
every few seconds is a valid app-side approach. `CMD_SYNC_REALTIME_HR` may be
a pushed variant; not yet tested.

### Binding / security

`ij.c.getSecretKey()` returns `null` and `xi.a.isSupportDataSecret()` defaults
to `false`, so the normal path is unencrypted. Do not assume this is true for
all firmware; the probe script reports if a response is missing.

The official app has a `CMD_BIND_DEVICE` command, but it is not required for
read-only queries until proven otherwise. **No bind command will be sent until
the battery/steps probes are understood.**

## Alternate protocol (Hello Haylou)

Hello Haylou's LS18 class `c8.v3` extends `c8.s3` (LS16) and `c8.u2`. It uses
the `00006006` service with:

- write `00008001-...`
- notify `00008002-...`
- second notify `00008004-...`

Its frame is `6F <cmd> <len> <payload> 8F`; candidate battery command is
`6F 08 70 01 00 8F`, auth `6F 94 71 01 01 8F`. This is a fallback only: the
official app is the better ground truth for the LS18.

## Open questions

1. Does the LS18 expose the Realtek `0x01FF/0x02FF` service or the
   `0x6006/0x8001` service? The GATT scan decides this.
2. Does the watch answer `CMD_GET_POWER_VALUE` without a bind/init exchange?
3. Which notify characteristic carries the response (`0x03FF` or `0x05FF`)?
4. Is live HR a response-only poll or does `CMD_SYNC_REALTIME_HR` push?
5. Does this firmware enable data-secret encryption?

## References

- Gadgetbridge GloryFit driver (different protocol family).
- `eralpozcan/haylou-ls05` (Youcy/LS05-1, different family).
- Local decompilation of Haylou Fun 4.0.10 and Hello Haylou 3.7.19 for
  interoperability. No vendor code is copied into this project.
