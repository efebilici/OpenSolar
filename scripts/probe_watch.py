"""Probe the Haylou Solar Pro with the official-app protocol.

This script is deliberately conservative:
  * it only sends battery / steps / heart-rate queries;
  * it never sends bind, factory-reset or firmware commands;
  * it prints every raw notification so a capture can be inspected.

Usage:
    uv run python scripts/probe_watch.py
    uv run python scripts/probe_watch.py --address AA:BB:CC:DD:EE:FF
    uv run python scripts/probe_watch.py --command hr --seconds 20
"""

from __future__ import annotations

import argparse
import asyncio
import time
from pathlib import Path

from bleak import BleakClient, BleakScanner

import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from haylou import protocol  # noqa: E402

CAPTURE_DIR = Path("captures")


def find_characteristics(services, uuid: str):
    wanted = uuid.lower()
    found = []
    for service in services:
        for char in service.characteristics:
            if char.uuid.lower() == wanted:
                found.append((service.uuid, char))
    return found


async def scan(timeout: float):
    found = await BleakScanner.discover(timeout=timeout, return_adv=True)
    rows = sorted(found.values(), key=lambda item: (item[0].name or "~"))
    for device, adv in rows:
        name = (device.name or "").lower()
        marked = any(k in name for k in ("haylou", "solar", "ls18"))
        print(f"{'*' if marked else ' '} {device.address}  rssi={adv.rssi:>4}  {device.name!r}")
        if adv.service_uuids:
            print(f"    {', '.join(adv.service_uuids)}")
    candidates = [
        item
        for item in rows
        if any(k in (item[0].name or "").lower() for k in ("haylou", "solar", "ls18"))
    ]
    return candidates


async def probe(address: str, command: str, listen_seconds: float) -> None:
    device = await BleakScanner.find_device_by_address(address, timeout=15)
    if device is None:
        raise SystemExit(f"{address} not found. Is the watch connected to the phone?")

    print(f"\nConnecting to {device.name!r} ({address}) ...")
    async with BleakClient(device, timeout=30) as client:
        print(f"connected={client.is_connected}")
        try:
            mtu = await client.request_mtu(247)
            print(f"mtu={mtu}")
        except Exception as exc:  # noqa: BLE001
            print(f"request_mtu failed (continuing): {exc}")

        services = client.services
        write_matches = find_characteristics(services, protocol.WRITE_CHARACTERISTIC)
        notify_matches = []
        for uuid in protocol.NOTIFY_CHARACTERISTICS:
            notify_matches.extend(find_characteristics(services, uuid))

        print("\nGATT services:")
        for service in services:
            print(f"  {service.uuid}  {service.description}")
            for char in service.characteristics:
                print(f"    {char.uuid}  [{','.join(char.properties)}]")

        if not write_matches:
            print(
                "\nOfficial Realtek write characteristic not found. "
                "This watch probably uses the 0x6006/0x8001 protocol instead."
            )
            return

        write_char = write_matches[0][1].uuid
        print(f"\nwrite characteristic: {write_char}")
        for service_uuid, char in notify_matches:
            print(f"notify characteristic: {char.uuid} (service {service_uuid})")

        buffer = bytearray()
        seen: list[str] = []

        def on_notify(char, data: bytearray) -> None:
            raw = bytes(data)
            print(f"\n<- {char.uuid} {raw.hex(' ')}")
            seen.append(raw.hex(" "))
            buffer.extend(raw)
            frames, rest = protocol.extract_frames(bytes(buffer))
            buffer[:] = rest
            for frame in frames:
                try:
                    decoded = protocol.decode_hl_cmds(frame.payload)
                    print(f"   frame payload={frame.payload.hex(' ')}")
                    print(f"   decoded: {protocol.describe(decoded)}")
                except Exception as exc:  # noqa: BLE001
                    print(f"   frame payload={frame.payload.hex(' ')} (decode failed: {exc})")

        for _, char in notify_matches:
            try:
                await client.start_notify(char.uuid, on_notify)
                print(f"subscribed {char.uuid}")
            except Exception as exc:  # noqa: BLE001
                print(f"subscribe {char.uuid} failed: {exc}")

        payload = {
            "battery": protocol.build_battery_request(),
            "steps": protocol.build_steps_request(),
            "hr": protocol.build_hr_request(duration=10),
        }[command]
        frame = protocol.build_frame(payload)
        print(f"\n-> {frame.hex(' ')}")
        await client.write_gatt_char(write_char, frame, response=False)

        print(f"listening {listen_seconds:g}s ...")
        await asyncio.sleep(listen_seconds)

        CAPTURE_DIR.mkdir(exist_ok=True)
        path = CAPTURE_DIR / f"probe-{time.strftime('%Y%m%d-%H%M%S')}.txt"
        path.write_text("\n".join(seen) + "\n", encoding="utf-8")
        print(f"\nraw notifications saved to {path}")


async def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--address", help="watch address")
    parser.add_argument("--command", choices=("battery", "steps", "hr"), default="battery")
    parser.add_argument("--seconds", type=float, default=12.0)
    parser.add_argument("--timeout", type=float, default=10.0)
    args = parser.parse_args()

    address = args.address
    if not address:
        candidates = await scan(args.timeout)
        if not candidates:
            print("\nNo Haylou/Solar device found. Turn phone Bluetooth off so the watch advertises.")
            return
        address = candidates[0][0].address
        print(f"\nselected {address}")

    await probe(address, args.command, args.seconds)


if __name__ == "__main__":
    asyncio.run(main())
