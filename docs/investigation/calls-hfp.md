# Calls / HFP investigation

Date: 2026-12-13
Status: draft — static analysis + one host `dumpsys bluetooth_manager` read; not verified on the watch

## Scope

How Haylou Fun 4.0.10 delivers incoming-call alerts to the LS18, how accept/reject
work, and whether the app carries call audio or relies on the watch acting as a
classic Bluetooth HFP headset.

## Evidence sources

- APK: `C:\projeler\cse317-project\Haylou+Fun_V4.0.10_APKPure.apk`
- Manifest (prior extraction): no `InCallService` / `ConnectionService`; has
  `READ_PHONE_STATE`, `READ_CALL_LOG`, `CALL_PHONE`, `ANSWER_PHONE_CALLS`, `READ_CONTACTS`.
- DEX string counts (prior): InCallService 0, ConnectionService 0, BluetoothHeadset 10,
  BluetoothProfile 18, startBluetoothSco 1, stopBluetoothSco 1, setCommunicationDevice 0,
  MODE_IN_CALL 0, android/telecom 4, TelecomManager 5.
- Disassembly: `dexdump-haylou\classes3.txt`, `classes5.txt` (only 2 of 11 dex files;
  `MsgNotifyManager`, `rd.d`, `BtCallFragment` bodies are in undumped dexes).
- Decompiled: `WatchComService.java`, `MsgNotifyService.java`, `AppCompanionService.java`.
- Host `dumpsys bluetooth_manager` capture (2026-12-12); watch BLE MAC `13:D0:07:01:02:59`.
- `assets/device_list.json`: LS18 = deviceCode `02_97`, eigenvalue `0534C`.

## Findings

### 1. Incoming call → watch (alert)

**Trigger is the notification stream, not Telecom.**

- `MsgNotifyService.onNotificationPosted` → `rd.d.b(ts, sbn)`; `onNotificationRemoved`
  → `rd.d.d(sbn)`. The app-level `MsgNotifyManager` has `handleNotify`, a
  `Companion.mMsgTypeMap` (package → message type) and `sendPhoneCall`
  (`sendPhoneCall$1`, `$1$1`, `$1$3`, `$1$a`, `$1$b`).
  → call alerts are driven by the dialer/InCallUI notification, not by a phone-state
  receiver in the observable code. **Medium-high confidence** (bodies not in dumps).
- Bundled FitCloud/wearkit SDKs do contain `PhoneStateListener`s
  (`AbsPhoneStateListener.onCallStateChanged`, `InternalPhoneStateListener`), but those
  belong to other device families; no Haylou-path phone-state listener was found.

**Haylou BLE alert frame** (`com.yingsheng.protocol.business.watch.HaylouWatchControlHelper`):

- `updateMobCallStatus(boolean calling, String name)`:
  `calling=true` → `MsgType.CALL_IN`; `calling=false` → `MsgType.CALL_REJECT`;
  then `sendMsgToDevice(type, name, "")`.
- `sendMsgToDevice` builds `hj.w`, command id **0x00020019** (131097), fields
  `MsgType type`, `title`, `msg`, `extra`; title = caller name, msg empty.
  Exact payload TLV order is produced by the protocol writer and was **not** recovered.
- `MsgType`: `CALL_IN` = tag `"call_in"` (ordinal 0), `CALL_REJECT` = `"call_reject"`
  (ordinal 1), `MISSED_CALL` = `"missed_call"` (ordinal 2).
- Caller *number* is not included on the Haylou path (the `updateMobCallStatusPhone`
  variant is a base no-op; Haylou does not override it).
- `WatchConfig.isSupportBTCall` gates the feature per model; UI classes
  `BtCallFragment`, `PhoneSetFragment`, `IncomingCallFragment`,
  `DeviceCallSettingFragment` exist (settings flow).

**Older/vendor SDK path** (Huawo, used by other brands):

- `SocialType.IncomingCall` = 5, `OffCall` = 6, `NEW_INCOMINGCALL` = 126,
  `NEW_OUTCALL` = 127; `BluetoothSDK.pushMessage` → `PushMessage` builds
  type/time/title/content/phone TLVs (`buildTypeTlvWl`, `buildPhoneTlvFromRawWl`, …).
  Not proven active for LS18.

### 2. Who carries the audio

**The app does not carry call audio. It only prepares/uses classic HFP.**

- No `InCallService`, no `ConnectionService`, no `MODE_IN_CALL`, no
  `setCommunicationDevice` → the app cannot own or route a call.
- `BluetoothHeadset` use is profile plumbing only (`com.yingsheng.protocol.util.BTUtils`):
  - `connectProfileIfNecessary(Context, BluetoothDevice)`: `getProfileProxy(ctx, l, 1)`
    (1 = HEADSET), then reflection `BluetoothHeadset.connect(device)`, then a delayed
    `reconnectHfp` retry (10 s).
  - `connectHfp`: if `getConnectionState(device) != 2` (STATE_CONNECTED), reflectively
    call `connect`; logs "HFP … STATE_CONNECTED".
  - No `setPriority`, `getPriority`, `startVoiceCall`, `stopVoiceCall`,
    `acceptIncomingConnect`, `isAudioConnected`, or any audio-routing call in the dumps.
- Classic bond is explicitly created for the call feature:
  - `HaylouWatchControlHelper.createBond(BluetoothDevice)`:
    1. BLE switch command `SwitcherType.BtSwitch` via `hj.g1` **0x00020005**;
    2. wait; if `BTBondUtils.isBondDevice()` → `BTUtils.connectProfileIfNecessary()`;
    3. else `BTBondUtils.requestBond()`.
  - `BTBondUtils.requestBond`: hidden `BluetoothDevice.createBond(int transport)` with
    **transport = 1 (BR/EDR)**, fallback `createBond()`; `requestBySpp` exists for
    SPP-pairing models. WeaKit `BondHelper.createBond` does the same BR/EDR request.
  - The watch reports a separate classic address via `BtInfo.btMac` /
    `DeviceFwInfo.btMac` (protobuf `r_get_device_info_t.mBtMac`), so the BLE address
    is not necessarily the BR/EDR address.
- The only `startBluetoothSco` / `setBluetoothScoOn(true)` / `stopBluetoothSco` site is
  `g9.g` (`com.huawo.ai` recorder): log strings "在手表上说话" ("speak on the watch"),
  "startScoVoiceSource", plus an `ACTION=START`, `AUTO_STOP` recorder service.
  This is AI voice capture using the watch mic — **not** phone calls.
- ⇒ Call audio is the system HFP/SCO link between phone Telecom and the watch (HF).
  The app sends alerts, ensures HFP is connected, and can end the call; it never
  touches the audio stream. **High confidence.**

### 3. Watch → phone call actions

- **Hang up / reject:** SDK dispatch `qj.b.onTaskResultCallback` maps integer op **2**
  to `cj.c.g()`; `IDataHelper.g()` overrides it and calls
  `HangUpTelephonyUtil.endCall(Context)`:
  - API ≥ 28: `getSystemService("telecom")` → `TelecomManager` via a GMS compat shim;
    log string `"telecomManager.endCall() finish"`.
  - fallback: reflection `ITelephony.endCall()`; `killCall()`; async
    `Runtime.exec("input keyevent 6")` (`HangUpTelephonyUtil.disconnectCall`).
  - **No answer API** in the analyzed code: no `acceptRingingCall`,
    `answerRingingCall`, or `BluetoothHeadset.startVoiceCall`.
- **Huawo SDK parser** (command-byte dispatch in `DataManager`, classes3):
  - `0xD2` → `LookingForPhoneCallback.onLookingFor/onStopLookingFor` (find phone);
  - `0xDC` → `RingOffCallback.onSuccess()` (stop ringing);
  - `0xDD` → `RingOffWithMessageCallback.onSuccess(smsContact, message)` (stop ringing
    + SMS reply). Could cover "reject with quick reply", but the app-side consumers are
    in undumped dexes — **unverified**.
- No BLE "answer" command exists in `HaylouWatchControlHelper` (only `updateMobCallStatus`).

### 4. Host dumpsys evidence (2026-12-12)

- Watch is BLE-connected (`BLE-CONNECTED … 02:59 HAYLOU So`), not classic-connected.
- `Bonded devices[Enhance]` contains only `12:11:9E:08:A7:42` (X8) and
  `64:8F:DB:93:49:62` (Redmi Buds 6) — **no watch classic bond**.
- Bond attempt at 13:51:55 for `…02:59` requested `transport:BT_TRANSPORT_AUTO`;
  stack chose `BT_TRANSPORT_LE`, SMP numeric-comparison failed
  (`SMP_NUMERIC_COMPAR_FAIL`, then `SMP_REPEATED_ATTEMPTS`), cancelled 13:51:59,
  `bond_state:0` (NONE).
- Profile metadata for `…02:59`: all policies `-1`, `isActiveHfpDevice=false`.
  Redmi Buds 6 has A2DP/HEADSET=100, `is_active_hfp=false`.
- Caveat: classic profile policy is keyed by BR/EDR address; if the watch's classic
  address differs, this dump cannot prove HFP never existed. But the bonded-device
  list has no watch entry at all, so **at capture the watch was not usable as an HFP
  headset**. The call feature was not provisioned.

## What OpenSolar can safely implement

1. **Call alerts (safe):** map incoming-call notifications in the existing
   NotificationListenerService (dialer / InCallUI packages), use the notification
   title as caller name, and optionally send the LS18-family `call_in` /
   `call_reject` frames. Treat the frame as model-gated and verify on-watch before
   enabling by default. Never include call audio.
2. **Accept / reject by app (possible, phone-side only):**
   `TelecomManager.acceptRingingCall()` and `TelecomManager.endCall()` with
   `ANSWER_PHONE_CALLS` (26+ / 28+), wrapped in `SecurityException` handling.
   This answers/ends the *phone* call; the audio route remains whatever the system
   chose (earpiece/speaker/HFP). No `input keyevent` or `ITelephony` hacks.
3. **HFP:** do not implement in v2.1. Rely on the user pairing the watch via system
   Bluetooth ("Phone audio") or Haylou Fun's own BT-call setup. Implementing
   BR/EDR bond + `BluetoothHeadset` proxy in OpenSolar needs the classic MAC from
   device info, privileged reflection and model-specific handling; high risk, no
   audio guarantee.
4. **Do not promise** "answer/talk through the watch" from the app. That only works
   when the watch is bonded and connected as an HFP headset, and then it is the
   phone's Bluetooth stack (not OpenSolar) carrying the audio.

## Confidence and unknowns

| Claim | Confidence |
|---|---|
| App carries no call audio (no InCall/Connection service, no call routing) | High |
| App sends BLE call alerts (`hj.w` 0x00020019, `call_in`/`call_reject`) | High (code); model path medium |
| App creates BR/EDR bond + HFP connect for BT-call models | High (code) |
| Incoming-call trigger is the notification listener | Medium-high |
| Watch→phone hang-up via BLE → `TelecomManager.endCall` | Medium-high |
| Watch can *answer* via BLE | Refuted (no API/command found) |
| LS18 uses the Haylou `call_in` path (not Huawo `SocialType`) | Medium — shared helper, model map not verified |
| `RingOffWithMessage` 0xDD is call-reject-with-SMS | Unknown |
| Classic address of the watch differs from BLE MAC 02:59 | Unknown — app reads a separate `btMac` |

Missing: `MsgNotifyManager`, `rd.d`, `BtCallFragment`, `DeviceCallSettingFragment`,
`PhoneSetFragment` bodies (dex 4/6–11) and a live HFP capture; `WatchComService` decompile is partial.

## Safe test plan (no phone/watch commands)

1. Phone **Settings → Bluetooth**: note every watch entry (LE and/or classic) and any
   **"Phone audio" / "Calls"** toggle or headset icon; record the classic address if shown.
2. In **Haylou Fun → device → call / phone settings** (`BtCallFragment` /
   `PhoneSetFragment` / "Incoming call"): note whether "Bluetooth call" (or similar)
   is on. If off, note it; enabling it (optional) may show a second pairing prompt —
   record the address it pairs to. Do not unpair anything.
3. From a second phone, call the user's phone. Observe: does the watch ring, does it
   show the caller name, does it show Answer/Reject buttons?
4. Answer on the watch and talk. Record whether audio is in the watch speaker/mic or
   the phone; check Settings → Bluetooth for an active headset/HFP connection.
5. Reject on the watch; confirm the phone stops ringing (this exercises HFP AT+CHUP or
   the BLE hang-up → `endCall` path).
6. **Settings → Apps → Haylou Fun → Force stop** (do not disable Bluetooth, do not
   unpair). Repeat steps 3–5. If the watch still rings/answers/talks, the path is
   system HFP; if it no longer rings, the app supplies the alert; if it rings but
   cannot answer, HFP is not set up.
7. Re-open Haylou Fun. Rollback: force-stop only; no pairing or watch state was changed.

## Open questions

1. Does the watch currently appear under **Phone audio** (classic HFP) in Bluetooth
   settings, and is it connected? What classic MAC does it use?
2. Does answering/talking through the watch work with Haylou Fun force-stopped?
3. Does Haylou Fun's call setting create a second (classic) bond, or does it only send
   BLE alerts on this firmware?
4. Does the LS18 expose `BtSwitch` / accept `call_in`/`call_reject` (0x00020019), or
   does it use the Huawo `SocialType` path? Is watch reject HFP AT+CHUP, BLE `cj.c.g()`, or both?
