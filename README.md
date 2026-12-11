# Haylou Solar Pro (LS18) BLE Bridge

A desktop application that connects to the **Haylou Solar Pro (LS18)** over
Bluetooth Low Energy and displays live device information.

> Status: protocol discovery. The watch uses the Haylou `0x6006` BLE service
> family, not the older GloryFit `0x55FF/0x56FF` command set. See
> `docs/protocol-notes.md` for the evidence and open questions.

## Planned features

- Scan and connect to the watch by name/service.
- Authenticate and initialise the session.
- Read battery, firmware and device parameters.
- Display live heart rate and step data.
- Automatic reconnect with backoff.
- Event log for every request/notification (useful for the course report).

## Development

```powershell
uv sync
uv run python scripts/scan_gatt.py
uv run python scripts/scan_gatt.py --dump
```

The scanner is read-only: it never writes to the watch.

## Safety

The watch is currently bound to the official Haylou Fun app. Do not send
factory-reset, binding or OTA commands until the protocol notes mark them as
verified. The APKs in the workspace are reference material and are excluded
from git.
