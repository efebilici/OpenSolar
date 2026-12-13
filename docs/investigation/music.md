# Music investigation

Date: 2026-12-13
Status: draft (SDK-level verified; not yet verified on LS18)

## Scope
Current-track title + play state to the watch, watch→phone play/pause/prev/next,
whether `SetMusicVolumn` is required, and whether the music-storage ops are
control or file transfer. Volume control is **out of scope** for v2.1.

## Evidence sources
- APK: `C:\projeler\cse317-project\Haylou+Fun_V4.0.10_APKPure.apk`
- JADX (partial): `...\decompiled\haylou-target\sources\com\huawo\sdk\bluetoothsdk\`
  - `interfaces\ops\SetDeviceMusicInfo.java`, `SetMusicState.java`,
    `SetMusicVolumn.java`, `GetMusicAvailableStorage.java`, `GetMusicIdleStorage.java`
  - `interfaces\ops\models\DeviceMusicInfo.java`, `MusicState.java`
  - `interfaces\ops\models\inners\ValueUnit.java`, `interfaces\utils\BytesUtils.java`
  - `BluetoothSDK.java` (public API), `interfaces\task\DataManager.java` (dispatch)
- DEX disassembly (classes missing from JADX): `...\dexdump-haylou\classes3.txt`
  - `interfaces\event\MusicOperation` (values + `valueOf(int)` switch)
  - `interfaces\callback\MusicEventCallback`, `FeatureSwitchType`, `DataParser`, `DeviceRegistry`
  - `...\classes5.txt`: `constants\HaylouWatchBleUUIDs`, `com\yingsheng\protocol\util\MusicControl`
- LS18 transport already verified in `docs/protocol-notes.md` (0x6006/8001, 6F..8F frames).
- Not available: `VoidTask`/`GetTask` base classes, Haylou Fun's media-session bridge
  (only SDK-side code was extracted).

## Findings

### Protocol
Frame envelope (same as the verified LS18 transport). `DataParser.parse` requires
`data[0]=0x6F`, `data[last]=0x8F`, `len = LE16(data[3..4])`, `data.length == len+6`,
`cmd = data[1]`, `type = data[2]`, payload = `data[5 .. 5+len)`.

**Phone → watch metadata — `SetDeviceMusicInfo`** (`BluetoothSDK.setDeviceMusicInfo`):
```
6F D0 80 <len LE16> 03 <TLV...> 8F        len = 1 + TLV bytes
```
TLVs (`ValueUnit.dataFrom` = `<type> <len> <data>`):
| Type | Len | Meaning | Encoding |
|---|---|---|---|
| `00` | 1 | state | 0 = Playing, 1 = Pause |
| `01` | n | title | UTF-8, truncated to max **252 bytes** (raw byte cut, may split a codepoint) |
| `02` | 1 | volume | 0–255, always emitted (`intToBytes(vol,1)`) |
| `03` | 4 | duration | LE32 |
| `04` | 4 | position | LE32 |

- `MusicState.None` sends only TLV `FF 00` (type 255, len 0) → `6F D0 80 03 00 03 FF 00 8F`.
- If `state` is null (not `None`), the state TLV is omitted; volume/duration/position
  are still emitted.
- **No album art** and no artist/album fields — `DeviceMusicInfo` has only
  `state, name, volumn, duration, position`.
- `BytesUtils.intToBytes/longToBytes` are little-endian; a >255 title is impossible
  only via the 252-byte cap above.
- Max frame with a 252-byte title = 279 bytes (`27 + titleLen`), above a 247 MTU;
  keep titles ≤ ~200 bytes or chunk the write.
- Duration/position unit is **not stated by the SDK**. Milliseconds is the working
  hypothesis (test below); the SDK only guarantees 4-byte LE.

**Phone → watch legacy state — `SetMusicState`** (`BluetoothSDK.setMusicState`):
```
6F D0 80 <len LE16> <state> <title UTF-8...> 8F   len = 1 + titleLen
state: 00 Playing, 01 Pause; None -> 6F D0 80 01 00 FF 8F
```
No duration/position/volume; title is not capped by the SDK (uint16 length).

**Watch → phone events** — `DataManager.receiveDeviceData`, `cmd == 0xD0`:
`type == 0x70` → `MusicOperation.Enter`; otherwise `payload[0]` is the op code
(via `MusicOperation.valueOf(int)`, a real static method beside the enum's
`valueOf(String)`):
| payload[0] | Callback | Dispatch |
|---|---|---|
| 0 | `onPlay` | `MusicEventCallback` |
| 1 | `onPause` | `MusicEventCallback` |
| 2 | `onPrev` | `MusicEventCallback` |
| 3 | `onNext` | `MusicEventCallback` |
| 4 | `onVolumnChanged(payload[1])` | volume set |
| 5 | `onVolumnIncrease` | volume up |
| 6 | `onVolumnDecrease` | volume down |
| 0xFF / other | `onEnter` | music screen opened |

Examples (inbound, len = payload size):
```
6F D0 80 01 00 03 8F   -> Next
6F D0 80 01 00 00 8F   -> Play
6F D0 80 02 00 04 32 8F -> volume=50 (payload[1])
6F D0 70 00 00 8F      -> Enter (type=0x70, payload presumed empty; medium confidence)
```
`onEnter` exists because the watch tells the phone when its music screen opens;
the SDK does not auto-send metadata, the app pushes it.

**Volume — `SetMusicVolumn`** (`BluetoothSDK.setMusicVolumn`):
```
6F D0 80 02 00 02 <vol> 8F
```
- It is a separate op, **not required** to send metadata/state.
- But `SetDeviceMusicInfo` always emits TLV `02 01 <vol>`. The watch firmware may
  expect that unit; send a constant (0 or the phone stream volume).
- Verdict: do **not** implement volume control; keep the TLV with a fixed value.

**Storage ops — file transfer, out of scope.**
- `GetMusicAvailableStorage`: `6F 41 80 02 00 03 0D 8F` → TLV type 3 = KB free,
  type 13 = total KB.
- `GetMusicIdleStorage`: `6F 41 80 01 00 03 8F` → TLV type 3 = KB free.
- `addDeviceMusicStorageChangedListener` is a push for on-watch MP3 storage;
  device-info TLV 18 (8 bytes) also carries total/idle storage.
- These describe files stored **on the watch**, not playback control. No role in
  v2.1.

**Enable flag / readback.** The huawo SDK has **no music switch**:
`FeatureSwitchType` has 31 entries (`AntiLost` … `Unknown`) and none is music.
There is also no "get music state" op — control state is event-only, and title
state is write-only. Haylou Fun's other stack exposes watch menu config
(`MenuBean`, `setWatchMenuOrder`, `readWatchMenu`), so the music screen is most
likely a watch-menu item, not a huawo setting. Unknown whether LS18 requires it.

### App / Android behavior
- Haylou Fun reads the phone media session and logs
  `D/MusicControl ... state ====> …` (observed in `hayloufun-logcat.txt`).
- Watch transport keys are executed **locally** by
  `com.yingsheng.protocol.util.MusicControl.doControl(int)`: it dispatches
  `AudioManager.dispatchMediaKeyEvent` with keycodes 87/88/126/127
  (next/previous/play/pause) and also broadcasts
  `com.android.music.musicservicecommand`.
- `DeviceRegistry` maps `Watch151 → "LS18"`; LS18 is grouped with LS16/LS20/LS23
  in model predicates (obfuscated `com.liesheng.haylou.manager.a`), i.e. it has
  model-specific branches that we cannot fully read from the partial extract.
- Parallel stack warning: the APK also ships `com.yingsheng.protocol`
  (`HaylouWatchControlHelper.updateMusic(MusicInfo, VolumeInfo)` -> `k1`/`o0`/`p0`
  command classes). These classes were not extracted, so their payload cannot be
  compared here. The huawo classes are the ones whose semantics match the
  verified LS18 traffic, but it is **not proven** which encoder Haylou Fun uses
  for LS18.

### Confidence and unknowns
High (bytecode-level):
- envelope, `0xD0` command, `0x03` TLV sub-command, TLV types/encodings, LE32
- 252-byte title cap, no album art, no artist/album
- transport op-code table and `MusicEventCallback` names
- volume is a separate op and is also a mandatory TLV in the metadata encoder
- storage ops are transfer support, not control

Medium:
- LS18 firmware accepts the TLV form (vs the legacy `SetMusicState` form)
- inbound key events use `type=0x80`; `Enter` may carry a payload
- duration/position in milliseconds
- volume TLV must be present (the SDK always sends it)

Unknown:
- which encoder (huawo `SetDeviceMusicInfo` vs yingsheng `updateMusic`) the
  official app uses for LS18
- whether the watch music screen must be enabled in a menu/setting first
- whether the watch needs periodic position updates or only on state change
- whether volume 0 mutes or just displays 0

## Safe test plan
1. Connect with the existing OpenSolar session (0x6006/8001). Open the watch's
   music screen manually.
2. **One metadata frame** (Playing, `OpenSolar`, 0 ms / 180000 ms, vol 50):
   ```
   6F D0 80 1E 00 03 00 01 00 01 09 4F 70 65 6E 53 6F 6C 61 72
   02 01 32 03 04 20 BF 02 00 04 04 00 00 00 00 8F
   ```
   Expect the title and 00:00/03:00 on the watch. If nothing appears, send the
   legacy form once: `6F D0 80 0A 00 00 4F 70 65 6E 53 6F 6C 61 72 8F`.
   If still nothing, stop and record the raw frames.
3. **One transport test**: with media playing, press Next once on the watch.
   Log every `6F D0 ..` frame on 8002/8004; expect
   `6F D0 80 01 00 03 8F`. Then map it to `MediaSession.skipToNext()`. Try
   Play/Pause only if Next produced no frame.
4. Do not send `SetMusicVolumn`, storage queries, or any file-transfer frame.
   Do not press reset/unbind/OTA.
Rollback: send the clear frame `6F D0 80 03 00 03 FF 00 8F`, leave the watch
music screen, and stop pushing. No persistent setting is changed by these frames.

## Open questions
- Does Haylou Fun for LS18 send `D0 80 03` TLVs or the yingsheng `k1/o0/p0` payload?
- Are duration/position in ms or s? (One watch-screen check settles it.)
- Is TLV type 2 required on LS18, and what range does it accept?
- Does the watch music screen need a menu entry, and is there a readback?
