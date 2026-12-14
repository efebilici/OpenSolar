# Custom watchface import flow (LS18)
Date: 2026-12-14
Status: static SDK analysis; no phone, ADB, BLE, pairing or watch write performed
Scope: Haylou Fun 4.0.10, LS18 (pid 151), HuaWo SDK path

## Short answer
For a **DIY/photo watchface**, LS18 uses **`SetSimpleCustomWatchface`**, not
`SetOnlineWatchfaceForLS`, `SetNewCustomWatchface`, direct `SetCustomWatchface`,
or the Sifli push path. The phone sends a **466x466 RGB555 background** and a
**264x264 RGB555 thumbnail** as an OTA `Picture` payload, after a Time/Date
widget configuration. No zip package is written for this DIY path; the OTA
blob is assembled in memory by the SDK.
`SetOnlineWatchfaceForLS` is the separate **online/market watchface** path: the
vendor zip is downloaded from the server and uploaded as bytes.

## Evidence
- APK: `Haylou+Fun_V4.0.10_APKPure.apk`; assets inspected read-only.
- Helper: `HuaWoWatchControlHelper.java`; DEX dumps `classes3/4/5.txt`.
- JADX 1.5.7 `--single-class` succeeded for `androidx.camera.core.impl.utils.executor.a` (Java 17 JBR); no full JADX run.

## 1. Which path LS18 uses

| Evidence | Finding |
|---|---|
| `DialDiyFragment.<init>` -> `manager.a.q()` | true -> `HuaWoDiyWatchFaceViewModel` |
| `manager.a.q()` | true for `LS16` and `LS18` |
| `HuaWoDiyWatchFaceViewModel.synData$1` | builds `DiyWatchFaceInfo` -> `sendDiyPlate` |
| `HuaWoWatchControlHelper.sendDiyPlate` | `SimpleCustomWatchface(bg, 466x466, thumb, 264x264, color, color)` -> `BluetoothSDK.setSimpleCustomWatchface` |
| `CustomWatchfaceHandler.setSimpleCustomWatchface` | wraps Time/Date widgets -> `setCustomWatchface` |
| `CustomWatchfaceHandler.setCustomWatchface` | sends widgets first, then `otaCustomWatchface` |
| `CustomWatchfaceHandler.otaCustomWatchface` | builds OTA `Picture` blob |
| `f31168v` in `HuaWoWatchControlHelper` | true only for projectNo `LS20`/`LS23`; false for LS18 |
| `sendPlate` with `f31168v == false` | `BluetoothSDK.setOnlineWatchfaceForLS` |
| `sendPlate` with `f31168v == true` | writes `HuawoDialFile/<projectNo>_<plateId>.zip`, then Sifli push |
Also: `SetNewCustomWatchface` is SDK-only; no app call found.
`WatchFunctionViewModel$sendPlateFile$1` calls `sendBinFile`, but HuaWo does not
override `sendBinFile`; the base stub emits nothing. `SendPlateRequest`
(`dataType`, `filePath`, `fileByteArray`, `plateId`, `mtuSize`),
`queryPlateState` and `queryLanguageState` are legacy/Ute paths; HuaWo's
overrides only call `super`, whose coroutines emit no values.

## 2. User flow
1. `DialDiyFragment.i()` sets the image click listener.
2. Image click -> `HostActivity.showSelectPhotoDialog()`.
3. Photo result -> `HostActivity.doStartCropPhoto(uri, width, height, shape)`.
4. LS18 `WatchFaceInfo` is 466x466, `type = 0`; `CropShape` `i` is `OVAL`.
5. Crop result -> `DiyWatchFaceViewModel.i(bgPath)` -> `changeWatchBg$1`.
6. `helper.b` -> `DiyDialHelper.changeBg` rounds/crops the background
   (`ImageUtils.toRound` for type 0) and writes it into the template
   `background/` directory.
7. Font color -> `DiyWatchFaceViewModel.h` -> `DiyDialHelper.changeFontColor`;
   preview is posted to `previewLiveData`.
8. Send -> `DiyWatchFaceViewModel.u()` -> `synData$1`: read background, compress
   preview to `cacheDir`, read bytes, compute ID, build `DiyWatchFaceInfo`,
   `sendDiyPlate`.
9. Success -> `DiyWatchFaceViewModel.t(...)` inserts `RecentDialPlate` and sets
   `WatchDataHelper.currentWatchFaceId`.
Only `manager.a.o()` (LS24/Fc) triggers a battery check on send. LS18 is false,
so there is **no battery or storage pre-check** in the app.

## 3. Package / source image
The APK template `assets/dial/huawo/circle_466x466.zip` confirms the sizes;
`sendDiyPlate` hardcodes both (LS18 `WatchFaceInfo` thumbnail fields are 0).

| Member | Dimensions |
|---|---|
| `background/bg.png` | 466x466 |
| `preview/circle-264X264.png` | 264x264 |
| `hour/num_*_60x80.png`, `minute/...` | 60x80 |
| `day/*.png`, `week/*.png`, `colon/*.png` | small digits |
| `background/config.txt`, `preview/config.txt` | layout config |
`helper.b.c` unpacks it to `externalCacheDir/dial/circle_466x466`; template root
is `externalCacheDir/dial/`; `externalCacheDir/dial/dial.bin` is the
`DiyDialHelper.generateBinFile()` target, **not** what LS18 uploads.
OTA blob:

```text
[4-byte OTA address from GetOtaAddress]
[4-byte main dimension header][main image RGB555]
[4-byte thumb dimension header][thumb image RGB555]
[8-byte footer: CRC16(main), ID low byte, "UFACE"]
```
Dimension header = `((width << 10) | (height << 21)) + 4`.
`ImageUtil.rgb888ToRGB555Ex` allocates `width * height * 2` bytes:
- main: `466 * 466 * 2 = 434,312` bytes
- thumb: `264 * 264 * 2 = 139,392` bytes
- total images: `573,704` bytes; with headers/address about `573,724` bytes
`getOtaAddressBy(id, callback)` sends `GetOtaAddress`:
`6F 1E 70 05 00 01 <id LE32> 8F`. The response is a 4-byte address; if
any byte is `0xFF`, the SDK stores `null`.

| Item | Location |
|---|---|
| DIY template zip | `assets/dial/huawo/circle_466x466.zip` |
| Unpacked template | `externalCacheDir/dial/circle_466x466/` |
| Generated bin target | `externalCacheDir/dial/dial.bin` |
| Temporary preview | `cacheDir/<millis>` (deleted) |
| Saved preview | `filesDir/<millis>` PNG |
| Saved background copy | `filesDir/<millis><ext>` |
| Sifli zip (not LS18) | `externalCacheDir/HuawoDialFile/<projectNo>_<plateId>.zip` |
| Online package | server bytes; in-memory download `nd.b.a(url, md5)`; no app-level persistence observed |
ID / name allocation:
- `DiyWatchFaceViewModel.k([B)` returns cached `v` if non-empty; otherwise
  `Integer.toString(bytes.length + 20000, 16)`. In `HuaWoDiyWatchFaceViewModel.synData$1`
  the bytes are the temporary **preview PNG**, so a new ID is derived from PNG
  length, not a random/UUID source.
- `v` is set to the existing plate ID when editing a recent DIY face
  (`DialDiyFragment.r`); cleared to `""` when the background/font changes or
  `hasChangeBg` is set.
- `DiyWatchFaceInfo` fields: `plateId`, `bgBitmap`, `thumbBitmap`, `fontColorRes`,
  `plateData`, `sdVersion`, `dxWatchFaceStyle`. HuaWo uses only the first four.
- No watchface **name** is sent. `RecentDialPlate.dialPlateName` is locally
  `"custom"`; `DiyWatchFaceInfo` and `SimpleCustomWatchface` have no name field.
  `SetWatchfaceName` exists but is not called.
- `WatchFaceInfo` default factory sets `plateId = "254"`; IDs are parsed as
  hexadecimal (`Long.parseLong(plateId, 16)`).
Local bookkeeping: `DiyWatchFaceInfo` (transfer object), `WatchPlateBean`
(server metadata: `plateCode`, `plateFile`, `fileMd5`, `fileSize`),
`RecentDialPlate` (Room: projectNo, dialPlateId, type, name, icons, file, size,
updateTime, `OtherConfig`, styleType), `HuawoPushFileControl` (Sifli-only zip
cache).
Storage checks:
- App: none for LS18.
- SDK: `setCustomWatchface` validates images non-null, target sizes non-null,
  main image >= target, thumbnail <= main; **no free-space check**.
- `GetDeviceWatchfaceAvailableStorage` is in `wl.task` and is not called by
  Haylou Fun; it is a WL-family query, not the LS18 old-ops path.
- `GetOtaAddress` returning `null` is treated as **success without upload** by
  `CustomWatchfaceHandler$3`; the app then records a recent face. This is a
  false-success path, not a storage check.

## 4. Sent vs phone / rollback
Sent: widget configuration (Time/Date colors), 4-byte OTA address, 466x466
RGB555 main image, 264x264 RGB555 thumbnail, 8-byte CRC16/ID/`UFACE` footer,
OTA `Picture`.
Stays on phone: original/cropped photo, preview PNG, template assets and
`dial.bin`, `RecentDialPlate` row, current watchface ID observer. No bitmap is
read back from the watch.
Rollback:
- **Safest:** switch to a built-in face on the watch itself. No app-level call
  found in dumped classes to `switchWatchfaceForLS`, `switchWatchfaceBy`,
  `deleteWatchface`, `deleteWatchfaceByName`, or `setWatchfaceID`.
- SDK primitives exist but are unverified on LS18:
  `BluetoothSDK.switchWatchfaceForLS(long, BoolCallback)`,
  `switchWatchfaceBy(int, BoolCallback)`, `deleteWatchface(int, ...)`,
  `deleteWatchfaceByName(String, ...)`.
- Re-upload the same recent DIY face; if background/font are unchanged, `v`
  reuses the old plate ID.
- Deleting the local `RecentDialPlate` row, or
  `DiyWatchFaceViewModel.restoreDefaultPreview`, only changes phone state.

## 5. Confidence and unknowns
High: LS18 selects `HuaWoDiyWatchFaceViewModel`; DIY uses
`SetSimpleCustomWatchface` -> `setCustomWatchface` -> OTA `Picture`;
466x466/264x264 RGB555; online uses `SetOnlineWatchfaceForLS`; Sifli is
LS20/LS23 only; app does not call delete/switch for HuaWo.
Medium: new ID from preview PNG length; only the low byte is in the OTA footer;
`GetOtaAddress` null is treated as success without upload; watch auto-displays
the uploaded face on OTA success.
Unknown: number of custom slots; behavior on full/partial OTA; whether a failed
upload leaves a boot/black face; survival across unbind/reset/firmware update;
online zip contents (not unzipped/persisted); whether `switchWatchfaceForLS` or
`deleteWatchface` are accepted by LS18 firmware; whether the watch UI exposes
built-in face switching.

## 6. Risk assessment
- About **574 KB** over BLE OTA; interruption, disconnect or low battery can
  leave a partial face.
- No app-level storage/battery guard for LS18; null `GetOtaAddress` can produce
  a false success with no upload.
- ID from PNG length is collision-prone; a collision could reuse/overwrite a
  slot. Watch slot semantics are unknown.
- No app-level delete/switch for HuaWo; rollback depends on watch UI or
  unverified SDK commands.
- Do not redistribute vendor template artwork (`assets/dial/huawo/circle_466x466.zip`);
  generate an original 466x466/264x264 template.
- A guarded write test is defensible only on a disposable/test watch or with
  explicit consent, stable BLE, and a known on-watch rollback.

## 7. Safe test plan
1. Read-only: query current watchface ID, name, installed ID/name list, and
   version; record raw responses.
2. Record battery, firmware, projectNo (`LS18`), and visible `RecentDialPlate`.
3. Do not send `GetOtaAddress` in the first pass; its side effects are unproven.
4. Only with explicit approval: use a disposable LS18, battery >= 50%, stable
   BLE, no other BLE task, vendor app closed.
5. Upload one 466x466/264x264 face with a fixed known ID; log
   `onSetWidgetsSuccess`, `onWatchfaceImageOtaStart`, progress, `onSuccess`.
6. Verify the face is displayed and metadata changed.
7. Roll back by selecting a built-in face on the watch; do not loop SDK
   delete/switch commands.
8. Out of scope: firmware, OTA, factory reset, unbind, built-in artwork
   extraction.

## Open questions
- Does LS18 accept `switchWatchfaceForLS`/`deleteWatchface`, and what ID space?
- Does `null` `GetOtaAddress` mean no free slot, invalid ID, or transient error?
- Is only the low byte of the plate ID significant on the watch?
- Does OTA `Picture` auto-switch, or is a separate `SetWatchfaceID` required?
