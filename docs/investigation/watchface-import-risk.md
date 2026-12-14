# Custom watchface import risk (LS18)

Date: 2026-12-14
Status: static, read-only analysis; no phone/watch/BLE command was run
Scope: Haylou Solar Pro (LS18), Haylou Fun 4.0.10, Huawo SDK (`classes3.dex`)
Rule under test: the project rule that watchface writes are permanently excluded

## 1. Bottom line

**NO-GO for an OpenSolar custom-watchface import alpha.** On LS18 the vendor does not
use the Sifli file-push protocol. It uses the **Nordic legacy DFU GATT service**
(`00001530/1531/1532`) to write a `Picture` resource, with no abort, no resume, no
content readback and no app-level rollback. A failure can plausibly leave a partially written
resource or the watch in an OTA/bootloader-like state; the vendor app has no command
to repair either.

**GO for a read-only "watchface info + import preflight" feature, subject to on-watch
verification:** current ID (and name if supported), installed IDs/names, version, free
KB, and the watch-provided OTA address. These are metadata reads and do not change
watch state.

## 2. What can be read before/after an import

Frames are `6F <cmd> 70 <len LE16> <subcmd> ... 8F`. All are read-only.

| Item | Request (hex) | Response parsing | LS18 evidence |
|---|---|---|---|
| Current watchface ID | `6F 0F 70 01 00 02 8F` | TLV type `2` -> LE long; no TLV -> `-1` | **High.** `HuaWoWatchControlHelper.initBleParams` calls `getCurrentWatchfaceIDForLS` for LS16/LS18 |
| Current name | `6F 11 70 01 00 01 8F` | TLV type `0` -> UTF-8 | Low/medium. Vendor calls `getSifliCurrentWatchface` only for LS20/LS23 (`f31168v`) |
| Installed IDs | `6F 1E 70 01 00 00 8F` | 4-byte LE IDs, repeated | Low. SDK-only (`GetWatchfaceIDs`); vendor does not call it for LS18 |
| Installed names | `6F 11 70 01 00 00 8F` | TLV type `0`, first byte dropped, UTF-8 | Low. Maps to `getSifliWatchfaces`; LS20/LS23 path |
| Watchface version | `6F 41 70 01 00 0A 8F` | TLV type `10` -> int | Medium. SDK-only (`GetDeviceWatchfaceVersion`) |
| Free watchface storage | `6F 41 70 01 00 0F 8F` | TLV type `15` -> int KB | Medium/low. `wl.task.GetDeviceWatchfaceAvailableStorage`; SDK-only |
| OTA address for an ID | `6F 1E 70 05 00 01 <id LE32> 8F` | 4 bytes; any `FF` byte -> invalid/null | **High.** `GetOtaAddress`; used by `setOnlineWatchfaceForLS` before every import |

Correction to `watchface-export.md`: for LS18, only **current ID** and **OTA address**
are proven vendor calls. The other five queries are protocol-defined but unverified on
this model and should be tested one at a time, read-only.

Free-space caveat: LS18's import path performs **no size/free-space check**. The only
vendor gate is `GetOtaAddress`; `FF` in any of its four bytes aborts with error `2020`
before any OTA command. The Sifli `EntireStart` response has `blockLeft`/`blockLength`,
but LS18's vendor path does not use the Sifli push manager.

There is **no image readback**. After an import, the ID may not change at all if the
same slot/ID was overwritten, so metadata reads cannot prove the image was applied.
Verification is only "no error + look at the watch".

## 3. What an import actually writes

`HuaWoWatchControlHelper.initBleParams` sets `f31168v` for project numbers starting
`LS20`/`LS23`; for LS18 it is false. Therefore:

- `sendPlate` (online package) -> `BluetoothSDK.setOnlineWatchfaceForLS` -> `OtaControl`.
- `sendDiyPlate` (bitmap) -> `SimpleCustomWatchface` -> `CustomWatchfaceHandler.setCustomWatchface`
  -> widget write -> `otaCustomWatchface` -> `getOtaAddressBy(id)` -> `ota(...)`.

`OtaControl.start` first sends `EnterOta` (**normal command channel**):

```text
6F 0E 71 05 00 00 <4-byte address> 8F
```

Then it switches to the Nordic DFU service: control `00001531`, data `00001532`,
service `00001530`. Control-point commands are `01` start/settings, `02` data-settings,
`04` CRC check, `05` end/activate; a watch `03` response requests the next data burst
(or a CRC check). Pieces are 2048 bytes, packets are `min(128, MTU)`, and up to 20
packets are queued per burst. `OtaData.getCrc` is CRC32 over the package **excluding**
the 4-byte address; `OtaDataType.Picture = 4`.

The DIY package built by `CustomWatchfaceHandler.otaCustomWatchface` is
`<address4> | mainSize LE32 | RGB555 466x466 | thumbSize LE32 | RGB555 264x264 |
CRC16(main) LE16 | id byte | "UFACE"`. `OtaData.getAddress` consumes the first four
bytes; `OtaData.getCrc` computes CRC32 over everything after them. Approximate
payload: 434,312 + 139,392 + 20 = **573,724 bytes (~0.57 MB)**. That is thousands of
BLE writes and minutes of transfer, not a small setting write.

Critical: the **same service/opcode family also carries firmware resource types**
(`OtaDataType.Platform/Patch/Bootloader` exist). `Picture` is a resource write, but it
goes through the same parser/channel. The watch-side handling is not observable here.

## 4. Rollback options

| Option | Write required | Reversible? | Limits |
|---|---|---|---|
| Switch to a built-in face | `6F 0F 71 06 00 02 00 <id LE32> 8F` (`SetWatchfaceID`, via `switchWatchfaceForLS`) | Yes, switch back | Requires a known built-in ID and a working normal command channel; may fail while the watch is in OTA mode |
| Switch via 0x42 command | `6F 42 71 05 00 01 <id LE32> 8F` (`SwitchWatchface`) | Yes | 0x42 family; unverified on LS18; vendor does not use it |
| Delete custom face by name | `6F 11 71 <n+3 LE16> 01 00 <n> <name UTF-8> 8F` (`DeleteWatchfaceByName`) | **No** | Irreversible; likely LS18-compatible (0x11 family) but vendor never calls it |
| Delete custom face by ID | `6F 42 71 05 00 02 <id LE32> 8F` (`DeleteWatchface`) | **No** | 0x42 family; unverified on LS18 |
| Restore previous ID/name | `SetWatchfaceID` / `SetWatchfaceName` | Only the pointer/label | Cannot restore overwritten pixels; if the ID was unchanged by the import, this is a no-op |
| Re-import same package | Full OTA again | Only if the watch still accepts `EnterOta` | Starts at piece 0; `fromBreakpoint` exists but `BluetoothSDK.ota` always passes `false`, so there is no resume |
| Factory reset / DFU | Excluded | Unknown | Last resort, outside project rules, may not restore a custom face |

The decompiled LS18 import flow does **not** call any delete or switch method;
`delWatchfaceBy` and `switchWatchfaceForLS` exist in the SDK but are not used there.
Rollback is therefore an OpenSolar-only, unverified operation.

## 5. Failure and recovery behaviour in the vendor code

`OtaControl` is the only actor. There is **no abort/terminate opcode** in its protocol,
and `WatchControlHelper.abortWatchFace()` is a base-class no-op with no override.

| Failure | Vendor path | App result | Watch-side state |
|---|---|---|---|
| BLE write fails | `OtaControl$4.onWriteFailure` | `setWorking(false)`, `onFail(1010)` | No cleanup command; already-written packets remain |
| Disconnect / BT off | `OtaControl$5.onConnectionStateChange` | `onFail(13)` or `onFail(9)` | No cleanup; watch must time out or reset |
| Timeout | `OtaEventHandler` message `403` | `onFail(403)` | No cleanup; `_timeout` starts at 20 s, `_getReadyTimeout` at 90 s, scaled by package size in `upload` |
| Invalid status | `otaRecvData` | `onFail(58)` on `0x3A`; `onFail(2050)` on status `0` | No cleanup |
| CRC failure | watch returns `0x3A` | `onFail(58)` | No retry, no resume; app stops |
| No address / no slot | `GetOtaAddress` returns `FF...` | `onFail(2020)` before `EnterOta` | **No write occurs** (best-case gate) |
| Empty list | `OtaControl.start` | `onFail(2000)` | No write |
| App process death | none | none | Link loss or watch timeout; unknown |
| Malformed package | DIY checks only image presence/size; online packages are sent raw | watch is the only structural validator | If accepted at settings/CRC, partial resource write is possible |

Does the watch remain usable? **Not provable from app code.** The `05` end/activate
step is consistent with commit-at-end (old face stays until the end), which is a
positive signal, but the `Picture` path may write in place. If it writes in place and
the active face was overwritten, the display can be corrupt/blank. BLE may still work,
but that is also unproven. There is no vendor recovery path short of re-importing;
switching/deleting are SDK-only and unverified for LS18; factory reset/DFU are excluded.

## 6. Rule comparison and recommendation

The existing rule ("no watchface command") is correct for the current evidence base.
Even the "safe" rollback (switch to built-in) is a write, and delete is irreversible.
Import is an OTA-class write over the firmware-DFU service with no abort and no
verification. This is materially riskier than the notification/music writes already
allowed.

**Recommendation: keep watchface writes permanently excluded for v2.1.** Ship only
read-only metadata export and an import preflight that stops before `EnterOta`.

A guarded write test would be defensible only if **all** of these become true:

1. A disposable LS18 unit (not the daily device) is available, with a known DFU recovery.
2. The UFACE package format is fully documented and a generated package is byte-identical
   to a vendor-generated one (CRC16, CRC32, dimensions, sizes).
3. On-watch tests prove that aborting at `EnterOta` and mid-`03` leaves the watch usable,
   and that a disconnected transfer can be recovered by re-import.
4. A built-in face ID and `SetWatchfaceID` are verified to work after a failed import.
5. The free-space query is verified to reject insufficient storage before `EnterOta`.
6. The user signs an explicit risk waiver and the project rule is formally revised.

Even then, this belongs outside v2.1 and outside the daily watch.

## 7. Safe test plan (read-only first)

1. Connect with a debug build; send `6F 0F 70 01 00 02 8F`. Record the raw response.
2. Send, one at a time with a short timeout and no automatic retry:
   `6F 41 70 01 00 0A 8F` (version), `6F 41 70 01 00 0F 8F` (free KB),
   `6F 1E 70 01 00 00 8F` (installed IDs), `6F 11 70 01 00 01 8F` (current name),
   `6F 11 70 01 00 00 8F` (installed names). Stop on the first timeout.
3. Send `6F 1E 70 05 00 01 <current-id LE32> 8F`; record the 4-byte address. `FF` in
   any byte means "no address / do not import".
4. Repeat the same reads after a vendor-app face change to see which values actually
   move on LS18. Export the snapshot as text/JSON.
5. Do **not** send `EnterOta`, any `01..05` OTA opcode, `SetWatchfaceID`, `SwitchWatchface`,
   `DeleteWatchface`, or `DeleteWatchfaceByName`.

Rollback: none needed; no writes are performed. If a query hangs, disconnect and stop.

## 8. Hypothetical rollback (not approved, not executed)

Before any write: save current ID/name, installed IDs/names, version, free KB, and the
OTA address; identify a built-in face ID; keep the exact package and ID. After a write:
re-read current ID/name; on mismatch or visual corruption, power-cycle, reconnect,
switch to the recorded built-in ID, then re-import the same package once. If the normal
command channel is dead, the only remaining options are vendor-app re-import, factory
reset, or DFU, all of which are outside the project rule.

## 9. Confidence and unknowns

- **High:** LS18 routes custom faces through `setOnlineWatchfaceForLS`/`setSimpleCustomWatchface`
  -> `OtaControl` over Nordic DFU UUIDs; `Picture=4`; 2048-byte pieces; CRC32; no abort,
  no resume, no readback; current-ID and OTA-address frames.
- **Medium:** other metadata queries are implemented and syntactically valid, but the
  vendor does not exercise them on LS18; `05` may be a commit point.
- **Low/unknown:** whether LS18 answers `0x1E/00`, `0x11/00-01`, `0x41/0F`; whether the
  import overwrites the active slot or allocates a new one; whether the UFACE parser
  validates dimensions/CRC16; whether a failed transfer leaves the watch in OTA mode;
  whether `SetWatchfaceID` works while in OTA mode; whether delete-by-name works on LS18;
  whether free KB is accurate; whether re-import can always repair a bad slot.

## Evidence sources

- `HuaWoWatchControlHelper.java`: `initBleParams` (`f31168v` = LS20/LS23), `sendPlate`,
  `sendDiyPlate`, `y0.onSuccess` (2 s refresh, no readback).
- `BluetoothSDK.java`: `getCurrentWatchfaceIDForLS`, `getSifliCurrentWatchface`,
  `getSifliWatchfaces`, `getDeviceWatchfaceVersion`, `getDeviceWatchfaceAvailableStorage`,
  `getOtaAddressBy`, `setOnlineWatchfaceForLS`, `switchWatchfaceForLS`, `delWatchfaceBy`.
- `interfaces/ops/GetWatchfaceID`, `GetWatchfaceIDs`, `GetWatchfaceName`,
  `GetWatchfaceNameList`, `GetDeviceWatchfaceVersion`, `GetOtaAddress`, `EnterOta`,
  `SetWatchfaceID`, `SwitchWatchface`, `DeleteWatchface`, `DeleteWatchfaceByName`.
- `interfaces/ota/OtaControl`, `OtaControl$1..$5`, `OtaControl$OtaEventHandler`,
  `OtaData`, `OtaDataType`.
- `slifi/watchface/*` (Sifli path) was checked and is **not** selected for LS18; it is
  the LS20/LS23 path.
- `watchface-export.md` and `v2.1-synthesis.md` for prior frame/metadata findings.
- Classes missing from the decompiled tree (`interfaces/ota/*`, `slifi/*`, watchface ops) were read from `dexdump-haylou/classes3.txt`; no full JADX decompile was run.
