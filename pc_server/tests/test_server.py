"""Unit and UDP loopback integration tests for PocketPad PC server."""

from __future__ import annotations

import json
import socket
import sys
import time
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from protocol import BTN_A, BTN_X, PROTOCOL_VERSION, parse_packet
from server import PocketPadServer


class ProtocolTests(unittest.TestCase):
    def test_parse_valid_and_invalid_packets(self) -> None:
        self.assertEqual(parse_packet(b'{"t":"ping","ts":123}'), {"t": "ping", "ts": 123})
        self.assertIsNone(parse_packet(b"not-json"))
        self.assertIsNone(parse_packet(b'{"no_type": 1}'))
        self.assertIsNone(parse_packet(b"\xff\xfe"))


class ServerIntegrationTests(unittest.TestCase):
    def setUp(self) -> None:
        self.server = PocketPadServer(host="127.0.0.1", port=0, tcp_port=0, dry_run=True)
        self.server.start()
        self.port = self.server.bound_port
        self.tcp_port = self.server.bound_tcp_port

    def tearDown(self) -> None:
        self.server.stop()

    def test_ping_pong_discovery(self) -> None:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as cli:
            cli.settimeout(2.0)
            cli.sendto(b'{"t":"ping","ts":999}', ("127.0.0.1", self.port))
            raw, _ = cli.recvfrom(1024)
            resp = json.loads(raw.decode("utf-8"))
            self.assertEqual(resp["t"], "pong")
            self.assertEqual(resp["ts"], 999)
            self.assertEqual(resp["version"], PROTOCOL_VERSION)

    def test_gamepad_sequence_ordering_and_bye_reset(self) -> None:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as cli:
            p2 = json.dumps(
                {"t": "gp", "seq": 10, "lx": 0.75, "ly": -0.5, "rx": 0.0, "ry": 0.0, "lt": 0.2, "rt": 0.9, "btns": BTN_A}
            ).encode("utf-8")
            cli.sendto(p2, ("127.0.0.1", self.port))
            time.sleep(0.05)

            # Out-of-order older packet (seq=5) should be ignored
            p_stale = json.dumps(
                {"t": "gp", "seq": 5, "lx": -1.0, "ly": 0.0, "rx": 0.0, "ry": 0.0, "lt": 0.0, "rt": 0.0, "btns": BTN_X}
            ).encode("utf-8")
            cli.sendto(p_stale, ("127.0.0.1", self.port))
            time.sleep(0.05)

            self.assertAlmostEqual(self.server.stats.lx, 0.75)
            self.assertEqual(self.server.stats.btns, BTN_A)

            # Disconnect resets everything
            cli.sendto(b'{"t":"bye"}', ("127.0.0.1", self.port))
            time.sleep(0.05)
            self.assertIsNone(self.server.stats.connected_addr)
            self.assertEqual(self.server.stats.btns, 0)
            self.assertEqual(self.server.stats.lx, 0.0)

    def test_keyboard_and_mouse_packet_tracking(self) -> None:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as cli:
            cli.sendto(b'{"t":"km_key","key":"w","down":true}', ("127.0.0.1", self.port))
            cli.sendto(b'{"t":"km_btn","btn":"left","down":true}', ("127.0.0.1", self.port))
            time.sleep(0.05)
            self.assertIn("w", self.server.backend._held_keys)
            self.assertIn("left", self.server.backend._held_mouse)

            cli.sendto(b'{"t":"bye"}', ("127.0.0.1", self.port))
            time.sleep(0.05)
            self.assertEqual(len(self.server.backend._held_keys), 0)
            self.assertEqual(len(self.server.backend._held_mouse), 0)

    def test_gamepad_kbm_fallback_when_xbox_unavailable(self) -> None:
        self.server.backend.xbox_available = False
        self.server.backend.set_gamepad_state(0.0, 0.8, 0.0, 0.0, 0.0, 0.9, BTN_A)
        self.assertIn("w", self.server.backend._held_keys)
        self.assertIn("space", self.server.backend._held_keys)
        self.assertIn("left", self.server.backend._held_mouse)

        self.server.backend.reset_all()
        self.assertEqual(len(self.server.backend._held_keys), 0)
        self.assertEqual(len(self.server.backend._held_mouse), 0)

    def test_tcp_usb_direct_ping_and_gamepad(self) -> None:
        with socket.create_connection(("127.0.0.1", self.tcp_port), timeout=2.0) as cli:
            cli.sendall(b'{"t":"ping","ts":777}\n')
            raw = cli.recv(1024).strip()
            resp = json.loads(raw.decode("utf-8"))
            self.assertEqual(resp["t"], "pong")
            self.assertEqual(resp["ts"], 777)

            cli.sendall(
                json.dumps({"t": "gp", "seq": 1, "lx": -0.5, "ly": 0.6, "rx": 0.0, "ry": 0.0, "lt": 0.0, "rt": 0.85, "btns": BTN_A}).encode("utf-8") + b"\n"
            )
            time.sleep(0.05)
            self.assertAlmostEqual(self.server.stats.lx, -0.5)
            self.assertAlmostEqual(self.server.stats.rt, 0.85)
            self.assertEqual(self.server.stats.transport, "TCP")

    def test_multi_controller_slots_and_isolation(self) -> None:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as p1, socket.socket(
            socket.AF_INET, socket.SOCK_DGRAM
        ) as p2:
            p1.settimeout(2.0)
            p2.settimeout(2.0)

            p1.sendto(b'{"t":"ping","ts":1,"cid":"phone-a"}', ("127.0.0.1", self.port))
            r1 = json.loads(p1.recvfrom(1024)[0].decode("utf-8"))
            self.assertEqual(r1["slot"], 0)
            self.assertEqual(r1["players"], 1)

            p2.sendto(b'{"t":"ping","ts":2,"cid":"phone-b"}', ("127.0.0.1", self.port))
            r2 = json.loads(p2.recvfrom(1024)[0].decode("utf-8"))
            self.assertEqual(r2["slot"], 1)
            self.assertEqual(r2["players"], 2)

            p1.sendto(
                json.dumps({"t": "gp", "seq": 1, "cid": "phone-a", "lx": 0.9, "ly": 0.0, "rx": 0.0, "ry": 0.0, "lt": 0.0, "rt": 0.0, "btns": BTN_A}).encode("utf-8"),
                ("127.0.0.1", self.port),
            )
            p2.sendto(
                json.dumps({"t": "gp", "seq": 1, "cid": "phone-b", "lx": -0.7, "ly": 0.0, "rx": 0.0, "ry": 0.0, "lt": 0.0, "rt": 0.0, "btns": BTN_X}).encode("utf-8"),
                ("127.0.0.1", self.port),
            )
            time.sleep(0.05)

            self.assertIn(0, self.server.stats.slots)
            self.assertIn(1, self.server.stats.slots)
            self.assertEqual(self.server.stats.slots[0]["btns"], BTN_A)
            self.assertEqual(self.server.stats.slots[1]["btns"], BTN_X)

            # Disconnecting P2 must leave P1 intact
            p2.sendto(b'{"t":"bye","cid":"phone-b"}', ("127.0.0.1", self.port))
            time.sleep(0.05)
            self.assertIn(0, self.server.stats.slots)
            self.assertNotIn(1, self.server.stats.slots)
            self.assertEqual(self.server.stats.slots[0]["btns"], BTN_A)


if __name__ == "__main__":
    unittest.main()
