# Sifli watchface import investigation

Date: 2026-12-14
Status: static, bytecode-verified; no BLE/watch writes performed
Scope: Sifli file-push protocol, watchface package format, LS18 vs Sifli model routing

## Evidence sources
- APK: `Haylou+Fun_V4.0.10_APKPure.apk` (dex: classes.dex .. classes6.dex)
- Decompiled tree: `...\decompiled\haylou-target\sources` contains only part of `com.huawo`;
  the `slifi` package is absent there, so all Sifli evidence comes from dexdump.
- Dex dumps: `...\dexdump-haylou\classes3.txt` (UTF-16 dexdump), classes4.txt, classes5.txt.
  classes3 holds `com.huawo...slifi.*` and `com.sifli.watchfacesdk.*`; classes4 holds app
  code (`com.liesheng.haylou`). No JADX run was needed or performed.
- Method: line-sliced dexdump blocks; constants read from `value :` entries and `const*`
  opcodes; no vendor source copied.

## Findings

### 1. Two independent Sifli implementations ship in the APK

| Stack | Namespace | Entry point | Used by app? |
|---|---|---|---|
| Huawo Sifli | `com.huawo.sdk.bluetoothsdk.slifi.*` | `BluetoothSDK.pushQjsCustomWatchface` / `pushQjsOnlineWatchface` (field `sifliFileManager`) | **No call sites found** in classes3/4 |
| Sifli official SDK | `com.sifli.watchfacesdk.*` (+ `com.sifli.siflicore`, `com.sifli.ezip`) | `SFWatchfaceFilePushManager.pushWatchfaceFile(...)` | **Yes** (`o9.b`, `d9.u`, `HuawoPushFileControl`, `m9.b`) |
| Crrepa clone | `com.crrepa.ble.sifli.*` | Sifli DFU / `CRPSifliSupportWatchFaceInfo` | yes, separate DFU/watchface store |

Both `slifi` and `watchfacesdk` expose class-for-class equivalent packets
(`SifliWatchface*` vs `SFWatchface*`) with identical command constants, so the wire
format below applies to either. Confidence: high.

### 2. BLE serial transport frame (`SifliSerialTransportPack`)
Fields: `cateID:u8`, `flag:u8`, `serialDataLength:int`, `payloadData:byte[]`.
`marshal()` writes:

```
[0]      cateID                (huawo watchface push passes 4)
[1]      flag                  (0 complete, 1 first, 2 continue, 3 last)
[2..3]   payload length LE     (only when flag is 0 or 1)
[4..]    payload               (offset 2 instead of 4 for flag 2/3)
```

`parseSingleResponse()` mirrors it: requires >= 4 bytes, reads length from bytes 2..3 LE,
payload from offset 4. All ints are little-endian (`BytesUtils.intToBytes`).
`parsePackets(mtu, cateID, data)` splits the outgoing application frame:
first fragment carries `mtu-4` bytes, following fragments `mtu-2` bytes;
flag is 0 for a single fragment, else 1/2/3. `SifliPushFileManager.pushQjsFile` caps
MTU at 244 (rejects MTU < 20), i.e. 240-byte first and 242-byte later fragments.
Confidence: high for builder/parser; medium for the final ATT write split because
`SifliPushFileManager.writeData(List)` concatenates fragments and calls
`BluetoothSDK.writeData` once.

### 3. Application frame and command set (`SifliWatchfaceRequestPacket.mashal`)
Request: `u16 LE cmd | u16 LE bodyLen | body`.
Response: `u16 LE cmd | u16 LE result | optional body`. `SifliWatchfaceResponseFactory`
dispatches on byte 0; `result` is parsed at offset 2..3.

| Cmd | Name | Body |
|---|---|---|
| 0 | ENTIRE_START_REQ | `u16 type, u8 phoneType, u32 totalBytes` |
| 1 | ENTIRE_START_RSP | `u16 result, u16 version, u16 blockLength, u16 maxDataLen, u32 blockLeft` |
| 2 | FILE_START_REQ | `u32 fileLen, u16 nameLen, name UTF-8` |
| 3 | FILE_START_RSP | `u16 result` |
| 4 | FILE_DATA_REQ | `u32 index (1-based), bytes` |
| 5 | FILE_DATA_RSP | `u16 result, u32 expectIndex` |
| 6 | FILE_END_REQ | empty |
| 7 | FILE_END_RSP | `u16 result` |
| 8 | ENTIRE_END_REQ | empty |
| 9 | ENTIRE_END_RSP | `u16 result` |
| 10 | LOSE_CHECK (watch->phone) | `u16 result, u32 expectIndex` |
| 11 | LOSE_CHECK_RSP | empty |
| 12 | TERMINATE_REQ | `u8 reason` |
| 13 | SPACE_REQ | `u32 wfBlock` |
| 14 | SPACE_RSP | `u16 result` |
| 15/16 | VIDEO_DATA_REQ/RSP | type, index/name, length, bytes |

`SifliWatchfaceCommandTask.isCmdPairWithReqCmd` pairs n with n+1 for 0/1,2/3,4/5,6/7,
8/9,13/14,15/16; LOSE_CHECK=10 is special-cased in `SifliWatchfacePushFileTask`.
Response byte 1 is the high byte of the u16 cmd (always 0); it is not a separate field.
Confidence: high.

### 4. Transaction flow (huawo module + official manager)
1. `entireStart`: `type` (SifliWatchfaceType), `phoneType=2` (ANDROID),
   `totalBytes` = sum of file totals (already padded + CRC).
2. Watch replies ENTIRE_START_RSP: version, blockLength, maxDataLen, blockLeft.
   Non-zero result, `maxDataLen==0`, or `blockLength==0` abort with 130/140.
3. `wfBlock = sum(ceil(fileTotalBytes_i / blockLength))` (`calculateFileBlock`),
   sent in SPACE_REQ. Non-zero SPACE_RSP result aborts (`onFileSpaceRsp`).
4. Re-slice every file to `maxDataLen` if it is smaller than the current slice
   length (default 4096); otherwise keep 4096 (`readyToPushStepFileStart`).
5. Per file: FILE_START_REQ with `fileLen=getTotalBytes()` and the file name.
6. Per slice: FILE_DATA_REQ(index = sliceIndex+1) then wait for FILE_DATA_RSP.
7. FILE_END_REQ -> FILE_END_RSP (0 = file done, then next file).
8. ENTIRE_END_REQ -> ENTIRE_END_RSP (0 = whole transaction success).
9. `terminate()` sends TERMINATE_REQ (reason byte) and clears state.

Confidence: high for ordering and bodies; see unknowns for commit semantics.

### 5. Chunking, offsets, padding, checksum
- Sequence field is a 1-based **slice index**, not a byte offset. Slice length =
  `min(4096, maxDataLen)`; last slice may be short.
- File trailer (`FileUtils.appendCRCWithFile`): pad file to a 4-byte multiple, then
  append 4-byte CRC. Padding byte is 0x20 for custom/other types and 0x00 for JS
  (`SifliPushInfoMaker.innerMakePushInfos`); padding is skipped for type 8 (Module4G)
  and when `withByteAlign` is false.
- CRC is CRC-32/MPEG-2: poly 0x04C11DB7, init 0xFFFFFFFF, no reflection, no final xor
  (`CRC32MPEG2.CRC32MPEG2GetValue`), appended little-endian.
- `getTotalBytes()` includes padding + 4 CRC bytes; `fileLen` in FILE_START uses it.
- File order: non-`.gif` files first, then `.gif`, each group sorted by name
  (`SifliFileComparator`, applied in `innerMakePushInfos`).

### 6. Watchface package format
- Input to the SDK is a **zip path**; it is unzipped to
  `<app cache>/SifliWatchface` and every regular file is sent recursively.
- File name on the wire is the absolute path with the cache dir string removed,
  UTF-8, length-prefixed (`onUnzipComplete`). Subdirectories are preserved as text.
- There is **no manifest, no fixed image name and no dimension field** in the
  transport. The protocol is a generic file copier; semantics live in the watch
  firmware / JS app.
- App-side example (AI watchface preview, `d9.u`): PNG (quality 50) ->
  `sifliEzipUtil.pngToEzip(png, "rgb565a", 0, 1, 1)` -> file `JW_AIPreview1.bin`
  -> zipped as `target.zip` -> `pushWatchfaceFile(mac, type=3, zip, align)`.
  So Sifli custom faces are Ezip-encoded `.bin` resources, not JPEG/PNG.
- Types (`SifliWatchfaceType` / `SFPushFileType`): 0 FACE, 1 MUTIL_Language,
  2 BG_IMAGE, 3 CUSTOM, 4 MUSIC, 5 JAVA_SCRIPT, 6 EQ, 7 PREVIEW_VIDEO, 8 Module4G.
  The huawo qjs entry forces type 5; the app's custom push uses 3.
- Confidence: high for zip/CRC/order; medium for Ezip payload schema (single code path).

### 7. Space query, retry, timeout, resume
- Timeout: `SifliTaskBase.startTimer()` = 20 s; each data response resets to 10 s.
  Expiry reports task code **403** and does not retry.
- Data-response retry: result 0 -> next slice; result 4 -> abort 4; result non-zero with
  `1 <= expectIndex <= sliceCount` -> resend slice `expectIndex-1`; `expectIndex >
  sliceCount` -> abort **150** (`onFileDataRsp`).
- LOSE_CHECK (cmd 10): result 8 = remote abort; result 2 = serial error, counted, 3
  strikes -> abort **200**; valid expectIndex -> resend after 1000 ms
  (`onLoseCheckPacketReceived`).
- Other codes: 15 empty file list, 100 missing file / wrong start response,
  110 parse failure, 130/140 invalid maxDataLen/blockLength, 170 unzip, 180 list,
  190 cache dir, 220 missing file.
- **No resume.** Nothing persists `sendIndex`, file index or transaction id; every run
  starts with ENTIRE_START and re-sends all files. The watch can only ask for an
  in-flight slice repeat. Effectively full replace, not append/resume.
- Confidence: high (no persistence fields; state is in-memory only).

### 8. Is the Sifli path used for LS18?
No evidence that it is; strong evidence it is not. In
`com.liesheng.haylou.service.watch.huawo.HuaWoWatchControlHelper.initBleParams`:
- `v = projectNo == "LS20" || projectNo == "LS23"`.
- `getSifliCurrentWatchface(...)` is called **only if `v`**.
- `LS16` or `LS18` -> `getVersionForLS(...)`; every other model -> `getFirmwareVersion`.
- `getCurrentWatchfaceIDForLS(...)` is called unconditionally (classic LS metadata).

So in this build LS20/LS23 are the Sifli-chip group; LS18 is in the LS/WL group.
Additional checks: the app does not reference `pushQjsCustomWatchface`,
`pushQjsOnlineWatchface`, `SifliPushFileManager` or `SifliPushFileModule`; its Sifli
watchface push goes through `SFWatchfaceFilePushManager` (official SDK) and the
classic LS18 dial path scales bitmaps in `BitmapUtilsKt` by project name.
Confidence: high for classes4 routing; medium that no other dex path exists
(classes.dex/2 were only string-scanned).

## Risk assessment
- This path writes files into watch storage and ends with ENTIRE_END; a bad package,
  wrong type, wrong CRC or mid-transfer disconnect can leave the watch with a partial
  custom face or no active face. No rollback/commit-ack command exists in the SDK.
- `BluetoothSDK.pushQjs*` also sets `OtaControl.setWorking(true)`, so it can collide
  with OTA state; there is no authentication or encryption, only a CRC (integrity, not
  authenticity).
- `terminate()` is the only cancel mechanism and its reason byte is app-chosen.
- For LS18 specifically, sending this protocol is unproven and could be ignored or
  misinterpreted; do not use it there.

## Safe test plan (one action at a time)
1. Read-only: on a **Sifli** unit (LS20/LS23), call the metadata queries
   (`getSifliWatchfaces`, `getSifliCurrentWatchface`) and log raw responses. No writes.
2. Offline: build frames with a local encoder for a user-supplied zip; diff CRC,
   padding, order and lengths against the SDK expectations. No BLE.
3. Bench (spare Sifli watch only): push a 1-file, few-KB type-3 package; record the
   original face ID/name first; verify ENTIRE_END_RSP result and that the original face
   is still selectable. Then test one deliberate disconnect to observe watch recovery.
4. Rollback: `switchSifliWatchfaceBy(originalName)` or re-select a built-in face on the
   watch; delete the test face by name. Never run this against LS18.
5. Guardrails: never during OTA, never without a recorded original face, one transfer
   at a time, stop on any non-zero result instead of retrying.

## Confidence and unknowns
| Item | Confidence |
|---|---|
| Frame headers, LE fields, command values | high |
| Transport flags/headers, MTU math | high (builder), medium (ATT write) |
| CRC/padding/trailer, file length | high |
| Flow order and space/block math | high |
| Type 3 = custom, 5 = JS, phone 2 = Android | high |
| LS18 excluded from Sifli group | high (app code), medium (dex coverage) |
| No resume | high |
| Ezip `.bin` payload schema, dimensions | low/medium |

Unknowns: service/write UUID values for the huawo manager (assigned outside inspected
methods); whether ENTIRE_END commits atomically; `blockLeft` semantics beyond logging;
TERMINATE reason codes; required file set/manifest for a bootable JS or custom face;
whether LS18 firmware would accept type 3 if forced (untested).

## Open questions
- Does the official `SFWatchfaceShell` add a handshake/version gate the huawo clone lacks?
- Does the watch validate the whole face before commit, and does the app ever ship type 5?
