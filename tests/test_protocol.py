from haylou import protocol


def test_crc_known_vector():
    assert protocol.crc16_ccitt_false(b"123456789") == 0x29B1


def test_battery_payload_matches_generated_java():
    payload = protocol.build_battery_request(seconds=1700000000, timezone=3)
    assert payload.hex() == "081510001880e2cfaa06e80203"


def test_hr_payload_matches_generated_java():
    payload = protocol.build_hr_request(seconds=1700000000, timezone=3)
    assert payload.hex() == "082310001880e2cfaa06a20202080ae80203"


def test_steps_payload_matches_generated_java():
    payload = protocol.build_steps_request(seconds=1700000000, timezone=3)
    assert payload.hex() == "082810001880e2cfaa06e80203"


def test_frame_roundtrip():
    payload = protocol.build_battery_request(seconds=1700000000, timezone=3)
    frame = protocol.build_frame(payload)
    assert frame[:3] == b"\x7e\x6d\x03"
    assert frame[3:5] == len(payload).to_bytes(2, "little")
    assert frame[9:] == payload
    frames, rest = protocol.extract_frames(frame)
    assert rest == b""
    assert len(frames) == 1
    assert frames[0].payload == payload


def test_split_frame_is_buffered():
    payload = protocol.build_battery_request(seconds=1700000000, timezone=3)
    frame = protocol.build_frame(payload)
    frames, rest = protocol.extract_frames(frame[:6])
    assert frames == []
    assert rest == frame[:6]
    frames, rest = protocol.extract_frames(rest + frame[6:])
    assert len(frames) == 1
    assert rest == b""


def _nested(field_number: int, value: bytes) -> bytes:
    return protocol._field_bytes(field_number, value)  # noqa: SLF001 - test helper


def test_parse_battery_response():
    nested = protocol._field_varint(2, 78)  # noqa: SLF001
    payload = protocol._field_varint(1, protocol.CMD_GET_POWER_VALUE) + _nested(
        protocol.F_R_GET_POWER, nested
    )
    decoded = protocol.decode_hl_cmds(payload)
    assert decoded.cmd == protocol.CMD_GET_POWER_VALUE
    assert decoded.battery is not None
    assert decoded.battery.percent == 78


def test_parse_steps_response():
    nested = b"".join(
        [
            protocol._field_varint(1, 1234),  # noqa: SLF001
            protocol._field_varint(2, 0),
            protocol._field_varint(3, 56),
            protocol._field_varint(4, 789),
            protocol._field_varint(5, 42),
            protocol._field_varint(6, 7),
        ]
    )
    payload = protocol._field_varint(1, protocol.CMD_SYNC_STEP_COUNT) + _nested(
        protocol.F_R_GET_STEP_COUNT, nested
    )
    decoded = protocol.decode_hl_cmds(payload)
    assert decoded.steps is not None
    assert decoded.steps.count == 1234
    assert decoded.steps.calorie == 56
    assert decoded.steps.distance == 789
    assert decoded.steps.active_duration == 42
    assert decoded.steps.active_count == 7


def test_parse_hr_response():
    nested = b"".join(
        [
            protocol._field_varint(1, 88),  # noqa: SLF001
            protocol._field_varint(2, 120),
            protocol._field_varint(3, 60),
            protocol._field_varint(4, 88),
            protocol._field_varint(5, 1700000000),
        ]
    )
    payload = protocol._field_varint(1, protocol.CMD_GET_REALTIME_HR) + _nested(
        protocol.F_R_GET_UI_HRS, nested
    )
    decoded = protocol.decode_hl_cmds(payload)
    assert decoded.heart_rate is not None
    assert decoded.heart_rate.active == 88
    assert decoded.heart_rate.max == 120
    assert decoded.heart_rate.min == 60
    assert decoded.heart_rate.last == 88
    assert decoded.heart_rate.last_timestamp == 1700000000
