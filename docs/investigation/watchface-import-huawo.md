# Watchface import (Huawo/LS18) — static protocol analysis

Date: 2026-12-14
Status: **static only**; no watch writes, no pairing/ADB/BLE commands, no device contacted
Scope: `SetOnlineWatchfaceForLS`, `SetSimpleCustomWatchface`, `SetNewCustomWatchface`, `SetCustomWatchface`, `CustomWatchfaceHandler`, `SwitchWatchface`, `SetWatchfaceID`, `DeleteWatchface`, `DeleteWatchfaceByName`, and the OTA engine they share

## Evidence sources

- APK: `C:\projeler\cse317-project\Haylou+Fun_V4.0.10_APKPure.apk` (6 dex: classes…classes6).
- DEX disassembly: `C:\Users\efebi\AppData\Local\Temp\opencode\dexdump-haylou\classes3.txt`
  (SDK) and `classes4.txt` (app). Class list: `...\huawo-classes.txt`.
- Decompiled: JADX 1.5.7 `--single-class` on **classes3.dex extracted alone** (full-APK load
  died with a native OOM: `os::commit_memory failed`, free RAM ~11 MB). ~30 classes, one per
  run, all saved; `BluetoothSDK` logged "finished with errors, count: 1" yet yielded usable
  output, and every fact below is cross-checked against dexdump.
- Prior report: `watchface-export.md` (frames confirmed; one length-field correction noted).

## 1. Universal frame format (confidence: high)

`6F <op> <dir> <len LE16> <data[len]> 8F`, total = len + 6. `dir` = `70` read / `71` write.
Verified against 10 independent builders and the parser: `GetTask.parse` requires `[0]==0x6F`,
`[1]==op echo`, `bytesToInt([3..4]) + 6 == frameLen`, data = the `len` bytes starting at `[5]`
(`base/GetTask.parse`, `base/SetTask.parse`). Prior report printed `6F 1E 70 01 00 00 8F`:
the `01 00` is the LE16 length, not a flag — same op set, corrected interpretation.

**Task ACK (write ops):** `SetTask.parse` accepts only an **8-byte** reply, checks
`reply[5] == sent[1]` (op echo) and `reply[6] != 0` = success; `reply[6]` is also the failure
code passed to `onFail`. Layout of bytes 0–4/7 is not validated, so the surrounding bytes are
**not** asserted here (medium confidence on full ack shape, high on the two checked bytes).

**Normal-task transport:** whole frame in one write on DATA1 service/write char, app-side split
at `BleManager.splitWriteNum` (default **20**, reset to `min(512, mtu)-3` on MTU change), next
chunk only after write success, 100 ms gap (`SplitWriter`). No retry; queue 50 data / 100 void;
>5 MB rejected (code 30); every task fails `OTA_WORKING` while an OTA session is live.

**Timeouts:** `interfaces/task/Task.timeout = 10`; `TimeoutHandler` uses 10 000 ms when
`mTimeout<=0`; timeout code **403**. No watchface op overrides it → **10 s each**.

## 2. Write operations

| Op class (all `interfaces/ops`) | Request frame | Task / ack |
|---|---|---|
| `SetWatchfaceID(BoolCallback, long id)` | `6F 0F 71 06 00 02 04 <id LE32> 8F` | `SetTask`, 8-byte ack |
| `SwitchWatchface(BoolCallback, int id)` | `6F 42 71 05 00 01 <id LE32> 8F` | `SetTask` |
| `DeleteWatchface(BoolCallback, int id)` | `6F 42 71 05 00 02 <id LE32> 8F` | `SetTask` |
| `DeleteWatchfaceByName(BoolCallback, String)` | `6F 11 71 <n+3 LE16> 01 00 <n> <utf8 name> 8F` | `SetTask` |
| `SetWatchfaceName(BoolCallback, String)` | `6F 11 71 <v+1 LE16> 00 <TLV: type 0, len, utf8> 8F` | `SetTask` |
| `SetCustomWatchface` (old widget cfg, subtype **2**) | `6F 1E 71 <n LE16> 02 <id LE32> <widget bytes> 8F` | `SetTask` |
| `SetNewCustomWatchface` (new, subtype **3**) | `6F 1E 71 <n LE16> 03 <id LE32> 00 <nw> <widget bytes> [01 01 <style>] 8F` | `SetTask` |
| `GetOtaAddress(BytesCallback, long id)` (read, for image) | `6F 1E 70 05 00 01 <id LE32> 8F` | `GetTask` |
| `EnterOta(BoolCallback, byte[4] addr)` | `6F 3A 71 05 00 00 <addr 4B> 8F` | `SetTask`, `Priority.High` |
| Read-only: ID/IDs/name/names/version/storage | `6F 0F 70 01 00 02`, `6F 1E 70 01 00 00`, `6F 11 70 01 00 01`, `6F 11 70 01 00 00`, `6F 41 70 01 00 0A`, `6F 41 70 01 00 00` (+`8F`) | `GetTask` |

Op/subtype map (consistent across read and write): `0x0F/2` current face id; `0x1E/0` installed
ids, `0x1E/1` OTA address for id, `0x1E/2` old widget table, `0x1E/3` new widget table;
`0x11/0` names, `0x11/1` current name (read) vs delete-by-name (write); `0x41/0` storage,
`0x41/10` watchface version; `0x42/1` switch, `0x42/2` delete. (high)

**Widget bytes** (`SetCustomWatchface.watchfaceToBytes` / `widgetBytes`): per widget index `i`,
optional position record `i, typeValue, 00, 04, xLo, xHi, yLo, yHi` (skipped for
`HourHand/MinuteHand/SecondHand/Dial`); always `i, typeValue`; optional colour `02, 04, B, G, R, A`
(ARGB int written little-endian); optional style `03, 01, style` (255 when absent).
Old vs new differ only in the leading `02`/`03` marker and the `00 <count> <widgets>` wrapping;
the app calls the **old** path (`setSimpleCustomWatchface` → `setCustomWatchface`).

## 3. Custom picture package ("UFACE") — `CustomWatchfaceHandler`

Flow: validate → send widget cfg → on ack → `getOtaAddressBy(faceId)` → build package → OTA.
Validation codes (`ErrorCode`): 3000 no image and no widgets, 3050 thumbnail null, 3020
size/thumbnailSize null, 3040 thumbnail larger than image, 3030 image smaller than declared
size, 3051 thumbnail smaller than thumbnailSize. Note: if no image (widgets only) the image
checks are skipped, then `otaCustomWatchface` still dereferences `getSize()` — a latent NPE.

Package as transmitted (the caller prepends the address: `OtaData` keeps `data[0..3]` as address):

```
[0..3]  4-byte flash address from GetOtaAddress (or crc16(zip) key for non-LS online)
[4..7]  head(background) = LE32 ((w<<10) | (h<<21)) + 4     466x466 -> 04 48 47 3A
[8..]   background RGB555, w*h*2 bytes (466*466*2 = 434 312)
[..]    head(thumbnail)  = LE32 ((w<<10) | (h<<21)) + 4     264x264 -> 04 20 04 21
[..]    thumbnail RGB555, w*h*2 = 139 392
[last 8] crc16(bg) 2B LE, (byte)faceId, 'U','F','A','C','E'
```

Total for 466/264 ≈ 573 720 B. RGB555 = 16 bpp, high byte first, with a fixed 8×8 dither
matrix (`ImageUtil.rgb888ToRGB555Ex`). The trailer sits at the **end**, which is unusual; its
meaning is inferred from code order only (high confidence on bytes, low on intent).
CRC: `BytesUtils.crc16` = init 0xFFFF, no final xor; `BytesUtils.crc32` is the same 16-bit
core widened to 4 bytes (not standard CRC-32). Integers are little-endian everywhere.
Trap: if the address response is all `0xFF`, `GetOtaAddress` yields `null` and
`CustomWatchfaceHandler` reports **onSuccess without uploading anything**.

## 4. OTA engine (`interfaces/ota/OtaControl`, `OtaData`, `OtaDataType`)

Separate GATT path: control writes on OTA service/write char, data on OTA read char, both
write-with-response, 100 ms spacing, app split at `splitWriteNum`. `sendMTU = min(128, getMTU())`,
`getMTU()` = `splitWriteNum` (20 by default, `min(512,mtu)-3` after negotiation). Piece size
**2048 B**, bursts of **20 packets** (`OtaData.PACKAGE_COUNT_CALLBACK = 20`), i.e. 2 560 B/burst.

1. `EnterOta(addr)` on the data channel; ack → callback `onReady`.
2. `01 <totalLen LE32>` (5 B) → wait device notify `[1]` (timeout `_getReadyTimeout`).
3. `02 04 <addr4> <len LE32> <crc32 LE4> 14` (15 B; `04` = `OtaDataType.Picture`) → wait `[2]`.
4. Data bursts; device notify `[3][2]` = next piece, `[3][4]` = asks CRC → send `04`; `[4]` =
   item done (multi-item support), `[5]` = whole upload done → `onSuccess` after 1 s.
   `[x][0]` start failed, `[x][58]` enter-OTA refused, `[x][255]` error.
5. Timeouts scale with size: `f=max(1, MB)`, `k=(f-1)/12`, ready = `15+90k` s, per-step =
   `10+20k` s. A <1 MB job uses 15 s / 10 s. Timeout → code 403.
No packet-level retry: a write failure aborts via `callbackFailed` (`DATA_SEND_ERROR`).

## 5. "Simple" custom vs "online" watchface

- **Simple** (`SimpleCustomWatchface` extends `CustomWatchface`): phone bitmap background +
  smaller thumbnail + time/date colours; `CustomWatchfaceHandler.setSimpleCustomWatchface`
  injects two widgets (`WidgetType.Time`, `WidgetType.Date`) and runs the *widget-cfg + UFACE
  picture* path above. Sizes are fixed by the app at **466×466 / 264×264**
  (`HuaWoWatchControlHelper.sendDiyPlate`), face id parsed as **hex** from the plate id.
- **Online** (`SetOnlineWatchfaceForLS(long plateId, byte[] zip)`): an opaque zip/package,
  no widget config, no UFACE container; only `GetOtaAddress(plateId)` then OTA `Picture` with
  `[address][zip]`. The non-LS `setOnlineWatchface(byte[])` uses `crc16(package)` as the key.

Neither `SetSimpleCustomWatchface` nor `SetOnlineWatchfaceForLS` exists as an op class — they are
methods on `CustomWatchfaceHandler` / `BluetoothSDK` (the earlier report's naming was loose).

## 6. Which path does LS18 use? (confidence: high)

`HuaWoWatchControlHelper.initBleParams` (classes4): `sifli = projectNo startsWith "LS20" ||
startsWith "LS23"`. In `sendPlate`, `sifli==true` routes to the Sifli stack
(`HuawoPushFileControl`, `<project>_<plateId>.zip`, `m9.b.a(..., 5, zip, false,
SFWatchfaceFilePushManagerCallback)`), else to `BluetoothSDK.setOnlineWatchfaceForLS`.
`sendDiyPlate` has **no** Sifli branch: it always calls `setSimpleCustomWatchface`.
⇒ **LS18 uses the classic HuawO frames + OTA picture engine for both custom and online faces**,
and reads its current face id at init via `getCurrentWatchfaceIDForLS`. Sifli push classes in
classes3 (`SifliPushFileModule`, `SifliWatchface*`) are not on the LS18 path.

## 7. Storage, resume, delete, rollback

- **Storage query:** `GetDeviceWatchfaceAvailableStorage` (package `wl.task`, but plain
  `GetTask`) = `6F 41 70 01 00 00 8F`, answer TLV **type 15** → free space in **KB**. The
  vendor app never calls it (no reference in classes4/5) — availability is not gated by the app.
  Whether LS18 answers it is unverified (medium).
- **Resume: none.** `OtaControl.upload` resets piece/packet indices and byte counters on every
  start; failure clears the callback and `working=false`. A new attempt re-does `EnterOta` and
  resends from byte 0. Nothing in the SDK queries "bytes already stored".
- **Delete:** `DeleteWatchface(id)` / `DeleteWatchfaceByName(name)` are the only removal
  primitives; no cancel/truncate/rollback frame exists.
- **Rollback:** app-level only — remember the previous id (`GetWatchfaceID`), then
  `SetWatchfaceID(previous)` (and `DeleteWatchface(new)`), assuming the old face was not
  overwritten. No transactional write; the address is chosen by the watch, so an aborted
  upload can leave an orphaned/partial entry (unknown whether the id list shows it).
- `rebootDeviceWhenWaitingOTA` exists, implying a device can be left waiting in OTA state and
  reboot is the documented recovery lever.

## 8. Confidence and unknowns

High: frame format/length semantics; every request byte string above; task classes; 10 s
timeouts; 8-byte ack checks; OTA step bytes and chunk sizes; LS18 = non-Sifli path; UFACE
layout; 466/264 sizes; hex plate id.
Medium: full ack byte layout; storage TLV on LS18; app callbacks (`x0` logs
onFail/onSetWidgetsSuccess/onSuccess/onWatchfaceImageOtaStart/Progress; `y0` is the OTA callback).
Unknown: what the watch does with a partial picture; whether `0x1E/2` vs `0x1E/3` is
firmware-gated on LS18; online-zip internals; face-count limit; overwrite-by-id semantics;
any package signature check. Also unverified: the `null`-address → "success" path may mean
"already installed", not "no space".

## 9. Open questions

- Does LS18 answer `6F 41 70 01 00 00 8F` (storage) and in KB?
- Is `0x1E/3` required on newer LS18 firmware (the app only sends `0x1E/2`)?
- Does an interrupted upload appear in `GetWatchfaceIDs`, and can it be deleted?
- What is the UFACE trailer really for — integrity check, or face descriptor?

## 10. Risk assessment

- **Brick risk: low but non-zero.** Picture upload is a data write, not firmware — but the same
  engine carries `Platform(1)`, `Patch(10)`, `Bootloader(11)`. A hand-built settings frame with
  `02 01 ...` would target firmware.
- **Corruption risk: moderate.** No readback or post-upload checksum query; success only means
  the device sent `[5]`. A wrong `head()` or RGB555 size can be accepted and render garbage,
  and the only remedy is another upload.
- **State risk: moderate.** An interrupted session may leave the device in OTA-wait, blocking
  all other SDK tasks (`OTA_WORKING`) until reconnect/reboot; capacity is never pre-checked.
- **Legal:** do not redistribute vendor watchface art/zips.

## 11. Safe test plan (nothing here was executed)

1. Read-only baseline: `GetWatchfaceIDs`, `GetWatchfaceID`, `GetWatchfaceName(List)`,
   `GetDeviceWatchfaceVersion`, `GetDeviceWatchfaceAvailableStorage`. Store raw hex + parsed
   ids. Adds no write traffic.
2. Offline pre-flight: build the 466×466/264×264 asset, compute payload length, `crc16`,
   `crc32`, and assert the total matches the formula in §3; pick a **new** 32-bit id and prove
   it is absent from the id list.
3. Guarded first write (only with explicit human go-ahead, one action at a time): custom path
   via the SDK's own `setSimpleCustomWatchface` semantics, never a hand-built OTA frame.
   Require: stable link, >50 % battery, no other SDK task, screen on.
4. Verify with `GetWatchfaceIDs` + `GetWatchfaceID`. Do not infer image correctness from them.
5. Rollback: `SetWatchfaceID(previous)` then `DeleteWatchface(newId)`; re-read ids.
6. If it dies mid-upload: stop, reconnect, re-read ids; if stuck in OTA-wait use the vendor
   app's reconnect/reboot path — do not spray EnterOta/`[5]`. Defer the online-zip path until
   the custom path is proven and a zip has been inspected (container format unknown here).
