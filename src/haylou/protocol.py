"""Haylou LS18 protobuf protocol (reverse-engineered from Haylou Fun 4.0.10).

The watch speaks a protobuf message (``PbApi.hl_cmds``) wrapped in a small
Realtek-style framing layer. The official app writes it to service
``000001ff-3c17-d293-8e48-14fe2e4da212`` / characteristic ``000002ff-...``
and receives notifications on ``000003ff-...`` and ``000005ff-...``.

This module is intentionally dependency-free so the packet layer can be
unit-tested without a watch.
"""

from __future__ import annotations

import time
from dataclasses import dataclass, field

WRITE_SERVICE = "000001ff-3c17-d293-8e48-14fe2e4da212"
WRITE_CHARACTERISTIC = "000002ff-3c17-d293-8e48-14fe2e4da212"
NOTIFY_CHARACTERISTICS = (
    "000003ff-3c17-d293-8e48-14fe2e4da212",
    "000005ff-3c17-d293-8e48-14fe2e4da212",
)

# PbApi.hl_cmds field numbers
F_CMD = 1
F_RESPONSE = 2
F_SECONDS = 3
F_R_GET_POWER = 25
F_SET_HR_DUR = 36
F_R_GET_STEP_COUNT = 40
F_TIMEZONE = 45
F_R_GET_UI_HRS = 47

# PbApi.hl_cmds.cmd_t values
CMD_BIND_DEVICE = 1
CMD_GET_DEVICE_INFO = 2
CMD_SYNC_SWITCH = 5
CMD_GET_POWER_VALUE = 21
CMD_GET_REALTIME_HR = 35
CMD_SYNC_STEP_COUNT = 40
CMD_GET_ACTIVE_RECORD_DATA = 45
CMD_GET_ACTIVE_CONNECTION_CHANNEL = 102

FRAME_HEADER = b"\x7e\x6d"
FRAME_TRAILER_LEN = 9


# ---------------------------------------------------------------------------
# Outer frame
# ---------------------------------------------------------------------------


def crc16_ccitt_false(data: bytes) -> int:
    """CRC-16/CCITT-FALSE: poly 0x1021, init 0xFFFF, no reflection."""
    crc = 0xFFFF
    for byte in data:
        crc ^= byte << 8
        for _ in range(8):
            crc = ((crc << 1) ^ 0x1021) & 0xFFFF if crc & 0x8000 else (crc << 1) & 0xFFFF
    return crc


def build_frame(payload: bytes, mtu: int = 20) -> bytes:
    """Wrap a protobuf payload in the 9-byte Haylou/Realtek frame.

    Layout (from Haylou Fun ``kj.v.D``):
        0..1   7E 6D
        2      chunk/flow hint (3 for payloads < 2048 bytes)
        3..4   payload length, little-endian
        5..6   CRC-16/CCITT-FALSE of payload, little-endian
        7..8   sum of bytes 0..6, little-endian
        9..    protobuf payload
    """
    length_hint = 3 if len(payload) < 2048 else ((((len(payload) // mtu) + 1) * 200) // 1000) + 3
    header = bytearray(FRAME_HEADER)
    header.append(length_hint & 0xFF)
    header += len(payload).to_bytes(2, "little")
    header += crc16_ccitt_false(payload).to_bytes(2, "little")
    checksum = sum(header) & 0xFFFF
    return bytes(header) + checksum.to_bytes(2, "little") + payload


@dataclass
class Frame:
    payload: bytes
    raw: bytes


def extract_frames(buffer: bytes) -> tuple[list[Frame], bytes]:
    """Extract complete frames from a notification buffer.

    Notifications may be split or coalesced. Returns parsed frames and the
    unconsumed tail. Invalid leading bytes are discarded up to the next header.
    """
    frames: list[Frame] = []
    pos = 0
    while True:
        start = buffer.find(FRAME_HEADER, pos)
        if start < 0:
            return frames, b""
        if len(buffer) - start < FRAME_TRAILER_LEN:
            return frames, buffer[start:]
        header = buffer[start : start + 7]
        payload_len = int.from_bytes(header[3:5], "little")
        total = FRAME_TRAILER_LEN + payload_len
        if len(buffer) - start < total:
            return frames, buffer[start:]
        raw = buffer[start : start + total]
        payload = raw[FRAME_TRAILER_LEN:]
        expected_crc = int.from_bytes(raw[5:7], "little")
        if (sum(raw[0:7]) & 0xFFFF) != int.from_bytes(raw[7:9], "little"):
            pos = start + 1
            continue
        if crc16_ccitt_false(payload) != expected_crc:
            pos = start + 1
            continue
        frames.append(Frame(payload=payload, raw=raw))
        pos = start + total


# ---------------------------------------------------------------------------
# Minimal protobuf encoding / decoding
# ---------------------------------------------------------------------------


def _varint(value: int) -> bytes:
    if value < 0:
        value &= (1 << 64) - 1
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            return bytes(out)


def _key(field_number: int, wire_type: int) -> bytes:
    return _varint((field_number << 3) | wire_type)


def _field_varint(field_number: int, value: int) -> bytes:
    return _key(field_number, 0) + _varint(value)


def _field_bytes(field_number: int, value: bytes) -> bytes:
    return _key(field_number, 2) + _varint(len(value)) + value


def _read_varint(data: bytes, pos: int) -> tuple[int, int]:
    value = 0
    shift = 0
    while True:
        if pos >= len(data):
            raise ValueError("truncated varint")
        byte = data[pos]
        pos += 1
        value |= (byte & 0x7F) << shift
        if not byte & 0x80:
            return value, pos
        shift += 7
        if shift > 70:
            raise ValueError("varint too long")


def decode_fields(data: bytes) -> list[tuple[int, int, object]]:
    """Return (field_number, wire_type, value) triples."""
    fields: list[tuple[int, int, object]] = []
    pos = 0
    while pos < len(data):
        key, pos = _read_varint(data, pos)
        field_number, wire_type = key >> 3, key & 7
        if wire_type == 0:
            value, pos = _read_varint(data, pos)
        elif wire_type == 2:
            length, pos = _read_varint(data, pos)
            value = data[pos : pos + length]
            pos += length
        elif wire_type == 1:
            value = data[pos : pos + 8]
            pos += 8
        elif wire_type == 5:
            value = data[pos : pos + 4]
            pos += 4
        else:
            raise ValueError(f"unsupported wire type {wire_type}")
        fields.append((field_number, wire_type, value))
    return fields


def _nested_varint(fields: list[tuple[int, int, object]], number: int, default: int = 0) -> int:
    for field_number, wire_type, value in fields:
        if field_number == number and wire_type == 0:
            return int(value)
    return default


# ---------------------------------------------------------------------------
# hl_cmds messages
# ---------------------------------------------------------------------------


def build_hl_cmds(
    cmd: int,
    *,
    seconds: int | None = None,
    timezone: int = 3,
    hr_duration: int | None = None,
) -> bytes:
    if seconds is None:
        seconds = int(time.time())
    payload = bytearray()
    payload += _field_varint(F_CMD, cmd)
    payload += _field_varint(F_RESPONSE, 0)
    payload += _field_varint(F_SECONDS, seconds)
    if hr_duration is not None:
        payload += _field_bytes(F_SET_HR_DUR, _field_varint(1, hr_duration))
    payload += _field_varint(F_TIMEZONE, timezone)
    return bytes(payload)


def build_battery_request(*, seconds: int | None = None, timezone: int = 3) -> bytes:
    return build_hl_cmds(CMD_GET_POWER_VALUE, seconds=seconds, timezone=timezone)


def build_steps_request(*, seconds: int | None = None, timezone: int = 3) -> bytes:
    return build_hl_cmds(CMD_SYNC_STEP_COUNT, seconds=seconds, timezone=timezone)


def build_hr_request(*, duration: int = 10, seconds: int | None = None, timezone: int = 3) -> bytes:
    return build_hl_cmds(
        CMD_GET_REALTIME_HR, seconds=seconds, timezone=timezone, hr_duration=duration
    )


@dataclass
class Battery:
    percent: int


@dataclass
class Steps:
    count: int = 0
    time_second: int = 0
    calorie: int = 0
    distance: int = 0
    active_duration: int = 0
    active_count: int = 0


@dataclass
class HeartRate:
    active: int = 0
    max: int = 0
    min: int = 0
    last: int = 0
    last_timestamp: int = 0
    detect_type: int = 0
    active_timestamp: int = 0


@dataclass
class Decoded:
    cmd: int = 0
    response: bool = False
    seconds: int = 0
    timezone: int = 0
    battery: Battery | None = None
    steps: Steps | None = None
    heart_rate: HeartRate | None = None
    fields: list[tuple[int, int, object]] = field(default_factory=list)


def decode_hl_cmds(payload: bytes) -> Decoded:
    fields = decode_fields(payload)
    message = Decoded(fields=fields)
    for number, wire_type, value in fields:
        if number == F_CMD and wire_type == 0:
            message.cmd = int(value)
        elif number == F_RESPONSE and wire_type == 0:
            message.response = bool(value)
        elif number == F_SECONDS and wire_type == 0:
            message.seconds = int(value)
        elif number == F_TIMEZONE and wire_type == 0:
            message.timezone = int(value)
        elif number == F_R_GET_POWER and wire_type == 2:
            nested = decode_fields(value)  # type: ignore[arg-type]
            message.battery = Battery(percent=_nested_varint(nested, 2))
        elif number == F_R_GET_STEP_COUNT and wire_type == 2:
            nested = decode_fields(value)  # type: ignore[arg-type]
            message.steps = Steps(
                count=_nested_varint(nested, 1),
                time_second=_nested_varint(nested, 2),
                calorie=_nested_varint(nested, 3),
                distance=_nested_varint(nested, 4),
                active_duration=_nested_varint(nested, 5),
                active_count=_nested_varint(nested, 6),
            )
        elif number == F_R_GET_UI_HRS and wire_type == 2:
            nested = decode_fields(value)  # type: ignore[arg-type]
            message.heart_rate = HeartRate(
                active=_nested_varint(nested, 1),
                max=_nested_varint(nested, 2),
                min=_nested_varint(nested, 3),
                last=_nested_varint(nested, 4),
                last_timestamp=_nested_varint(nested, 5),
                detect_type=_nested_varint(nested, 6),
                active_timestamp=_nested_varint(nested, 7),
            )
    return message


def describe(message: Decoded) -> str:
    parts = [f"cmd={message.cmd}", f"response={message.response}"]
    if message.battery:
        parts.append(f"battery={message.battery.percent}%")
    if message.steps:
        parts.append(
            f"steps={message.steps.count} cal={message.steps.calorie} "
            f"dist={message.steps.distance} active={message.steps.active_duration}s"
        )
    if message.heart_rate:
        hr = message.heart_rate
        parts.append(f"hr={hr.last} (min {hr.min}, max {hr.max}, active {hr.active})")
    return " ".join(parts)
