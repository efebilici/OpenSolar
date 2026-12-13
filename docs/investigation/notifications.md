# Notification forwarding investigation

Date: 2026-12-13 · Status: draft (static analysis complete; no watch verification)
## Scope
How Haylou Fun 4.0.10 pushes an Android notification to the LS18, how app types
and per-app switches map to the watch, and what state can be read/restored.
## Evidence sources
- APK `Haylou+Fun_V4.0.10_APKPure.apk` (`com.yingsheng.hayloufun`, 273,
  `V4.0.10`); resources `watch_msg_notify03` = `0x7f130bf3` (ignored SMS
  packages) and `0x7f13028d` = `device_error_notify_title` = "in progress".
- Decompiled SDK: `PushMessage`, `SocialMessage`, `SocialType`, `SocialApp`,
  `GetSocialApps`, `GetSocialAppSwitches`, `SetSocialAppSwitch(es)`,
  `SetAppStatus`, `SetTask`, `GetTask`, `MsgNotifyService`, `WatchComService`;
  OpenSolar `RawProtocol`.
- DEX structural dump (`classes3`/`classes5`, targeted `classes4` via
  `dexdump`): `MsgNotifyManager`, `HuaWoWatchControlHelper`,
  `FeatureSwitchType`, `SetFeatureSwitch(es)`, `BleManager`, `SplitWriter`,
  `CommonAppPackage`.
- Hello Haylou LS18 profile (`m4.HAYLOU_SOLAR_PRO`, `v3`) only corroborates limits.

## Findings
### Protocol
LS18 uses the Huawo byte protocol (service `0x6006`, write `0x8001`, notify
`0x8002`/`0x8004`), not the `7E 6D` protobuf stack.
`HuaWoWatchControlHelper.initBleParams` branches on project `LS16`/`LS18` and
calls the Huawo SDK.

`PushMessage.sendBytes()` builds one logical frame:

```
6F 79 71 <bodyLen LE16> <body...> 8F
body: <innerLen LE16> <id LE32> 00
      TLV 01 len=0002 <type:1>; TLV 02 len=0001+T <title UTF-8>
      [TLV 05 len=0001+P <phone UTF-8>]   // type 5/126 only
      TLV 03 len=0001+C <content UTF-8>; TLV 04 len=0010 "yyyyMMddTHHmmss"
```
TLV header is `[valueLen+1 LE16][tag][value]`; integers are little-endian
(`BytesUtils.intToBytes`). Time is 15 ASCII bytes in phone-local time.
Title/content are UTF-8 cut on a character boundary. Order is fixed: type, title,
phone, content, time. One frame per message; no sequence or chunk index.

Limits (`sendBytesLegacy`, used by Haylou Fun's `pushMessage(msg, callback)`):
title 90 UTF-8 bytes; content 357 UTF-8 bytes when no caller cap is given; phone
only for type 5/126 (64 bytes under `cmdTotalLenLimit`); max frame ≈ 488 bytes
(≈ 555 with phone). `pushShortMessage` (deprecated) passes 205;
`pushMessage(msg, max, cb)` uses `max` as a whole-command cap
(`sendBytesWithCmdTotalLimit`). Hello Haylou's LS18 profile declares text 237
bytes/237 chars, sender 90 bytes/50 chars, title 20 chars: treat 237 bytes as the
safe LS18 content budget and 90 bytes as the title budget.

Chunking: `BleManager.write` sends data longer than `splitWriteNum` (default
`DEFAULT_WRITE_DATA_SPLIT_COUNT = 20`) through `SplitWriter`, which splits it
into 20-byte BLE writes and sends them serially. OpenSolar writes whole frames
(MTU 247): keep the frame ≤ 244 bytes or replicate the 20-byte chunking.

Ack: `SetTask.parse` expects an 8-byte reply with byte[5] equal to the command's
second byte (`0x79`) and byte[6] the result (`0 == success`); wait for it before
the next message. Message id: `MsgNotifyManager` increments a counter and wraps
it modulo 65535, so ids are 1..65534 then 0; avoid 0. `SocialMessage.equals`
(SDK) may also suppress duplicates by id/title/time.
### App-type mapping and switches
`MsgNotifyManager$Companion$mMsgTypeMap$1` is a ~190-entry `HashMap<String,
MsgType>` from package to watch type (`com.whatsapp`→`WHATSAPP`,
`com.tencent.mm`→`WECHAT`, `org.telegram.messenger`→`TELEGRAM`,
`com.google.android.gm`→`GMAIL`, calendar→`CALENDAR`, `com.slack`→`Slack`).
Unmapped packages fall back to `MsgType.OTHER`; the default SMS package is
forced to `MsgType.SMS`.

`HuaWoWatchControlHelper.sendMsgToDevice(MsgType, content, title)` converts
`MsgType` to `SocialType` via a generated switch, builds `SocialMessage(type,
now, content, title)`, and calls `BluetoothSDK.pushMessage`. The switch bodies
contain the same-named social types; representative pairs:

| Android app | SocialType (watch byte) |
|---|---|
| SMS / Email / Calendar | SMS(1) / Email(3) / Calendar(4) |
| WeChat / WhatsApp / QQ | Wechat(7) / Whatsapp(10) / QQ(11) |
| Facebook / Messenger / Instagram | 12 / 15 / 16 |
| Twitter / LinkedIn / Line | 17 / 18 / 20 |
| Skype / Telegram / Slack | 21 / 26 / 33 |
| Gmail / Outlook / Youtube | 14 / 57 / 37 |
| Other (fallback) / Custom / Unknown | 49 / 128 / 255 |

The `SocialType` enum is authoritative (0–231 plus 126/127 calls, 128 Custom,
255 Unknown); the exact switch permutation was not decoded, but the name
correspondence is direct.

Per-app enable state exists in two independent places:
1. Phone DB: `MsgNotifyTable.enable` (global), `.items`
   (`MsgNotifyAppItem.packageName`, `.open`), `.othersOpen`.
   `MsgNotifyManager.q(mac)` drops packages not marked `TRUE` (downloads excepted).
2. Watch: a 256-bit bitmap (`GetSocialAppSwitches`/`SetSocialAppSwitches`).
   Haylou Fun also writes `SocialAppSwitch(SocialType.Other, false)` on every
   `initBleParams`; do not blindly copy that write.

The phone allowlist is the primary gate in 4.0.10; watch-side bitmap gating is
not proven.

Commands:

| Operation | Frame |
|---|---|
| read supported app types | `6F 9E 70 01 00 01 8F` |
| read 256-bit app switches | `6F 9E 70 01 00 00 8F` |
| write all app switches | `6F 9E 71 22 00 00 00 <32-byte bitmap> 8F` |
| write one app switch | `6F 9E 71 05 00 00 01 02 <type> <on> 8F` |
| read feature switches | `6F 90 70 01 00 00 8F` |
| write feature switches | `6F 90 71 05 00 00 <bitmap LE32> 8F` |
| read one feature switch | `6F 90 70 01 00 <type> 8F` |

Bitmap index is the `SocialType` value: bit `type % 8` of byte `type / 8`.
`GetSocialApps` returns one byte per supported type; `GetSocialAppSwitches`
returns 32 bitmap bytes (business bytes start at frame index 5, excluding `8F`).
Bulk writes take 256 `SocialAppSwitch` entries and pad missing indexes to false;
always send all 256.

`SetSocialAppSwitch` (single) has an unexplained `00 01 02` prefix and a length
field of 5; its semantics are unproven. Prefer the bulk 32-byte write.
### Persistent settings and readback / rollback
- 32-byte social bitmap: read `6F 9E 70 01 00 00 8F`; restore by writing the
  saved 32 bytes (never toggle individual bits).
- 32-bit feature bitmap: `MessageRemind = 6`, `SocialRemind = 7`,
  `CallsRemind = 4`, `MissedCallsRemind = 5`, `EmailRemind = 8`,
  `CalendarRemind = 9`. Read `6F 90 70 01 00 00 8F`; restore
  `6F 90 71 05 00 00 <saved LE32> 8F`.
- `GetSocialApps` is a read-only supported-type query; use it to avoid sending
  a type the watch rejects.

No separate "notifications on" write appears in the 4.0.10 send path; the phone
DB `enable` flag is checked instead. `SetAppStatus` (`6F D6 80 03 00 01 01
<0|1> 8F`; `Background=0`, `Foreground=1`) exists but is not required for
display as far as this analysis shows. Rollback: save both bitmaps before any
write, write the saved values afterwards, read both back, compare. Never use
unbind/reset/firmware commands for rollback.
### Android notification filtering
Active path: `MsgNotifyService` delegates to `rd.d`, implemented by
`MsgNotifyManager`; the legacy branch is only a fallback.
`MsgNotifyManager.b(J, StatusBarNotification)`:
- drops null/own package and notifications where both `android.title` and
  `android.text` are empty; reads only those two extras (not `android.bigText`);
- substitutes the app label for a missing title/text;
- drops packages containing `shadowsocksr`;
- drops store/update notifications by exact `Notification.flags` values for
  `com.android.vending`, `com.vivo.browser`, `com.bbk.appstore`,
  `com.tencent.android.qqdownloader`, `com.sec.android.app.samsungapps`,
  `com.android.chrome`, `com.android.providers.downloads`, and the default SMS
  package (flags 96/98);
- filters Samsung app-store notifications whose channel id contains `download`;
- drops titles containing localized `device_error_notify_title` ("in progress");
- deduplicates identical package+title+content within 10 s (default SMS) or 50 s
  (others); applies the phone DB enable/allowlist.

No explicit OTP, group-summary, category, or `FLAG_ONGOING_EVENT` check is
visible; ongoing/progress items are filtered only by the flag checks and the
"in progress" title. The legacy branch additionally skips its own package,
Xiaomi/Redmi SMS without `android.bigText`, `watch_msg_notify03` packages
(standard SMS apps), its default SMS package, empty content, and repeats.
## Confidence and unknowns
High (static code, exact bytes): frame layout, tags/order, LE encoding,
`yyyyMMddTHHmmss`, 90/357 caps, id range and ack shape; 20-byte chunking; social
bitmap read/write and 32-byte layout; feature-switch values/commands;
`MsgNotifyManager` filtering and the phone allowlist.

Medium: LS18 display budget 237 bytes (Hello Haylou profile, not Haylou Fun's
send path); watch bitmap gating display (phone allowlist is proven); feature
bits gating display (bits proven, enforcement not); same-name MsgType→SocialType
mapping (permutation not decoded); `Other(49)` as a usable generic type.
Unknown: whether `SetSocialApps` icon upload is required before a type renders;
whether the `Notification.flags` equality checks are intentional; group/OTP
handling beyond the checks above; single-switch semantics; LS18 behavior over
237 bytes.
## Safe test plan
One app, one notification, read-only first.

1. Connect and save: social bitmap (`6F 9E 70 01 00 00 8F`), supported types
   (`6F 9E 70 01 00 01 8F`), feature bitmap (`6F 90 70 01 00 00 8F`). Read the
   phone's default SMS package locally; do not change it.
2. Pick an already-enabled `SocialType` from the bitmap (prefer SMS=1, then
   WhatsApp=10, then any set bit). Write nothing yet.
3. Push one message with that type: unique title/content, current local time,
   id 1. Send 20-byte chunks if the frame exceeds 244 bytes; wait for the
   8-byte ack (`byte[5]=0x79`, `byte[6]=0`); observe the watch.
4. If nothing appears and feature bit 6 or 7 is clear, write the feature bitmap
   with only the needed bit(s) added, retest, then restore the saved feature
   bitmap and verify by readback.
5. Only if still nothing, write the saved social bitmap with the chosen bit set,
   retest, then restore the saved 32 bytes and verify; remove the phone-side test
   notification afterwards.

Rollback: write back the exact saved social and feature bitmaps, read both back,
compare. No unbind, reset, OTA, or firmware commands.
## Open questions
- Does the watch enforce the per-app bitmap, or is it only UI/icon state?
- Is `Other(49)` a usable generic type, or are `Custom(128)`/`Unknown(255)` better?
- Are `MessageRemind`/`SocialRemind` required, and on by default on a fresh LS18?
- Is an icon upload (`SetSocialApps` OTA path) required for a type to appear?
- What is the real LS18 display truncation point (237 vs 357 bytes)?
- Is single-app `SetSocialAppSwitch` ever needed, or is the bulk bitmap the only
  safe write?
