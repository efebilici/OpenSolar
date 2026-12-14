# Watchface / wallpaper export investigation

Date: 2026-12-14
Status: static SDK analysis; no watch writes and no image extraction attempted

## Question

Can OpenSolar export the watch's current wallpaper/watchface image to the phone?

## Short answer

**Not the image over BLE.** The LS18 vendor SDK exposes watchface *metadata*
and watchface *upload/switch/delete* commands, but no command that reads the
current watchface bitmap back from the watch. The image is either:

- a built-in watchface stored in the watch firmware, or
- a custom/online watchface uploaded from the phone as a package.

The vendor app can *show* a preview because it has the source image/package on
the phone (or in its own cache); it does not download the rendered watchface
from the watch.

**What is possible:** read-only metadata export of the current watchface ID,
name, installed ID/name list, and watchface version. That is text data, not the
wallpaper image.

## Evidence

### Read-only metadata operations

From `com.huawo.sdk.bluetoothsdk` (classes3.dex, bytecode-verified):

| Operation | Request frame | Response parsing |
|---|---|---|
| Current watchface ID | `6F 0F 70 01 00 02 8F` | TLV type `2` → long ID |
| Installed watchface IDs | `6F 1E 70 01 00 00 8F` | 4-byte little-endian IDs |
| Current watchface name | `6F 11 70 01 00 01 8F` | TLV type `0` → UTF-8 |
| Installed watchface names | `6F 11 70 01 00 00 8F` | TLV type `0`, first byte dropped, UTF-8 |
| Watchface version | `6F 41 70 01 00 0A 8F` | TLV type `10` → int |

These are used by Haylou Fun during LS16/LS18 initialization
(`getCurrentWatchfaceIDForLS`) and are safe to query. They do not return bitmap
data.

### Write/set/delete operations (not export)

The SDK also contains `SetWatchfaceID`, `SetWatchfaceName`, `SwitchWatchface`,
`DeleteWatchface`, `DeleteWatchfaceByName`, `SetCustomWatchface`,
`SetNewCustomWatchface`, `SetOnlineWatchfaceForLS`, `SetSimpleCustomWatchface`,
`SetAiWatchfaceResult`, and the Sifli watchface **push** protocol
(`SifliPushFileModule`, `SifliWatchfaceFileDataRequest`, etc.). All of these
send or change watchface files; none request the watch to send a watchface image
back.

### Image sizes and source

- `SetSimpleCustomWatchface` in Haylou Fun uses a **466×466** background and a
  **264×264** thumbnail. These are source images selected/created on the phone.
- `SetOnlineWatchfaceForLS` receives a `byte[]` package (the vendor app caches
  the package/zip locally before pushing).
- Built-in watchfaces live in the watch firmware; extracting them would require
  firmware access, which OpenSolar excludes for safety and copyright reasons.

### Vendor app cache

Haylou Fun has `RecentDialPlate`, `WatchFaceInfo`, `WatchPlateBean`, and DIY
watchface view models. These may cache previews or source packages in the
vendor app's private storage, but OpenSolar cannot read another app's private
data and does not bundle vendor artwork.

## Safe test plan (read-only)

1. Send the five metadata queries above while the watch is connected.
2. Record the raw responses in the debug log; no watch settings are changed.
3. Parse and export the current watchface ID/name/list/version as JSON or text.
4. Do **not** send any Set/Switch/Delete watchface command. Do not attempt a
   firmware read or dump.

## Recommendation

- If the goal is a **digital copy of the image**, OpenSolar cannot provide it
  from the watch. Use the original photo/custom watchface source in the phone's
  gallery or the vendor app's preview/export if it offers one.
- If the goal is to identify/back up the **watchface metadata**, add a read-only
  "Watchface info" query and export.
- Firmware extraction or reverse-engineering the built-in watchface assets is
  out of scope and carries the same firmware/copyright risks as OTA work.

## Open questions

- Does the LS18 respond to the name/list/version queries, or only the current ID
  query used at initialization?
- Does the vendor app expose a user-facing "save preview" action for online or
  DIY watchfaces?
- Are custom watchface packages stored in a shared/exportable location on any
  supported Android version?
