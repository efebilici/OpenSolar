# v2.1 investigation reports

This folder contains read-only research on **Haylou Fun 4.0.10** and the
Huawo SDK, used to plan OpenSolar v2.1 companion features:

- foreground BLE service
- notification forwarding
- call alerts / accept-reject (audio is expected to be system HFP/SCO)
- music metadata and transport controls

## Rules

- **Read-only:** no phone or watch commands, no installs, no pairing changes,
  no firmware/OTA/factory-reset/unbind experiments.
- Do not copy vendor code into reports. Cite class and method names and
  summarize behavior.
- Mark confidence and unknowns explicitly. A plausible guess is not a protocol
  fact.
- Each report ends with a **safe test plan** (one action at a time, with a
  rollback) and the exact evidence used.

## Reports

| File | Scope |
|---|---|
| `notifications.md` | `PushMessage`, `SocialMessage`, app switches, app-type mapping, message limits |
| `calls-hfp.md` | call alerts, accept/reject, Telecom/BluetoothHeadset/SCO, HFP vs app audio |
| `music.md` | `SetDeviceMusicInfo`, `SetMusicState`, event transport, media sessions |
| `companion-service.md` | `WatchComService`, `MsgNotifyService`, foreground lifecycle, event dispatch |
| `v2.1-synthesis.md` | merged protocol matrix, LS18 stack resolution, revised milestones and test sequence |
| `watchface-export.md` | watchface metadata vs image export; evidence and limitations |
| `watchface-import-flow.md` | LS18 DIY/online watchface UI flow, package dimensions and ID generation |
| `watchface-import-huawo.md` | Huawo watchface write frames, OTA picture transfer, failure behavior |
| `watchface-import-sifli.md` | Sifli push protocol/package format; LS20/LS23 only, not LS18 |
| `watchface-import-risk.md` | read-only preflight, rollback evidence and NO-GO decision |
| `sports-protocol.md` | recorded-workout history frames, V1/V2/legacy paths, counts and multi-frame rules |
| `sports-models.md` | workout models, LEB128 key maps, units, `WorkoutType` enum |
| `sports-app-flow.md` | Haylou Fun workout sync, Room storage, list/detail UI |
| `sports-ls18.md` | LS18 routing, exact frames, read-only test plan, Room/UI proposal |
| `sports-synthesis.md` | feasibility verdict, protocol matrix and v2.2 implementation plan |

## Report template

```markdown
# <Feature> investigation

Date:
Status: draft / verified-on-watch / blocked

## Scope
## Evidence sources
- APK / manifest path:
- decompiled classes:
- DEX strings / dumpsys:

## Findings
### Protocol
- command bytes / models / limits:
- readback + rollback:
### App / Android behavior
### Confidence and unknowns

## Safe test plan
1. ...
Rollback: ...

## Open questions
```

## Current shared evidence

- Haylou Fun manifest includes `MsgNotifyService` (NotificationListenerService)
  and `WatchComService` (foreground, `connectedDevice`), plus call permissions.
- No `InCallService`/`ConnectionService` strings in the APK; references exist
  for `BluetoothHeadset`, `BluetoothProfile`, `startBluetoothSco`,
  `stopBluetoothSco` and `TelecomManager`. This points to system HFP/SCO for
  call audio and app-side call alerts/actions.
- The LS18 model config in Hello Haylou exposes music-state/volume flags.
- OpenSolar v2.0.0 is released; v2.1 must keep **no INTERNET permission**.
