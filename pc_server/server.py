"""Low-latency dual-transport (UDP Wi-Fi + TCP USB) multi-controller server (P1-P4) for VoltPad."""

from __future__ import annotations

import json
import logging
import socket
import threading
import time
from dataclasses import dataclass, field
from typing import Callable

from input_backend import MAX_SLOTS, InputBackend
from protocol import DEFAULT_PORT, DEFAULT_TCP_PORT, PROTOCOL_VERSION, parse_packet

logger = logging.getLogger(__name__)


def get_local_ips() -> list[str]:
    """Return likely LAN IPv4 addresses for this PC."""
    ips: list[str] = []
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            primary = s.getsockname()[0]
            if primary and not primary.startswith("127."):
                ips.append(primary)
    except OSError:
        pass

    try:
        _, _, host_ips = socket.gethostbyname_ex(socket.gethostname())
        for ip in host_ips:
            if ip not in ips and not ip.startswith("127."):
                ips.append(ip)
    except OSError:
        pass

    return ips or ["127.0.0.1"]


@dataclass
class ClientSession:
    """State tracked independently for each connected phone (Player 1..4)."""

    client_id: str
    slot: int
    addr: tuple[str, int]
    transport: str
    tcp_conn: socket.socket | None = None
    last_packet_time: float = field(default_factory=time.monotonic)
    last_seq: int = -1
    packets_received: int = 0
    packets_per_sec: int = 0
    last_rumble_sent: float = 0.0
    lx: float = 0.0
    ly: float = 0.0
    rx: float = 0.0
    ry: float = 0.0
    lt: float = 0.0
    rt: float = 0.0
    btns: int = 0
    _pps_counter: int = field(default=0, repr=False)
    _pps_window_start: float = field(default_factory=time.monotonic, repr=False)


@dataclass
class ServerStats:
    """Live telemetry snapshot displayed in the PC server UI."""

    connected_addr: tuple[str, int] | None = None
    transport: str = ""
    last_packet_time: float = 0.0
    packets_received: int = 0
    packets_per_sec: int = 0
    lx: float = 0.0
    ly: float = 0.0
    rx: float = 0.0
    ry: float = 0.0
    lt: float = 0.0
    rt: float = 0.0
    btns: int = 0
    last_action: str = "Waiting for phones (up to 4 players)..."
    slots: dict[int, dict] = field(default_factory=dict)
    _pps_counter: int = field(default=0, repr=False)
    _pps_window_start: float = field(default_factory=time.monotonic, repr=False)


class PocketPadServer:
    """Dual UDP (LAN Wi-Fi) + TCP (USB adb reverse) multi-player server (up to 4 virtual Xbox controllers)."""

    WATCHDOG_TIMEOUT_SEC = 2.5

    def __init__(
        self,
        host: str = "0.0.0.0",
        port: int = DEFAULT_PORT,
        tcp_port: int = DEFAULT_TCP_PORT,
        dry_run: bool = False,
        on_stats: Callable[[ServerStats], None] | None = None,
    ) -> None:
        self.host = host
        self.port = port
        self.tcp_port = tcp_port
        self.on_stats = on_stats
        self.hostname = socket.gethostname()

        self._sock: socket.socket | None = None
        self._tcp_sock: socket.socket | None = None
        self._running = False
        self._recv_thread: threading.Thread | None = None
        self._tcp_thread: threading.Thread | None = None
        self._watchdog_thread: threading.Thread | None = None
        self._lock = threading.Lock()

        self.stats = ServerStats()
        self._clients: dict[str, ClientSession] = {}
        self._tcp_conn_to_cid: dict[socket.socket, str] = {}

        self.backend = InputBackend(dry_run=dry_run, on_rumble=self._handle_rumble)

    @property
    def bound_port(self) -> int:
        if self._sock is None:
            return self.port
        return int(self._sock.getsockname()[1])

    @property
    def bound_tcp_port(self) -> int:
        if self._tcp_sock is None:
            return self.tcp_port
        return int(self._tcp_sock.getsockname()[1])

    def start(self) -> None:
        if self._running:
            return

        udp_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        udp_sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        udp_sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        udp_sock.bind((self.host, self.port))
        udp_sock.settimeout(0.5)
        self._sock = udp_sock

        tcp_sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        tcp_sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        # Bind USB Direct TCP exclusively to localhost (never exposed on Wi-Fi/LAN!)
        tcp_sock.bind(("127.0.0.1", self.tcp_port))
        tcp_sock.listen(8)
        tcp_sock.settimeout(0.5)
        self._tcp_sock = tcp_sock

        self._running = True

        self._recv_thread = threading.Thread(target=self._recv_loop, name="XPrime-UDP", daemon=True)
        self._tcp_thread = threading.Thread(target=self._tcp_accept_loop, name="XPrime-TCP", daemon=True)
        self._watchdog_thread = threading.Thread(
            target=self._watchdog_loop, name="XPrime-Watchdog", daemon=True
        )
        self._recv_thread.start()
        self._tcp_thread.start()
        self._watchdog_thread.start()
        logger.info(
            "X-PRIME multi-player server listening on UDP %s:%d and TCP 127.0.0.1:%d (max %d controllers)",
            self.host,
            self.bound_port,
            self.bound_tcp_port,
            MAX_SLOTS,
        )

    def stop(self) -> None:
        self._running = False
        with self._lock:
            conns = [s.tcp_conn for s in self._clients.values() if s.tcp_conn is not None]
            self._clients.clear()
            self._tcp_conn_to_cid.clear()
        for c in conns:
            try:
                c.close()
            except OSError:
                pass
        for sock_attr in ("_sock", "_tcp_sock"):
            s = getattr(self, sock_attr)
            if s is not None:
                try:
                    s.close()
                except OSError:
                    pass
                setattr(self, sock_attr, None)
        for t in (self._recv_thread, self._tcp_thread, self._watchdog_thread):
            if t is not None:
                t.join(timeout=1.5)
        self.backend.reset_all()
        logger.info("X-PRIME server stopped — all ports closed.")

    def _recv_loop(self) -> None:
        assert self._sock is not None
        while self._running:
            try:
                raw, addr = self._sock.recvfrom(4096)
            except socket.timeout:
                continue
            except OSError:
                break
            pkt = parse_packet(raw)
            if pkt is None:
                continue
            self._process_packet(pkt, addr, transport="UDP")

    def _tcp_accept_loop(self) -> None:
        assert self._tcp_sock is not None
        while self._running:
            try:
                conn, addr = self._tcp_sock.accept()
            except socket.timeout:
                continue
            except OSError:
                break
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            conn.settimeout(1.0)
            logger.info("TCP client connected from %s:%d", addr[0], addr[1])
            threading.Thread(
                target=self._tcp_client_loop,
                args=(conn, addr),
                name=f"VoltPad-TCP-{addr[1]}",
                daemon=True,
            ).start()

    def _tcp_client_loop(self, conn: socket.socket, addr: tuple[str, int]) -> None:
        buf = b""
        try:
            while self._running:
                try:
                    chunk = conn.recv(4096)
                except socket.timeout:
                    continue
                except OSError:
                    break
                if not chunk:
                    break
                buf += chunk
                while b"\n" in buf:
                    line, buf = buf.split(b"\n", 1)
                    line = line.strip()
                    if not line:
                        continue
                    pkt = parse_packet(line)
                    if pkt is not None:
                        self._process_packet(pkt, addr, transport="TCP", tcp_conn=conn)
        finally:
            slot_to_reset: int | None = None
            with self._lock:
                cid = self._tcp_conn_to_cid.pop(conn, None)
                if cid is not None and cid in self._clients:
                    sess = self._clients.pop(cid)
                    slot_to_reset = sess.slot
                    logger.info("P%d disconnected (TCP %s:%d)", sess.slot + 1, addr[0], addr[1])
                self._sync_summary_locked()
            if slot_to_reset is not None:
                self.backend.reset_slot(slot_to_reset)
            try:
                conn.close()
            except OSError:
                pass

    def _client_key(self, pkt: dict, addr: tuple[str, int], transport: str) -> str:
        raw_cid = pkt.get("cid")
        if isinstance(raw_cid, str) and raw_cid.strip():
            return f"cid:{raw_cid.strip()[:40]}"
        return f"{transport}:{addr[0]}:{addr[1]}"

    def _pick_slot_locked(self, cid: str, preferred_slot: int | None) -> int | None:
        existing = self._clients.get(cid)
        if existing is not None:
            if preferred_slot is not None and 0 <= preferred_slot < MAX_SLOTS and preferred_slot != existing.slot:
                taken_by_other = any(s.slot == preferred_slot and k != cid for k, s in self._clients.items())
                if not taken_by_other:
                    return preferred_slot
            return existing.slot

        used = {s.slot for s in self._clients.values()}
        if preferred_slot is not None and 0 <= preferred_slot < MAX_SLOTS and preferred_slot not in used:
            return preferred_slot
        for s in range(MAX_SLOTS):
            if s not in used:
                return s
        return None

    def _get_or_create_session_locked(
        self,
        cid: str,
        addr: tuple[str, int],
        transport: str,
        tcp_conn: socket.socket | None,
        preferred_slot: int | None,
    ) -> ClientSession | None:
        now = time.monotonic()
        sess = self._clients.get(cid)
        if sess is not None:
            new_slot = self._pick_slot_locked(cid, preferred_slot)
            if new_slot is not None and new_slot != sess.slot:
                logger.info("Moved client %s from P%d -> P%d", cid, sess.slot + 1, new_slot + 1)
                self.backend.reset_slot(sess.slot)
                sess.slot = new_slot
                self.backend.ensure_gamepad_slot(new_slot)
            sess.addr = addr
            sess.transport = transport
            if tcp_conn is not None:
                if sess.tcp_conn is not None and sess.tcp_conn is not tcp_conn:
                    self._tcp_conn_to_cid.pop(sess.tcp_conn, None)
                sess.tcp_conn = tcp_conn
                self._tcp_conn_to_cid[tcp_conn] = cid
            sess.last_packet_time = now
            return sess

        slot = self._pick_slot_locked(cid, preferred_slot)
        if slot is None:
            return None

        sess = ClientSession(
            client_id=cid,
            slot=slot,
            addr=addr,
            transport=transport,
            tcp_conn=tcp_conn,
            last_packet_time=now,
        )
        self._clients[cid] = sess
        if tcp_conn is not None:
            self._tcp_conn_to_cid[tcp_conn] = cid
        self.backend.ensure_gamepad_slot(slot)
        logger.info("Assigned P%d (slot %d) to %s %s:%d", slot + 1, slot, transport, addr[0], addr[1])
        return sess

    def _sync_summary_locked(self, active_sess: ClientSession | None = None) -> None:
        self.stats.slots = {
            s.slot: {
                "addr": f"{s.addr[0]}:{s.addr[1]}",
                "transport": s.transport,
                "pps": s.packets_per_sec,
                "total": s.packets_received,
                "btns": s.btns,
            }
            for s in self._clients.values()
        }
        if active_sess is not None:
            self.stats.connected_addr = active_sess.addr
            self.stats.transport = active_sess.transport
            self.stats.last_packet_time = active_sess.last_packet_time
            self.stats.lx, self.stats.ly = active_sess.lx, active_sess.ly
            self.stats.rx, self.stats.ry = active_sess.rx, active_sess.ry
            self.stats.lt, self.stats.rt = active_sess.lt, active_sess.rt
            self.stats.btns = active_sess.btns
        elif not self._clients:
            self.stats.connected_addr = None
            self.stats.transport = ""
            self.stats.packets_per_sec = 0
            self.stats.lx = self.stats.ly = self.stats.rx = self.stats.ry = 0.0
            self.stats.lt = self.stats.rt = 0.0
            self.stats.btns = 0
        else:
            first = next(iter(self._clients.values()))
            self.stats.connected_addr = first.addr
            self.stats.transport = first.transport

    def _send_reply(self, payload: bytes, addr: tuple[str, int], tcp_conn: socket.socket | None) -> None:
        if tcp_conn is not None:
            try:
                tcp_conn.sendall(payload + b"\n")
            except OSError:
                pass
        elif self._sock is not None:
            try:
                self._sock.sendto(payload, addr)
            except OSError:
                pass

    def _process_packet(
        self,
        pkt: dict,
        addr: tuple[str, int],
        transport: str = "UDP",
        tcp_conn: socket.socket | None = None,
    ) -> None:
        ptype = pkt["t"]
        now = time.monotonic()
        cid = self._client_key(pkt, addr, transport)
        raw_slot = pkt.get("slot")
        pref_slot: int | None = None
        if isinstance(raw_slot, int) and 0 <= raw_slot < MAX_SLOTS:
            pref_slot = raw_slot

        if ptype == "ping":
            with self._lock:
                # LAN discovery broadcast pings (no cid) peek first free slot without claiming it
                is_discovery = "cid" not in pkt and transport == "UDP" and pkt.get("discover", False)
                if is_discovery:
                    slot = self._pick_slot_locked(cid, pref_slot)
                    players = len(self._clients)
                else:
                    sess = self._get_or_create_session_locked(cid, addr, transport, tcp_conn, pref_slot)
                    slot = sess.slot if sess is not None else -1
                    players = len(self._clients)
                    self._sync_summary_locked(sess)
            reply = json.dumps(
                {
                    "t": "pong",
                    "ts": pkt.get("ts", 0),
                    "name": self.hostname,
                    "xbox": self.backend.xbox_available,
                    "version": PROTOCOL_VERSION,
                    "slot": slot if slot is not None else -1,
                    "players": players,
                    "max_players": MAX_SLOTS,
                },
                separators=(",", ":"),
            ).encode("utf-8")
            self._send_reply(reply, addr, tcp_conn)
            return

        reset_slot: int | None = None
        with self._lock:
            if ptype == "bye":
                sess = self._clients.pop(cid, None)
                if sess is not None:
                    if sess.tcp_conn is not None:
                        self._tcp_conn_to_cid.pop(sess.tcp_conn, None)
                    reset_slot = sess.slot
                    self.stats.last_action = f"P{sess.slot + 1} disconnected"
                self._sync_summary_locked()
            else:
                sess = self._get_or_create_session_locked(cid, addr, transport, tcp_conn, pref_slot)
                if sess is None:
                    return  # Server full (4 players connected)

                sess.packets_received += 1
                sess._pps_counter += 1
                if now - sess._pps_window_start >= 1.0:
                    sess.packets_per_sec = sess._pps_counter
                    sess._pps_counter = 0
                    sess._pps_window_start = now

                self.stats.packets_received += 1
                self.stats._pps_counter += 1
                if now - self.stats._pps_window_start >= 1.0:
                    self.stats.packets_per_sec = self.stats._pps_counter
                    self.stats._pps_counter = 0
                    self.stats._pps_window_start = now

                tag = f"P{sess.slot + 1} • {transport}"

                if ptype == "gp":
                    seq = int(pkt.get("seq", 0))
                    prev_seq = sess.last_seq
                    if transport == "TCP" or seq > prev_seq or (prev_seq - seq) > 50 or seq <= 1:
                        sess.last_seq = seq
                        lx = float(pkt.get("lx", 0.0))
                        ly = float(pkt.get("ly", 0.0))
                        rx = float(pkt.get("rx", 0.0))
                        ry = float(pkt.get("ry", 0.0))
                        lt = float(pkt.get("lt", 0.0))
                        rt = float(pkt.get("rt", 0.0))
                        btns = int(pkt.get("btns", 0))
                        self.backend.set_gamepad_state(lx, ly, rx, ry, lt, rt, btns, slot=sess.slot)
                        sess.lx, sess.ly = lx, ly
                        sess.rx, sess.ry = rx, ry
                        sess.lt, sess.rt = lt, rt
                        sess.btns = btns
                        self.stats.last_action = f"[{tag}] Gamepad btns=0x{btns:04X}"

                elif ptype == "km_move":
                    self.backend.move_mouse(float(pkt.get("dx", 0.0)), float(pkt.get("dy", 0.0)))
                    self.stats.last_action = f"[{tag}] Mouse Move"

                elif ptype == "km_btn":
                    btn = str(pkt.get("btn", ""))
                    down = bool(pkt.get("down", False))
                    self.backend.set_mouse_button(btn, down, slot=sess.slot)
                    self.stats.last_action = f"[{tag}] Mouse {btn} {'down' if down else 'up'}"

                elif ptype == "km_scroll":
                    self.backend.scroll_mouse(float(pkt.get("dy", 0.0)))
                    self.stats.last_action = f"[{tag}] Mouse Scroll"

                elif ptype == "km_key":
                    key = str(pkt.get("key", ""))
                    down = bool(pkt.get("down", False))
                    self.backend.set_key(key, down, slot=sess.slot)
                    self.stats.last_action = f"[{tag}] Key {key} {'down' if down else 'up'}"

                elif ptype == "km_text":
                    text = str(pkt.get("text", ""))
                    self.backend.type_text(text)
                    self.stats.last_action = f"[{tag}] Typed {len(text)} char(s)"

                elif ptype == "pad_kbm":
                    if sess.slot == 0:
                        enabled = bool(pkt.get("enabled", False))
                        self.backend.mirror_gamepad_to_kbm = enabled
                        if not enabled:
                            self.backend.reset_slot(0)
                        self.stats.last_action = f"[{tag}] PAD->KBM {'ON' if enabled else 'OFF'}"

                self._sync_summary_locked(sess)

        if reset_slot is not None:
            self.backend.reset_slot(reset_slot)
        if self.on_stats is not None:
            self.on_stats(self.stats)

    def _watchdog_loop(self) -> None:
        while self._running:
            time.sleep(0.5)
            expired_slots: list[int] = []
            now = time.monotonic()
            with self._lock:
                for cid in list(self._clients.keys()):
                    sess = self._clients[cid]
                    if (now - sess.last_packet_time) > self.WATCHDOG_TIMEOUT_SEC:
                        self._clients.pop(cid, None)
                        if sess.tcp_conn is not None:
                            self._tcp_conn_to_cid.pop(sess.tcp_conn, None)
                        expired_slots.append(sess.slot)
                if expired_slots:
                    self.stats.last_action = f"Timed out: {', '.join(f'P{s + 1}' for s in expired_slots)} reset"
                    self._sync_summary_locked()
            for s in expired_slots:
                self.backend.reset_slot(s)
            if expired_slots and self.on_stats is not None:
                self.on_stats(self.stats)

    def _handle_rumble(self, slot: int, large: float, small: float) -> None:
        now = time.monotonic()
        with self._lock:
            target = next((s for s in self._clients.values() if s.slot == slot), None)
            if target is None:
                return
            if (large > 0.01 or small > 0.01) and (now - target.last_rumble_sent) < 0.04:
                return
            target.last_rumble_sent = now
            tcp_conn = target.tcp_conn
            addr = target.addr
            transport = target.transport

        payload = json.dumps(
            {"t": "rumble", "large": round(large, 2), "small": round(small, 2)},
            separators=(",", ":"),
        ).encode("utf-8")

        if transport == "TCP" and tcp_conn is not None:
            try:
                tcp_conn.sendall(payload + b"\n")
                return
            except OSError:
                pass
        if self._sock is not None:
            try:
                self._sock.sendto(payload, addr)
            except OSError:
                pass
