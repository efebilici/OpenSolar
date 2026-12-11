"""Read-only BLE discovery for the Haylou Solar Pro (LS18).

Usage:
    uv run python scripts/scan_gatt.py              # scan only
    uv run python scripts/scan_gatt.py --dump       # connect and dump GATT
    uv run python scripts/scan_gatt.py --dump AA:BB:CC:DD:EE:FF
    uv run python scripts/scan_gatt.py --listen AA:BB:CC:DD:EE:FF

The script never writes to the watch. It only scans, reads readable
characteristics and subscribes to notifications.
"""

from __future__ import annotations

import argparse
import asyncio
import json
import time
from pathlib import Path

from bleak import BleakClient, BleakScanner
from bleak.backends.device import BLEDevice
from bleak.backends.scanner import AdvertisementData

HINTS = ("haylou", "solar", "ls18", "watch")
CAPTURE_DIR = Path("captures")


def is_candidate(device: BLEDevice, adv: AdvertisementData) -> bool:
    name = (device.name or adv.local_name or "").lower()
    uuids = {str(u).lower() for u in adv.service_uuids}
    return (
        any(h in name for h in HINTS)
        or "00006006-0000-1000-8000-00805f9b34fb" in uuids
        or "000055ff-0000-1000-8000-00805f9b34fb" in uuids
        or "000060ff-0000-1000-8000-00805f9b34fb" in uuids
    )


async def scan(timeout: float) -> list[tuple[BLEDevice, AdvertisementData]]:
    found = await BleakScanner.discover(timeout=timeout, return_adv=True)
    rows = sorted(found.values(), key=lambda item: (item[0].name or "~"))
    print(f"\n{len(rows)} BLE device(s) found:\n")
    for device, adv in rows:
        mark = "*" if is_candidate(device, adv) else " "
        print(f"{mark} {device.address}  rssi={adv.rssi:>4}  name={device.name!r}")
        if adv.service_uuids:
            print(f"    services: {', '.join(adv.service_uuids)}")
        if adv.manufacturer_data:
            mfg = ", ".join(f"0x{k:04x}={v.hex()}" for k, v in adv.manufacturer_data.items())
            print(f"    manufacturer: {mfg}")
    return [item for item in rows if is_candidate(*item)]


def guess_address(candidates: list[tuple[BLEDevice, AdvertisementData]]) -> str | None:
    if not candidates:
        return None
    return candidates[0][0].address


async def dump(address: str, listen_seconds: float) -> None:
    CAPTURE_DIR.mkdir(exist_ok=True)
    stamp = time.strftime("%Y%m%d-%H%M%S")
    out_path = CAPTURE_DIR / f"gatt-{stamp}.json"

    device = await BleakScanner.find_device_by_address(address, timeout=15)
    if device is None:
        raise SystemExit(f"Device {address} not found. Is it connected to the phone?")

    print(f"\nConnecting to {device.name!r} ({address}) ...")
    async with BleakClient(device, timeout=30) as client:
        print(f"Connected: {client.is_connected}")
        if hasattr(client, "get_services"):
            services = client.get_services()
        else:  # pragma: no cover - bleak API compatibility
            services = client.services

        payload: dict[str, object] = {
            "address": address,
            "name": device.name,
            "services": [],
        }
        notifications: list[dict[str, str]] = []

        def on_notify(characteristic, data: bytearray) -> None:
            text = data.hex(" ")
            print(f"  notify {characteristic.uuid}: {text}")
            notifications.append({"uuid": characteristic.uuid, "data": text})

        notify_uuids = []
        for service in services:
            entry = {
                "uuid": service.uuid,
                "description": service.description,
                "characteristics": [],
            }
            print(f"\nservice {service.uuid}  {service.description}")
            for char in service.characteristics:
                props = ",".join(char.properties)
                print(f"  char {char.uuid}  [{props}]  {char.description}")
                char_entry = {
                    "uuid": char.uuid,
                    "properties": char.properties,
                    "description": char.description,
                }
                if "read" in char.properties:
                    try:
                        raw = await client.read_gatt_char(char)
                        char_entry["value"] = bytes(raw).hex(" ")
                        print(f"       read: {char_entry['value']}")
                    except Exception as exc:  # noqa: BLE001 - report and continue
                        char_entry["read_error"] = repr(exc)
                        print(f"       read failed: {exc}")
                entry["characteristics"].append(char_entry)
                if "notify" in char.properties or "indicate" in char.properties:
                    notify_uuids.append(char.uuid)
            payload["services"].append(entry)

        if notify_uuids:
            for uuid in notify_uuids:
                try:
                    await client.start_notify(uuid, on_notify)
                except Exception as exc:  # noqa: BLE001
                    print(f"  subscribe {uuid} failed: {exc}")
            print(f"\nListening for {listen_seconds:g}s. Press Ctrl+C to stop early.")
            try:
                await asyncio.sleep(listen_seconds)
            except asyncio.CancelledError:
                pass
            for uuid in notify_uuids:
                try:
                    await client.stop_notify(uuid)
                except Exception:  # noqa: BLE001
                    pass

        payload["notifications"] = notifications
        out_path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
        print(f"\nSaved GATT dump to {out_path}")


async def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("address", nargs="?", help="device address to connect to")
    parser.add_argument("--scan-only", action="store_true", help="only scan, never connect")
    parser.add_argument("--dump", action="store_true", help="connect and dump GATT")
    parser.add_argument("--listen", action="store_true", help="subscribe and print notifications")
    parser.add_argument("--seconds", type=float, default=15.0, help="notification listen time")
    parser.add_argument("--timeout", type=float, default=10.0, help="scan time")
    args = parser.parse_args()

    candidates = await scan(args.timeout)
    address = args.address or guess_address(candidates)
    if address is None:
        print("\nNo Haylou candidate found. If the watch is connected to the phone, turn phone Bluetooth off.")
        return
    print(f"\nSelected: {address}")
    if args.dump or args.listen:
        await dump(address, args.seconds if args.listen else 5.0)


if __name__ == "__main__":
    asyncio.run(main())
